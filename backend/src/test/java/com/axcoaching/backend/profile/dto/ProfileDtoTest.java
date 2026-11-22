package com.axcoaching.backend.profile.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.entity.CreatorProfileContent;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

/** DB-free: JSON binding, stateless rules and response shape. Row/version/no-op rules are the service's. */
class ProfileDtoTest {
    private static final CreatorProfileContent CURRENT = new CreatorProfileContent("유기", "칠보", "팔찌", "순동",
            "유기공방", 12, "경기도 안성시", "C", "@yugi", "경력", "소개");
    private final JsonMapper mapper;

    ProfileDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    private ProfilePatchCommand command(String json) {
        return mapper.readValue(json, ProfilePatchRequest.class).toCommand();
    }

    private ApiException rejected(String json) {
        var thrown = catchThrowable(() -> command(json));
        assertThat(thrown).as(json).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    private void assertFieldError(String json, String field) {
        var error = rejected(json);
        assertThat(error.code()).as(json).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).as(json).extracting(e -> e.field()).containsExactly(field);
        assertThat(error.fieldErrors().get(0).code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test void omittedKeepsNullClearsValueReplaces() {
        var merged = command("""
                {"expectedVersion":"3","creatorName":null,"workField":"금속","activityYears":null}""")
                .mergeInto(CURRENT);
        assertThat(merged).isEqualTo(new CreatorProfileContent(null, "금속", "팔찌", "순동", "유기공방", null,
                "경기도 안성시", "C", "@yugi", "경력", "소개"));
        assertThat(command("{\"expectedVersion\":\"0\",\"region\":\"x\"}").expectedVersion()).isZero();
        assertThat(command("{\"expectedVersion\":\"9223372036854775807\",\"region\":\"x\"}").expectedVersion())
                .isEqualTo(Long.MAX_VALUE);
    }

    @Test void temporarySaveAllowsMissingRequiredStageValues() {
        var merged = command("{\"expectedVersion\":\"1\",\"creatorName\":null,\"workField\":null}")
                .mergeInto(CURRENT);
        assertThat(merged.creatorName()).isNull();
        assertThat(merged.workField()).isNull();
    }

    @Test void blankBecomesNullButOtherWhitespaceIsKept() {
        var merged = command("""
                {"expectedVersion":"1","creatorName":"   ","workField":"\\u00a0\\t","introduction":"\\n",
                 "regionCode":"","region":"  안성 ","representativeWorks":"\\n팔찌\\n"}""").mergeInto(CURRENT);
        assertThat(merged.creatorName()).isNull();
        assertThat(merged.workField()).isNull();
        assertThat(merged.introduction()).isNull();
        assertThat(merged.regionCode()).isNull();
        assertThat(merged.region()).isEqualTo("  안성 ");
        assertThat(merged.representativeWorks()).isEqualTo("\n팔찌\n");
        // Blank long input normalizes to null before the length check.
        assertThat(command("{\"expectedVersion\":\"1\",\"creatorName\":\"" + " ".repeat(500) + "\"}")
                .creatorName().value()).isNull();
    }

    @Test void varcharLimitsInUtf16Units() {
        String[][] limits = {{"creatorName", "100"}, {"workField", "200"}, {"workshopName", "150"},
                {"region", "150"}, {"referenceLink", "500"}};
        for (String[] limit : limits) {
            int max = Integer.parseInt(limit[1]);
            assertThatCode(() -> command(body(limit[0], "가".repeat(max)))).doesNotThrowAnyException();
            assertFieldError(body(limit[0], "가".repeat(max + 1)), limit[0]);
        }
        // A surrogate pair counts as two units.
        assertThatCode(() -> command(body("creatorName", "😀".repeat(50)))).doesNotThrowAnyException();
        assertFieldError(body("creatorName", "😀".repeat(50) + "a"), "creatorName");
    }

    @Test void textLimitsFiveThousandUnits() {
        for (String field : new String[]{"representativeWorks", "productionMethod", "careerDescription", "introduction"}) {
            assertThatCode(() -> command(body(field, "가".repeat(5_000)))).doesNotThrowAnyException();
            assertThatCode(() -> command(body(field, "😀".repeat(2_500)))).doesNotThrowAnyException();
            assertFieldError(body(field, "가".repeat(5_001)), field);
            assertFieldError(body(field, "😀".repeat(2_500) + "a"), field);
        }
    }

    @Test void activityYearsAndRegionCodeRanges() {
        for (String ok : new String[]{"1", "99", "null"}) {
            assertThatCode(() -> command("{\"expectedVersion\":\"1\",\"activityYears\":" + ok + "}")).doesNotThrowAnyException();
        }
        for (String bad : new String[]{"0", "100", "-1"}) {
            assertFieldError("{\"expectedVersion\":\"1\",\"activityYears\":" + bad + "}", "activityYears");
        }
        for (String ok : new String[]{"A", "Q"}) {
            assertThat(command(body("regionCode", ok)).regionCode().value()).isEqualTo(ok);
        }
        for (String bad : new String[]{"R", "Z", "a", "AB", " A", "1", "가"}) {
            assertFieldError(body("regionCode", bad), "regionCode");
        }
    }

    @Test void expectedVersionRequiredAndDecimalString() {
        assertFieldError("{\"creatorName\":\"유기\"}", "expectedVersion");
        assertFieldError("{\"expectedVersion\":null,\"creatorName\":\"유기\"}", "expectedVersion");
        for (String bad : new String[]{"\"01\"", "\"-1\"", "\"1.0\"", "\"\"", "\"9223372036854775808\""}) {
            assertThat(rejected("{\"expectedVersion\":" + bad + ",\"creatorName\":\"유기\"}").code())
                    .as(bad).isEqualTo(ErrorCode.INVALID_REQUEST);
        }
    }

    @Test void emptyPatchAndCollectedFieldErrors() {
        assertThat(rejected("{\"expectedVersion\":\"1\"}").code()).isEqualTo(ErrorCode.EMPTY_PATCH);
        assertThatCode(() -> command("{\"expectedVersion\":\"1\",\"introduction\":null}"))
                .as("explicit null is a change, not an empty patch").doesNotThrowAnyException();
        var error = rejected("{\"activityYears\":0,\"regionCode\":\"z\"}");
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).extracting(e -> e.field())
                .containsExactly("expectedVersion", "activityYears", "regionCode");
        assertThat(rejected("{}").code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test void unpairedSurrogateIsRejected() {
        assertFieldError(body("introduction", "\\ud83d"), "introduction");
        assertFieldError(body("creatorName", "\\ude00a"), "creatorName");
    }

    @Test void parsingRejectsReadOnlyUnknownDuplicateAndWrongTypes() {
        for (String json : new String[]{
                "{\"expectedVersion\":\"1\",\"version\":\"1\"}",
                "{\"expectedVersion\":\"1\",\"creatorProfileId\":\"1\"}",
                "{\"expectedVersion\":\"1\",\"createdAt\":null}",
                "{\"expectedVersion\":\"1\",\"updatedAt\":\"2026-11-23T00:00:00.000000Z\"}",
                "{\"expectedVersion\":\"1\",\"artistName\":\"유기\"}",
                "{\"expectedVersion\":\"1\",\"creatorName\":\"a\",\"creatorName\":\"b\"}",
                "{\"expectedVersion\":1,\"creatorName\":\"a\"}",
                "{\"expectedVersion\":\"1\",\"creatorName\":1}",
                "{\"expectedVersion\":\"1\",\"creatorName\":true}",
                "{\"expectedVersion\":\"1\",\"creatorName\":[\"a\"]}",
                "{\"expectedVersion\":\"1\",\"activityYears\":\"3\"}",
                "{\"expectedVersion\":\"1\",\"activityYears\":2.5}",
                "{\"expectedVersion\":\"1\",\"activityYears\":1e1}",
                "{\"expectedVersion\":\"1\",\"activityYears\":true}",
                "{\"expectedVersion\":\"1\",\"activityYears\":3000000000}",
                "{\"expectedVersion\":\"1\"} {}", "[]"}) {
            assertThatThrownBy(() -> mapper.readValue(json, ProfilePatchRequest.class)).as(json)
                    .isInstanceOf(RuntimeException.class).isNotInstanceOf(ApiException.class);
        }
    }

    @Test void responseSerializesContractTypes() throws Exception {
        var constructor = CreatorProfile.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        CreatorProfile profile = constructor.newInstance();
        ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
        ReflectionTestUtils.setField(profile, "version", 9_223_372_036_854_775_807L);
        ReflectionTestUtils.setField(profile, "createdAt", Instant.parse("2026-11-23T00:00:00Z"));
        profile.changeContent(new CreatorProfileContent(" 유기 ", null, null, null, null, 30, null, "C",
                null, null, null), Instant.parse("2026-11-23T01:02:03.123456Z"));

        var json = mapper.readTree(mapper.writeValueAsString(CreatorProfileResponse.from(profile)));
        assertThat(json.propertyNames()).containsExactly("creatorProfileId", "creatorName", "workField",
                "representativeWorks", "productionMethod", "workshopName", "activityYears", "region",
                "regionCode", "referenceLink", "careerDescription", "introduction", "version", "createdAt",
                "updatedAt");
        assertThat(json.get("creatorProfileId").isString()).isTrue();
        assertThat(json.get("creatorProfileId").asString()).isEqualTo("1");
        assertThat(json.get("version").asString()).isEqualTo("9223372036854775807");
        assertThat(json.get("activityYears").isIntegralNumber()).isTrue();
        assertThat(json.get("creatorName").asString()).isEqualTo(" 유기 ");
        assertThat(json.get("workField").isNull()).isTrue();
        assertThat(json.get("introduction").isNull()).isTrue();
        assertThat(json.get("createdAt").asString()).isEqualTo("2026-11-23T00:00:00.000000Z");
        assertThat(json.get("updatedAt").asString()).isEqualTo("2026-11-23T01:02:03.123456Z");
    }

    private static String body(String field, String value) {
        return "{\"expectedVersion\":\"1\",\"" + field + "\":\"" + value + "\"}";
    }
}
