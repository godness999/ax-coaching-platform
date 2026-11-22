package com.axcoaching.backend.global.error;

import java.util.List;
import java.util.Map;

public record ApiError(Error error, Meta meta) {
    public record Error(String code, String message, List<FieldError> fieldErrors,
                        Map<String, String> details) {}
    public record FieldError(String field, String code, String message) {}
    public record Meta(String requestId, boolean replayed) {}
}
