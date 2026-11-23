package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;

/** Validated D-CH-04 input; {@code editedText} is never null and kept verbatim ({@code ""} = empty edit). */
public record CandidateEditCommand(ChoiceItemKey itemKey, long candidateId, long expectedVersion,
                                   String editedText) {}
