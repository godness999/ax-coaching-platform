package com.axcoaching.backend.profile.service;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;

/**
 * Re-runnable server-start initialization for unit 1 (API 9.1, ERD 4.1): adds only the missing
 * creator_profile row. Runs after all singletons (Flyway has migrated, transactional proxies exist)
 * and before the embedded web server starts, so requests never race with initialization.
 * A failure aborts startup instead of serving with a missing row.
 * Later units add their own rows here or through a shared bootstrap step.
 */
@Component
@Profile("isolated")
public class CreatorProfileInitializer implements SmartInitializingSingleton {
    private final CreatorProfileService service;

    public CreatorProfileInitializer(CreatorProfileService service) {
        this.service = service;
    }

    @Override
    public void afterSingletonsInstantiated() {
        service.ensureInitialRow();
    }
}
