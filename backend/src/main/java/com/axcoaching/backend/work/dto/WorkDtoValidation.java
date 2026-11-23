package com.axcoaching.backend.work.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.text.BlankText;
import java.util.List;
import java.util.Map;

/** Stateless work request checks (API 3.1, 3.2, 3.7, 7.2). Never reads stored rows or versions. */
final class WorkDtoValidation {
    static final int TITLE_LIMIT = 200;
    static final int TEXT_LIMIT = 5_000;
    static final int MAX_API_STEP = 3;

    private WorkDtoValidation() {}

    /**
     * Blank-only text (frontend {@code trim()} whitespace, "" included) becomes null; anything else is kept
     * unchanged. The limit applies to the normalized value in UTF-16 code units. At most three UTF-8 bytes
     * per unit keeps TEXT values below the 60,000-byte limit.
     */
    static String text(List<ApiError.FieldError> errors, String field, String input, int maxLength) {
        String value = BlankText.blankToNull(input);
        if (value == null) {
            return null;
        }
        if (value.length() > maxLength) {
            error(errors, field, String.format("%,d자 이하로 입력해 주세요.", maxLength));
        } else if (hasUnpairedSurrogate(value)) {
            error(errors, field, "올바르지 않은 문자가 포함되어 있어요.");
        }
        return value;
    }

    static void error(List<ApiError.FieldError> errors, String field, String message) {
        errors.add(new ApiError.FieldError(field, ErrorCode.VALIDATION_FAILED.name(), message));
    }

    static void rejectErrors(List<ApiError.FieldError> errors) {
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors, Map.of());
        }
    }

    private static boolean hasUnpairedSurrogate(String value) {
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
