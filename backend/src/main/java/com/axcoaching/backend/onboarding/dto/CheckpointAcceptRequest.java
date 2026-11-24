package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.util.ArrayList;
import java.util.regex.Pattern;

/**
 * D-CP-02 body {@code CheckpointAcceptRequest {expectedVersion!, inputHash!}} (API 6.5, 7.2). Order: stage
 * path code 400 → JSON type/unknown/duplicate fields 400 (shared strict mapper) → malformed version 400 →
 * missing/null fields and an {@code inputHash} that is not 64 lowercase hex characters 422 with every
 * failing field in {@code fieldErrors}. Whether a summary exists (409 CHECKPOINT_NOT_BUILT), the version
 * (409), the request/stored/current hash comparison (409 CHECKPOINT_INPUT_CHANGED) and a repeated
 * acceptance are service rules under the onboarding root and checkpoint lock.
 */
public class CheckpointAcceptRequest {
    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");

    private String expectedVersion;
    private String inputHash;

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }
    @JsonSetter("inputHash") public void setInputHash(String value) { inputHash = value; }

    public CheckpointAcceptCommand toCommand(String stageCode) {
        CheckpointStage stage = CheckpointStageCode.parse(stageCode);
        var errors = new ArrayList<ApiError.FieldError>();
        long version = OnboardingDtoValidation.version(expectedVersion, errors);
        if (inputHash == null) {
            OnboardingDtoValidation.error(errors, "inputHash", "필수 항목이에요.");
        } else if (!SHA256_HEX.matcher(inputHash).matches()) {
            OnboardingDtoValidation.error(errors, "inputHash", "정리 확인 값은 64자리 소문자 16진수여야 해요.");
        }
        OnboardingDtoValidation.rejectErrors(errors);
        return new CheckpointAcceptCommand(stage, version, inputHash);
    }
}
