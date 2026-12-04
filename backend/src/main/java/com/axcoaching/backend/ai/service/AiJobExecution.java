package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs and closes jobs (API 4.2, ERD 8.7 steps 2~3). Every step is its own short transaction; the provider
 * call ({@link AiJobTarget#execute}) runs between them, outside any transaction:
 * <ol>
 *   <li>claim (execution reservation): lock ai_job; a job that is no longer PENDING is skipped without the gate;
 *   otherwise take the shared gate, count RUNNING jobs and start the job only while that count is below
 *   {@code ai.max-running} — see {@link #claim};</li>
 *   <li>execute without a transaction (mock templates or the BAZE call; provider error or invalid output →
 *   FAILED);</li>
 *   <li>complete: lock ai_job; if no longer RUNNING (recovered meanwhile) do nothing; if cancellation was
 *   requested → CANCELLED + release; otherwise {@link AiJobTarget#apply} and SUCCEEDED, or the rejection
 *   (SOURCE_CHANGED …) → FAILED + release — result rows and state change commit together;</li>
 *   <li>a failing complete transaction rolls back entirely and the job is closed RESULT_SAVE_FAILED.</li>
 * </ol>
 * Recovery closes jobs left PENDING/RUNNING too long (QUEUE_EXPIRED / WORKER_INTERRUPTED), re-checking
 * the state under the row lock. Nothing is retried automatically (API 4.2: 0 retries).
 *
 * <p><b>Global RUNNING limit (W2-3-7A-R1-2).</b> {@code ai.max-running} bounds the RUNNING jobs of every worker
 * that uses the same database, summed over all purposes (onboarding candidates, W1 drafts, W2 reviews), not the
 * jobs of one process: the claim counts RUNNING rows under the {@code creator_profile} gate that acceptances
 * ({@link AiJobAcceptance}) also take. Every JVM sharing a database must use the same {@code ai.max-running}; with
 * different values each JVM judges the shared count against its own value and no absolute bound is claimed. The
 * worker's thread pool and in-flight set ({@link AiJobWorker}) only manage local threads.
 */
@Service
public class AiJobExecution {
    private static final Logger log = LoggerFactory.getLogger(AiJobExecution.class);
    /** {@code error_message} of an execution that failed with an unexpected exception (any purpose). */
    static final String UNEXPECTED_FAILURE_MESSAGE = "결과를 만들지 못했어요. 다시 시도해 주세요.";
    private static final List<AiJobStatus> RUNNING = List.of(AiJobStatus.RUNNING);

    private final AiJobRepository jobs;
    private final AiJobTargets targets;
    private final TransactionTemplate tx;
    private final AiProperties properties;
    private final Clock clock;
    private final CreatorProfileRepository profiles;

    public AiJobExecution(AiJobRepository jobs, AiJobTargets targets, TransactionTemplate tx,
                          AiProperties properties, Clock clock, CreatorProfileRepository profiles) {
        this.jobs = jobs;
        this.targets = targets;
        this.tx = tx;
        this.properties = properties;
        this.clock = clock;
        this.profiles = profiles;
    }

    /**
     * Runs one job end-to-end in the calling thread, which must not be inside a transaction: the claim needs its own
     * transaction (and so its own REPEATABLE READ read view) and the provider call must run outside any transaction.
     *
     * @return true when this call started the job and ran it to its end; false when it did not start it and changed
     *         nothing: the job is missing or no longer PENDING (cancelled, recovered or claimed elsewhere), no global
     *         RUNNING slot is free (the job stays PENDING for a later dispatch), or the gate row is missing
     */
    public boolean run(long aiJobId) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("AI job execution must not join the caller's transaction");
        }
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

    /**
     * The execution reservation, in one short transaction committed before the provider call. Lock order is
     * {@code ai_job → creator_profile} (never the gate first: a cancellation holds the job and then waits for the
     * onboarding root, while D-CH-02 holds the root and then waits for the gate):
     * <ol>
     *   <li>{@code ai_job} row {@code FOR UPDATE}; missing or not PENDING → null without taking the gate;</li>
     *   <li>the gate {@link CreatorProfileRepository#lockRowById}; a missing row → null;</li>
     *   <li>{@code COUNT(RUNNING)}: the first plain read, so InnoDB REPEATABLE READ fixes the read view only now,
     *   after the gate (both earlier reads are locking reads and the entity has no associations to load);</li>
     *   <li>count ≥ {@code ai.max-running} → null, nothing written (the job stays PENDING with its version,
     *   {@code updated_at} and {@code started_at}); otherwise PENDING → RUNNING and flush.</li>
     * </ol>
     * Why the count cannot be low: PENDING → RUNNING happens only here, under the gate held to commit, so every start
     * committed before this transaction got the gate is inside the read view and no other start can be uncommitted.
     * RUNNING jobs that end meanwhile (complete, failure, cancellation, recovery; none takes the gate) can only make
     * the count too high, which leaves the job PENDING until a later dispatch.
     */
    private AiJob claim(long aiJobId) {
        AiJob job = jobs.findByIdForUpdate(aiJobId).orElse(null);
        if (job == null || job.getStatus() != AiJobStatus.PENDING) return null;
        if (profiles.lockRowById(CreatorProfile.SINGLETON_ID).isEmpty()) {
            log.warn("AI job {} not started: the creator profile row (execution gate) is missing", aiJobId);
            return null;
        }
        if (jobs.countByStatusIn(RUNNING) >= properties.getMaxRunning()) return null;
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
