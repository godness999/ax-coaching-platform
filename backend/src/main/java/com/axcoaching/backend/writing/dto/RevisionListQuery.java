package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.web.ListQueryParameters;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * W1 EP-WR-06 query (API B13.4): {@code page}(default 0, ≥0), {@code size}(default 20, 1~100) and
 * {@code confirmedOnly}(default false). {@code confirmedOnly=true} lists every version that was ever
 * confirmed ({@code confirmedAt} set, past confirmed versions included), not only the one the document's
 * confirmed pointer names; false or absent lists every version. The order is fixed by the repository
 * ({@code revisionNo DESC, contentRevisionId DESC}); there is no sort parameter.
 *
 * <p>Decision order, like D-WK-01/D-RS-01: unknown/repeated parameters 400 → {@code confirmedOnly} syntax 400
 * (exactly {@code true} or {@code false}: no case folding, no trimming, no {@code 1}/{@code 0}, no empty value;
 * API 3.1 "Boolean true/false만 허용") → page/size syntax 400 → page/size range 422
 * ({@link ListQueryParameters}). Parsed from {@code HttpServletRequest#getParameterMap()} of a GET without
 * body, not by Spring's lenient conversion.
 */
public record RevisionListQuery(int page, int size, boolean confirmedOnly) {
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;
    private static final Set<String> ALLOWED = Set.of("page", "size", "confirmedOnly");

    public static RevisionListQuery parse(Map<String, String[]> parameters) {
        ListQueryParameters.requireOnly(parameters, ALLOWED);
        boolean confirmedOnly = flag(ListQueryParameters.single(parameters, "confirmedOnly"));
        ListQueryParameters.PageSlice slice = ListQueryParameters.page(parameters, DEFAULT_SIZE, MAX_SIZE);
        return new RevisionListQuery(slice.page(), slice.size(), confirmedOnly);
    }

    /** Unsorted on purpose: the repository query owns the contract order. */
    public Pageable pageable() {
        return PageRequest.of(page, size);
    }

    private static boolean flag(String value) {
        if (value == null || "false".equals(value)) return false;
        if ("true".equals(value)) return true;
        throw new ApiException(ErrorCode.INVALID_REQUEST);
    }
}
