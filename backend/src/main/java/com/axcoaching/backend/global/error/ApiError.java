package com.axcoaching.backend.global.error;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ApiError(Error error, Meta meta) {
    public record Error(String code, String message, List<FieldError> fieldErrors,
                        Map<String, String> details) {}
    public record FieldError(String field, String code, String message) {}
    /** Shared by error and success envelopes (API 3.3, 3.4). */
    public record Meta(String requestId, boolean replayed) {
        /** New request ID; {@code replayed} is true only for idempotent replays (API 3.6). */
        public static Meta fresh() { return new Meta("req_" + UUID.randomUUID(), false); }
        /** New request ID for a same-key, same-hash replay of an already committed creation (API 3.6). */
        public static Meta replay() { return new Meta("req_" + UUID.randomUUID(), true); }
    }
}
