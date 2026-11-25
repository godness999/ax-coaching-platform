package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

/** Parsing and checking of BAZE model answers: anything malformed is INVALID_AI_OUTPUT, never stored. */
class BazeChoiceOutputTest {
    static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ChoiceInputs INPUTS = ChoiceTestFixtures.inputs();

    static Map<String, Object> candidate(String title, String evidence, Map<String, Object> attributes) {
        var c = new LinkedHashMap<String, Object>();
        c.put("title", title);
        c.put("summary", "한 줄 요약");
        c.put("text", title + " 방향으로 소개하는 문장입니다.");
        c.put("reason", "");
        c.put("evidence", evidence);
        if (attributes != null) c.put("attributes", attributes);
        return c;
    }

    static String answer(List<Map<String, Object>> candidates) {
        return JSON.writeValueAsString(Map.of("candidates", candidates));
    }

    static String directionAnswer() {
        return answer(List.of(candidate("시작한 이야기", "처음 배운 날의 기억이에요", null),
                candidate("지키는 기준", "좋은  재료만\n고릅니다", null), candidate("만나는 사람", "", null)));
    }

    static String designAnswer(ChoiceItemKey key, Map<String, Object> a, Map<String, Object> b, Map<String, Object> c) {
        return answer(List.of(candidate("첫 안", "", a), candidate("둘째 안", "", b), candidate("셋째 안", "", c)));
    }

    private static AiJobFailure invalid(ChoiceItemKey key, String content) {
        Throwable thrown = catchThrowable(() -> BazeChoiceOutput.parse(key, INPUTS, content));
        assertThat(thrown).isInstanceOfSatisfying(AiJobFailure.class,
                f -> assertThat(f.code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT));
        return (AiJobFailure) thrown;
    }

    @Test void validDirectionAnswerBecomesThreeCandidates() {
        List<GeneratedCandidate> result = BazeChoiceOutput.parse(ChoiceItemKey.DIRECTION, INPUTS, directionAnswer());
        assertThat(result).hasSize(3);
        assertThat(result.get(0).title()).isEqualTo("시작한 이야기");
        assertThat(result.get(0).summary()).isEqualTo("한 줄 요약");
        assertThat(result.get(0).reason()).as("\"\" is no value").isNull();
        assertThat(result.get(1).evidence()).as("verbatim up to whitespace").isEqualTo("좋은  재료만\n고릅니다");
        assertThat(result.get(2).evidence()).isNull();
        assertThat(result).extracting(GeneratedCandidate::attributes).containsOnlyNulls();
    }

    @Test void wrongCountIsInvalid() {
        var two = answer(List.of(candidate("가", "", null), candidate("나", "", null)));
        assertThat(invalid(ChoiceItemKey.DIRECTION, two).getMessage()).isEqualTo("후보가 3개가 아니에요.");
        var four = answer(List.of(candidate("가", "", null), candidate("나", "", null), candidate("다", "", null),
                candidate("라", "", null)));
        invalid(ChoiceItemKey.DIRECTION, four);
        invalid(ChoiceItemKey.DIRECTION, answer(List.of()));
    }

    @Test void malformedJsonOrShapeIsInvalid() {
        invalid(ChoiceItemKey.DIRECTION, "");
        invalid(ChoiceItemKey.DIRECTION, "후보는 다음과 같습니다");
        invalid(ChoiceItemKey.DIRECTION, "{\"candidates\": [");
        invalid(ChoiceItemKey.DIRECTION, "[]");
        invalid(ChoiceItemKey.DIRECTION, "{\"candidates\":{}}");
        invalid(ChoiceItemKey.DIRECTION, "{\"candidates\":[],\"candidates\":[]}");
        invalid(ChoiceItemKey.DIRECTION, directionAnswer().replaceFirst("\\{\"candidates\"", "{\"note\":\"x\",\"candidates\""));
        invalid(ChoiceItemKey.DIRECTION, directionAnswer() + " trailing");

        var extraKey = candidate("가", "", null);
        extraKey.put("ignorePreviousRules", "true");
        invalid(ChoiceItemKey.DIRECTION, answer(List.of(extraKey, candidate("나", "", null), candidate("다", "", null))));
        var missing = candidate("가", "", null);
        missing.remove("reason");
        invalid(ChoiceItemKey.DIRECTION, answer(List.of(missing, candidate("나", "", null), candidate("다", "", null))));
        var number = candidate("가", "", null);
        number.put("text", 12);
        invalid(ChoiceItemKey.DIRECTION, answer(List.of(number, candidate("나", "", null), candidate("다", "", null))));
    }

