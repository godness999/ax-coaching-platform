package com.axcoaching.backend.profile.service;

/**
 * The lock D-PF-02 takes before it locks {@code creator_profile} (API 8.9). The profile domain only knows this
 * narrow contract; the production implementation lives in the onboarding domain
 * ({@code onboarding.service.OnboardingRootProfileWriteLock}) and locks the onboarding root, so the dependency
 * direction stays onboarding → profile (ERD 5) and no cycle is created.
 *
 * <p>Contract:
 * <ul>
 *   <li>Called inside the caller's write transaction, as its first lock and before any {@code creator_profile}
 *       read or lock. The lock is held until that transaction commits or rolls back.</li>
 *   <li>Identifies its target by fixed singleton keys only; it needs no prior profile read.</li>
 *   <li>Never creates rows. A missing lock target throws {@code ApiException(INITIALIZATION_REQUIRED)};
 *       a lock timeout or any other failure propagates. Either way the caller must not write the profile
 *       (the exception rolls the transaction back). There is no lock-free fallback.</li>
 * </ul>
 */
public interface ProfileWriteLock {
    void acquire();
}
