package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.dto.AiJobResponse;
import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-AI-01 status and D-AI-02 cancellation (API 4.3, 6.10). Neither takes a version or a body.
 *
 * <p>Cancellation stops <em>applying</em> the result: PENDING ends CANCELLED at once; RUNNING records the
 * request and ends CANCELLED when execution returns (the in-flight call is not interrupted and may be
 * billed). In the same transaction, lock order ai_job → (owner) root → item, the owner's pending pointer
 * is cleared when it still points to this job, so a new generation can be accepted right away. A job
 * that is already finished, or already asked to cancel, is a 200 no-op.
 */
@Service
public class AiJobService {
    private final AiJobRepository jobs;
    private final AiJobTargets targets;
    private final Clock clock;

    public AiJobService(AiJobRepository jobs, AiJobTargets targets, Clock clock) {
        this.jobs = jobs;
        this.targets = targets;
        this.clock = clock;
    }

    /** D-AI-01: 200 for every status; an unknown ID is 404 (never created). */
    @Transactional(readOnly = true)
    public AiJobResponse get(long profileId, long aiJobId) {
        AiJob job = jobs.findByProfileAndId(profileId, aiJobId).orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        return response(job);
    }

    /** D-AI-02: 200 with the job after the cancellation request (or unchanged when already finished). */
    @Transactional
    public AiJobResponse cancel(long profileId, long aiJobId) {
        AiJob job = jobs.findByProfileAndIdForUpdate(profileId, aiJobId).orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        Instant now = clock.instant();
        AiJob.CancelOutcome outcome = job.requestCancellation(now);
        if (outcome == AiJob.CancelOutcome.CANCELLED || outcome == AiJob.CancelOutcome.CANCEL_REQUESTED) {
            targets.forPurpose(job.getPurpose()).release(job, now);
            jobs.flush();
        }
        return response(job);
    }

    private AiJobResponse response(AiJob job) {
        AiJobTarget<Object> target = targets.forPurpose(job.getPurpose());
        AiJobResultResponse result = job.getStatus() == AiJobStatus.SUCCEEDED ? target.resultOf(job) : null;
        return AiJobResponse.from(job, result, target.sourceChanged(job));
    }
}
