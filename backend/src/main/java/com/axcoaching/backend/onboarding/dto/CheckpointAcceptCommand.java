package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.onboarding.entity.CheckpointStage;

/**
 * Validated D-CP-02 request: the stage, the checkpoint version and the {@code inputHash} of the summary the
 * user saw (64 lowercase hex characters).
 */
public record CheckpointAcceptCommand(CheckpointStage stageKey, long expectedVersion, String inputHash) {}
