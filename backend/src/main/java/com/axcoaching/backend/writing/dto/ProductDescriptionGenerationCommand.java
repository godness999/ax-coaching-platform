package com.axcoaching.backend.writing.dto;

/**
 * Validated EP-WR-05 input (from {@link ProductDescriptionGenerationRequest#toCommand}). {@code requestHash} is
 * compared with a stored job of the same key (same → 202 replay, different → 409 IDEMPOTENCY_KEY_REUSED); the
 * service never recomputes it.
 */
public record ProductDescriptionGenerationCommand(long documentId, long expectedVersion, String idempotencyKey,
                                                  String requestHash) {
    public ProductDescriptionGenerationCommand {
        if (documentId < 1) throw new IllegalArgumentException("documentId must be >= 1");
        if (expectedVersion < 0) throw new IllegalArgumentException("expectedVersion must be >= 0");
        if (idempotencyKey == null || requestHash == null) throw new IllegalArgumentException("key and hash are required");
    }
}
