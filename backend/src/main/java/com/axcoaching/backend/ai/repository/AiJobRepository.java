package com.axcoaching.backend.ai.repository;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * ai_job persistence (ERD 4.6). Narrow {@link Repository}: insert through {@link #save}; no delete and
 * no unbounded list (jobs are kept as the request record; A-part has no job deletion, API 3.6).
 *
 * <p>Lock order (API 8.9, B13.8): result apply, non-success end and cancellation lock this row first
 * ({@link #findByIdForUpdate}) → onboarding root → choice_item (W1: → content_document). Request handling
 * (D-CH-02, EP-WR-05) never locks an existing job: it reads by key and counts under the shared acceptance gate
 * ({@code AiJobAcceptance}) and only inserts. The executor's PENDING → RUNNING claim, in its own short transaction,
 * locks this row, then the same gate, then counts RUNNING jobs ({@link #countByStatusIn}, the first plain read) for
 * the global RUNNING limit (W2-3-7A-R1-2); it never holds the gate while waiting for a job row.
 */
public interface AiJobRepository extends Repository<AiJob, Long> {

    /** D-AI-01 plain read. Empty is 404 (a job is never created by a read). */
    Optional<AiJob> findById(Long aiJobId);

    /**
     * Plain read of several jobs by primary key in one query (no lock, any order; missing IDs are absent). Used
     * by owners that map many result rows to their jobs at once, e.g. the {@code sourceChanged} of a page of
     * product description drafts (API B13.7).
     */
    @Query("select j from AiJob j where j.creatorProfileId = :profileId and j.aiJobId in :aiJobIds")
    List<AiJob> findAllByProfileAndAiJobIdIn(@Param("profileId") long profileId,
                                           @Param("aiJobIds") Collection<Long> aiJobIds);

    /**
     * {@code SELECT ... FOR UPDATE} by primary key: D-AI-02, executor claim, result apply, failure and
     * recovery. Re-check the status after this returns (another transaction may have finished it).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from AiJob j where j.aiJobId = :aiJobId")
    Optional<AiJob> findByIdForUpdate(@Param("aiJobId") Long aiJobId);

    /**
     * D-CH-02 / EP-WR-05 replay lookup through the idempotency-key unique index (ASCII binary: case-sensitive).
     * Both run it as the first plain read after the shared acceptance gate ({@code AiJobAcceptance}), so a committed
     * job with the same key from any endpoint is always visible here; the unique key stays the last line of defence
     * on insert (MySQL 1062, then a re-read in a new transaction).
     */
    @Query("select j from AiJob j where j.creatorProfileId = :profileId and j.idempotencyKey = :idempotencyKey")
    Optional<AiJob> findByProfileAndIdempotencyKey(@Param("profileId") long profileId,
                                                   @Param("idempotencyKey") String idempotencyKey);

    @Query(nativeQuery = true, value = "SELECT gate_id FROM ai_job_acceptance_gate WHERE gate_id = 1 FOR UPDATE")
    Optional<Long> lockAcceptanceGate();

    @Query("select j from AiJob j where j.creatorProfileId = :profileId and j.aiJobId = :id")
    Optional<AiJob> findByProfileAndId(@Param("profileId") long profileId, @Param("id") long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from AiJob j where j.creatorProfileId = :profileId and j.aiJobId = :id")
    Optional<AiJob> findByProfileAndIdForUpdate(@Param("profileId") long profileId, @Param("id") long id);

    /** Inserts a new PENDING job (IDENTITY ID, initial version 0). Flush to surface a duplicate key. */
    <S extends AiJob> S save(S job);

    /** Flushes pending changes so constraint and @Version effects happen inside the transaction. */
    void flush();

    /**
     * Jobs in {@code statuses}: PENDING/RUNNING for the AI_QUEUE_FULL limit (acceptance) and RUNNING alone for the
     * global RUNNING limit (executor claim). Both callers run it under the gate, in a read view that starts after it.
     */
    @Query("select count(j) from AiJob j where j.status in :statuses")
    long countByStatusIn(@Param("statuses") Collection<AiJobStatus> statuses);

    /** Jobs accepted at or after {@code since}, for the AI_RATE_LIMITED window (60 s, 5 jobs). */
    @Query("select count(j) from AiJob j where j.createdAt >= :since")
    long countCreatedSince(@Param("since") Instant since);

    /** Oldest acceptance inside the window, for {@code Retry-After}; null when the window is empty. */
    @Query("select min(j.createdAt) from AiJob j where j.createdAt >= :since")
    Instant findEarliestCreatedSince(@Param("since") Instant since);

    /**
     * Executor dispatch: IDs of jobs in {@code status}, oldest first, via the (status, created_at,
     * ai_job_id) index; bounded by {@code page} (no count query). Claim each with
     * {@link #findByIdForUpdate} and re-check the status before starting it.
     */
    @Query("select j.aiJobId from AiJob j where j.status = :status order by j.createdAt asc, j.aiJobId asc")
    List<Long> findIdsByStatusInCreationOrder(@Param("status") AiJobStatus status, Pageable page);

    /** Recovery QUEUE_EXPIRED: PENDING jobs accepted before {@code cutoff}, oldest first. */
    @Query("""
            select j.aiJobId from AiJob j
            where j.status = :status and j.createdAt < :cutoff
            order by j.createdAt asc, j.aiJobId asc
            """)
    List<Long> findIdsByStatusCreatedBefore(@Param("status") AiJobStatus status, @Param("cutoff") Instant cutoff);

    /** Recovery WORKER_INTERRUPTED: RUNNING jobs started before {@code cutoff}, oldest start first. */
    @Query("""
            select j.aiJobId from AiJob j
            where j.status = :status and j.startedAt < :cutoff
            order by j.startedAt asc, j.aiJobId asc
            """)
    List<Long> findIdsByStatusStartedBefore(@Param("status") AiJobStatus status, @Param("cutoff") Instant cutoff);
}
