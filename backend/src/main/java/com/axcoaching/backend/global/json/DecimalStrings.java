package com.axcoaching.backend.global.json;

import java.math.BigDecimal;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;

/** DTO wire fields are String; persistence fields remain Long/BigDecimal. No global Long serializer. */
public final class DecimalStrings {
    private DecimalStrings() {}

    public static long id(String value) { return parse(value, 1, Long.MAX_VALUE); }
    public static long version(String value) { return parse(value, 0, Long.MAX_VALUE); }
    public static BigDecimal money(String value) {
        return value == null ? null : BigDecimal.valueOf(parse(value, 0, 999_999_999_999L));
    }
    public static String id(long value) {
        if (value < 1) throw new IllegalArgumentException("Invalid stored ID");
        return Long.toString(value);
    }
    public static String version(long value) {
        if (value < 0) throw new IllegalArgumentException("Invalid stored version");
        return Long.toString(value);
    }
    public static String money(BigDecimal value) {
        if (value == null) return null;
        long integer = value.longValueExact();
        if (integer < 0 || integer > 999_999_999_999L) throw new IllegalArgumentException("Invalid stored money");
        return Long.toString(integer);
    }
    private static long parse(String value, long minimum, long maximum) {
        if (value == null || !value.matches("0|[1-9][0-9]{0,18}"))
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        try {
            long number = Long.parseLong(value);
            if (number < minimum || number > maximum) throw new NumberFormatException();
            return number;
        } catch (NumberFormatException exception) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
    }
}
