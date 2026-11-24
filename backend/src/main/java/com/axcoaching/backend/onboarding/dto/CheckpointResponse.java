package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.onboarding.entity.OnboardingCheckpoint;
import java.util.List;

/**
 * API 7.1 {@code Checkpoint}. Stored fields are copied; {@code currentInputHash} (signature hash of the
 * current inputs, API 8.4) is computed by the service and passed in, and {@code status} is derived from it
 * (NOT_BUILT, STALE, READY, ACCEPTED, NEEDS_RECHECK; never stored). {@code sections} is null before the
 * first build. {@code acceptedResultId} is the linked result version ID (content_revision) or null.
 *
 * <p>The factory checks the stored invariants it relies on and fails loudly (500): built ⇔ sections given
 * (non-empty); accepted ⇔ an accepted result is linked.
 */
public record CheckpointResponse(String stageKey, List<CheckpointSection> sections, String inputHash,
                                 String builtAt, String acceptedAt, String acceptedResultId,
                                 String currentInputHash, String status, String version) {

    /**
     * @param sections         the stored sections already decoded by the service; null when not built
     * @param currentInputHash signature hash of the current stage inputs (64 lowercase hex)
     */
    public static CheckpointResponse from(OnboardingCheckpoint checkpoint, List<CheckpointSection> sections,
                                          String currentInputHash) {
        if (checkpoint.isBuilt() != (sections != null)) {
            throw new IllegalStateException("sections must be given exactly when " + checkpoint.getStageKey() + " is built");
        }
        if (sections != null && sections.isEmpty()) {
            throw new IllegalStateException("built summary of " + checkpoint.getStageKey() + " has no sections");
        }
        if (checkpoint.isAccepted() != (checkpoint.getAcceptedRevisionId() != null)) {
            throw new IllegalStateException("acceptance of " + checkpoint.getStageKey() + " is not linked to a result");
        }
        String status = checkpoint.status(currentInputHash).name();
        Long accepted = checkpoint.getAcceptedRevisionId();
        return new CheckpointResponse(checkpoint.getStageKey().name(), sections == null ? null : List.copyOf(sections),
                checkpoint.getInputHash(), UtcTimestamps.formatNullable(checkpoint.getBuiltAt()),
                UtcTimestamps.formatNullable(checkpoint.getAcceptedAt()),
                accepted == null ? null : DecimalStrings.id(accepted), currentInputHash, status,
                DecimalStrings.version(checkpoint.getVersion()));
    }
}
