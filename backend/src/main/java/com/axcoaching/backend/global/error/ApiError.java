package com.axcoaching.backend.global.error;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ApiError(Error error, Meta meta) {
    /**
     * 공통 오류 본문. {@code details}의 값은 문자열, null, 문자열 배열만 허용한다({@link ErrorDetails}). 직접 만들어도
     * 같은 검사와 방어적 복사를 거치므로 임의 객체가 응답에 실리지 않는다.
     */
    public record Error(String code, String message, List<FieldError> fieldErrors,
                        Map<String, Object> details) {
        public Error {
            details = ErrorDetails.copyOf(details);
        }
    }
    public record FieldError(String field, String code, String message) {}
    /** Shared by error and success envelopes (API 3.3, 3.4). */
    public record Meta(String requestId, boolean replayed) {
        /** New request ID; {@code replayed} is true only for idempotent replays (API 3.6). */
        public static Meta fresh() { return new Meta("req_" + UUID.randomUUID(), false); }
        /** New request ID for a same-key, same-hash replay of an already committed creation (API 3.6). */
        public static Meta replay() { return new Meta("req_" + UUID.randomUUID(), true); }
    }
}
