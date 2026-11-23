package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * D-CH-04 body {@code CandidateEditRequest {expectedVersion!, editedText!}} (API 6.4, 7.2, 3.7).
 *
 * <p>{@code editedText} is 0~5,000 UTF-16 code units (and ≤ 60,000 UTF-8 bytes), null or missing is 422.
 * Unlike other texts it is <b>not</b> blank-normalized: {@code ""} is a kept "everything deleted" edit
 * and whitespace-only or padded text is stored exactly as sent. Unpaired surrogates are 422 (no lossless
 * utf8mb4 storage). Path order: item code 400 → candidate ID 400 → body. Whether the candidate is the
 * item's (404), current (409) and selected (422 CANDIDATE_NOT_SELECTED) is decided by the service.
 */
public class CandidateEditRequest {
    public static final int MAX_LENGTH = 5_000;
    private static final int MAX_UTF8_BYTES = 60_000;

    private String expectedVersion;
    private String editedText;

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }
    @JsonSetter("editedText") public void setEditedText(String value) { editedText = value; }

    public CandidateEditCommand toCommand(String itemCode, String candidateIdPath) {
        ChoiceItemKey key = ChoiceItemCode.parse(itemCode);
        long candidateId = DecimalStrings.id(candidateIdPath);
        var errors = new ArrayList<ApiError.FieldError>();
        long version = OnboardingDtoValidation.version(expectedVersion, errors);
        if (editedText == null) {
            OnboardingDtoValidation.error(errors, "editedText", "필수 항목이에요. 모두 지우려면 빈 문자열을 보내 주세요.");
        } else if (OnboardingDtoValidation.hasUnpairedSurrogate(editedText) || editedText.length() > MAX_LENGTH
                || editedText.getBytes(StandardCharsets.UTF_8).length > MAX_UTF8_BYTES) {
            OnboardingDtoValidation.error(errors, "editedText", "올바른 문자로 5,000자 이하로 입력해 주세요.");
        }
        OnboardingDtoValidation.rejectErrors(errors);
        return new CandidateEditCommand(key, candidateId, version, editedText);
    }
}
