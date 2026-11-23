package com.axcoaching.backend.onboarding.dto;

import java.util.List;
import java.util.Objects;

/**
 * API 7.1 {@code ChoiceItemResult {choiceItem, results}}. D-CH-03/04 always answer {@code results: []}
 * (only approval records result versions). The element type becomes the ResultVersion DTO when
 * D-CH-05 and the result documents (content_document/content_revision) are implemented; until then
 * only the empty list can be built, so no result is ever invented here.
 */
public record ChoiceItemResult(ChoiceItemResponse choiceItem, List<?> results) {
    public ChoiceItemResult {
        Objects.requireNonNull(choiceItem, "choiceItem");
        results = List.copyOf(results);
    }

    /** D-CH-03 / D-CH-04 response. */
    public static ChoiceItemResult withoutResults(ChoiceItemResponse choiceItem) {
        return new ChoiceItemResult(choiceItem, List.of());
    }
}
