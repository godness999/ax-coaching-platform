package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationCommand;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceSelection;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-CH-02 acceptance (API 6.4, 4.2, 3.6; ERD 8.7 step 1). One short transaction, decision order:
 * <ol>
 *   <li>onboarding root lock (503 when missing);</li>
 *   <li>idempotency key: same key + same hash → the stored job's current state, 202 replay with no further
 *   checks; same key + other hash → 409 IDEMPOTENCY_KEY_REUSED (looked up under the root lock, so a committed
 *   same-key job is always visible);</li>
 *   <li>item lock (503 when missing) → expectedVersion 409 → pending job 409 AI_JOB_IN_PROGRESS;</li>
 *   <li>prerequisites 422 PREREQUISITE_NOT_READY (DIRECTION: ABOUT; BRAND: START and earlier BRAND items
 *   approved; DESIGN: BRAND, PRODUCTS and earlier DESIGN items approved);</li>
 *   <li>provider 503 AI_NOT_CONFIGURED → unfinished jobs 503 AI_QUEUE_FULL → rate 429 AI_RATE_LIMITED;</li>
 *   <li>snapshot (≤ 256 KiB, else 422 INPUT_TOO_LARGE) → INSERT PENDING ai_job → set the item's pending
 *   pointer (item version +1 = the snapshot's expectedItemVersion).</li>
 * </ol>
 * The current bundle, selection, edits and approval are not touched. No external call happens here; the
 * worker runs the job after commit. Any exception rolls everything back (no job, no pointer).
 */
@Service
public class ChoiceGenerationService {
    private final OnboardingProgressRepository progress;
    private final ChoiceItemRepository items;
    private final AiJobRepository jobs;
    private final ChoiceInputReader reader;
    private final ObjectProvider<OnboardingProductReadiness> products;
    private final AiProperties properties;
    private final Clock clock;

    public ChoiceGenerationService(OnboardingProgressRepository progress, ChoiceItemRepository items,
                                   AiJobRepository jobs, ChoiceInputReader reader,
                                   ObjectProvider<OnboardingProductReadiness> products, AiProperties properties,
                                   Clock clock) {
        this.progress = progress;
        this.items = items;
        this.jobs = jobs;
        this.reader = reader;
        this.products = products;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public AiJobAcceptedResponse accept(ChoiceGenerationCommand command) {
        OnboardingRoot.lock(progress);
        var existing = jobs.findByIdempotencyKey(command.idempotencyKey());
        if (existing.isPresent()) {
            if (!existing.get().getRequestHash().equals(command.requestHash())) {
                throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            }
            return AiJobAcceptedResponse.from(existing.get(), true);
        }

        ChoiceItem item = items.findByProfileAndItemKeyForUpdate(CreatorProfile.SINGLETON_ID, command.itemKey())
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        ChoiceItemChecks.requireVersion(item, command.expectedVersion());
        if (item.getPendingAiJobId() != null) {
            throw new ApiException(ErrorCode.AI_JOB_IN_PROGRESS, List.of(),
                    Map.of("aiJobId", DecimalStrings.id(item.getPendingAiJobId())));
        }

        ChoiceInputReader.Snapshot current = reader.read();
        requirePrerequisites(command.itemKey(), current);

        Instant now = clock.instant();
        requireCapacity(now);

        long expectedItemVersion = item.getVersion() + 1;
        AiJobPurpose purpose = purpose(command.itemKey().getGroup());
        var snapshot = ChoiceSnapshot.of(purpose, item.getChoiceItemId(), command.itemKey(), expectedItemVersion,
                current.inputs());
        String json = snapshot.write(current.profileVersion(), current.answerVersions());
        if (ChoiceSnapshot.utf8Length(json) > ChoiceSnapshot.MAX_BYTES) throw new ApiException(ErrorCode.INPUT_TOO_LARGE);

        AiJob job = jobs.save(AiJob.accept(purpose, null, command.idempotencyKey(), command.requestHash(), json,
                ChoiceSnapshot.SCHEMA_VERSION, MockChoiceCandidates.PROMPT_VERSION, properties.getProvider(),
                MockChoiceCandidates.MODEL_NAME, now));
        jobs.flush();
        item.acceptGeneration(job.getAiJobId(), now);
        items.flush();
        return AiJobAcceptedResponse.from(job, false);
    }

    static AiJobPurpose purpose(ChoiceItemGroup group) {
        return switch (group) {
            case DIRECTION -> AiJobPurpose.ONBOARDING_DIRECTION;
            case BRAND -> AiJobPurpose.BRAND_LAYER;
            case DESIGN -> AiJobPurpose.DESIGN_ITEM;
        };
    }

    private void requirePrerequisites(ChoiceItemKey key, ChoiceInputReader.Snapshot current) {
        switch (key.getGroup()) {
            case DIRECTION -> {
                if (!current.aboutReady()) throw notReady("stage", "ABOUT");
            }
            case BRAND -> {
                List<ChoiceSelection> direction = items.findSelectionsByGroup(CreatorProfile.SINGLETON_ID,
                        ChoiceItemGroup.DIRECTION);
                if (direction.size() != 1) throw new ApiException(ErrorCode.INITIALIZATION_REQUIRED);
                ChoiceSelection d = direction.getFirst();
                if (!d.approved() || BlankText.trim(d.text()).isEmpty()) throw notReady("stage", "START");
                requireEarlierApproved(key, current.brandSelections());
            }
            case DESIGN -> {
                List<ChoiceSelection> brand = current.brandSelections();
                if (!brand.stream().allMatch(s -> s.approved() && BlankText.trim(s.text()).length() >= 5)) {
                    throw notReady("stage", "BRAND");
                }
                List<ChoiceSelection> design = items.findSelectionsByGroup(CreatorProfile.SINGLETON_ID,
                        ChoiceItemGroup.DESIGN);
                if (design.size() != 5) throw new ApiException(ErrorCode.INITIALIZATION_REQUIRED);
                requireEarlierApproved(key, design);
                OnboardingProductReadiness readiness = products.getIfAvailable();
                if (readiness == null) {
                    throw new IllegalStateException(
                            "DESIGN prerequisite PRODUCTS needs the product unit (OnboardingProductReadiness)");
                }
                if (!readiness.anyBasicReadyProduct()) throw notReady("stage", "PRODUCTS");
            }
        }
    }

    private static void requireEarlierApproved(ChoiceItemKey key, List<ChoiceSelection> group) {
        for (ChoiceSelection s : group) {
            if (s.sortOrder() < key.getSortOrder() && !s.approved()) throw notReady("itemKey", s.itemKey().name());
        }
    }

    private void requireCapacity(Instant now) {
        if (!properties.providerConfigured()) throw new ApiException(ErrorCode.AI_NOT_CONFIGURED);
        if (jobs.countByStatusIn(List.of(AiJobStatus.PENDING, AiJobStatus.RUNNING)) >= properties.getMaxUnfinished()) {
            throw new ApiException(ErrorCode.AI_QUEUE_FULL);
        }
        Instant since = now.minus(properties.getRateWindow());
        if (jobs.countCreatedSince(since) >= properties.getRateLimit()) {
            Instant earliest = jobs.findEarliestCreatedSince(since);
            long wait = earliest == null ? 1
                    : Math.max(1, (Duration.between(now, earliest.plus(properties.getRateWindow())).toMillis() + 999) / 1000);
            throw new ApiException(ErrorCode.AI_RATE_LIMITED, List.of(), Map.of("retryAfterSeconds", Long.toString(wait)));
        }
    }

    private static ApiException notReady(String detail, String value) {
        return new ApiException(ErrorCode.PREREQUISITE_NOT_READY, List.of(), Map.of(detail, value));
    }
}
