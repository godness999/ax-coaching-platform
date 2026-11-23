package com.axcoaching.backend.ai.entity;

/**
 * API 4.4 {@code job.errorCode}: sanitized internal failure codes stored in {@code ai_job.error_code}
 * (VARCHAR(100), no DB CHECK; this enum is the allow-list). CANCELLED is not an error, so a cancelled
 * job keeps {@code error_code = NULL}.
 */
public enum AiJobErrorCode {
    PROVIDER_TIMEOUT,
    PROVIDER_RATE_LIMITED,
    PROVIDER_UNAVAILABLE,
    /** Count, length or attribute-schema validation of the generated result failed. */
    INVALID_AI_OUTPUT,
    /** Target item or generation input changed after acceptance, or replaced by another request. */
    SOURCE_CHANGED,
    /** Recovery: RUNNING too long (server stopped while executing). */
    WORKER_INTERRUPTED,
    /** Recovery: PENDING too long without being executed. */
    QUEUE_EXPIRED,
    RESULT_SAVE_FAILED
}
