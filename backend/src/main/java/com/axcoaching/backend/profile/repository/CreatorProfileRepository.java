package com.axcoaching.backend.profile.repository;

import com.axcoaching.backend.profile.entity.CreatorProfile;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * creator_profile persistence (ERD 4.1). Deliberately extends the narrow {@link Repository} so no
 * generic save/delete/findAll is exposed: the profile row has no delete feature (ERD 6.3), and
 * read/write APIs must never create it (API 9.1). All lookups are by the fixed primary key;
 * there are no associations, so there is no list scan or N+1 path.
 *
 * <p>Lock order (API 8.9): the onboarding root ({@code onboarding_progress}) is locked before
 * {@link #findByIdForUpdate} (D-PF-02 through {@code ProfileWriteLock}). The AI job acceptance gate
 * ({@link #lockRowById}) takes the same row lock: D-CH-02 after the root, EP-WR-05 after its work/document locks,
 * and the AI executor's claim after the PENDING {@code ai_job} row (global RUNNING limit); no path locks this row and
 * then waits for the root, a work draft, a document or a job.
 */
public interface CreatorProfileRepository extends Repository<CreatorProfile, Long> {

    /** Plain read for D-PF-01. Empty means the initial row is missing (503, never created here). */
    Optional<CreatorProfile> findById(Long creatorProfileId);

    /**
     * {@code SELECT ... FOR UPDATE} for D-PF-02, after the onboarding root lock. Must run inside the write
     * transaction; compare
     * {@code expectedVersion} only after this returns. Waits up to MySQL's
     * {@code innodb_lock_wait_timeout}; a timeout surfaces as a transient lock exception.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from CreatorProfile p where p.creatorProfileId = :id")
    Optional<CreatorProfile> findByIdForUpdate(@Param("id") Long creatorProfileId);

    /**
     * The shared AI job gate (acceptance D-CH-02, EP-WR-05, EP-RV-01 and the executor's claim; API 4.2 limits including
     * the global RUNNING limit): {@code SELECT ... FOR UPDATE} of the
     * singleton row's key only. It loads no entity (so nothing can become dirty: version and {@code updated_at} never
     * change) and, being a locking read, does not start the transaction's REPEATABLE READ snapshot. Callers take it
     * before their first plain read. Empty means the initial row is missing.
     */
    @Query(nativeQuery = true, value = "SELECT creator_profile_id FROM creator_profile WHERE creator_profile_id = :id FOR UPDATE")
    Optional<Long> lockRowById(@Param("id") Long creatorProfileId);

    /**
     * Writes pending changes so Hibernate applies the {@code @Version} increment before the response
     * is built (selectively exposes the base implementation; no other generic method is exposed).
     */
    void flush();

    /**
     * Server-start initialization only: inserts the ID=1 row with all values NULL and version 0
     * when missing. An existing row is left byte-for-byte unchanged (the duplicate-key branch
     * assigns the key to itself), so re-running never overwrites input, version or timestamps.
     * Unlike {@code INSERT IGNORE}, CHECK violations are not downgraded to warnings.
     */
    default void insertInitialRowIfAbsent(Instant now) {
        insertInitialRowIfAbsentAt(CreatorProfile.storagePrecision(now));
    }

    /** Use {@link #insertInitialRowIfAbsent}; {@code now} must already be microsecond precision. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO creator_profile (creator_profile_id, version, created_at, updated_at)
            VALUES (1, 0, :now, :now)
            ON DUPLICATE KEY UPDATE creator_profile_id = creator_profile_id
            """)
    void insertInitialRowIfAbsentAt(@Param("now") Instant now);
}
