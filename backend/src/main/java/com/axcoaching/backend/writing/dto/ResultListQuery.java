package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.web.ListQueryParameters;
import com.axcoaching.backend.writing.entity.DocumentType;
import com.axcoaching.backend.writing.entity.ResultSource;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * D-RS-01 query (API 6.9): {@code page}(default 0, ≥0), {@code size}(default 100, 1~100), optional
 * {@code documentType} (result list categories only: BRAND_DOCUMENT, DESIGN_ASSET, STAGE_SUMMARY and, since W2-7, PRODUCT_DESCRIPTION) and
 * optional {@code resultSource} (the 8 sources). Order is fixed by the repository ({@code confirmedAt ASC,
 * resultId ASC}); there is no sort parameter.
 *
 * <p>Decision order: unknown/repeated parameters 400 → codes 400 (exact upper-case names, no trimming or
 * case folding; FUNDING_STORY and empty values are not result
 * filters) → page/size syntax 400 → page/size range 422 ({@link ListQueryParameters}). A category and a
 * source that do not match each other are a valid filter with an empty result (200), not an error.
 *
 * @param documentType null = all categories
 * @param resultSource null = all sources
 */
public record ResultListQuery(int page, int size, DocumentType documentType, ResultSource resultSource) {
    public static final int DEFAULT_SIZE = 100;
    public static final int MAX_SIZE = 100;
    private static final Set<String> ALLOWED = Set.of("page", "size", "documentType", "resultSource");
    private static final Set<DocumentType> RESULT_TYPES =
            Set.of(DocumentType.BRAND_DOCUMENT, DocumentType.DESIGN_ASSET, DocumentType.STAGE_SUMMARY,
                    DocumentType.PRODUCT_DESCRIPTION);

    /** Parses {@code HttpServletRequest#getParameterMap()} of a GET without body. */
    public static ResultListQuery parse(Map<String, String[]> parameters) {
        ListQueryParameters.requireOnly(parameters, ALLOWED);
        DocumentType documentType = documentType(ListQueryParameters.single(parameters, "documentType"));
        ResultSource resultSource = resultSource(ListQueryParameters.single(parameters, "resultSource"));
        ListQueryParameters.PageSlice slice = ListQueryParameters.page(parameters, DEFAULT_SIZE, MAX_SIZE);
        return new ResultListQuery(slice.page(), slice.size(), documentType, resultSource);
    }

    /** Unsorted on purpose: the repository query owns the contract order. */
    public Pageable pageable() {
        return PageRequest.of(page, size);
    }

    private static DocumentType documentType(String value) {
        if (value == null) return null;
        for (DocumentType type : RESULT_TYPES) {
            if (type.name().equals(value)) return type;
        }
        throw new ApiException(ErrorCode.INVALID_REQUEST);
    }

    private static ResultSource resultSource(String value) {
        if (value == null) return null;
        for (ResultSource source : ResultSource.values()) {
            if (source.name().equals(value)) return source;
        }
        throw new ApiException(ErrorCode.INVALID_REQUEST);
    }
}