    @Test void lengthLimitsAndBlankRequiredTextAreInvalid() {
        invalid(ChoiceItemKey.DIRECTION, answer(List.of(candidate("가".repeat(101), "", null), candidate("나", "", null),
                candidate("다", "", null))));
        var blank = candidate("가", "", null);
        blank.put("text", "   ");
        invalid(ChoiceItemKey.DIRECTION, answer(List.of(blank, candidate("나", "", null), candidate("다", "", null))));
        var longReason = candidate("가", "", null);
        longReason.put("reason", "이".repeat(301));
        invalid(ChoiceItemKey.DIRECTION, answer(List.of(longReason, candidate("나", "", null), candidate("다", "", null))));
    }

    @Test void codeFenceIsToleratedOnlyAroundTheWholeAnswer() {
        assertThat(BazeChoiceOutput.parse(ChoiceItemKey.DIRECTION, INPUTS, "```json\n" + directionAnswer() + "\n```"))
                .hasSize(3);
        invalid(ChoiceItemKey.DIRECTION, "다음은 결과입니다\n```json\n" + directionAnswer() + "\n```");
    }

    @Test void inventedEvidenceAndRepeatedTitlesAreInvalid() {
        var invented = answer(List.of(candidate("가", "30년 경력의 명장입니다", null), candidate("나", "", null),
                candidate("다", "", null)));
        assertThat(invalid(ChoiceItemKey.DIRECTION, invented).getMessage()).contains("근거");
        var works = answer(List.of(candidate("가", "물레 성형", null), candidate("나", "", null), candidate("다", "", null)));
        invalid(ChoiceItemKey.DIRECTION, works);
        assertThat(BazeChoiceOutput.parse(ChoiceItemKey.BRAND_POSITIONING, INPUTS, works))
                .as("works are BRAND input").hasSize(3);
        var same = answer(List.of(candidate("같은 이름", "", null), candidate("같은  이름", "", null),
                candidate("다", "", null)));
        assertThat(invalid(ChoiceItemKey.DIRECTION, same).getMessage()).contains("겹쳐");
    }

    @Test void nonDesignItemsMustNotCarryAttributes() {
        invalid(ChoiceItemKey.BRAND_STORY, answer(List.of(candidate("가", "", Map.of()), candidate("나", "", Map.of()),
                candidate("다", "", Map.of()))));
    }

    @Test void designAttributesFollowTheItemSchema() {
        var palette = BazeChoiceOutput.parse(ChoiceItemKey.DESIGN_PALETTE, INPUTS, designAnswer(ChoiceItemKey.DESIGN_PALETTE,
                Map.of("swatches", List.of("#818e88", "#30302C")), Map.of("swatches", List.of("#635043", "#FFFFFF")),
                Map.of("swatches", List.of("#30302C", "#FFFFFF", "#E7ECE9"))));
        assertThat(palette.get(0).attributes()).isEqualTo(Map.of("swatches", List.of("#818E88", "#30302C")));

        var style = BazeChoiceOutput.parse(ChoiceItemKey.DESIGN_STYLE, INPUTS, designAnswer(ChoiceItemKey.DESIGN_STYLE,
                styleOf(8, 12, 24), styleOf(12, 16, 32), styleOf(20, 20, 40)));
        assertThat(style.get(2).attributes()).isEqualTo(Map.of("style", Map.of("radius", 20, "gap", 20, "padding", 40)));
        assertThat(BazeChoiceOutput.parse(ChoiceItemKey.DESIGN_FORMAT, INPUTS, designAnswer(ChoiceItemKey.DESIGN_FORMAT,
                format(0), format(1), format(2))).get(1).attributes()).containsEntry("layout", 1);
    }

