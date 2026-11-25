package com.axcoaching.backend.ai.service;

/**
 * Token counts reported by the provider for one successful call ({@code ai_job.input_tokens/output_tokens},
 * API 7.1). Null means "not reported" (the mock provider, or a gateway response without {@code usage}).
 */
public record AiJobUsage(Long inputTokens, Long outputTokens) {
    public static final AiJobUsage NONE = new AiJobUsage(null, null);

    public AiJobUsage {
        if ((inputTokens != null && inputTokens < 0) || (outputTokens != null && outputTokens < 0)) {
            throw new IllegalArgumentException("token counts must be >= 0");
        }
    }
}
