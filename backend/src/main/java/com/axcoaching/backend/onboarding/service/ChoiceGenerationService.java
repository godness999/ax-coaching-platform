package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobAcceptance;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationCommand;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * D-CH-02 acceptance (API 6.4, 4.2, 3.6; ERD 8.7 step 1). One short transaction run by the shared
 * {@link AiJobAcceptance} (also EP-WR-05's), decision order:
 * <ol>
 *   <li>onboarding root lock (503 when missing) → the shared AI acceptance gate (creator_profile row lock; every
 *   AI job acceptance of any purpose is serialized on it, see {@link AiJobAcceptance});</li>
 *   <li>idempotency key: same key + same hash → the stored job's current state, 202 replay with no further
 *   checks; same key + other hash → 409 IDEMPOTENCY_KEY_REUSED (looked up under the gate, so a committed
 *   same-key job of any endpoint is always visible; a duplicate-key INSERT from outside is resolved the same way);</li>
 *   <li>item lock (503 when missing) → expectedVersion 409 → pending job 409 AI_JOB_IN_PROGRESS;</li>
 *   <li>prerequisites 422 PREREQUISITE_NOT_READY (DIRECTION: ABOUT; BRAND: START and earlier BRAND items
 *   approved; DESIGN: BRAND, PRODUCTS and earlier DESIGN items approved);</li>
 *   <li>provider 503 AI_NOT_CONFIGURED → unfinished jobs 503 AI_QUEUE_FULL → rate 429 AI_RATE_LIMITED;</li>
 *   <li>snapshot (≤ 256 KiB, else 422 INPUT_TOO_LARGE) → INSERT PENDING ai_job with the configured provider,
 *   its current model and prompt version (fixed: execution uses these, not later settings) → set the item's
 *   pending pointer (item version +1 = the snapshot's expectedItemVersion).</li>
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
    private final AiJobAcceptance acceptance;
    private final ChoiceCandidateProviders providers;
    private final Clock clock;

    ChoiceGenerationService(OnboardingProgressRepository progress, ChoiceItemRepository items,
                            AiJobRepository jobs, ChoiceInputReader reader,
                            ObjectProvider<OnboardingProductReadiness> products, AiJobAcceptance acceptance,
                            ChoiceCandidateProviders providers, Clock clock) {
        this.progress = progress;
        this.items = items;
        this.jobs = jobs;
        this.reader = reader;
        this.products = products;
        this.acceptance = acceptance;
        this.providers = providers;
        this.clock = clock;
    }

    public AiJobAcceptedResponse accept(long profileId, ChoiceGenerationCommand command) {
        return acceptance.accept(profileId, command.idempotencyKey(), command.requestHash(), () -> attempt(profileId, command));
    }

    private AiJobAcceptedResponse attempt(long profileId, ChoiceGenerationCommand command) {
        OnboardingRoot.lock(profileId, progress);
        acceptance.lockGate();
        var replay = acceptance.replay(profileId, command.idempotencyKey(), command.requestHash());
        if (replay.isPresent()) {
            return replay.get();
        }

        ChoiceItem item = items.findByProfileAndItemKeyForUpdate(profileId, command.itemKey())
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        ChoiceItemChecks.requireVersion(item, command.expectedVersion());
        if (item.getPendingAiJobId() != null) {
            throw new ApiException(ErrorCode.AI_JOB_IN_PROGRESS, List.of(),
                    Map.of("aiJobId", DecimalStrings.id(item.getPendingAiJobId())));
        }

        ChoiceInputReader.Snapshot current = reader.read(profileId);
        requirePrerequisites(profileId, command.itemKey(), current);

        Instant now = clock.instant();
        ChoiceCandidateProvider provider = requireCapacity(now);

        long expectedItemVersion = item.getVersion() + 1;
        AiJobPurpose purpose = purpose(command.itemKey().getGroup());
        var snapshot = ChoiceSnapshot.of(purpose, item.getChoiceItemId(), command.itemKey(), expectedItemVersion,
                current.inputs());
        String json = snapshot.write(current.profileVersion(), current.answerVersions());
        if (ChoiceSnapshot.utf8Length(json) > ChoiceSnapshot.MAX_BYTES) throw new ApiException(ErrorCode.INPUT_TOO_LARGE);

        AiJob job = jobs.save(AiJob.accept(profileId, purpose, null, command.idempotencyKey(), command.requestHash(), json,
                ChoiceSnapshot.SCHEMA_VERSION, provider.promptVersion(), provider.provider(),
                provider.currentModelName(), now));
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

    private void requirePrerequisites(long profileId, ChoiceItemKey key, ChoiceInputReader.Snapshot current) {
        ChoicePrerequisites.require(profileId, key, current, items, products.getIfAvailable());
    }

    /**
     * Provider (503 AI_NOT_CONFIGURED, no fallback) → queue → rate (the shared {@link AiJobAcceptance} limits under
     * the gate); returns the provider fixed into the job.
     */
    private ChoiceCandidateProvider requireCapacity(Instant now) {
        ChoiceCandidateProvider provider = providers.current()
                .orElseThrow(() -> new ApiException(ErrorCode.AI_NOT_CONFIGURED));
        acceptance.requireCapacity(now);
        return provider;
    }
}
