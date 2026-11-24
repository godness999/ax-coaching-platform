package com.axcoaching.backend.onboarding.entity;

/**
 * API 7.1/7.3 {@code Checkpoint.status} (ERD 8.8), derived from the stored summary and the current input
 * hash; never a column.
 */
public enum CheckpointStatus {
    /** No summary built yet. */
    NOT_BUILT,
    /** Built from other inputs and not accepted. */
    STALE,
    /** Built from the current inputs, not accepted yet. */
    READY,
    /** Accepted and the inputs are unchanged. */
    ACCEPTED,
    /** Accepted, but the inputs changed afterwards (rebuild and accept again). */
    NEEDS_RECHECK
}
