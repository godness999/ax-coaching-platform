package com.axcoaching.backend.writing.dto;

/** Validated EP-WR-10 input (from {@link ConfirmRevisionRequest#toCommand()}). */
public record ConfirmRevisionCommand(long expectedVersion, long contentRevisionId) {
    public ConfirmRevisionCommand {
        if (expectedVersion < 0) throw new IllegalArgumentException("expectedVersion must be >= 0");
        if (contentRevisionId < 1) throw new IllegalArgumentException("contentRevisionId must be >= 1");
    }
}
