package com.axcoaching.backend.global.error;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Only client-safe, contract-defined details belong here; never pass exception messages. Detail keys keep
 * the given order and must not be null; a detail value may be null where the contract names a nullable
 * value (e.g. {@code WORK_PRODUCT_CHANGED.details.workProductId} of a work draft without a product).
 */
public final class ApiException extends RuntimeException {
    private final ErrorCode code;
    private final List<ApiError.FieldError> fieldErrors;
    private final Map<String, String> details;

    public ApiException(ErrorCode code) {
        this(code, List.of(), Map.of());
    }

    public ApiException(ErrorCode code, List<ApiError.FieldError> fieldErrors, Map<String, String> details) {
        super(code.message);
        this.code = code;
        this.fieldErrors = List.copyOf(fieldErrors);
        Map<String, String> copy = new LinkedHashMap<>();
        details.forEach((key, value) -> copy.put(Objects.requireNonNull(key, "detail key"), value));
        this.details = Collections.unmodifiableMap(copy);
    }

    public ErrorCode code() { return code; }
    public List<ApiError.FieldError> fieldErrors() { return fieldErrors; }
    public Map<String, String> details() { return details; }
}
