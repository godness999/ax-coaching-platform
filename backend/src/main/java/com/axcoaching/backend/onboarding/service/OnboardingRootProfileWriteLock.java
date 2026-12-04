package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.profile.service.ProfileWriteLock;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The {@link ProfileWriteLock} of D-PF-02 (API 6.2, 8.9): {@code SELECT ... FOR UPDATE} on the onboarding root
 * ({@code onboarding_progress} by profile ID) through the same {@link OnboardingRoot#lock} every onboarding write uses, so
 * a profile change and D-ON-02 / D-ST-* / D-CH-* / D-CP-* serialize on one row with the order
 * root → creator_profile → ….
 *
 * <p>{@link Propagation#MANDATORY}: it only joins the caller's D-PF-02 transaction, so the root lock is held
 * until the profile change commits or rolls back; called without a transaction it fails instead of locking in
 * a transaction of its own. A missing root is 503 INITIALIZATION_REQUIRED and is never created here.
 * The root query has no fetch join, so it does not lock {@code creator_profile} in the same statement.
 */
@Component
public class OnboardingRootProfileWriteLock implements ProfileWriteLock {
    private final OnboardingProgressRepository progress;

    public OnboardingRootProfileWriteLock(OnboardingProgressRepository progress) {
        this.progress = progress;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire(long profileId) {
        OnboardingRoot.lock(profileId, progress);
    }
}
