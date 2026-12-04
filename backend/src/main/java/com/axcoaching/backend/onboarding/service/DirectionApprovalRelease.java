package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import java.time.Instant;
import java.util.Optional;

/**
 * D-ST-01's DIRECTION invalidation (API 6.3, 8.6; ERD 4.23, 8.7), implemented by
 * {@link DirectionApprovalReleaser}. Kept as an interface so the story service can be unit-tested
 * without the choice structure.
 *
 * <p>Contract:
 * <ul>
 *   <li>Called inside D-ST-01's write transaction, after the onboarding root and the story_answer row
 *       are locked and the answer change is flushed, and only when answerText, detailText or skipped
 *       actually changed (never for a no-op, summary or followup).</li>
 *   <li>Locks the DIRECTION {@code choice_item} row (lock order root → story_answer → choice_item).
 *       If {@code approved_at} is set: clear it, bump the item version. Candidates, selection,
 *       per-candidate edits, other items and result versions are untouched.</li>
 *   <li>Throws to abort: the exception propagates and rolls back the answer change too.</li>
 * </ul>
 */
public interface DirectionApprovalRelease {
    /**
     * @return the released DIRECTION item as API 7.1 ChoiceItem (state after the release, inside the
     *         caller's transaction), or empty when nothing was approved (no write)
     */
    Optional<ChoiceItemResponse> releaseApproval(long profileId, Instant changedAt);
}
