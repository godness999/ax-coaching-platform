package com.axcoaching.backend.ai.entity;

/**
 * ERD 7 / API 4.2 {@code ai_job.status}. Transitions (enforced by {@link AiJob}):
 * PENDING → RUNNING → SUCCEEDED | FAILED | CANCELLED, PENDING → CANCELLED | FAILED.
 * Terminal states never change again.
 */
public enum AiJobStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED;

    /** finished_at is NOT NULL exactly for terminal states (ERD 4.6 CHECK). */
    public boolean terminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }
}
