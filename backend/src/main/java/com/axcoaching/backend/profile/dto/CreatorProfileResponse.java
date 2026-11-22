package com.axcoaching.backend.profile.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.profile.entity.CreatorProfile;

/**
 * API.md 7.1 {@code CreatorProfile}: response of D-PF-01 and D-PF-02 (and later D-ON-01 {@code profile}).
 * Every field is always serialized; nullable values are JSON null. ID and version are decimal
 * strings, {@code activityYears} is a JSON integer, timestamps use {@link UtcTimestamps}.
 * No completion status (API 5). Built from the entity after flush so {@code version} is current.
 */
public record CreatorProfileResponse(
        String creatorProfileId,
        String creatorName,
        String workField,
        String representativeWorks,
        String productionMethod,
        String workshopName,
        Integer activityYears,
        String region,
        String regionCode,
        String referenceLink,
        String careerDescription,
        String introduction,
        String version,
        String createdAt,
        String updatedAt) {

    public static CreatorProfileResponse from(CreatorProfile profile) {
        return new CreatorProfileResponse(
                DecimalStrings.id(profile.getCreatorProfileId()),
                profile.getCreatorName(),
                profile.getWorkField(),
                profile.getRepresentativeWorks(),
                profile.getProductionMethod(),
                profile.getWorkshopName(),
                profile.getActivityYears(),
                profile.getRegion(),
                profile.getRegionCode(),
                profile.getReferenceLink(),
                profile.getCareerDescription(),
                profile.getIntroduction(),
                DecimalStrings.version(profile.getVersion()),
                UtcTimestamps.format(profile.getCreatedAt()),
                UtcTimestamps.format(profile.getUpdatedAt()));
    }
}
