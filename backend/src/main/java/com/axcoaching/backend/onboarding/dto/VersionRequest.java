package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.util.ArrayList;

/**
 * {@code VersionRequest {expectedVersion!}} (API 7.2) of D-ST-02/03 and D-CH-05. Malformed decimal → 400,
 * missing or null → 422 {@code fieldErrors[expectedVersion]}. The stored version comparison, summary
 * eligibility, approval prerequisites and repeat handling are service rules.
 */
public class VersionRequest {
    private String expectedVersion;

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }

    public long toVersion() {
        var errors = new ArrayList<ApiError.FieldError>();
        long version = OnboardingDtoValidation.version(expectedVersion, errors);
        OnboardingDtoValidation.rejectErrors(errors);
        return version;
    }

    /** D-CH-05: the path item code is checked first (400), then the body. */
    public ApprovalCommand toApprovalCommand(String itemCode) {
        return new ApprovalCommand(ChoiceItemCode.parse(itemCode), toVersion());
    }
}
