package com.axcoaching.backend.global.web;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.util.regex.Pattern;

/**
 * API 3.6 {@code Idempotency-Key} header: required, 16~64 characters of {@code [A-Za-z0-9_-]},
 * case-sensitive (UUIDs allowed). Missing, empty or malformed — including several header values joined
 * with commas — is 400 INVALID_REQUEST. Shared by every creating endpoint that takes the key
 * (D-CH-02 now; D-PD-02, D-IM-02, D-WK-02 later). The value is never trimmed or case-folded.
 */
public final class IdempotencyKeys {
    public static final String HEADER = "Idempotency-Key";
    private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9_-]{16,64}");

    private IdempotencyKeys() {}

    public static String require(String headerValue) {
        if (headerValue == null || !FORMAT.matcher(headerValue).matches()) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        return headerValue;
    }
}
