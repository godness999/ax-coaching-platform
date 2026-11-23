package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import java.util.ArrayList;
import com.axcoaching.backend.global.error.ApiError;

/** Explicit path-code binding: invalid codes are 400, known but unsupported followups are 422. */
public final class StoryQuestionCode {
    private StoryQuestionCode() {}

    public static StoryQuestionKey parse(String value) {
        if (value == null) throw new ApiException(ErrorCode.INVALID_REQUEST);
        try { return StoryQuestionKey.valueOf(value); }
        catch (IllegalArgumentException e) { throw new ApiException(ErrorCode.INVALID_REQUEST); }
    }

    public static StoryQuestionKey parseFollowup(String value) {
        StoryQuestionKey key = parse(value);
        if (key == StoryQuestionKey.IMPRESSION || key == StoryQuestionKey.MONTHLY_GOAL) {
            var errors = new ArrayList<ApiError.FieldError>();
            OnboardingDtoValidation.error(errors, "questionKey", "추가 질문을 지원하지 않는 문항이에요.");
            OnboardingDtoValidation.rejectErrors(errors);
        }
        return key;
    }
}
