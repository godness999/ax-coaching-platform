package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.global.text.BlankText;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Stateless request checks only; never queries stored answers or versions. */
final class OnboardingDtoValidation {
    private OnboardingDtoValidation() {}

    static void error(List<ApiError.FieldError> errors, String field, String message) {
        errors.add(new ApiError.FieldError(field, ErrorCode.VALIDATION_FAILED.name(), message));
    }

    static void rejectErrors(List<ApiError.FieldError> errors) {
        if (!errors.isEmpty()) throw new ApiException(ErrorCode.VALIDATION_FAILED, errors, Map.of());
    }

    static long version(String value, List<ApiError.FieldError> errors) {
        if (value == null) {
            error(errors, "expectedVersion", "필수 항목이에요.");
            return 0;
        }
        return DecimalStrings.version(value);
    }

    static PatchValue<String> text(PatchValue<String> input, String field, List<ApiError.FieldError> errors) {
        if (!input.present()) return input;
        String value = BlankText.blankToNull(input.value());
        if (value != null && (hasUnpairedSurrogate(value) || value.length() > 5_000
                || value.getBytes(StandardCharsets.UTF_8).length > 60_000)) {
            error(errors, field, "올바른 문자로 5,000자 이하로 입력해 주세요.");
        }
        return PatchValue.supplied(value);
    }

    static boolean hasUnpairedSurrogate(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(++i))) return true;
            } else if (Character.isLowSurrogate(c)) return true;
        }
        return false;
    }
}
