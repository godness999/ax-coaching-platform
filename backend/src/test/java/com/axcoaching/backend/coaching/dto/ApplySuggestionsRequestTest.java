package com.axcoaching.backend.coaching.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** W2-4-1: 라우트 없이 EP-RV-05 요청 본문을 운영 JSON 설정으로 읽고 검증한다(API B14.3·B14.4). */
class ApplySuggestionsRequestTest {
    private final JsonMapper mapper;

    /** 운영과 같은 엄격한 JSON 설정을 사용한다. */
    ApplySuggestionsRequestTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    /** 제안 1·2·3개를 받아 요청 순서 그대로 보존하고 큰 ID·version도 정밀도 손실이 없다. */
    @Test void acceptsOneToThreeSuggestionsInRequestOrder() {
        assertThat(read(body("0", item("1", "0"))).toCommand()).isEqualTo(command(0, 1, 0));
        assertThat(read(body("5", item("9", "2"), item("4", "0"))).toCommand()).isEqualTo(command(5, 9, 2, 4, 0));
        assertThat(read(body("7", item("3", "1"), item("2", "1"), item("9223372036854775807", "9223372036854775807")))
                .toCommand())
                .isEqualTo(command(7, 3, 1, 2, 1, Long.MAX_VALUE, Long.MAX_VALUE));
        assertThat(read("{\"suggestions\":[{\"expectedVersion\":\"0\",\"contentReviewSuggestionId\":\"1\"}],"
                + "\"expectedDocumentVersion\":\"9223372036854775807\"}").toCommand().expectedDocumentVersion())
                .isEqualTo(Long.MAX_VALUE);
    }

    /** 0개와 4개 이상은 422이며 field는 suggestions다. 3개 경계는 위에서 통과한다. */
    @Test void rejectsSuggestionCountOutsideOneToThree() {
        assertValidation("{\"expectedDocumentVersion\":\"1\",\"suggestions\":[]}", "suggestions");
        assertValidation(body("1", item("1", "0"), item("2", "0"), item("3", "0"), item("4", "0")), "suggestions");
        String many = IntStream.rangeClosed(1, 50).mapToObj(i -> item(String.valueOf(i), "0"))
                .collect(Collectors.joining(","));
        assertValidation("{\"expectedDocumentVersion\":\"1\",\"suggestions\":[" + many + "]}", "suggestions");
    }

    /** 같은 제안 ID를 두 번 보내면 version이 달라도 422다(요청 순서·간격 무관). */
    @Test void rejectsDuplicateSuggestionIds() {
        assertValidation(body("1", item("2", "0"), item("2", "0")), "suggestions");
        assertValidation(body("1", item("2", "0"), item("2", "5")), "suggestions");
        assertValidation(body("1", item("2", "0"), item("3", "0"), item("2", "0")), "suggestions");
    }

    /** suggestions가 없거나 null이거나 expectedDocumentVersion이 없으면 모두 모아 422로 알린다. */
    @Test void rejectsMissingOrNullTopLevelFields() {
        assertValidation("{}", "expectedDocumentVersion", "suggestions");
        assertValidation("{\"expectedDocumentVersion\":null,\"suggestions\":null}", "expectedDocumentVersion", "suggestions");
        assertValidation("{\"suggestions\":[" + item("1", "0") + "]}", "expectedDocumentVersion");
        assertValidation("{\"expectedDocumentVersion\":\"1\"}", "suggestions");
        assertValidation("{\"expectedDocumentVersion\":\"1\",\"suggestions\":null}", "suggestions");
    }

    /** 항목 안의 누락·null과 null 항목은 위치를 담아 422로 알린다. */
    @Test void reportsItemFieldsWithTheirPosition() {
        assertValidation(body("1", "{}"),
                "suggestions[0].contentReviewSuggestionId", "suggestions[0].expectedVersion");
        assertValidation(body("1", item("1", "0"), "{\"contentReviewSuggestionId\":\"2\"}"),
                "suggestions[1].expectedVersion");
        assertValidation(body("1", "{\"contentReviewSuggestionId\":null,\"expectedVersion\":\"0\"}"),
                "suggestions[0].contentReviewSuggestionId");
        assertValidation(body("1", "null"), "suggestions[0]");
    }

