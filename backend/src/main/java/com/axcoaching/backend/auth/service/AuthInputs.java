package com.axcoaching.backend.auth.service;

import com.axcoaching.backend.auth.dto.SignupRequest;
import com.axcoaching.backend.auth.entity.UserAccount;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.util.ArrayList;
import java.util.Map;

public final class AuthInputs {
    private AuthInputs() {}

    static String validateSignup(SignupRequest request) {
        var errors = new ArrayList<ApiError.FieldError>();
        String loginId = normalize(request.loginId());
        if (loginId == null) {
            errors.add(field("loginId", "아이디는 영문, 숫자, 밑줄, 하이픈 4~32자로 입력해 주세요."));
        }
        if (!validPassword(request.password())) {
            errors.add(field("password", "비밀번호는 유니코드 문자 15~128자로 입력해 주세요."));
        }
        if (request.passwordConfirmation() == null || !request.passwordConfirmation().equals(request.password())) {
            errors.add(field("passwordConfirmation", "비밀번호가 일치하는지 확인해 주세요."));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors, Map.of());
        }
        return loginId;
    }

    static String normalize(String value) {
        if (value == null) return null;
        try {
            return UserAccount.normalizeLoginId(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    static boolean validPassword(String value) {
        if (value == null || value.length() > 256) return false;
        int count = value.codePointCount(0, value.length());
        return count >= 15 && count <= 128
                && value.codePoints().noneMatch(point -> point >= Character.MIN_SURROGATE && point <= Character.MAX_SURROGATE);
    }

    private static ApiError.FieldError field(String field, String message) {
        return new ApiError.FieldError(field, ErrorCode.VALIDATION_FAILED.name(), message);
    }
}
