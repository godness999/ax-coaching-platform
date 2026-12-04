package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.OnboardingProgress;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Singleton queries; reads/locks never create missing rows (the service maps absence to
 * INITIALIZATION_REQUIRED). The only insert is the server-start initializer below.
 * No save/delete/general findAll surface.
 */
public interface OnboardingProgressRepository extends Repository<OnboardingProgress, Long> {
    @Query("select p from OnboardingProgress p where p.creatorProfile.creatorProfileId = :profileId")
    Optional<OnboardingProgress> findByProfileId(@Param("profileId") long profileId);

    /**
     * First lock of every onboarding write, within the caller's write transaction (API 8.9).
     * Acquire before profile, story, choice item and candidate locks. No fetch join: locking
     * the root must not implicitly lock its profile association in a different order.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from OnboardingProgress p where p.creatorProfile.creatorProfileId = :profileId")
    Optional<OnboardingProgress> findByProfileIdForUpdate(@Param("profileId") long profileId);

    /** Explicit flush after real changes; does not commit the caller's transaction. */
    void flush();

    /**
     * Server-start initialization only (API 9.1 unit 4): inserts the ID=1 root with NULL positions
     * and FALSE intro when missing. An existing row is left unchanged (self-assignment on duplicate),
     * so re-running never overwrites input or timestamps. Requires creator_profile ID=1 (FK).
     */
    default void insertInitialRowIfAbsent(Instant now) {
        insertInitialRowIfAbsentAt(now.truncatedTo(ChronoUnit.MICROS));
    }

    /** Use {@link #insertInitialRowIfAbsent}; {@code now} must already be microsecond precision. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO onboarding_progress
                (onboarding_progress_id, creator_profile_id, brand_intro_seen, created_at, updated_at)
            VALUES (1, 1, FALSE, :now, :now)
            ON DUPLICATE KEY UPDATE onboarding_progress_id = onboarding_progress_id
            """)
    void insertInitialRowIfAbsentAt(@Param("now") Instant now);

    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO onboarding_progress (creator_profile_id, brand_intro_seen, created_at, updated_at)
            VALUES (:profileId, FALSE, :now, :now)
            """)
    int insertForSignup(@Param("profileId") long profileId, @Param("now") Instant now);
}