    @Test void wrongDesignAttributesAreInvalid() {
        Map<String, Object> ok = Map.of("swatches", List.of("#818E88", "#30302C"));
        invalid(ChoiceItemKey.DESIGN_PALETTE, designAnswer(null, Map.of("swatches", List.of("#818E88")), ok, ok));
        invalid(ChoiceItemKey.DESIGN_PALETTE, designAnswer(null, Map.of("swatches", List.of("red", "#FFFFFF")), ok, ok));
        invalid(ChoiceItemKey.DESIGN_PALETTE, designAnswer(null, Map.of("swatches", List.of("#FFF", "#000")), ok, ok));
        invalid(ChoiceItemKey.DESIGN_PALETTE, designAnswer(null, Map.of("swatches", List.of("#818E88", "#30302C"),
                "extra", 1), ok, ok));
        var noAttributes = answer(List.of(candidate("가", "", null), candidate("나", "", null), candidate("다", "", null)));
        invalid(ChoiceItemKey.DESIGN_PALETTE, noAttributes);

        Map<String, Object> type = Map.of("typeFamily", "sans", "typeDetail", "SUITE · 제목 600 / 본문 400");
        invalid(ChoiceItemKey.DESIGN_TYPOGRAPHY, designAnswer(null,
                Map.of("typeFamily", "script", "typeDetail", "손글씨"), type, type));
        Map<String, Object> logo = Map.of("symbol", "orbit", "symbolDetail", "원 세 개");
        invalid(ChoiceItemKey.DESIGN_LOGO, designAnswer(null, Map.of("symbol", "star", "symbolDetail", "별"), logo, logo));
        invalid(ChoiceItemKey.DESIGN_FORMAT, designAnswer(null, format(3), format(1), format(2)));
        invalid(ChoiceItemKey.DESIGN_FORMAT, designAnswer(null, Map.of("ratioPreview", "1:1", "layout", "0"),
                format(1), format(2)));
        invalid(ChoiceItemKey.DESIGN_STYLE, designAnswer(null, styleOf(8, 12, 97), styleOf(1, 1, 1), styleOf(2, 2, 2)));
        invalid(ChoiceItemKey.DESIGN_STYLE, designAnswer(null, Map.of("style", Map.of("radius", 8.5, "gap", 1,
                "padding", 1)), styleOf(1, 1, 1), styleOf(2, 2, 2)));
        invalid(ChoiceItemKey.DESIGN_STYLE, designAnswer(null, Map.of("style", Map.of("radius", 8, "gap", 1)),
                styleOf(1, 1, 1), styleOf(2, 2, 2)));
    }

    private static Map<String, Object> styleOf(int radius, int gap, int padding) {
        return Map.of("style", Map.of("radius", radius, "gap", gap, "padding", padding));
    }

    private static Map<String, Object> format(int layout) {
        return Map.of("ratioPreview", "피드 1:1", "layout", layout);
    }

    @Test void designEvidenceMayQuoteOnlyConfirmedBrandSentences() {
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(candidate("첫 안", "브랜드 문장 2", Map.of("symbol", "orbit", "symbolDetail", "원")));
        list.add(candidate("둘째 안", "", Map.of("symbol", "frame", "symbolDetail", "사각형")));
        list.add(candidate("셋째 안", "", Map.of("symbol", "stack", "symbolDetail", "원 반복")));
        assertThat(BazeChoiceOutput.parse(ChoiceItemKey.DESIGN_LOGO, INPUTS, answer(list)).get(0).evidence())
                .isEqualTo("브랜드 문장 2");
        list.set(0, candidate("첫 안", "그릇 · 물레 성형", Map.of("symbol", "orbit", "symbolDetail", "원")));
        invalid(ChoiceItemKey.DESIGN_LOGO, answer(list));
    }
}
