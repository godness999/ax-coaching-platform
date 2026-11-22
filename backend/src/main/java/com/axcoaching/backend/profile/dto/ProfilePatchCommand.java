package com.axcoaching.backend.profile.dto;

import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.profile.entity.CreatorProfileContent;

/**
 * A request that passed stateless validation ({@link ProfilePatchRequest#toCommand()}): values are
 * normalized (blank → null) and within API.md 7.2 limits. Each field is absent (keep) or supplied
 * (value or null = clear). DB-state rules (row exists, expectedVersion, no-op) are the service's.
 */
public record ProfilePatchCommand(
        long expectedVersion,
        PatchValue<String> creatorName,
        PatchValue<String> workField,
        PatchValue<String> representativeWorks,
        PatchValue<String> productionMethod,
        PatchValue<String> workshopName,
        PatchValue<Integer> activityYears,
        PatchValue<String> region,
        PatchValue<String> regionCode,
        PatchValue<String> referenceLink,
        PatchValue<String> careerDescription,
        PatchValue<String> introduction) {

    /** Final merged state: omitted fields keep {@code current}, supplied ones replace it (null clears). */
    public CreatorProfileContent mergeInto(CreatorProfileContent current) {
        return new CreatorProfileContent(
                creatorName.orExisting(current.creatorName()),
                workField.orExisting(current.workField()),
                representativeWorks.orExisting(current.representativeWorks()),
                productionMethod.orExisting(current.productionMethod()),
                workshopName.orExisting(current.workshopName()),
                activityYears.orExisting(current.activityYears()),
                region.orExisting(current.region()),
                regionCode.orExisting(current.regionCode()),
                referenceLink.orExisting(current.referenceLink()),
                careerDescription.orExisting(current.careerDescription()),
                introduction.orExisting(current.introduction()));
    }
}
