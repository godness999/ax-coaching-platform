package com.axcoaching.backend.profile.entity;

/**
 * The eleven user-editable values of {@link CreatorProfile} (ERD 4.1), compared as a whole for no-op
 * detection. Values must already be validated and normalized by the service (API 3.7, 7.2);
 * this type performs no trimming, blank-to-null conversion or range checks.
 */
public record CreatorProfileContent(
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
        String introduction) {
}
