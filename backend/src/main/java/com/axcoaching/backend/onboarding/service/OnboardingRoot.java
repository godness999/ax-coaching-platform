package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.entity.OnboardingProgress;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;

/**
 * First step of every onboarding write (API 8.9): {@code SELECT ... FOR UPDATE} on the profile's root
 * inside the caller's transaction, before any story/choice lock. A missing root is
 * 503 INITIALIZATION_REQUIRED; it is never created here.
 */
final class OnboardingRoot {
    private OnboardingRoot() {}

    static OnboardingProgress lock(long profileId, OnboardingProgressRepository repository) {
        return repository.findByProfileIdForUpdate(profileId)
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
    }
}
