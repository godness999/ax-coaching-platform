package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

/**
 * D-CH-02~04 request parsing/boundaries and ChoiceItem response serialization. No Spring context or
 * database; uses exactly the shared strict JSON customizer. Relation, version and state rules are
 * service checks and are not tested here.
 */
class ChoiceDtoTest {
    private static final String KEY = "019a52d0-0000-7000-8000-000000000101";
    private static final Instant T0 = Instant.parse("2026-11-23T05:00:00.123456789Z");
    private final JsonMapper mapper;

    ChoiceDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    private ChoiceGenerationCommand generation(String json, String item, String key) {
        return mapper.readValue(json, ChoiceGenerationRequest.class).toCommand(item, key);
    }

    private SelectionCommand selection(String json, String item) {
        return mapper.readValue(json, SelectionRequest.class).toCommand(item);
    }

    private CandidateEditCommand edit(String json, String item, String candidate) {
        return mapper.readValue(json, CandidateEditRequest.class).toCommand(item, candidate);
    }

    private String editBody(String text) {
        return mapper.writeValueAsString(Map.of("expectedVersion", "4", "editedText", text));
    }

    private void rejected(Runnable action, ErrorCode code, String... fields) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo(code);
            if (fields.length > 0) assertThat(e.fieldErrors()).extracting(f -> f.field()).containsExactlyInAnyOrder(fields);
        });
    }

    /** Parse-level failures surface as non-ApiException runtime errors (400 via the global handler). */
    private void unreadable(String json, Class<?> type) {
        assertThatThrownBy(() -> mapper.readValue(json, type)).as(json)
                .isInstanceOf(RuntimeException.class).isNotInstanceOf(ApiException.class);
    }

    // --- D-CH-02 -------------------------------------------------------------------------------------

    @Test void generationCarriesItemVersionKeyAndCanonicalRequestHash() {
        var command = generation("{\"expectedVersion\":\"1\"}", "BRAND_STORY", KEY);
        assertThat(command.itemKey()).isEqualTo(ChoiceItemKey.BRAND_STORY);
        assertThat(command.expectedVersion()).isEqualTo(1);
        assertThat(command.idempotencyKey()).isEqualTo(KEY);
        assertThat(command.requestHash()).isEqualTo(CanonicalJson.sha256Hex(Map.of(
                "method", "POST", "path", "/api/onboarding/choice-items/BRAND_STORY/generations",
                "body", Map.of("expectedVersion", "1"))));
        assertThat(CanonicalJson.write(Map.of("method", "POST",
                "path", "/api/onboarding/choice-items/BRAND_STORY/generations", "body", Map.of("expectedVersion", "1"))))
                .isEqualTo("{\"body\":{\"expectedVersion\":\"1\"},\"method\":\"POST\","
                        + "\"path\":\"/api/onboarding/choice-items/BRAND_STORY/generations\"}");

        assertThat(generation(" { \"expectedVersion\" : \"1\" } ", "BRAND_STORY", "other-key-000000001").requestHash())
                .as("same request, other formatting/key → same hash").isEqualTo(command.requestHash());
        assertThat(generation("{\"expectedVersion\":\"2\"}", "BRAND_STORY", KEY).requestHash())
                .as("different version → 409 IDEMPOTENCY_KEY_REUSED").isNotEqualTo(command.requestHash());
        assertThat(generation("{\"expectedVersion\":\"1\"}", "BRAND_VOICE", KEY).requestHash())
                .as("same key on another item → different hash").isNotEqualTo(command.requestHash());
        assertThat(generation("{\"expectedVersion\":\"9223372036854775807\"}", "DIRECTION", KEY).expectedVersion())
                .isEqualTo(Long.MAX_VALUE);
        for (ChoiceItemKey key : ChoiceItemKey.values()) {
            assertThat(generation("{\"expectedVersion\":\"0\"}", key.name(), KEY).itemKey()).isEqualTo(key);
        }
    }

    @Test void generationRejectsPathHeaderAndVersionInOrder() {
        for (String code : new String[]{null, "", "brand_story", "BRAND", " DIRECTION", "DIRECTION ", "DESIGN_ITEM"}) {
            rejected(() -> generation("{\"expectedVersion\":\"1\"}", code, KEY), ErrorCode.INVALID_REQUEST);
        }
        for (String header : new String[]{null, "", "a".repeat(15), "a".repeat(65), KEY + ",second-key-0000001"}) {
            rejected(() -> generation("{\"expectedVersion\":\"1\"}", "DIRECTION", header), ErrorCode.INVALID_REQUEST);
        }
        rejected(() -> generation("{}", "DIRECTION", null), ErrorCode.INVALID_REQUEST);
        rejected(() -> generation("{}", "DIRECTION", KEY), ErrorCode.VALIDATION_FAILED, "expectedVersion");
        rejected(() -> generation("{\"expectedVersion\":null}", "DIRECTION", KEY), ErrorCode.VALIDATION_FAILED, "expectedVersion");
        for (String bad : new String[]{"", "01", "-1", "1.0", "+1", " 1", "9223372036854775808"}) {
            rejected(() -> generation(mapper.writeValueAsString(Map.of("expectedVersion", bad)), "DIRECTION", KEY),
                    ErrorCode.INVALID_REQUEST);
        }
        unreadable("{\"expectedVersion\":1}", ChoiceGenerationRequest.class);
        unreadable("{\"expectedVersion\":\"1\",\"expectedVersion\":\"2\"}", ChoiceGenerationRequest.class);
        unreadable("{\"expectedVersion\":\"1\",\"aiJobId\":\"5\"}", ChoiceGenerationRequest.class);
        unreadable("{\"expectedVersion\":\"1\",\"candidateId\":\"5\"}", ChoiceGenerationRequest.class);
    }

    // --- D-CH-03 -------------------------------------------------------------------------------------

    @Test void selectionParsesDecimalStringIdAndVersion() {
        var command = selection("{\"expectedVersion\":\"2\",\"candidateId\":\"9223372036854775807\"}", "DESIGN_LOGO");
        assertThat(command).isEqualTo(new SelectionCommand(ChoiceItemKey.DESIGN_LOGO, 2, Long.MAX_VALUE));
        rejected(() -> selection("{}", "DESIGN_LOGO"), ErrorCode.VALIDATION_FAILED, "expectedVersion", "candidateId");
        rejected(() -> selection("{\"expectedVersion\":\"2\",\"candidateId\":null}", "DESIGN_LOGO"),
                ErrorCode.VALIDATION_FAILED, "candidateId");
        for (String bad : new String[]{"0", "01", "-1", "abc", "", "9223372036854775808"}) {
            rejected(() -> selection(mapper.writeValueAsString(Map.of("expectedVersion", "2", "candidateId", bad)),
                    "DESIGN_LOGO"), ErrorCode.INVALID_REQUEST);
        }
        rejected(() -> selection("{\"expectedVersion\":\"2\",\"candidateId\":\"5\"}", "design_logo"), ErrorCode.INVALID_REQUEST);
        unreadable("{\"expectedVersion\":\"2\",\"candidateId\":5}", SelectionRequest.class);
        unreadable("{\"expectedVersion\":\"2\",\"candidateId\":\"5\",\"editedText\":\"x\"}", SelectionRequest.class);
        unreadable("{\"expectedVersion\":\"2\",\"candidateId\":\"5\",\"selectedCandidateId\":\"5\"}", SelectionRequest.class);
    }

    // --- D-CH-04 -------------------------------------------------------------------------------------

    @Test void editKeepsEmptyAndWhitespaceVerbatim() {
        assertThat(edit(editBody(""), "BRAND_STORY", "15"))
                .isEqualTo(new CandidateEditCommand(ChoiceItemKey.BRAND_STORY, 15, 4, ""));
        for (String verbatim : new String[]{"   ", " \t\n\u00a0\ufeff", "  앞뒤 공백\n", "\u200b"}) {
            assertThat(edit(editBody(verbatim), "BRAND_STORY", "15").editedText()).as("not blank-normalized")
                    .isEqualTo(verbatim);
        }
    }

    @Test void editLengthAndCharacterBoundaries() {
        for (String ok : new String[]{"가".repeat(5_000), "😀".repeat(2_500), "a".repeat(5_000)}) {
            assertThat(edit(editBody(ok), "BRAND_STORY", "15").editedText()).isEqualTo(ok);
        }
        for (String bad : new String[]{"가".repeat(5_001), "😀".repeat(2_500) + "a"}) {
            rejected(() -> edit(editBody(bad), "BRAND_STORY", "15"), ErrorCode.VALIDATION_FAILED, "editedText");
        }
        rejected(() -> edit("{\"expectedVersion\":\"4\",\"editedText\":\"\\ud83d\"}", "BRAND_STORY", "15"),
                ErrorCode.VALIDATION_FAILED, "editedText");
        rejected(() -> edit("{\"expectedVersion\":\"4\",\"editedText\":null}", "BRAND_STORY", "15"),
                ErrorCode.VALIDATION_FAILED, "editedText");
        rejected(() -> edit("{}", "BRAND_STORY", "15"), ErrorCode.VALIDATION_FAILED, "expectedVersion", "editedText");
    }

    @Test void editPathIsCheckedBeforeTheBody() {
        for (String bad : new String[]{null, "0", "01", "x", "-5"}) {
            rejected(() -> edit("{}", "BRAND_STORY", bad), ErrorCode.INVALID_REQUEST);
        }
        rejected(() -> edit("{}", "UNKNOWN", "15"), ErrorCode.INVALID_REQUEST);
        unreadable("{\"expectedVersion\":\"4\",\"editedText\":5}", CandidateEditRequest.class);
        unreadable("{\"expectedVersion\":\"4\",\"editedText\":\"a\",\"originalText\":\"b\"}", CandidateEditRequest.class);
        unreadable("{\"expectedVersion\":\"4\",\"editedText\":\"a\",\"editedText\":\"b\"}", CandidateEditRequest.class);
    }

    // --- responses -----------------------------------------------------------------------------------

    private static ChoiceItem item(ChoiceItemKey key, Integer generation, Long selected, Long pendingJob) {
        ChoiceItem item = BeanUtils.instantiateClass(ChoiceItem.class);
        ReflectionTestUtils.setField(item, "choiceItemId", 9_007_199_254_740_993L);
        ReflectionTestUtils.setField(item, "itemGroup", key.getGroup());
        ReflectionTestUtils.setField(item, "itemKey", key);
        ReflectionTestUtils.setField(item, "sortOrder", key.getSortOrder());
        ReflectionTestUtils.setField(item, "currentGenerationNo", generation);
        ReflectionTestUtils.setField(item, "basisHash", generation == null ? null : "b".repeat(64));
        ReflectionTestUtils.setField(item, "selectedCandidateId", selected);
        ReflectionTestUtils.setField(item, "pendingAiJobId", pendingJob);
        ReflectionTestUtils.setField(item, "version", 6L);
        ReflectionTestUtils.setField(item, "updatedAt", T0);
        return item;
    }

    private static ChoiceCandidate candidate(ChoiceItem item, int generation, int no, long id, String attributes) {
        ChoiceCandidate c = ChoiceCandidate.generated(item, generation, no, "제목 " + no, no == 0 ? "요약" : null,
                "원문 " + no, "이유 " + no, null, attributes, 7L, T0);
        ReflectionTestUtils.setField(c, "choiceCandidateId", id);
        return c;
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    @Test void choiceItemSerializesEveryFieldWithStringIdsAndDerivedText() {
        ChoiceItem item = item(ChoiceItemKey.DESIGN_PALETTE, 2, 102L, 501L);
        var palette = "{\"swatches\": [\"#818E88\", \"#30302C\"]}";
        var c0 = candidate(item, 2, 0, 101L, palette);
        var c1 = candidate(item, 2, 1, 102L, palette);
        var c2 = candidate(item, 2, 2, 103L, palette);
        c1.edit("", T0);
        var node = json(ChoiceItemResponse.from(item, List.of(c2, c0, c1), true));

        Set<String> names = new HashSet<>();
        node.propertyNames().forEach(names::add);
        assertThat(names).containsExactlyInAnyOrder("choiceItemId", "itemGroup", "itemKey", "sortOrder", "generationNo",
                "candidates", "selectedCandidateId", "text", "approved", "approvedAt", "candidatesStale",
                "pendingAiJobId", "version", "updatedAt");
        assertThat(node.get("choiceItemId").isString()).isTrue();
        assertThat(node.get("choiceItemId").asString()).as("beyond JS safe integer, kept exact").isEqualTo("9007199254740993");
        assertThat(node.get("itemGroup").asString()).isEqualTo("DESIGN");
        assertThat(node.get("sortOrder").isInt()).isTrue();
        assertThat(node.get("generationNo").asInt()).isEqualTo(2);
        assertThat(node.get("selectedCandidateId").asString()).isEqualTo("102");
        assertThat(node.get("text").asString()).as("the selected candidate's empty edit is kept").isEmpty();
        assertThat(node.get("approved").asBoolean()).isFalse();
        assertThat(node.get("approvedAt").isNull()).isTrue();
        assertThat(node.get("candidatesStale").asBoolean()).isTrue();
        assertThat(node.get("pendingAiJobId").asString()).isEqualTo("501");
        assertThat(node.get("version").asString()).isEqualTo("6");
        assertThat(node.get("updatedAt").asString()).isEqualTo("2026-11-23T05:00:00.123456Z");

        JsonNode candidates = node.get("candidates");
        assertThat(candidates).hasSize(3);
        List<Integer> order = new ArrayList<>();
        candidates.forEach(c -> order.add(c.get("candidateNo").asInt()));
        assertThat(order).as("candidateNo ASC").containsExactly(0, 1, 2);
        JsonNode first = candidates.get(0);
        Set<String> candidateNames = new HashSet<>();
        first.propertyNames().forEach(candidateNames::add);
        assertThat(candidateNames).containsExactlyInAnyOrder("choiceCandidateId", "candidateNo", "title", "summary",
                "originalText", "editedText", "reason", "evidenceText", "attributes", "editedAt", "createdAt");
        assertThat(first.get("choiceCandidateId").asString()).isEqualTo("101");
        assertThat(first.get("editedText").isNull()).as("no edit is null, not \"\"").isTrue();
        assertThat(first.get("evidenceText").isNull()).isTrue();
        assertThat(first.get("attributes").isObject()).as("raw JSON object, not a string").isTrue();
        assertThat(first.get("attributes").get("swatches").get(1).asString()).isEqualTo("#30302C");
        assertThat(candidates.get(1).get("editedText").asString()).isEmpty();
        assertThat(candidates.get(1).get("editedAt").asString()).isEqualTo("2026-11-23T05:00:00.123456Z");
    }

    @Test void itemWithoutBundleAndNonDesignAttributes() {
        var empty = json(ChoiceItemResponse.from(item(ChoiceItemKey.DIRECTION, null, null, null), List.of(), false));
        assertThat(empty.get("generationNo").isNull()).isTrue();
        assertThat(empty.get("candidates")).isEmpty();
        assertThat(empty.get("selectedCandidateId").isNull()).isTrue();
        assertThat(empty.get("text").asString()).isEmpty();
        assertThat(empty.get("pendingAiJobId").isNull()).isTrue();

        ChoiceItem brand = item(ChoiceItemKey.BRAND_STORY, 1, 12L, null);
        var b = List.of(candidate(brand, 1, 0, 11L, null), candidate(brand, 1, 1, 12L, null),
                candidate(brand, 1, 2, 13L, null));
        var node = json(ChoiceItemResponse.from(brand, b, false));
        assertThat(node.get("text").asString()).as("no edit → original").isEqualTo("원문 1");
        assertThat(node.get("candidates").get(0).get("attributes").isNull()).isTrue();
        assertThat(node.get("candidates").get(0).get("summary").asString()).isEqualTo("요약");
    }

    @Test void brokenStoredInvariantsFailInsteadOfShowingAPartialBundle() {
        ChoiceItem item = item(ChoiceItemKey.BRAND_VOICE, 2, 99L, null);
        var current = List.of(candidate(item, 2, 0, 1L, null), candidate(item, 2, 1, 2L, null), candidate(item, 2, 2, 3L, null));
        assertThatIllegalStateException().as("selected not in current bundle")
                .isThrownBy(() -> ChoiceItemResponse.from(item, current, false));
        ChoiceItem ok = item(ChoiceItemKey.BRAND_VOICE, 2, null, null);
        assertThatIllegalStateException().as("2 candidates")
                .isThrownBy(() -> ChoiceItemResponse.from(ok, current.subList(0, 2), false));
        var mixed = List.of(candidate(ok, 2, 0, 1L, null), candidate(ok, 1, 1, 2L, null), candidate(ok, 2, 2, 3L, null));
        assertThatIllegalStateException().as("earlier bundle mixed in")
                .isThrownBy(() -> ChoiceItemResponse.from(ok, mixed, false));
        assertThatIllegalStateException().as("candidates without a bundle")
                .isThrownBy(() -> ChoiceItemResponse.from(item(ChoiceItemKey.BRAND_VOICE, null, null, null), current, false));
    }

    @Test void resultEnvelopesAndReplayMeta() {
        var choice = ChoiceItemResponse.from(item(ChoiceItemKey.DIRECTION, null, null, null), List.of(), false);
        var result = json(ApiSuccess.of(ChoiceItemResult.withoutResults(choice)));
        assertThat(result.get("data").get("results")).isEmpty();
        assertThat(result.get("data").get("choiceItem").get("itemKey").asString()).isEqualTo("DIRECTION");
        assertThat(result.get("meta").get("replayed").asBoolean()).isFalse();
        assertThat(json(ApiSuccess.of(choice, true)).get("meta").get("replayed").asBoolean()).isTrue();
        assertThat(json(ApiSuccess.of(choice, false)).get("meta").get("replayed").asBoolean()).isFalse();
        assertThat(json(ApiSuccess.of(choice, true)).get("meta").get("requestId").asString()).startsWith("req_");

        var story = new StoryAnswerResponse("1", "ORIGIN", 0, null, null, false, null, null, null, false, false, "1",
                "2026-11-23T05:00:00.000000Z");
        var withoutRelease = json(new StoryAnswerResult(story, null));
        assertThat(withoutRelease.has("directionItem")).isTrue();
        assertThat(withoutRelease.get("directionItem").isNull()).isTrue();
        assertThat(json(new StoryAnswerResult(story, choice)).get("directionItem").get("itemKey").asString())
                .isEqualTo("DIRECTION");
    }
}
