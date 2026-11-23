package com.axcoaching.backend.onboarding.service;

import java.time.Instant;

/**
 * Integration seam for D-ST-01's DIRECTION invalidation (API 6.3, 8.6; ERD 4.23, 8.7).
 *
 * <p><b>No production implementation exists yet.</b> {@code choice_item} and its ChoiceItem DTO belong
 * to the candidate structure of implementation unit 4, which is not in this branch. Until it is
 * integrated, {@link StoryAnswerService#patch} refuses to run (before any lock or write) instead of
 * saving the answer without releasing the approval or reporting {@code directionItem: null}.
 *
 * <p>Contract for the implementation added with {@code choice_item}:
 * <ul>
 *   <li>Called inside D-ST-01's write transaction, after the onboarding root and the story_answer row
 *       are locked and the answer change is flushed, and only when answerText, detailText or skipped
 *       actually changed (never for a no-op, summary or followup).</li>
 *   <li>Locks the DIRECTION {@code choice_item} row (lock order root → story_answer → choice_item).
 *       If {@code approved_at} is set: clear it, bump the item version. Candidates, selection,
 *       per-candidate edits and result versions are untouched.</li>
 *   <li>Throws to abort: the exception propagates and rolls back the answer change too.</li>
 * </ul>
 * When integrated, the return value becomes the released ChoiceItem view for
 * {@code StoryAnswerResult.directionItem} (null when nothing was approved); the boolean is the
 * minimum this layer can express without the ChoiceItem DTO.
 */
public interface DirectionApprovalRelease {
    /** @return true when an approval was released (approved_at was set and is now NULL) */
    boolean releaseApproval(Instant changedAt);
}
