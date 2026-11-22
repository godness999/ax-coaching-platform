package com.axcoaching.backend.profile.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.profile.dto.CreatorProfileResponse;
import com.axcoaching.backend.profile.dto.ProfilePatchCommand;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-PF-01 / D-PF-02 and the profile part of server-start initialization (API 6.2, 9.1; ERD 4.1).
 *
 * <p>Neither API creates the ID=1 row: a missing row is 503 INITIALIZATION_REQUIRED. A profile change
 * writes only creator_profile; no confirmation/checkpoint is cleared (API 8.6, derived state).
 * PATCH has no idempotency key: a resent request carries a stale expectedVersion and gets 409.
 *
 * <p>Lock order (API 8.9): unit 1 locks only creator_profile. When onboarding_progress exists
 * (unit 4), the onboarding root must be locked first; that is introduced without a profile → onboarding
 * dependency (onboarding depends on profile, ERD 5).
 */
@Service
public class CreatorProfileService {
    private final CreatorProfileRepository repository;
    private final Clock clock;

    public CreatorProfileService(CreatorProfileRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** D-PF-01. Read-only; never creates the row. */
    @Transactional(readOnly = true)
    public CreatorProfileResponse get() {
        return CreatorProfileResponse.from(repository.findById(CreatorProfile.SINGLETON_ID)
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED)));
    }

    /**
     * D-PF-02 temporary save of an already validated command (stateless rules: ProfilePatchRequest).
     * Order: row lock (503 if missing) → expectedVersion (409) → merge → no-op check → flush → response.
     * The response is built before commit; the caller sends it only after this method (and so the
     * transaction) returns successfully. Any exception rolls the whole change back.
     */
    @Transactional
    public CreatorProfileResponse update(ProfilePatchCommand command) {
        CreatorProfile profile = repository.findByIdForUpdate(CreatorProfile.SINGLETON_ID)
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        long currentVersion = profile.getVersion();
        if (currentVersion != command.expectedVersion()) {
            throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of(
                    "resourceType", "CREATOR_PROFILE",
                    "resourceId", DecimalStrings.id(CreatorProfile.SINGLETON_ID),
                    "currentVersion", DecimalStrings.version(currentVersion)));
        }
        if (profile.changeContent(command.mergeInto(profile.content()), clock.instant())) {
            repository.flush();
        }
        return CreatorProfileResponse.from(profile);
    }

    /** Server-start only: adds the ID=1 row when missing; never overwrites an existing row. */
    @Transactional
    public void ensureInitialRow() {
        repository.insertInitialRowIfAbsent(clock.instant());
    }
}
