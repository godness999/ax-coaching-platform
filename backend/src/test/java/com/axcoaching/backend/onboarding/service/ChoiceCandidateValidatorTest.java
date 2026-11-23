package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** API 4.2 / ERD 4.25 result validation: any violation is INVALID_AI_OUTPUT (nothing stored). */
class ChoiceCandidateValidatorTest {

    private static List<GeneratedCandidate> valid(ChoiceItemKey key) {
        return new ArrayList<>(MockChoiceCandidates.generate(key, ChoiceTestFixtures.inputs()));
    }

    private static void invalid(ChoiceItemKey key, List<GeneratedCandidate> candidates) {
        assertThatThrownBy(() -> ChoiceCandidateValidator.validate(key, candidates))
                .isInstanceOfSatisfying(AiJobFailure.class, f -> {
                    assertThat(f.code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
                    assertThat(f.getMessage()).isNotBlank().hasSizeLessThanOrEqualTo(500);
                });
    }

    private static List<GeneratedCandidate> withFirst(ChoiceItemKey key, UnaryOperator<GeneratedCandidate> change) {
        var list = valid(key);
        list.set(0, change.apply(list.getFirst()));
        return list;
    }

    private static GeneratedCandidate attributes(GeneratedCandidate c, Map<String, Object> attributes) {
        return new GeneratedCandidate(c.title(), c.summary(), c.text(), c.reason(), c.evidence(), attributes);
    }

    private static void invalidAttributes(ChoiceItemKey key, Map<String, Object> attributes) {
        invalid(key, withFirst(key, c -> attributes(c, attributes)));
    }

    @Test void exactlyThreeCandidates() {
        invalid(ChoiceItemKey.DIRECTION, null);
        invalid(ChoiceItemKey.DIRECTION, valid(ChoiceItemKey.DIRECTION).subList(0, 2));
        var four = valid(ChoiceItemKey.DIRECTION);
        four.add(four.getFirst());
        invalid(ChoiceItemKey.DIRECTION, four);
        var withNull = valid(ChoiceItemKey.DIRECTION);
        withNull.set(1, null);
        invalid(ChoiceItemKey.DIRECTION, withNull);
    }

    @Test void textLengthsAndCharacters() {
        var key = ChoiceItemKey.BRAND_STORY;
        invalid(key, withFirst(key, c -> new GeneratedCandidate(" ", c.summary(), c.text(), c.reason(), c.evidence(), null)));
        invalid(key, withFirst(key, c -> new GeneratedCandidate("t".repeat(101), c.summary(), c.text(), c.reason(), c.evidence(), null)));
        invalid(key, withFirst(key, c -> new GeneratedCandidate(c.title(), c.summary(), "\n", c.reason(), c.evidence(), null)));
        invalid(key, withFirst(key, c -> new GeneratedCandidate(c.title(), c.summary(), "x".repeat(2_001), c.reason(), c.evidence(), null)));
        invalid(key, withFirst(key, c -> new GeneratedCandidate(c.title(), "s".repeat(301), c.text(), c.reason(), c.evidence(), null)));
        invalid(key, withFirst(key, c -> new GeneratedCandidate(c.title(), c.summary(), c.text(), "r".repeat(301), c.evidence(), null)));
        invalid(key, withFirst(key, c -> new GeneratedCandidate(c.title(), c.summary(), c.text(), c.reason(), "e".repeat(501), null)));
        invalid(key, withFirst(key, c -> new GeneratedCandidate(c.title(), c.summary(), "문장\ud83d", c.reason(), c.evidence(), null)));
        assertThatCode(() -> ChoiceCandidateValidator.validate(key, withFirst(key, c -> new GeneratedCandidate(
                "t".repeat(100), "s".repeat(300), "x".repeat(2_000), "r".repeat(300), "e".repeat(500), null))))
                .as("upper bounds are allowed").doesNotThrowAnyException();
    }

    @Test void attributesOnlyForDesignItems() {
        invalid(ChoiceItemKey.BRAND_STORY, withFirst(ChoiceItemKey.BRAND_STORY, c -> attributes(c, Map.of("swatches", List.of()))));
        invalid(ChoiceItemKey.DESIGN_PALETTE, withFirst(ChoiceItemKey.DESIGN_PALETTE, c -> attributes(c, null)));
    }

    @Test void designAttributeSchemas() {
        invalidAttributes(ChoiceItemKey.DESIGN_PALETTE, Map.of("swatches", List.of("#818E88")));
        invalidAttributes(ChoiceItemKey.DESIGN_PALETTE, Map.of("swatches", List.of("#111111", "#222222", "#333333",
                "#444444", "#555555", "#666666", "#777777")));
        invalidAttributes(ChoiceItemKey.DESIGN_PALETTE, Map.of("swatches", List.of("#818e88", "#30302C")));
        invalidAttributes(ChoiceItemKey.DESIGN_PALETTE, Map.of("swatches", List.of("#818E88", 1)));
        invalidAttributes(ChoiceItemKey.DESIGN_PALETTE, Map.of("swatches", List.of("#818E88", "#30302C"), "extra", 1));
        invalidAttributes(ChoiceItemKey.DESIGN_TYPOGRAPHY, Map.of("typeFamily", "mono", "typeDetail", "x"));
        invalidAttributes(ChoiceItemKey.DESIGN_TYPOGRAPHY, Map.of("typeFamily", "sans", "typeDetail", ""));
        invalidAttributes(ChoiceItemKey.DESIGN_TYPOGRAPHY, Map.of("typeFamily", "sans", "typeDetail", "d".repeat(101)));
        invalidAttributes(ChoiceItemKey.DESIGN_TYPOGRAPHY, Map.of("typeFamily", "sans"));
        invalidAttributes(ChoiceItemKey.DESIGN_LOGO, Map.of("symbol", "star", "symbolDetail", "x"));
        invalidAttributes(ChoiceItemKey.DESIGN_FORMAT, Map.of("ratioPreview", "x", "layout", 3));
        invalidAttributes(ChoiceItemKey.DESIGN_FORMAT, Map.of("ratioPreview", "x", "layout", "1"));
        invalidAttributes(ChoiceItemKey.DESIGN_FORMAT, Map.of("ratioPreview", "", "layout", 1));
        invalidAttributes(ChoiceItemKey.DESIGN_STYLE, Map.of("style", Map.of("radius", 65, "gap", 0, "padding", 0)));
        invalidAttributes(ChoiceItemKey.DESIGN_STYLE, Map.of("style", Map.of("radius", 0, "gap", -1, "padding", 0)));
        invalidAttributes(ChoiceItemKey.DESIGN_STYLE, Map.of("style", Map.of("radius", 0, "gap", 0, "padding", 97)));
        invalidAttributes(ChoiceItemKey.DESIGN_STYLE, Map.of("style", Map.of("radius", 1.5, "gap", 0, "padding", 0)));
        invalidAttributes(ChoiceItemKey.DESIGN_STYLE, Map.of("style", Map.of("radius", 0, "gap", 0, "padding", 0, "x", 0)));
        var longs = new HashMap<String, Object>();
        longs.put("style", Map.of("radius", 64L, "gap", 64L, "padding", 96L));
        assertThatCode(() -> ChoiceCandidateValidator.validate(ChoiceItemKey.DESIGN_STYLE,
                withFirst(ChoiceItemKey.DESIGN_STYLE, c -> attributes(c, longs)))).as("parsed JSON integers")
                .doesNotThrowAnyException();
    }
}
