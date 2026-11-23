package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.profile.service.CreatorProfileService;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * Re-runnable server-start initialization for unit 4's progress/story rows (API 9.1, ERD 4.22/4.23).
 * Runs after all singletons and before the web server starts, like {@code CreatorProfileInitializer}.
 *
 * <p>The order of {@link SmartInitializingSingleton} callbacks between beans is not a contract, so the
 * FK prerequisite (creator_profile ID=1) is ensured here first; it is idempotent and never overwrites
 * the profile. Dependency direction stays onboarding → profile (ERD 5). Failure aborts startup.
 */
@Component
public class OnboardingInitializer implements SmartInitializingSingleton {
    private final CreatorProfileService profiles;
    private final OnboardingProgressService onboarding;

    public OnboardingInitializer(CreatorProfileService profiles, OnboardingProgressService onboarding) {
        this.profiles = profiles;
        this.onboarding = onboarding;
    }

    @Override
    public void afterSingletonsInstantiated() {
        profiles.ensureInitialRow();
        onboarding.ensureInitialRows();
    }
}
