package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.onboarding.entity.OnboardingProgress;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

/** No Spring context or database: uses exactly the existing strict JSON customizer. */
class OnboardingDtoTest {
    private final JsonMapper mapper;

    OnboardingDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    private StoryAnswerPatchCommand story(String json, String key) {
        return mapper.readValue(json, StoryAnswerPatchRequest.class).toCommand(key);
    }

    private ProgressUpdateCommand progress(String json) {
        return mapper.readValue(json, ProgressUpdateRequest.class).toCommand();
    }

    private long version(String json) {
        return mapper.readValue(json, VersionRequest.class).toVersion();
    }

    private void rejected(Runnable action, ErrorCode code, String... fields) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo(code);
            if (fields.length > 0) assertThat(e.fieldErrors()).extracting(f -> f.field()).contains(fields);
        });
    }

    private String textBody(String field, String value) {
        return mapper.writeValueAsString(Map.of("expectedVersion", "0", field, value));
    }

    @Test void storyPreservesOmissionNullValueAndSkippedDrafts() {
        var command = story("{\"expectedVersion\":\"3\",\"skipped\":true}", "ORIGIN");
        assertThat(command.questionKey()).isEqualTo(StoryQuestionKey.ORIGIN);
        assertThat(command.expectedVersion()).isEqualTo(3);
        assertThat(command.answerText().present()).isFalse();
        assertThat(command.answerText().orExisting("원래 답")).isEqualTo("원래 답");
        assertThat(command.detailText().orExisting("추가 설명")).isEqualTo("추가 설명");
        assertThat(command.skipped().value()).isTrue();
        var cleared = story("{\"expectedVersion\":\"0\",\"answerText\":null,\"detailText\":null}", "ORIGIN");
        assertThat(cleared.answerText().present()).isTrue();
        assertThat(cleared.answerText().orExisting("원답")).isNull();
        assertThat(cleared.detailText().present()).isTrue();
        assertThat(cleared.skipped().present()).isFalse();
        assertThat(story(textBody("answerText", "짧음"), "ORIGIN").answerText().value()).isEqualTo("짧음");
        assertThat(story(textBody("detailText", "  원문\n "), "ORIGIN").detailText().value()).isEqualTo("  원문\n ");
    }

    @Test void blankNormalizationAndUtf16Boundaries() {
        for (String field : new String[]{"answerText", "detailText"}) {
            for (String blank : new String[]{"", " \t\n\u00a0\ufeff", " ".repeat(6_000)}) {
                var c = story(textBody(field, blank), "ORIGIN");
                assertThat(field.equals("answerText") ? c.answerText().value() : c.detailText().value()).isNull();
            }
            for (String accepted : new String[]{"가".repeat(5_000), "😀".repeat(2_500), "\u200b"}) {
                assertThatCode(() -> story(textBody(field, accepted), "ORIGIN")).doesNotThrowAnyException();
            }
            for (String bad : new String[]{"가".repeat(5_001), "😀".repeat(2_500) + "a"}) {
                rejected(() -> story(textBody(field, bad), "ORIGIN"), ErrorCode.VALIDATION_FAILED, field);
            }
            rejected(() -> story("{\"expectedVersion\":\"0\",\"" + field + "\":\"\\ud83d\"}", "ORIGIN"),
                    ErrorCode.VALIDATION_FAILED, field);
        }
    }

    @Test void monthlyGoalExactFormat() {
        for (String value : new String[]{"1", "999999", "", "   "}) {
            assertThatCode(() -> story(textBody("answerText", value), "MONTHLY_GOAL")).doesNotThrowAnyException();
        }
        for (String value : new String[]{"0", "01", "1000000", "-1", "+1", "1.0", "1e2", " 1", "1 ", "１２"}) {
            rejected(() -> story(textBody("answerText", value), "MONTHLY_GOAL"), ErrorCode.VALIDATION_FAILED, "answerText");
        }
        assertThat(story("{\"expectedVersion\":\"0\",\"answerText\":null}", "MONTHLY_GOAL").answerText().present()).isTrue();
    }

    @Test void questionCodesAndFollowupSubset() {
        for (var key : StoryQuestionKey.values()) assertThat(StoryQuestionCode.parse(key.name())).isEqualTo(key);
        for (String key : new String[]{"ORIGIN", "PRINCIPLE", "CUSTOMER"}) {
            assertThatCode(() -> StoryQuestionCode.parseFollowup(key)).doesNotThrowAnyException();
        }
        for (String key : new String[]{"IMPRESSION", "MONTHLY_GOAL"}) {
            rejected(() -> StoryQuestionCode.parseFollowup(key), ErrorCode.VALIDATION_FAILED, "questionKey");
        }
        for (String key : new String[]{null, "origin", " ORIGIN", "UNKNOWN", ""}) {
            rejected(() -> StoryQuestionCode.parse(key), ErrorCode.INVALID_REQUEST);
        }
    }

    @Test void requiredVersionCanonicalDecimalAndEmptyPatch() {
        assertThat(version("{\"expectedVersion\":\"0\"}")).isZero();
        assertThat(version("{\"expectedVersion\":\"9223372036854775807\"}")).isEqualTo(Long.MAX_VALUE);
        assertThat(story("{\"expectedVersion\":\"9223372036854775807\",\"skipped\":false}", "ORIGIN")
                .expectedVersion()).isEqualTo(Long.MAX_VALUE);
        for (String value : new String[]{"01", "-1", "+1", "1.0", "1e1", "", " 1", "9223372036854775808"}) {
            String body = mapper.writeValueAsString(Map.of("expectedVersion", value));
            rejected(() -> version(body), ErrorCode.INVALID_REQUEST);
            rejected(() -> story(body, "ORIGIN"), ErrorCode.INVALID_REQUEST);
        }
        for (String body : new String[]{"{}", "{\"expectedVersion\":null}"}) {
            rejected(() -> version(body), ErrorCode.VALIDATION_FAILED, "expectedVersion");
            rejected(() -> story(body, "ORIGIN"), ErrorCode.VALIDATION_FAILED, "expectedVersion");
        }
        rejected(() -> story("{\"expectedVersion\":\"0\"}", "ORIGIN"), ErrorCode.EMPTY_PATCH);
        rejected(() -> story("{\"expectedVersion\":\"0\",\"skipped\":null}", "ORIGIN"), ErrorCode.VALIDATION_FAILED, "skipped");
    }

    @Test void progressPartialUpdateAndNestedKeys() {
        var c = progress("{\"positions\":{\"START\":\"?q=2&pane=answer\"},\"brandIntroSeen\":true}");
        assertThat(c.lastQuestionPath().present()).isFalse();
        assertThat(c.positions()).containsExactlyEntriesOf(Map.of("START", "?q=2&pane=answer"));
        assertThat(c.brandIntroSeen().value()).isTrue();
        assertThatThrownBy(() -> c.positions().put("ABOUT", "?step=1")).isInstanceOf(UnsupportedOperationException.class);
        assertThat(progress("{\"positions\":{}}").positions()).isEmpty();
        assertThat(progress("{\"lastQuestionPath\":\"/questions/custom?unknown=2\"}").lastQuestionPath().value())
                .isEqualTo("/questions/custom?unknown=2");
        for (String key : new String[]{"ABOUT", "START", "BRAND", "DESIGN"}) {
            assertThat(progress(mapper.writeValueAsString(Map.of("positions", Map.of(key, "?"))))
                    .positions()).containsEntry(key, "?");
        }
    }

    @Test void progressPathLimitsAndForbiddenPaths() {
        String path300 = "/questions/" + "a".repeat(80) + "/" + "b".repeat(7) + "?" + "q".repeat(200);
        assertThat(path300).hasSize(300);
        assertThatCode(() -> progress(mapper.writeValueAsString(Map.of("lastQuestionPath", path300)))).doesNotThrowAnyException();
        for (String path : new String[]{path300.replace("bbbbbbb", "bbbbbbbb"), "/questions/" + "a".repeat(81),
                "/questions/a?" + "q".repeat(201), "/questions/a/b/c/d/e/f", "/questions/welcome", "/questions/welcome?q=1",
                "/questions", "/questions/", "/work", "https://host/questions/start", "/questions/start#x",
                "/questions/start?q=%20", "/questions/../start"}) {
            rejected(() -> progress(mapper.writeValueAsString(Map.of("lastQuestionPath", path))),
                    ErrorCode.VALIDATION_FAILED, "lastQuestionPath");
        }
        assertThatCode(() -> progress("{\"lastQuestionPath\":\"/questions/a/b/c/d/e\"}")).doesNotThrowAnyException();
        rejected(() -> progress("{}"), ErrorCode.VALIDATION_FAILED, "request");
        for (String json : new String[]{"{\"lastQuestionPath\":null}", "{\"positions\":null}",
                "{\"brandIntroSeen\":null}", "{\"brandIntroSeen\":false}"}) {
            rejected(() -> progress(json), ErrorCode.VALIDATION_FAILED);
        }
    }

    @Test void positionBoundariesAndNull() {
        assertThatCode(() -> progress(mapper.writeValueAsString(Map.of("positions", Map.of("START", "?" + "a".repeat(99))))))
                .doesNotThrowAnyException();
        for (String value : new String[]{"?" + "a".repeat(100), "q=1", "", " ?q=1"}) {
            rejected(() -> progress(mapper.writeValueAsString(Map.of("positions", Map.of("START", value)))),
                    ErrorCode.VALIDATION_FAILED, "positions.START");
        }
        rejected(() -> progress("{\"positions\":{\"START\":null}}"), ErrorCode.VALIDATION_FAILED, "positions.START");
    }

    @Test void strictStoryAndVersionJson() {
        for (String body : new String[]{"[]", "{\"expectedVersion\":1}", "{\"expectedVersion\":true}",
                "{\"expectedVersion\":\"0\",\"expectedVersion\":\"1\"}", "{\"version\":\"1\"}",
                "{\"createdAt\":null}", "{\"updatedAt\":null}", "{\"storyAnswerId\":\"1\"}",
                "{\"summaryCurrent\":true}", "{\"unknown\":1}", "{} {}"}) {
            assertThatThrownBy(() -> mapper.readValue(body, StoryAnswerPatchRequest.class)).as(body)
                    .isInstanceOf(RuntimeException.class).isNotInstanceOf(ApiException.class);
            assertThatThrownBy(() -> mapper.readValue(body, VersionRequest.class)).as(body)
                    .isInstanceOf(RuntimeException.class).isNotInstanceOf(ApiException.class);
        }
        for (String body : new String[]{"{\"answerText\":1}", "{\"detailText\":true}", "{\"skipped\":\"true\"}",
                "{\"skipped\":0}", "{\"answerText\":\"a\",\"answerText\":\"b\"}",
                "{\"summaryText\":null}", "{\"followupText\":null}", "{\"questionKey\":\"ORIGIN\"}"}) {
            assertThatThrownBy(() -> mapper.readValue(body, StoryAnswerPatchRequest.class)).as(body)
                    .isInstanceOf(RuntimeException.class).isNotInstanceOf(ApiException.class);
        }
        assertThatThrownBy(() -> mapper.readValue("{\"answerText\":null}", VersionRequest.class)).isInstanceOf(RuntimeException.class);
    }

    @Test void strictProgressJsonIncludingNestedKeys() {
        for (String body : new String[]{"{\"positions\":{\"PRODUCTS\":\"?q=1\"}}", "{\"positions\":{\"start\":\"?q=1\"}}",
                "{\"positions\":{\"START\":\"?q=1\",\"START\":\"?q=2\"}}", "{\"positions\":{\"START\":1}}",
                "{\"brandIntroSeen\":\"true\"}", "{\"brandIntroSeen\":1}", "{\"lastQuestionPath\":1}",
                "{\"positions\":[]}", "{\"expectedVersion\":\"0\"}", "{\"positionUpdatedAt\":null}", "{\"mode\":\"questions\"}"}) {
            assertThatThrownBy(() -> mapper.readValue(body, ProgressUpdateRequest.class)).as(body)
                    .isInstanceOf(RuntimeException.class).isNotInstanceOf(ApiException.class);
        }
    }

    @Test void responseShapeIncludesNullsAndCanonicalStrings() throws Exception {
        var ctor = StoryAnswer.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        var answer = ctor.newInstance();
        ReflectionTestUtils.setField(answer, "storyAnswerId", Long.MAX_VALUE);
        ReflectionTestUtils.setField(answer, "questionKey", StoryQuestionKey.ORIGIN);
        ReflectionTestUtils.setField(answer, "sortOrder", 0);
        ReflectionTestUtils.setField(answer, "version", Long.MAX_VALUE);
        ReflectionTestUtils.setField(answer, "answerText", "  원답\n");
        ReflectionTestUtils.setField(answer, "skipped", true);
        ReflectionTestUtils.setField(answer, "updatedAt", Instant.parse("2026-11-23T01:02:03.123456789Z"));
        var json = mapper.readTree(mapper.writeValueAsString(StoryAnswerResponse.from(answer, true, false)));
        assertThat(json.propertyNames()).containsExactly("storyAnswerId", "questionKey", "sortOrder", "answerText", "detailText",
                "skipped", "summaryText", "summarizedAt", "followupText", "valid", "summaryCurrent", "version", "updatedAt");
        assertThat(json.get("storyAnswerId").asString()).isEqualTo("9223372036854775807");
        assertThat(json.get("version").asString()).isEqualTo("9223372036854775807");
        assertThat(json.get("sortOrder").isIntegralNumber()).isTrue();
        assertThat(json.get("answerText").asString()).isEqualTo("  원답\n");
        assertThat(json.get("valid").asBoolean()).isTrue();
        assertThat(json.get("summaryCurrent").asBoolean()).isFalse();
        assertThat(json.get("summarizedAt").isNull()).isTrue();
        assertThat(json.get("detailText").isNull()).isTrue();
        assertThat(json.get("updatedAt").asString()).isEqualTo("2026-11-23T01:02:03.123456Z");

        var pc = OnboardingProgress.class.getDeclaredConstructor();
        pc.setAccessible(true);
        var root = pc.newInstance();
        var response = OnboardingProgressResponse.from(root);
        var p = mapper.readTree(mapper.writeValueAsString(response));
        assertThat(p.propertyNames()).containsExactly("lastQuestionPath", "positions", "brandIntroSeen", "positionUpdatedAt");
        assertThat(p.get("positions").propertyNames()).containsExactly("ABOUT", "START", "BRAND", "DESIGN");
        for (String key : new String[]{"ABOUT", "START", "BRAND", "DESIGN"}) assertThat(p.get("positions").get(key).isNull()).isTrue();
        assertThat(p.get("positionUpdatedAt").isNull()).isTrue();
        var wrapped = mapper.readTree(mapper.writeValueAsString(ApiSuccess.of(response)));
        assertThat(wrapped.get("data")).isEqualTo(p);
        assertThat(wrapped.get("meta").get("replayed").asBoolean()).isFalse();
    }
}
