package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.onboarding.entity.OnboardingProgress;
import com.fasterxml.jackson.annotation.JsonProperty;

/** API 7.1; all four position keys are present, including null values. No version or entity ID. */
public record OnboardingProgressResponse(String lastQuestionPath, Positions positions,
        boolean brandIntroSeen, String positionUpdatedAt) {
    public record Positions(@JsonProperty("ABOUT") String about, @JsonProperty("START") String start,
            @JsonProperty("BRAND") String brand, @JsonProperty("DESIGN") String design) {}

    public static OnboardingProgressResponse from(OnboardingProgress progress) {
        return new OnboardingProgressResponse(progress.getLastQuestionPath(),
                new Positions(progress.getAboutPosition(), progress.getStartPosition(),
                        progress.getBrandPosition(), progress.getDesignPosition()),
                progress.isBrandIntroSeen(), UtcTimestamps.formatNullable(progress.getPositionUpdatedAt()));
    }
}
