package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;

/** Validated D-CH-03 input; {@code candidateId} is only a well-formed ID, not yet a verified relation. */
public record SelectionCommand(ChoiceItemKey itemKey, long expectedVersion, long candidateId) {}
