package com.axcoaching.backend.coaching.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.util.List;
import java.util.Map;

/**
 * 검토 제안 요청(EP-RV-04·05)이 함께 쓰는 상태 없는 검사 도구다. 저장된 행·version은 읽지 않는다. 10진 문자열 형식 오류는
 * {@code DecimalStrings}가 바로 400으로 거절하고, 누락·규칙 위반은 모아서 한 번에 422 {@code VALIDATION_FAILED}로 알린다.
 * 그래서 형식 오류(400)는 언제나 누락·규칙 위반(422)보다 먼저 판정된다.
 */
final class ReviewDtoValidation {
    private ReviewDtoValidation() {}

    /** 필드 오류 하나를 모은다. 문구에 요청 값을 싣지 않는다. */
    static void error(List<ApiError.FieldError> errors, String field, String message) {
        errors.add(new ApiError.FieldError(field, ErrorCode.VALIDATION_FAILED.name(), message));
    }

    /** 모은 오류가 있으면 모두 담아 422로 거절한다. */
    static void rejectErrors(List<ApiError.FieldError> errors) {
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors, Map.of());
        }
    }
}
