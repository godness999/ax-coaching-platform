package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import java.util.Objects;

/**
 * Result of {@link AiJobTarget#apply}: either applied (with the produced resource link) or rejected with a
 * sanitized code/message. A value, not an exception, so a rejection never marks the transaction
 * rollback-only: the job's FAILED state and the pointer release are committed together.
 */
public record AiJobApplyOutcome(AiJobResultResponse result, AiJobErrorCode errorCode, String message) {
    public AiJobApplyOutcome {
        if ((result == null) == (errorCode == null)) {
            throw new IllegalArgumentException("exactly one of result or errorCode is required");
        }
    }

    public static AiJobApplyOutcome applied(AiJobResultResponse result) {
        return new AiJobApplyOutcome(Objects.requireNonNull(result, "result"), null, null);
    }

    public static AiJobApplyOutcome rejected(AiJobErrorCode code, String message) {
        return new AiJobApplyOutcome(null, Objects.requireNonNull(code, "code"), message);
    }

    public boolean applied() {
        return result != null;
    }
}
