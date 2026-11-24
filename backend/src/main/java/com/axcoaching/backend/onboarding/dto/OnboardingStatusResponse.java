package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.CheckpointStatus;
import java.util.List;
import java.util.Objects;

/**
 * API 7.1 {@code OnboardingStatus} (API 8.2, ERD 8.8): derived on every read, never stored.
 * <ul>
 *   <li>{@code complete} = every stage is ready and its summary status is ACCEPTED;</li>
 *   <li>{@code firstBlocked} = the first stage from ABOUT that is not, with {@code NOT_READY} when its readiness
 *   condition fails (checked first: an accepted summary of a stage that is no longer ready still blocks, e.g.
 *   DIRECTION released after an answer change) and otherwise {@code NOT_ACCEPTED} (summary NOT_BUILT, STALE,
 *   READY or NEEDS_RECHECK); null exactly when complete;</li>
 *   <li>{@code stages} = the five stages ABOUT → DESIGN with their readiness and summary status.</li>
 * </ul>
 * A change after completion makes the next read {@code complete=false} at once.
 */
public record OnboardingStatusResponse(boolean complete, FirstBlocked firstBlocked, List<StageStatus> stages) {

    /** Why {@link FirstBlocked#stageKey()} blocks (API 7.1). */
    public enum BlockedReason { NOT_READY, NOT_ACCEPTED }

    public record FirstBlocked(String stageKey, String reason) {}

    public record StageStatus(String stageKey, boolean ready, String checkpointStatus) {}

    /** One stage's inputs to the derivation: readiness (API 8.2) and the summary status (API 7.3). */
    public record Stage(CheckpointStage stage, boolean ready, CheckpointStatus checkpointStatus) {
        public Stage {
            Objects.requireNonNull(stage, "stage");
            Objects.requireNonNull(checkpointStatus, "checkpointStatus");
        }
    }

    /** @param stages exactly the five stages in ABOUT → DESIGN order (fails loudly otherwise) */
    public static OnboardingStatusResponse from(List<Stage> stages) {
        CheckpointStage[] order = CheckpointStage.values();
        if (stages.size() != order.length) throw new IllegalStateException("status needs " + order.length + " stages");
        FirstBlocked blocked = null;
        for (int i = 0; i < order.length; i++) {
            Stage stage = stages.get(i);
            if (stage.stage() != order[i]) throw new IllegalStateException("stage " + i + " is " + stage.stage());
            if (blocked != null) continue;
            if (!stage.ready()) {
                blocked = new FirstBlocked(stage.stage().name(), BlockedReason.NOT_READY.name());
            } else if (stage.checkpointStatus() != CheckpointStatus.ACCEPTED) {
                blocked = new FirstBlocked(stage.stage().name(), BlockedReason.NOT_ACCEPTED.name());
            }
        }
        return new OnboardingStatusResponse(blocked == null, blocked, stages.stream()
                .map(s -> new StageStatus(s.stage().name(), s.ready(), s.checkpointStatus().name())).toList());
    }
}
