package com.axcoaching.backend.global.web;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared query-string rules of the list endpoints (API 3.3 {@code Page<T>}; D-WK-01, D-RS-01), parsed from
 * {@code HttpServletRequest#getParameterMap()} of a GET without body:
 * <ul>
 *   <li>unknown or repeated parameters → 400 INVALID_REQUEST (no free {@code sort} parameter);</li>
 *   <li>{@code page}/{@code size} that are not integer syntax (sign, leading zero, decimals, empty) → 400;</li>
 *   <li>an integer out of range → 422 VALIDATION_FAILED, every out-of-range field in {@code fieldErrors}.</li>
 * </ul>
 */
public final class ListQueryParameters {
    private static final Pattern INTEGER = Pattern.compile("0|-?[1-9][0-9]*");

    private ListQueryParameters() {}

    /** A validated page number (≥0) and size (1~max). */
    public record PageSlice(int page, int size) {}

    /** 400 when a parameter is not in {@code allowed} or is given more than once. */
    public static void requireOnly(Map<String, String[]> parameters, Set<String> allowed) {
        for (var entry : parameters.entrySet()) {
            if (!allowed.contains(entry.getKey()) || entry.getValue().length != 1) {
                throw new ApiException(ErrorCode.INVALID_REQUEST);
            }
        }
    }

    /** The single value of {@code name}, or null when absent (call after {@link #requireOnly}). */
    public static String single(Map<String, String[]> parameters, String name) {
        String[] values = parameters.get(name);
        return values == null ? null : values[0];
    }

    /** {@code page} (default 0) and {@code size} (default {@code defaultSize}, 1~{@code maxSize}). */
    public static PageSlice page(Map<String, String[]> parameters, int defaultSize, int maxSize) {
        String pageText = single(parameters, "page");
        String sizeText = single(parameters, "size");
        long page = pageText == null ? 0 : integer(pageText);
        long size = sizeText == null ? defaultSize : integer(sizeText);
        List<ApiError.FieldError> errors = new ArrayList<>();
        if (page < 0 || page > Integer.MAX_VALUE) {
            errors.add(fieldError("page", "0 이상의 페이지 번호를 입력해 주세요."));
        }
        if (size < 1 || size > maxSize) {
            errors.add(fieldError("size", "1~" + maxSize + " 사이의 개수를 입력해 주세요."));
        }
        if (!errors.isEmpty()) throw new ApiException(ErrorCode.VALIDATION_FAILED, errors, Map.of());
        return new PageSlice((int) page, (int) size);
    }

    /** Integer syntax only; magnitudes beyond long are clamped to an out-of-range value (422, not 400). */
    private static long integer(String text) {
        if (text == null || !INTEGER.matcher(text).matches()) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        if (text.length() > 18) {
            return text.startsWith("-") ? Long.MIN_VALUE : Long.MAX_VALUE;
        }
        return Long.parseLong(text);
    }

    private static ApiError.FieldError fieldError(String field, String message) {
        return new ApiError.FieldError(field, ErrorCode.VALIDATION_FAILED.name(), message);
    }
}
