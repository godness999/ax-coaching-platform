package com.axcoaching.backend.onboarding.dto;

import java.util.Objects;

/**
 * One paragraph of a stage summary, API 7.1 {@code Checkpoint.sections[]} {@code {heading, body}} (ERD 4.26
 * {@code sections} element). Text is kept exactly (line breaks included). Length limits of the stored JSON
 * are enforced where the summary is built (service), not here.
 */
public record CheckpointSection(String heading, String body) {
    public CheckpointSection {
        Objects.requireNonNull(heading, "heading");
        Objects.requireNonNull(body, "body");
    }
}
