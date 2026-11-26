package com.axcoaching.backend.writing.dto;

import java.util.Objects;

/**
 * Validated EP-WR-08 input (from {@link RevisionCreateRequest#toCommand()}): the document version the author
 * saw and the title/body exactly as sent (nothing trimmed or normalized).
 */
public record RevisionCreateCommand(long expectedVersion, String title, String body) {
    public RevisionCreateCommand {
        if (expectedVersion < 0) throw new IllegalArgumentException("expectedVersion must be >= 0");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(body, "body");
    }
}