    /** 위 오류와 개수·중복 오류가 겹쳐도 모두 한 번에 알린다. */
    @Test void collectsErrorsTogether() {
        assertValidation("{\"suggestions\":[" + item("2", "0") + "," + item("2", "0") + ",{}]}",
                "expectedDocumentVersion", "suggestions[2].contentReviewSuggestionId", "suggestions[2].expectedVersion",
                "suggestions");
        assertValidation("{\"suggestions\":[]}", "expectedDocumentVersion", "suggestions");
    }

    /** 10진 문자열 형식·범위 오류(0 ID 포함)는 400이며 어떤 422 오류보다 먼저 판정한다. */
    @ParameterizedTest
    @ValueSource(strings = {"+1", "-1", "01", "1.0", "", " 1", "9223372036854775808"})
    void malformedDecimalsAreBadRequestBeforeValidation(String bad) {
        assertBadRequest(body(bad, item("1", "0")));
        assertBadRequest(body("1", item(bad, "0")));
        assertBadRequest(body("1", item("1", bad)));
        // 형식 오류는 누락·개수·중복 오류가 함께 있어도 우선한다.
        assertBadRequest("{\"suggestions\":[" + item("2", "0") + "," + item("2", "0") + "," + item("3", bad) + ",{}]}");
        assertBadRequest("{\"expectedDocumentVersion\":\"" + bad + "\",\"suggestions\":[]}");
        assertBadRequest(body("1", item("1", "0"), item("2", "0"), item("3", "0"), item(bad, "0")));
    }

    /** 제안 ID 0은 형식 오류(400), version 0은 정상이다. */
    @Test void suggestionIdZeroIsMalformedButVersionZeroIsValid() {
        assertBadRequest(body("0", item("0", "0")));
        assertThat(read(body("0", item("1", "0"))).toCommand().suggestions().get(0).expectedVersion()).isZero();
    }

    /** 숫자·불리언·객체 JSON을 ID·version 문자열로 바꾸지 않고, 배열이 아닌 suggestions도 거절한다(400). */
    @ParameterizedTest
    @ValueSource(strings = {"1", "1.0", "true", "{}", "[]"})
    void rejectsWrongJsonTypes(String token) {
        assertInvalidJson("{\"expectedDocumentVersion\":" + token + ",\"suggestions\":[" + item("1", "0") + "]}");
        assertInvalidJson(body("1", "{\"contentReviewSuggestionId\":" + token + ",\"expectedVersion\":\"0\"}"));
        assertInvalidJson(body("1", "{\"contentReviewSuggestionId\":\"1\",\"expectedVersion\":" + token + "}"));
        if (!token.equals("[]")) { // 빈 배열은 형식상 배열이라 개수 검증(422)의 몫이다.
            assertInvalidJson("{\"expectedDocumentVersion\":\"1\",\"suggestions\":" + token + "}");
        }
        assertInvalidJson("{\"expectedDocumentVersion\":\"1\",\"suggestions\":\"1\"}");
        assertInvalidJson("{\"expectedDocumentVersion\":\"1\",\"suggestions\":" + item("1", "0") + "}");
    }

    /** 최상위·항목 안의 계약 밖 필드와 중복 키·뒤따르는 토큰을 거절한다(Idempotency 본문 필드 포함). */
    @ParameterizedTest
    @ValueSource(strings = {"expectedVersion", "idempotencyKey", "decision", "contentRevisionId", "body", "title"})
    void rejectsUnlistedFields(String field) {
        assertInvalidJson("{\"expectedDocumentVersion\":\"1\",\"suggestions\":[" + item("1", "0") + "],\"" + field
                + "\":null}");
        assertInvalidJson(body("1", "{\"contentReviewSuggestionId\":\"1\",\"expectedVersion\":\"0\",\"" + field
                + "\":null}"));
    }

