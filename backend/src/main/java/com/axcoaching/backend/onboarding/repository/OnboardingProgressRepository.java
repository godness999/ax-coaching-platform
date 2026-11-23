package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.OnboardingProgress;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * Singleton queries only; never creates missing rows. A missing root must be handled as
 * INITIALIZATION_REQUIRED by the future service. No save/delete/general findAll surface.
 */
public interface OnboardingProgressRepository extends Repository<OnboardingProgress, Long> {
    @Query("select p from OnboardingProgress p where p.onboardingProgressId = 1 and p.creatorProfile.creatorProfileId = 1")
    Optional<OnboardingProgress> findSingleton();

    /**
     * First lock of every onboarding write, within the caller's write transaction (API 8.9).
     * Acquire before profile, story, choice item and candidate locks. No fetch join: locking
     * the root must not implicitly lock its profile association in a different order.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from OnboardingProgress p where p.onboardingProgressId = 1 and p.creatorProfile.creatorProfileId = 1")
    Optional<OnboardingProgress> findSingletonForUpdate();

    /** Explicit flush after real changes; does not commit the caller's transaction. */
    void flush();
}
