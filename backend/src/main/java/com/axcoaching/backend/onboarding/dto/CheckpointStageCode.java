package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;

/**
 * Explicit {@code {stageKey}} path binding (API 7.3): exactly ABOUT, START, BRAND, PRODUCTS or DESIGN,
 * otherwise 400 INVALID_REQUEST (API 3.4 "잘못된 ID·경로 코드"). No case folding or trimming.
 */
public final class CheckpointStageCode {
    private CheckpointStageCode() {}

    public static CheckpointStage parse(String value) {
        if (value == null) throw new ApiException(ErrorCode.INVALID_REQUEST);
        try {
            return CheckpointStage.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
    }
}
