package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;

/**
 * Explicit {@code {itemKey}} path binding (API 7.3): exactly one of the 13 upper-case codes, otherwise
 * 400 INVALID_REQUEST (API 3.4 "잘못된 ID·경로 코드"). No case folding or trimming.
 */
public final class ChoiceItemCode {
    private ChoiceItemCode() {}

    public static ChoiceItemKey parse(String value) {
        if (value == null) throw new ApiException(ErrorCode.INVALID_REQUEST);
        try {
            return ChoiceItemKey.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
    }
}
