package com.axcoaching.backend.ai.dto;

import com.axcoaching.backend.ai.entity.AiJobStatus;

/** API 4.4 polling hint: 2,000 ms while PENDING/RUNNING, 0 once the job is finished. */
public final class AiJobPolling {
    public static final int POLL_AFTER_MS = 2_000;

    private AiJobPolling() {}

    public static int pollAfterMs(AiJobStatus status) {
        return status.terminal() ? 0 : POLL_AFTER_MS;
    }

    /** D-AI-01 path of a job; also the 202 {@code Location} of D-CH-02. */
    public static String statusUrl(long aiJobId) {
        return "/api/ai-jobs/" + com.axcoaching.backend.global.json.DecimalStrings.id(aiJobId);
    }
}
