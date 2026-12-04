package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.text.BlankText;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Stateless W1 request checks (API 3.1, 3.2, 3.7, B13.7). Never reads stored rows or versions. Malformed
 * decimal strings are 400 immediately ({@link DecimalStrings}); missing values and rule violations are
 * collected and reported together as 422 {@code VALIDATION_FAILED}, so a 400 always wins over a 422.
 */
final class WritingDtoValidation {
    private WritingDtoValidation() {}

    /** {@code expectedVersion!}: missing/null → 422, malformed (sign, leading zero, decimals, over long) → 400. */
    static long version(String value, List<ApiError.FieldError> errors) {
        if (value == null) {
            error(errors, "expectedVersion", "필수 항목이에요.");
            return 0;
        }
        return DecimalStrings.version(value);
    }

    /** A required ID field: missing/null → 422, malformed or 0 → 400. */
    static long id(String field, String value, List<ApiError.FieldError> errors) {
        if (value == null) {
            error(errors, field, "필수 항목이에요.");
            return 0;
        }
        return DecimalStrings.id(value);
    }

    /**
     * W1 본문 규칙(API B13.4 EP-WR-08, B14.3 EP-RV-05 11번 반영 뒤 본문): null은 필수 누락, trim 기준 빈 값, UTF-16 50,000 초과·
     * 짝 없는 서로게이트·UTF-8 200,000바이트 초과는 각각 {@code body} 필드 오류 하나로 모은다. 값은 자르거나 바꾸지 않는다.
     */
    static void body(String body, List<ApiError.FieldError> errors) {
        if (body == null) {
            error(errors, "body", "필수 항목이에요.");
        } else if (BlankText.isBlank(body)) {
            error(errors, "body", "본문을 입력해 주세요.");
        } else if (body.length() > RevisionCreateRequest.BODY_MAX_LENGTH || hasUnpairedSurrogate(body)
                || body.getBytes(StandardCharsets.UTF_8).length > RevisionCreateRequest.BODY_MAX_UTF8_BYTES) {
            error(errors, "body", "올바른 문자로 50,000자 이하로 입력해 주세요.");
        }
    }

    static void error(List<ApiError.FieldError> errors, String field, String message) {
        errors.add(new ApiError.FieldError(field, ErrorCode.VALIDATION_FAILED.name(), message));
    }

    static void rejectErrors(List<ApiError.FieldError> errors) {
        if (!errors.isEmpty()) throw new ApiException(ErrorCode.VALIDATION_FAILED, errors, Map.of());
    }

    /** A UTF-16 surrogate without its pair cannot be stored losslessly in utf8mb4 (API 3.7). */
    static boolean hasUnpairedSurrogate(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(++i))) return true;
            } else if (Character.isLowSurrogate(c)) {
                return true;
            }
        }
        return false;
    }
}
