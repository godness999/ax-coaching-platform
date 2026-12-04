package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.OnboardingCheckpoint;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * onboarding_checkpoint persistence (ERD 4.26). Narrow {@link Repository}: no generic save/delete/findAll
 * (the 5 rows are inserted only by server-start initialization and never deleted). A missing row means
 * initialization is missing (503), never an empty summary.
 *
 * <p>Lock order (API 8.9): callers hold the onboarding root first; D-CP-01/02 then read the stage inputs
 * (plain reads), lock this row, and D-CP-02 locks the stage's result document last.
 */
public interface OnboardingCheckpointRepository extends Repository<OnboardingCheckpoint, Long> {

    /**
     * D-CP-01/02: {@code SELECT ... FOR UPDATE} through the (creator_profile_id, stage_key) unique index.
     * Compare expectedVersion only after this returns.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select c from OnboardingCheckpoint c
            where c.creatorProfile.creatorProfileId = :profileId and c.stageKey = :stageKey
            """)
    Optional<OnboardingCheckpoint> findByProfileAndStageForUpdate(
            @Param("profileId") Long profileId, @Param("stageKey") CheckpointStage stageKey);

    /**
     * D-ON-01: the profile's stage summaries in stage order (ABOUT → DESIGN) through the
     * (creator_profile_id, sort_order) unique index. Plain read without locks; fewer than 5 rows means
     * initialization is missing (the caller reports 503, this read never creates rows).
     */
    @Query("""
            select c from OnboardingCheckpoint c
            where c.creatorProfile.creatorProfileId = :profileId
            order by c.sortOrder asc
            """)
    List<OnboardingCheckpoint> findAllByProfileInStageOrder(@Param("profileId") Long profileId);

    /** Writes pending changes so the @Version increment is applied before the response is built. */
    void flush();

    /**
     * Server-start initialization only (API 9.1, ERD 4.26): inserts any of the 5 stage rows missing for
     * profile 1, not built and not accepted, signature version 1, version 0. Existing rows are left
     * unchanged (a duplicate on any unique key self-assigns), so re-running never overwrites a summary or
     * its acceptance. Requires creator_profile ID=1 (FK).
     */
    default void insertInitialRowsIfAbsent(Instant now) {
        insertInitialRowsIfAbsentAt(1L, now.truncatedTo(ChronoUnit.MICROS));
    }

    /** Use {@link #insertInitialRowsIfAbsent}; {@code now} must already be microsecond precision. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO onboarding_checkpoint
                (creator_profile_id, stage_key, sort_order, signature_version, version, created_at, updated_at)
            VALUES (:profileId, 'ABOUT', 0, 1, 0, :now, :now),
                   (:profileId, 'START', 1, 1, 0, :now, :now),
                   (:profileId, 'BRAND', 2, 1, 0, :now, :now),
                   (:profileId, 'PRODUCTS', 3, 1, 0, :now, :now),
                   (:profileId, 'DESIGN', 4, 1, 0, :now, :now)
            ON DUPLICATE KEY UPDATE onboarding_checkpoint_id = onboarding_checkpoint_id
            """)
    int insertInitialRowsIfAbsentAt(@Param("profileId") long profileId, @Param("now") Instant now);
}
