package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.profile.service.CreatorProfileService;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;

/**
 * Re-runnable server-start initialization of the onboarding rows (API 9.1, ERD 4.22~4.26): root, 5 story
 * answers, 13 choice items and 5 stage summaries. Result documents are never initialized (they are created on
 * their source's first record).
 * Runs after all singletons and before the web server starts, like {@code CreatorProfileInitializer}.
 *
 * <p>The order of {@link SmartInitializingSingleton} callbacks between beans is not a contract, so the
 * FK prerequisite (creator_profile ID=1) is ensured here first; it is idempotent and never overwrites
 * the profile. Dependency direction stays onboarding → profile (ERD 5). Failure aborts startup.
 */
@Component
@Profile("isolated")
public class OnboardingInitializer implements SmartInitializingSingleton {
    private final CreatorProfileService profiles;
    private final OnboardingProgressService onboarding;
    private final ChoiceItemService choices;
    private final CheckpointService checkpoints;

    public OnboardingInitializer(CreatorProfileService profiles, OnboardingProgressService onboarding,
                                 ChoiceItemService choices, CheckpointService checkpoints) {
        this.profiles = profiles;
        this.onboarding = onboarding;
        this.choices = choices;
        this.checkpoints = checkpoints;
    }

    /**
     * Profile (FK prerequisite) → root and 5 answers → 13 choice items → 5 stage summaries; each adds only
     * missing rows and never overwrites input, a built summary or an acceptance.
     */
    @Override
    public void afterSingletonsInstantiated() {
        profiles.ensureInitialRow();
        onboarding.ensureInitialRows();
        choices.ensureInitialRows();
        checkpoints.ensureInitialRows();
    }
}
