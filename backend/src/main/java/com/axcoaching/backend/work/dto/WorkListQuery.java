package com.axcoaching.backend.work.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * D-WK-01 query {@code page}(default 0, ≥0) and {@code size}(default 100, 1~100). The order is fixed by the
 * repository, so no sort parameter exists. Unknown or repeated parameters and non-integer text (sign,
 * leading zero, decimals, empty) are 400 INVALID_REQUEST, like other unexpected request parts; an integer
 * out of range is 422 VALIDATION_FAILED.
 */
public record WorkListQuery(int page, int size) {
    public static final int DEFAULT_SIZE = 100;
    public static final int MAX_SIZE = 100;
    private static final Set<String> ALLOWED = Set.of("page", "size");
    private static final Pattern INTEGER = Pattern.compile("0|-?[1-9][0-9]*");

    /** Parses {@code HttpServletRequest#getParameterMap()} of a GET without body. */
    public static WorkListQuery parse(Map<String, String[]> parameters) {
        for (var entry : parameters.entrySet()) {
            if (!ALLOWED.contains(entry.getKey()) || entry.getValue().length != 1) {
                throw new ApiException(ErrorCode.INVALID_REQUEST);
            }
        }
        String pageText = single(parameters, "page");
        String sizeText = single(parameters, "size");
        long page = pageText == null ? 0 : integer(pageText);
        long size = sizeText == null ? DEFAULT_SIZE : integer(sizeText);
        List<ApiError.FieldError> errors = new ArrayList<>();
        if (page < 0 || page > Integer.MAX_VALUE) {
            WorkDtoValidation.error(errors, "page", "0 이상의 페이지 번호를 입력해 주세요.");
        }
        if (size < 1 || size > MAX_SIZE) {
            WorkDtoValidation.error(errors, "size", "1~" + MAX_SIZE + " 사이의 개수를 입력해 주세요.");
        }
        WorkDtoValidation.rejectErrors(errors);
        return new WorkListQuery((int) page, (int) size);
    }

    /** Unsorted on purpose: the repository query owns the contract order. */
    public Pageable pageable() {
        return PageRequest.of(page, size);
    }

    private static String single(Map<String, String[]> parameters, String name) {
        String[] values = parameters.get(name);
        return values == null ? null : values[0];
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
}
