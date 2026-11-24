package com.axcoaching.backend.onboarding.entity;

import com.axcoaching.backend.writing.entity.ResultSource;

/**
 * ERD 4.26/7, API 7.3 {@code onboarding_checkpoint.stage_key}: the five stage summaries, their fixed
 * {@code sort_order} (ERD 4.26 service invariant, not a DB CHECK) and the result source each acceptance
 * records (API 8.5: one independent CHECKPOINT_* document per stage). Stored as the name.
 */
public enum CheckpointStage {
    ABOUT(0, ResultSource.CHECKPOINT_ABOUT),
    START(1, ResultSource.CHECKPOINT_START),
    BRAND(2, ResultSource.CHECKPOINT_BRAND),
    PRODUCTS(3, ResultSource.CHECKPOINT_PRODUCTS),
    DESIGN(4, ResultSource.CHECKPOINT_DESIGN);

    private final int sortOrder;
    private final ResultSource resultSource;

    CheckpointStage(int sortOrder, ResultSource resultSource) {
        this.sortOrder = sortOrder;
        this.resultSource = resultSource;
    }

    public int getSortOrder() { return sortOrder; }

    /** The result document this stage's acceptance records into. */
    public ResultSource getResultSource() { return resultSource; }
}
