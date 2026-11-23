package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;

/**
 * Validated D-CH-02 input. {@code requestHash} is compared with a stored job of the same key
 * (same → 202 replay, different → 409 IDEMPOTENCY_KEY_REUSED); the service never recomputes it.
 */
public record ChoiceGenerationCommand(ChoiceItemKey itemKey, long expectedVersion, String idempotencyKey,
                                      String requestHash) {}
