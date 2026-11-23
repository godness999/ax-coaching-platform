package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.util.ArrayList;

/** D-ST-02/03 body only; stored version comparison and summary eligibility are service rules. */
public class VersionRequest {
    private String expectedVersion;

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }

    public long toVersion() {
        var errors = new ArrayList<ApiError.FieldError>();
        long version = OnboardingDtoValidation.version(expectedVersion, errors);
        OnboardingDtoValidation.rejectErrors(errors);
        return version;
    }
}
