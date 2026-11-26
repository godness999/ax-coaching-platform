package com.axcoaching.backend.writing.dto;

/** Validated EP-WR-09 input (from {@link SelectGeneratedRevisionRequest#toCommand()}). */
public record SelectGeneratedRevisionCommand(long expectedVersion, long contentRevisionId) {
    public SelectGeneratedRevisionCommand {
        if (expectedVersion < 0) throw new IllegalArgumentException("expectedVersion must be >= 0");
        if (contentRevisionId < 1) throw new IllegalArgumentException("contentRevisionId must be >= 1");
    }
}
