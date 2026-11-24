package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import java.util.Objects;

/**
 * API 7.1 {@code CheckpointResult {checkpoint, result}}. D-CP-01 always answers {@code result: null}; D-CP-02
 * answers the result version linked to the acceptance (a new version, or the previous confirmed one when
 * the body is unchanged). No completion status ({@code OnboardingStatus}) is included (API 5); the client
 * re-reads D-ON-01.
 */
public record CheckpointResult(CheckpointResponse checkpoint, ResultVersionResponse result) {
    public CheckpointResult {
        Objects.requireNonNull(checkpoint, "checkpoint");
    }

    /** D-CP-01 response. */
    public static CheckpointResult built(CheckpointResponse checkpoint) {
        return new CheckpointResult(checkpoint, null);
    }

    /** D-CP-02 response. */
    public static CheckpointResult accepted(CheckpointResponse checkpoint, ResultVersionResponse result) {
        return new CheckpointResult(checkpoint, Objects.requireNonNull(result, "result"));
    }
}
