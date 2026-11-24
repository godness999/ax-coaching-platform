package com.axcoaching.backend.work.dto;

import com.axcoaching.backend.global.web.ListQueryParameters;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * D-WK-01 query {@code page}(default 0, ≥0) and {@code size}(default 100, 1~100). The order is fixed by the
 * repository, so no sort parameter exists. Unknown or repeated parameters and non-integer text (sign,
 * leading zero, decimals, empty) are 400 INVALID_REQUEST, like other unexpected request parts; an integer
 * out of range is 422 VALIDATION_FAILED (shared rules: {@link ListQueryParameters}).
 */
public record WorkListQuery(int page, int size) {
    public static final int DEFAULT_SIZE = 100;
    public static final int MAX_SIZE = 100;
    private static final Set<String> ALLOWED = Set.of("page", "size");

    /** Parses {@code HttpServletRequest#getParameterMap()} of a GET without body. */
    public static WorkListQuery parse(Map<String, String[]> parameters) {
        ListQueryParameters.requireOnly(parameters, ALLOWED);
        ListQueryParameters.PageSlice slice = ListQueryParameters.page(parameters, DEFAULT_SIZE, MAX_SIZE);
        return new WorkListQuery(slice.page(), slice.size());
    }

    /** Unsorted on purpose: the repository query owns the contract order. */
    public Pageable pageable() {
        return PageRequest.of(page, size);
    }
}