    @Test void rejectsDuplicateKeysAndTrailingTokens() {
        assertInvalidJson("{\"expectedDocumentVersion\":\"1\",\"expectedDocumentVersion\":\"1\",\"suggestions\":["
                + item("1", "0") + "]}");
        assertInvalidJson("{\"expectedDocumentVersion\":\"1\",\"suggestions\":[" + item("1", "0")
                + "],\"suggestions\":[" + item("1", "0") + "]}");
        assertInvalidJson(body("1", "{\"contentReviewSuggestionId\":\"1\",\"contentReviewSuggestionId\":\"1\","
                + "\"expectedVersion\":\"0\"}"));
        assertInvalidJson(body("1", item("1", "0")) + " {}");
    }

    /** 명령 자체도 개수·중복·음수 값을 만들 수 없고 목록은 바꿀 수 없다. */
    @Test void commandRefusesInvalidState() {
        var one = new ApplySuggestionsCommand.Item(1, 0);
        assertThatIllegalArgumentException().isThrownBy(() -> new ApplySuggestionsCommand(1, List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new ApplySuggestionsCommand(1, List.of(one, one)));
        assertThatIllegalArgumentException().isThrownBy(() -> new ApplySuggestionsCommand(1, List.of(
                one, new ApplySuggestionsCommand.Item(2, 0), new ApplySuggestionsCommand.Item(3, 0),
                new ApplySuggestionsCommand.Item(4, 0))));
        assertThatIllegalArgumentException().isThrownBy(() -> new ApplySuggestionsCommand(-1, List.of(one)));
        assertThatIllegalArgumentException().isThrownBy(() -> new ApplySuggestionsCommand.Item(0, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new ApplySuggestionsCommand.Item(1, -1));
        assertThatThrownBy(() -> new ApplySuggestionsCommand(1, List.of(one)).suggestions().add(one))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static String item(String id, String version) {
        return "{\"contentReviewSuggestionId\":\"" + id + "\",\"expectedVersion\":\"" + version + "\"}";
    }

    private static String body(String documentVersion, String... items) {
        return "{\"expectedDocumentVersion\":\"" + documentVersion + "\",\"suggestions\":[" + String.join(",", items)
                + "]}";
    }

    private static ApplySuggestionsCommand command(long documentVersion, long... idAndVersionPairs) {
        var items = IntStream.range(0, idAndVersionPairs.length / 2)
                .mapToObj(i -> new ApplySuggestionsCommand.Item(idAndVersionPairs[2 * i], idAndVersionPairs[2 * i + 1]))
                .toList();
        return new ApplySuggestionsCommand(documentVersion, items);
    }

    private ApplySuggestionsRequest read(String json) {
        return mapper.readValue(json, ApplySuggestionsRequest.class);
    }

    /** 422 VALIDATION_FAILED와 오류 필드(순서 포함)를 확인한다. */
    private void assertValidation(String json, String... fields) {
        var request = read(json);
        assertThatExceptionOfType(ApiException.class).isThrownBy(request::toCommand).satisfies(e -> {
            assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
            assertThat(e.fieldErrors()).extracting(ApiError.FieldError::field).containsExactly(fields);
            assertThat(e.fieldErrors()).extracting(ApiError.FieldError::code).containsOnly("VALIDATION_FAILED");
        });
    }

    /** 400 INVALID_REQUEST(필드 오류 없음)를 확인한다. */
    private void assertBadRequest(String json) {
        var request = read(json);
        assertThatExceptionOfType(ApiException.class).isThrownBy(request::toCommand).satisfies(e -> {
            assertThat(e.code()).isEqualTo(ErrorCode.INVALID_REQUEST);
            assertThat(e.fieldErrors()).isEmpty();
        });
    }

    private void assertInvalidJson(String json) {
        assertThatThrownBy(() -> read(json)).isInstanceOf(JacksonException.class);
    }
}
