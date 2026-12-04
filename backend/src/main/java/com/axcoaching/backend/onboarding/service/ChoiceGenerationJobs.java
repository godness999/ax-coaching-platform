package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.service.AiJobApplyOutcome;
import com.axcoaching.backend.ai.service.AiJobTarget;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.repository.ChoiceCandidateRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.JobBundle;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Onboarding side of candidate generation jobs (ONBOARDING_DIRECTION, BRAND_LAYER, DESIGN_ITEM) for the ai
 * domain's job runner (API 4.2/4.3, ERD 8.7 steps 2~4).
 *
 * <p>{@link #apply} stores a new bundle only when all API 4.2 conditions hold under the root and item
 * locks: (1) the item's pending pointer is still this job, (2) the item version equals the snapshot's
 * expected version (no selection, edit, approval or other bundle since acceptance), (3) the input hash
 * recomputed from current rows equals the snapshot's. Otherwise nothing is written and the job ends
 * FAILED/SOURCE_CHANGED: the current bundle, selection, per-candidate edits, approval and result versions
 * stay. A stored bundle gets {@code MAX(generation_no)+1} (failed/cancelled jobs never use a number) and
 * becomes current with no selection and no approval; earlier bundles and their edits remain in the DB.
 */
@Component
public class ChoiceGenerationJobs implements AiJobTarget<GeneratedCandidates> {
    private final OnboardingProgressRepository progress;
    private final ChoiceItemRepository items;
    private final ChoiceCandidateRepository candidates;
    private final ChoiceInputReader reader;
    private final ChoiceCandidateProviders providers;

    ChoiceGenerationJobs(OnboardingProgressRepository progress, ChoiceItemRepository items,
                         ChoiceCandidateRepository candidates, ChoiceInputReader reader,
                         ChoiceCandidateProviders providers) {
        this.progress = progress;
        this.items = items;
        this.candidates = candidates;
        this.reader = reader;
        this.providers = providers;
    }

    @Override
    public boolean supports(AiJobPurpose purpose) {
        return purpose.onboardingCandidates();
    }

    /**
     * The provider recorded in the job (mock templates or the BAZE call, with the job's model and prompt
     * version, whatever is configured now) over the snapshot's inputs, then validation. An unknown provider or
     * prompt version fails PROVIDER_UNAVAILABLE; nothing falls back to mock.
     */
    @Override
    public GeneratedCandidates execute(AiJob job) {
        ChoiceCandidateProvider provider = providers.forJob(job);
        ChoiceSnapshot snapshot = ChoiceSnapshot.parse(job.getInputSnapshot());
        requireOwnedTarget(job, snapshot);
        GeneratedCandidates result = provider.generate(snapshot, job.getModelName());
        ChoiceCandidateValidator.validate(snapshot.itemKey(), result.candidates());
        return result;
    }

    @Override
    public AiJobUsage usage(GeneratedCandidates result) {
        return result.usage();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public AiJobApplyOutcome apply(AiJob job, GeneratedCandidates generated, Instant now) {
        List<GeneratedCandidate> result = generated.candidates();
        OnboardingRoot.lock(job.getCreatorProfileId(), progress);
        Optional<ChoiceItem> pending = items.findByPendingAiJobIdForUpdate(job.getCreatorProfileId(), job.getAiJobId());
        if (pending.isEmpty()) {
            return AiJobApplyOutcome.rejected(AiJobErrorCode.SOURCE_CHANGED, "다른 요청으로 바뀌어 결과를 적용하지 않았어요.");
        }
        ChoiceItem item = pending.get();
        ChoiceSnapshot snapshot = ChoiceSnapshot.parse(job.getInputSnapshot());
        if (!item.getChoiceItemId().equals(snapshot.choiceItemId())) {
            throw new IllegalStateException("job " + job.getAiJobId() + " is pending on another item");
        }
        if (item.getVersion() != snapshot.expectedItemVersion()) {
            return AiJobApplyOutcome.rejected(AiJobErrorCode.SOURCE_CHANGED, "그 사이 후보 선택이나 편집이 바뀌어 결과를 적용하지 않았어요.");
        }
        if (!reader.read(job.getCreatorProfileId()).inputs().inputHash(snapshot.itemKey()).equals(snapshot.inputHash())) {
            return AiJobApplyOutcome.rejected(AiJobErrorCode.SOURCE_CHANGED, "그 사이 답변이 바뀌어 결과를 적용하지 않았어요.");
        }
        ChoiceCandidateValidator.validate(snapshot.itemKey(), result);

        int generationNo = candidates.findMaxGenerationNo(item.getChoiceItemId()) + 1;
        for (int no = 0; no < result.size(); no++) {
            GeneratedCandidate c = result.get(no);
            candidates.save(ChoiceCandidate.generated(item, generationNo, no, c.title(), c.summary(), c.text(),
                    c.reason(), c.evidence(), c.attributes() == null ? null : CanonicalJson.write(c.attributes()),
                    job.getAiJobId(), now));
        }
        candidates.flush();
        item.applyGeneration(job.getAiJobId(), generationNo, snapshot.basisHash(), now);
        items.flush();
        return AiJobApplyOutcome.applied(AiJobResultResponse.choiceCandidates(item.getChoiceItemId(), generationNo));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(AiJob job, Instant now) {
        OnboardingRoot.lock(job.getCreatorProfileId(), progress);
        items.findByPendingAiJobIdForUpdate(job.getCreatorProfileId(), job.getAiJobId()).ifPresent(item -> {
            if (item.clearPendingJob(job.getAiJobId(), now)) items.flush();
        });
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public AiJobResultResponse resultOf(AiJob job) {
        ChoiceSnapshot snapshot = ChoiceSnapshot.parse(job.getInputSnapshot());
        List<JobBundle> bundles = candidates.findBundlesByAiJobId(job.getCreatorProfileId(), job.getAiJobId());
        if (bundles.size() != 1 || bundles.getFirst().choiceItemId() != snapshot.choiceItemId()) {
            throw new IllegalStateException("succeeded job " + job.getAiJobId() + " has no matching bundle");
        }
        return AiJobResultResponse.choiceCandidates(bundles.getFirst().choiceItemId(), bundles.getFirst().generationNo());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean sourceChanged(AiJob job) {
        ChoiceSnapshot snapshot = ChoiceSnapshot.parse(job.getInputSnapshot());
        requireOwnedTarget(job, snapshot);
        return !reader.read(job.getCreatorProfileId()).inputs().inputHash(snapshot.itemKey()).equals(snapshot.inputHash());
    }

    private void requireOwnedTarget(AiJob job, ChoiceSnapshot snapshot) {
        if (!items.existsByChoiceItemIdAndCreatorProfile_CreatorProfileId(snapshot.choiceItemId(), job.getCreatorProfileId())) {
            throw new IllegalStateException("AI choice target does not belong to its job owner");
        }
    }
}
