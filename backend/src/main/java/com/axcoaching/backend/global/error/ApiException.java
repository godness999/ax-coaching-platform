package com.axcoaching.backend.global.error;

import java.util.List;
import java.util.Map;

/** Only client-safe, contract-defined details belong here; never pass exception messages. */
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
        this.details = Map.copyOf(details);
    }

    public ErrorCode code() { return code; }
    public List<ApiError.FieldError> fieldErrors() { return fieldErrors; }
    public Map<String, String> details() { return details; }
}
