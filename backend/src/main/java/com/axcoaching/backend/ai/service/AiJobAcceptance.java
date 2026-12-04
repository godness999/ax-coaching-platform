package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The one way every AI job is accepted (onboarding D-CH-02 and W1 EP-WR-05; API 3.6, 4.2): its transaction, the
 * shared acceptance gate, the idempotency-key replay, the global limits and the last-line duplicate-key recovery.
 *
 * <p><b>Why a gate.</b> The limits (at most {@code ai.max-unfinished} PENDING/RUNNING jobs, at most
 * {@code ai.rate-limit} new jobs per {@code ai.rate-window}) are counts over {@code ai_job} followed by an INSERT.
 * Without a common lock two acceptances that do not share a row lock (two W1 documents, a W1 document and an
 * onboarding item) both count before either commits and both insert. The gate is the row lock of the singleton
 * {@code creator_profile} row ({@link CreatorProfileRepository#lockRowById}: key only, no entity, no write), taken by
 * every acceptance in its write transaction and held to commit. It is a database lock, so it also serializes
 * acceptances of other server processes on the same database.
 *
 * <p><b>Snapshot.</b> InnoDB REPEATABLE READ fixes a transaction's read view at its first plain (non-locking) read.
 * Callers take only locking reads before {@link #lockGate} (D-CH-02: the onboarding root; EP-WR-05: work draft
 * {@code FOR SHARE}, document {@code FOR UPDATE}; their associations are lazy, so no hidden plain SELECT), and the
 * first plain read after it is {@link #replay}'s key lookup. Every acceptance that committed before this one got the
 * gate is therefore inside the read view the counts use, and no acceptance can commit while the gate is held. Jobs
 * ending meanwhile (worker, cancellation, recovery) only lower the true unfinished count, and time only shrinks the
 * window, so a count from this view can be high but never low: the limits cannot be exceeded. {@link #replay} and
 * {@link #requireCapacity} refuse to run unless the gate was taken in the current acceptance.
 *
 * <p><b>Lock order.</b> D-CH-02: onboarding root → gate → choice_item → INSERT. EP-WR-05: work draft (shared) →
 * document → gate → INSERT (FK check: shared lock of the product row). The result apply / cancellation / recovery
 * lock {@code ai_job} → root or document and never the gate; D-PF-02 locks root → this row (same order as D-CH-02);
 * product, work draft and document INSERTs take a shared FK lock on this row as their last lock. The executor claim
 * ({@code AiJobExecution}) locks the PENDING {@code ai_job} row → this gate → counts RUNNING jobs, for the global
 * RUNNING limit; it is the only gate holder that also holds a job row, and it takes that row first. No path holds this
 * row and then waits for the root, a work draft, a document or a job row, so the gate adds no cycle.
 *
 * <p><b>Duplicate key.</b> With the gate, two acceptances with one key are serialized and the later one sees the
 * earlier commit in {@link #replay}. The {@code uq_ai_job_idempotency_key} UNIQUE stays the last line (a writer
 * outside this class): MySQL 1062 on exactly that key rolls the attempt back and the committed job is compared in a
 * new read-only transaction (same hash: replay, other hash: 409). Any other error is rethrown.
 */
@Component
public class AiJobAcceptance {
    /** V4 {@code ai_job.idempotency_key} UNIQUE (API 3.6: the whole table is the key's scope). */
    public static final String IDEMPOTENCY_KEY_UNIQUE = "uq_ai_job_idempotency_key";
    private static final int MYSQL_DUPLICATE_ENTRY = 1062;

    private final AiJobRepository jobs;
    private final AiProperties properties;
    private final CreatorProfileRepository profiles;
    private final TransactionTemplate write;
    private final TransactionTemplate read;
    /** Per thread: 0 = no acceptance running, 1 = running without the gate, 2 = gate held. */
    private final ThreadLocal<Integer> state = ThreadLocal.withInitial(() -> 0);

    public AiJobAcceptance(AiJobRepository jobs, AiProperties properties, CreatorProfileRepository profiles,
                           PlatformTransactionManager transactionManager) {
        this.jobs = jobs;
        this.properties = properties;
        this.profiles = profiles;
        write = new TransactionTemplate(transactionManager);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read = new TransactionTemplate(transactionManager);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
    }

    /**
     * Runs one acceptance {@code attempt} in a new write transaction and returns its response after the commit. The
     * attempt must take its own locking reads, then {@link #lockGate}, then {@link #replay}, its checks,
     * {@link #requireCapacity} and the INSERT. A lost duplicate-key race is resolved in a new read-only transaction.
     */
    public AiJobAcceptedResponse accept(String idempotencyKey, String requestHash, Supplier<AiJobAcceptedResponse> attempt) {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(requestHash, "requestHash");
        if (state.get() != 0) throw new IllegalStateException("nested AI job acceptance");
        try {
            state.set(1);
            return write.execute(status -> attempt.get());
        } catch (RuntimeException exception) {
            if (!isKeyDuplicate(exception)) throw exception;
            state.set(0);
            return read.execute(status -> stored(jobs.findByIdempotencyKey(idempotencyKey).orElseThrow(() ->
                    new IllegalStateException("idempotency key lost the INSERT race but no committed job has it",
                            exception)), requestHash));
        } finally {
            state.remove();
        }
    }

    /**
     * The gate: {@code creator_profile} singleton row {@code FOR UPDATE}, held to the end of the acceptance's
     * transaction. Call it after the caller's own locking reads and before any plain read. A missing row is 503
     * INITIALIZATION_REQUIRED; a lock wait timeout propagates (503 through the global handler).
     */
    public void lockGate() {
        if (state.get() != 1) throw new IllegalStateException("the gate is taken once, inside accept()");
        profiles.lockRowById(CreatorProfile.SINGLETON_ID)
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        state.set(2);
    }

    /**
     * API 3.6 lookup under the gate: empty when no committed job has the key; the job's current state as a replay
     * (202 {@code replayed=true}) for the same hash; 409 IDEMPOTENCY_KEY_REUSED for another request.
     */
    public Optional<AiJobAcceptedResponse> replay(String idempotencyKey, String requestHash) {
        requireGate();
        return jobs.findByIdempotencyKey(idempotencyKey).map(job -> stored(job, requestHash));
    }

    /**
     * API 4.2 limits under the gate, queue (503 AI_QUEUE_FULL) before rate (429 AI_RATE_LIMITED with
     * {@code details.retryAfterSeconds}, copied into {@code Retry-After} by the global handler). {@code now} is the
     * acceptance time that will be the new job's {@code created_at}.
     */
    public void requireCapacity(Instant now) {
        requireGate();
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

    /** MySQL 1062 on exactly {@link #IDEMPOTENCY_KEY_UNIQUE} (bare or {@code table.} prefixed); nothing else. */
    public static boolean isKeyDuplicate(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return violation.getErrorCode() == MYSQL_DUPLICATE_ENTRY && name != null
                        && (name.equals(IDEMPOTENCY_KEY_UNIQUE) || name.endsWith("." + IDEMPOTENCY_KEY_UNIQUE));
            }
        }
        return false;
    }

    private void requireGate() {
        if (state.get() != 2) throw new IllegalStateException("AI job acceptance checks need the gate (lockGate) first");
    }

    private static AiJobAcceptedResponse stored(AiJob job, String requestHash) {
        if (!job.getRequestHash().equals(requestHash)) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
        return AiJobAcceptedResponse.from(job, true);
    }
}
