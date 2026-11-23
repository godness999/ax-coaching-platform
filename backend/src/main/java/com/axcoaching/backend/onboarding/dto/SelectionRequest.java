package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.util.ArrayList;

/**
 * D-CH-03 body {@code SelectionRequest {expectedVersion!, candidateId!}} (API 6.4, 7.2). Both are
 * decimal strings: malformed → 400, missing or null → 422 with every missing field reported.
 * Whether the candidate belongs to the item (404) and to the current bundle (409), the version (409)
 * and the no-op are service rules under the root and item lock.
 */
public class SelectionRequest {
    private String expectedVersion;
    private String candidateId;

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }
    @JsonSetter("candidateId") public void setCandidateId(String value) { candidateId = value; }

    public SelectionCommand toCommand(String itemCode) {
        ChoiceItemKey key = ChoiceItemCode.parse(itemCode);
        var errors = new ArrayList<ApiError.FieldError>();
        long version = OnboardingDtoValidation.version(expectedVersion, errors);
        long candidate = 0;
        if (candidateId == null) OnboardingDtoValidation.error(errors, "candidateId", "필수 항목이에요.");
        else candidate = DecimalStrings.id(candidateId);
        OnboardingDtoValidation.rejectErrors(errors);
        return new SelectionCommand(key, version, candidate);
    }
}
