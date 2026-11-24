package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import java.util.List;
import java.util.Objects;

/**
 * API 7.1 {@code ChoiceItemResult {choiceItem, results}}. {@code results} lists only the result versions
 * recorded by <em>this</em> request: D-CH-03/04 and a repeated D-CH-05 always answer {@code []}; a D-CH-05
 * approval answers what it newly recorded (BRAND_FIRST_DOCUMENT for DIRECTION; BRAND_DOCUMENT or
 * DESIGN_SYSTEM when the whole group is approved and the body differs from the previous confirmed version;
 * {@code []} when the body is unchanged). No completion status is included (API 5).
 */
public record ChoiceItemResult(ChoiceItemResponse choiceItem, List<ResultVersionResponse> results) {
    public ChoiceItemResult {
        Objects.requireNonNull(choiceItem, "choiceItem");
        results = List.copyOf(results);
    }

    /** D-CH-03 / D-CH-04 / repeated D-CH-05 response. */
    public static ChoiceItemResult withoutResults(ChoiceItemResponse choiceItem) {
        return new ChoiceItemResult(choiceItem, List.of());
    }

    /** D-CH-05 response with the versions recorded in the approval transaction (possibly none). */
    public static ChoiceItemResult withResults(ChoiceItemResponse choiceItem, List<ResultVersionResponse> results) {
        return new ChoiceItemResult(choiceItem, results);
    }
}
