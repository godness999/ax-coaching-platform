package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import java.util.Objects;

/**
 * Thrown by {@link AiJobTarget#execute} (outside any transaction) for a provider error or an invalid
 * result. The message is stored as {@code ai_job.error_message}, so it must be a short, client-safe
 * sentence: never provider output, prompts or secrets (API 3.4).
 */
public class AiJobFailure extends RuntimeException {
    private final AiJobErrorCode code;

    public AiJobFailure(AiJobErrorCode code, String message) {
        super(message);
        this.code = Objects.requireNonNull(code, "code");
        if (message != null && message.length() > AiJob.MAX_ERROR_MESSAGE_LENGTH) {
            throw new IllegalArgumentException("error message too long");
        }
    }

    public AiJobErrorCode code() {
        return code;
    }
}
