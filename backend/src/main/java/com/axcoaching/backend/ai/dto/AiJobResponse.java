package com.axcoaching.backend.ai.dto;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;

/**
 * API 7.1 {@code AiJob} for D-AI-01/02. Every field is present (nullable ones as null). Never exposes the
 * input snapshot, idempotency key, request hash, prompt version or secrets (API 6.10).
 *
 * <p>Derived: {@code simulated} (mock provider), {@code pollAfterMs}; {@code result} (SUCCEEDED only) and
 * {@code sourceChanged} (current input hash ≠ snapshot input hash) are computed by the service and
 * passed in. FAILED carries errorCode/errorMessage; SUCCEEDED, CANCELLED and unfinished jobs carry
 * none (entity rule). Token counts are JSON integers (counts, not IDs) or null when the provider
 * reported none.
 */
public record AiJobResponse(String aiJobId, String productId, String purpose, String status, boolean simulated,
        String modelName, String errorCode, String errorMessage, String cancelRequestedAt, String startedAt,
        String finishedAt, Long inputTokens, Long outputTokens, AiJobResultResponse result, int pollAfterMs,
        boolean sourceChanged, String version, String createdAt, String updatedAt) {

    /**
     * @param result the produced resource; required for SUCCEEDED and must be null otherwise
     * @throws IllegalArgumentException when {@code result} does not match the status
     */
    public static AiJobResponse from(AiJob job, AiJobResultResponse result, boolean sourceChanged) {
        boolean succeeded = job.getStatus() == AiJobStatus.SUCCEEDED;
        if (succeeded != (result != null)) {
            throw new IllegalArgumentException("result is required exactly for SUCCEEDED jobs");
        }
        return new AiJobResponse(DecimalStrings.id(job.getAiJobId()),
                job.getProductId() == null ? null : DecimalStrings.id(job.getProductId()),
                job.getPurpose().name(), job.getStatus().name(), job.isSimulated(), job.getModelName(),
                job.getErrorCode() == null ? null : job.getErrorCode().name(), job.getErrorMessage(),
                UtcTimestamps.formatNullable(job.getCancelRequestedAt()),
                UtcTimestamps.formatNullable(job.getStartedAt()), UtcTimestamps.formatNullable(job.getFinishedAt()),
                job.getInputTokens(), job.getOutputTokens(), result, AiJobPolling.pollAfterMs(job.getStatus()),
                sourceChanged, DecimalStrings.version(job.getVersion()), UtcTimestamps.format(job.getCreatedAt()),
                UtcTimestamps.format(job.getUpdatedAt()));
    }
}
