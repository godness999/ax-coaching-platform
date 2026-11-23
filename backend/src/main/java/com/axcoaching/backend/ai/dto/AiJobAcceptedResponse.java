package com.axcoaching.backend.ai.dto;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.global.json.DecimalStrings;

/**
 * API 4.4 {@code AiJobAccepted {aiJobId, purpose, status, statusUrl, pollAfterMs, replayed}} for the 202
 * of D-CH-02. A replay (same key and hash) returns the stored job's <em>current</em> state with
 * {@code replayed=true} (also {@code meta.replayed}). The item version is deliberately absent: the
 * client re-reads D-ON-01 (API 4.2).
 */
public record AiJobAcceptedResponse(String aiJobId, String purpose, String status, String statusUrl,
                                    int pollAfterMs, boolean replayed) {

    public static AiJobAcceptedResponse from(AiJob job, boolean replayed) {
        return new AiJobAcceptedResponse(DecimalStrings.id(job.getAiJobId()), job.getPurpose().name(),
                job.getStatus().name(), AiJobPolling.statusUrl(job.getAiJobId()),
                AiJobPolling.pollAfterMs(job.getStatus()), replayed);
    }
}
