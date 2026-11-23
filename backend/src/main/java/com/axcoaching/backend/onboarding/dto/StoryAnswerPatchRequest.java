package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.util.ArrayList;

/** API 6.3/7.2. Shared strict JSON configuration handles unknown/read-only/duplicate/type errors. */
public class StoryAnswerPatchRequest {
    private String expectedVersion;
    private PatchValue<String> answerText = PatchValue.absent();
    private PatchValue<String> detailText = PatchValue.absent();
    private PatchValue<Boolean> skipped = PatchValue.absent();

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }
    @JsonSetter("answerText") public void setAnswerText(String value) { answerText = PatchValue.supplied(value); }
    @JsonSetter("detailText") public void setDetailText(String value) { detailText = PatchValue.supplied(value); }
    @JsonSetter("skipped") public void setSkipped(Boolean value) { skipped = PatchValue.supplied(value); }

    public StoryAnswerPatchCommand toCommand(String questionCode) {
        var key = StoryQuestionCode.parse(questionCode);
        var errors = new ArrayList<ApiError.FieldError>();
        long version = OnboardingDtoValidation.version(expectedVersion, errors);
        var answer = OnboardingDtoValidation.text(answerText, "answerText", errors);
        var detail = OnboardingDtoValidation.text(detailText, "detailText", errors);
        if (key == StoryQuestionKey.MONTHLY_GOAL && answer.value() != null
                && !answer.value().matches("[1-9][0-9]{0,5}")) {
            OnboardingDtoValidation.error(errors, "answerText", "1~999,999의 정수 문자열을 입력해 주세요.");
        }
        if (skipped.present() && skipped.value() == null) {
            OnboardingDtoValidation.error(errors, "skipped", "true 또는 false를 입력해 주세요.");
        }
        OnboardingDtoValidation.rejectErrors(errors);
        if (!answerText.present() && !detailText.present() && !skipped.present()) {
            throw new ApiException(ErrorCode.EMPTY_PATCH);
        }
        return new StoryAnswerPatchCommand(key, version, answer, detail, skipped);
    }
}
