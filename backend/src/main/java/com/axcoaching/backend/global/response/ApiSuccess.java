package com.axcoaching.backend.global.response;

import com.axcoaching.backend.global.error.ApiError;
import java.util.Objects;

/**
 * API.md 3.3 success envelope {@code {"data": ..., "meta": {"requestId", "replayed"}}}.
 * Not an alternative response format: errors keep {@link ApiError}. Image file responses do not
 * use an envelope. Build it only after the transaction committed (API 1, 8.9).
 */
public record ApiSuccess<T>(T data, ApiError.Meta meta) {
    public ApiSuccess {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(meta, "meta");
    }

    public static <T> ApiSuccess<T> of(T data) {
        return new ApiSuccess<>(data, ApiError.Meta.fresh());
    }

    /**
     * {@code meta.replayed} follows the idempotent-replay flag (API 3.3/3.6): true only when a same-key,
     * same-hash request returned an already committed resource. Never set it for other repeats.
     */
    public static <T> ApiSuccess<T> of(T data, boolean replayed) {
        return new ApiSuccess<>(data, replayed ? ApiError.Meta.replay() : ApiError.Meta.fresh());
    }
}
