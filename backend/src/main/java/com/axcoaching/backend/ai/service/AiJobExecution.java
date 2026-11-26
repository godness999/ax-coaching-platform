package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs and closes jobs (API 4.2, ERD 8.7 steps 2~3). Every step is its own short transaction; the provider
 * call ({@link AiJobTarget#execute}) runs between them, outside any transaction:
 * <ol>
 *   <li>claim: lock ai_job, PENDING → RUNNING (a job that is no longer PENDING is skipped);</li>
 *   <li>execute without a transaction (mock templates or the BAZE call; provider error or invalid output →
 *   FAILED);</li>
 *   <li>complete: lock ai_job; if no longer RUNNING (recovered meanwhile) do nothing; if cancellation was
 *   requested → CANCELLED + release; otherwise {@link AiJobTarget#apply} and SUCCEEDED, or the rejection
 *   (SOURCE_CHANGED …) → FAILED + release — result rows and state change commit together;</li>
 *   <li>a failing complete transaction rolls back entirely and the job is closed RESULT_SAVE_FAILED.</li>
 * </ol>
 * Recovery closes jobs left PENDING/RUNNING too long (QUEUE_EXPIRED / WORKER_INTERRUPTED), re-checking
 * the state under the row lock. Nothing is retried automatically (API 4.2: 0 retries).
 */
@Service
public class AiJobExecution {
    private static final Logger log = LoggerFactory.getLogger(AiJobExecution.class);
    /** {@code error_message} of an execution that failed with an unexpected exception (any purpose). */
    static final String UNEXPECTED_FAILURE_MESSAGE = "결과를 만들지 못했어요. 다시 시도해 주세요.";

    private final AiJobRepository jobs;
    private final AiJobTargets targets;
    private final TransactionTemplate tx;
    private final AiProperties properties;
    private final Clock clock;

    public AiJobExecution(AiJobRepository jobs, AiJobTargets targets, TransactionTemplate tx,
                          AiProperties properties, Clock clock) {
        this.jobs = jobs;
        this.targets = targets;
        this.tx = tx;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Runs one job end-to-end in the calling thread.
     *
     * @return false when the job was not PENDING any more (cancelled, recovered or claimed elsewhere)
     */
    public boolean run(long aiJobId) {
        AiJob claimed = tx.execute(status -> claim(aiJobId));
        if (claimed == null) return false;
        AiJobTarget<Object> target = targets.forPurpose(claimed.getPurpose());
        Object result;
        try {
            result = target.execute(claimed);
        } catch (AiJobFailure failure) {
            finish(aiJobId, failure.code(), failure.getMessage(), job -> !job.isTerminal());
            return true;
        } catch (RuntimeException e) {
            log.warn("AI job {} execution failed", aiJobId, e);
            // Purpose-neutral (candidates and product descriptions share this path); never the exception text.
            finish(aiJobId, AiJobErrorCode.PROVIDER_UNAVAILABLE, UNEXPECTED_FAILURE_MESSAGE, job -> !job.isTerminal());
            return true;
        }
        try {
            tx.executeWithoutResult(status -> complete(target, aiJobId, result));
        } catch (RuntimeException e) {
            log.warn("AI job {} result could not be saved", aiJobId, e);
            finish(aiJobId, AiJobErrorCode.RESULT_SAVE_FAILED, "결과를 저장하지 못했어요.", job -> !job.isTerminal());
        }
        return true;
    }

    /** Recovery pass: PENDING beyond the pending timeout and RUNNING beyond the running timeout. */
    public void recover() {
        Instant now = clock.instant();
        Instant pendingCutoff = now.minus(properties.getPendingTimeout());
        for (Long id : jobs.findIdsByStatusCreatedBefore(AiJobStatus.PENDING, pendingCutoff)) {
            finish(id, AiJobErrorCode.QUEUE_EXPIRED, "준비 대기 시간이 지나 중단했어요.",
                    job -> job.getStatus() == AiJobStatus.PENDING && job.getCreatedAt().isBefore(pendingCutoff));
        }
        Instant runningCutoff = now.minus(properties.getRunningTimeout());
        for (Long id : jobs.findIdsByStatusStartedBefore(AiJobStatus.RUNNING, runningCutoff)) {
            finish(id, AiJobErrorCode.WORKER_INTERRUPTED, "준비가 중단되었어요. 다시 시도해 주세요.",
                    job -> job.getStatus() == AiJobStatus.RUNNING && job.getStartedAt().isBefore(runningCutoff));
        }
    }

    private AiJob claim(long aiJobId) {
        AiJob job = jobs.findByIdForUpdate(aiJobId).orElse(null);
        if (job == null || job.getStatus() != AiJobStatus.PENDING) return null;
        job.start(clock.instant());
        jobs.flush();
        return job;
    }

    private void complete(AiJobTarget<Object> target, long aiJobId, Object result) {
        AiJob job = jobs.findByIdForUpdate(aiJobId).orElseThrow();
        if (job.getStatus() != AiJobStatus.RUNNING) return;
        Instant now = clock.instant();
        if (job.isCancelRequested()) {
            // The code is ignored: a requested cancellation always ends CANCELLED without an error code.
            job.finishWithoutResult(AiJobErrorCode.SOURCE_CHANGED, null, now);
            target.release(job, now);
        } else {
            AiJobApplyOutcome outcome = target.apply(job, result, now);
            if (outcome.applied()) {
                AiJobUsage usage = target.usage(result);
                if (usage == null) usage = AiJobUsage.NONE;
                job.succeed(now, usage.inputTokens(), usage.outputTokens());
            } else {
                job.finishWithoutResult(outcome.errorCode(), outcome.message(), now);
                target.release(job, now);
            }
        }
        jobs.flush();
    }

    /** Ends the job without a result if {@code eligible} still holds under the row lock; releases the owner. */
    private void finish(long aiJobId, AiJobErrorCode code, String message, Predicate<AiJob> eligible) {
        tx.executeWithoutResult(status -> {
            AiJob job = jobs.findByIdForUpdate(aiJobId).orElse(null);
            if (job == null || job.isTerminal() || !eligible.test(job)) return;
            Instant now = clock.instant();
            job.finishWithoutResult(code, message, now);
            targets.forPurpose(job.getPurpose()).release(job, now);
            jobs.flush();
        });
    }
}
