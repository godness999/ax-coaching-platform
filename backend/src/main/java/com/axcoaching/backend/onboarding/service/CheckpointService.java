package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.onboarding.dto.CheckpointAcceptCommand;
import com.axcoaching.backend.onboarding.dto.CheckpointResponse;
import com.axcoaching.backend.onboarding.dto.CheckpointResult;
import com.axcoaching.backend.onboarding.dto.CheckpointSection;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.OnboardingCheckpoint;
import com.axcoaching.backend.onboarding.repository.OnboardingCheckpointRepository;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.writing.service.RecordedResult;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-CP-01 build and D-CP-02 acceptance of the five stage summaries (API 6.5, 8.2, 8.4, 8.5; ERD 8.8, 8.9).
 * Deterministic {@code checkpoint-v1} composition only: no AI job, no generated facts. Each request is one
 * transaction with the lock order root → (plain reads of the stage inputs) → this stage's checkpoint row →
 * the stage's CHECKPOINT_* result document. Products are never locked; a product change after acceptance
 * shows up as NEEDS_RECHECK on the next read.
 *
 * <p><b>Build</b>: root → inputs → checkpoint lock (503) → stage not ready 422 STAGE_NOT_READY → the same
 * signature hash is a no-op (summary and acceptance kept) → otherwise new sections/hash/built time and the
 * acceptance is cleared (version +1).
 *
 * <p><b>Accept</b> (decisions of 2026-11-24): root → inputs → checkpoint lock (503) → not built 409
 * CHECKPOINT_NOT_BUILT → already accepted and request = stored = current hash → 200 repeat with the linked
 * version, <em>before</em> the version check (like D-IM-08, so a resend after a lost response is not a 409) →
 * expectedVersion 409 → request/stored/current hash differ 409 CHECKPOINT_INPUT_CHANGED
 * ({@code details.currentInputHash}) → stage not ready 422 STAGE_NOT_READY (the signature does not carry every
 * readiness input, e.g. DIRECTION's approval) → record CHECKPOINT_{STAGE} from the stored sections (the text
 * the user saw; an equal body reuses the previous confirmed version) → link it and set accepted_at.
 * The acceptance and its result version commit or roll back together; other stages are never touched.
 */
@Service
public class CheckpointService {
    private final OnboardingProgressRepository progress;
    private final OnboardingCheckpointRepository checkpoints;
    private final CheckpointInputReader inputs;
    private final ResultRecorder results;
    private final Clock clock;

    public CheckpointService(OnboardingProgressRepository progress, OnboardingCheckpointRepository checkpoints,
                             CheckpointInputReader inputs, ResultRecorder results, Clock clock) {
        this.progress = progress;
        this.checkpoints = checkpoints;
        this.inputs = inputs;
        this.results = results;
        this.clock = clock;
    }

    @Transactional
    public CheckpointResult build(long profileId, CheckpointStage stage) {
        OnboardingRoot.lock(profileId, progress);
        CheckpointTemplates.StageInputs current = inputs.read(profileId, stage);
        OnboardingCheckpoint checkpoint = lock(profileId, stage);
        if (!current.ready()) throw notReady(stage);
        String hash = current.inputHash();
        if (checkpoint.build(CheckpointSectionsCodec.encode(current.sections()), hash,
                CheckpointTemplates.SIGNATURE_VERSION, clock.instant())) {
            checkpoints.flush();
        }
        return CheckpointResult.built(response(checkpoint, hash));
    }

    @Transactional
    public CheckpointResult accept(long profileId, CheckpointAcceptCommand command) {
        OnboardingRoot.lock(profileId, progress);
        CheckpointStage stage = command.stageKey();
        CheckpointTemplates.StageInputs current = inputs.read(profileId, stage);
        OnboardingCheckpoint checkpoint = lock(profileId, stage);
        if (!checkpoint.isBuilt()) throw new ApiException(ErrorCode.CHECKPOINT_NOT_BUILT);
        String hash = current.inputHash();
        boolean sameInputs = command.inputHash().equals(checkpoint.getInputHash()) && hash.equals(checkpoint.getInputHash());
        if (checkpoint.isAccepted() && sameInputs) {
            return CheckpointResult.accepted(response(checkpoint, hash),
                    results.confirmedVersion(profileId, checkpoint.getAcceptedRevisionId()));
        }
        requireVersion(checkpoint, command.expectedVersion());
        if (!sameInputs) {
            throw new ApiException(ErrorCode.CHECKPOINT_INPUT_CHANGED, List.of(), Map.of("currentInputHash", hash));
        }
        if (!current.ready()) throw notReady(stage);

        List<CheckpointSection> sections = CheckpointSectionsCodec.decode(checkpoint.getSections());
        ResultTemplates.Composed composed = ResultTemplates.checkpoint(stage, sections);
        Instant now = clock.instant();
        RecordedResult recorded = results.recordComposed(profileId, stage.getResultSource(), composed.title(), composed.body(),
                ResultTemplates.VERSION, now);
        checkpoint.accept(recorded.revisionId(), now);
        checkpoints.flush();
        return CheckpointResult.accepted(response(checkpoint, hash), recorded.version());
    }

    /** Server-start only: adds the 5 missing stage rows; existing summaries and acceptances are never touched. */
    @Transactional
    public void ensureInitialRows() {
        checkpoints.insertInitialRowsIfAbsent(clock.instant());
    }

    private OnboardingCheckpoint lock(long profileId, CheckpointStage stage) {
        return checkpoints.findByProfileAndStageForUpdate(profileId, stage)
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
    }

    /** API 7.1 Checkpoint of a summary row and the current input hash; shared by D-CP-01/02 and D-ON-01. */
    static CheckpointResponse response(OnboardingCheckpoint checkpoint, String currentInputHash) {
        List<CheckpointSection> sections = checkpoint.isBuilt()
                ? CheckpointSectionsCodec.decode(checkpoint.getSections()) : null;
        return CheckpointResponse.from(checkpoint, sections, currentInputHash);
    }

    private static void requireVersion(OnboardingCheckpoint checkpoint, long expectedVersion) {
        long current = checkpoint.getVersion();
        if (current != expectedVersion) {
            throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of(
                    "resourceType", "ONBOARDING_CHECKPOINT",
                    "resourceId", DecimalStrings.id(checkpoint.getOnboardingCheckpointId()),
                    "currentVersion", DecimalStrings.version(current)));
        }
    }

    private static ApiException notReady(CheckpointStage stage) {
        return new ApiException(ErrorCode.STAGE_NOT_READY, List.of(), Map.of("stageKey", stage.name()));
    }
}
