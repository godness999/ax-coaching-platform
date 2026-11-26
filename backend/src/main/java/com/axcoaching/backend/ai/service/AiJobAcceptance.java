package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * API 4.2 acceptance limits shared by every purpose (onboarding D-CH-02 and W1 EP-WR-05 count the same
 * {@code ai_job} rows): unfinished jobs (PENDING/RUNNING) at most {@code ai.max-unfinished} (503 AI_QUEUE_FULL),
 * then at most {@code ai.rate-limit} new jobs per {@code ai.rate-window} (429 AI_RATE_LIMITED with
 * {@code details.retryAfterSeconds}, which the global handler copies into {@code Retry-After}). The RUNNING limit
 * is the worker's, not an acceptance check.
 *
 * <p>Both counts are plain reads in the caller's transaction; they take no lock. The limit is therefore exact only
 * among acceptances the caller serializes itself (D-CH-02 under the onboarding root lock). Two acceptances that do
 * not share a lock (two W1 documents, or a W1 document and an onboarding item) can both read the same counts before
 * either commits and both insert, so the window can briefly exceed the limit by the number of such concurrent
 * acceptances minus one. Nothing here makes the check atomic.
 */
@Component
public class AiJobLimits {
    private final AiJobRepository jobs;
    private final AiProperties properties;

    public AiJobLimits(AiJobRepository jobs, AiProperties properties) {
        this.jobs = jobs;
        this.properties = properties;
    }

    /** Queue (503) before rate (429), as API 6.4 / B13.4 order them; {@code now} is the acceptance time. */
    public void require(Instant now) {
        if (jobs.countByStatusIn(List.of(AiJobStatus.PENDING, AiJobStatus.RUNNING)) >= properties.getMaxUnfinished()) {
            throw new ApiException(ErrorCode.AI_QUEUE_FULL);
        }
        Instant since = now.minus(properties.getRateWindow());
        if (jobs.countCreatedSince(since) >= properties.getRateLimit()) {
            Instant earliest = jobs.findEarliestCreatedSince(since);
            long wait = earliest == null ? 1
                    : Math.max(1, (Duration.between(now, earliest.plus(properties.getRateWindow())).toMillis() + 999) / 1000);
            throw new ApiException(ErrorCode.AI_RATE_LIMITED, List.of(), Map.of("retryAfterSeconds", Long.toString(wait)));
        }
    }
}
