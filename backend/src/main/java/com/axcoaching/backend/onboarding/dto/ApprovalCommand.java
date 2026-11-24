package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;

/** Validated D-CH-05 request: the item to approve and the item version shown to the user. */
public record ApprovalCommand(ChoiceItemKey itemKey, long expectedVersion) {}
