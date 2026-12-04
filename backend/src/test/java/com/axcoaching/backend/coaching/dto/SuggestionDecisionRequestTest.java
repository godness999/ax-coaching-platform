package com.axcoaching.backend.coaching.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** W2-4-1: 라우트 없이 EP-RV-04 요청 본문을 운영 JSON 설정으로 읽고 검증한다(API B14.3·B14.4). */
class SuggestionDecisionRequestTest {
    private final JsonMapper mapper;

    /** 운영과 같은 엄격한 JSON 설정을 사용한다. */
    SuggestionDecisionRequestTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    /** PENDING·DEFERRED를 받고 version 0과 최대 BIGINT를 정밀도 손실 없이 보존한다. */
    @Test void acceptsPendingAndDeferredWithExactVersions() {
        assertThat(read("{\"expectedVersion\":\"0\",\"decision\":\"DEFERRED\"}").toCommand())
                .isEqualTo(new SuggestionDecisionCommand(0, SuggestionDecision.DEFERRED));
        assertThat(read("{\"decision\":\"PENDING\",\"expectedVersion\":\"9223372036854775807\"}").toCommand())
                .isEqualTo(new SuggestionDecisionCommand(Long.MAX_VALUE, SuggestionDecision.PENDING));
    }

    /** APPLIED와 그 밖의 문자열(소문자·공백·빈 문자열 포함)은 422 VALIDATION_FAILED다. */
    @ParameterizedTest
    @ValueSource(strings = {"APPLIED", "applied", "deferred", "Pending", " PENDING", "DEFERRED ", "", "UNKNOWN"})
    void rejectsDecisionsOtherThanPendingAndDeferred(String value) {
        assertValidation("{\"expectedVersion\":\"1\",\"decision\":\"" + value + "\"}", "decision");
    }

    /** decision을 생략하면 422 EMPTY_PATCH, 명시적 null은 422 VALIDATION_FAILED로 구분한다. */
    @Test void distinguishesOmittedDecisionFromExplicitNull() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> read("{\"expectedVersion\":\"1\"}").toCommand())
                .satisfies(e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.EMPTY_PATCH);
                    assertThat(e.fieldErrors()).isEmpty();
                });
        assertValidation("{\"expectedVersion\":\"1\",\"decision\":null}", "decision");
    }

    /** expectedVersion 누락·null은 422이고, decision이 생략돼도 EMPTY_PATCH보다 먼저 판정한다. */
    @ParameterizedTest
    @ValueSource(strings = {"{\"decision\":\"DEFERRED\"}", "{\"expectedVersion\":null,\"decision\":\"DEFERRED\"}",
            "{}", "{\"expectedVersion\":null}"})
    void rejectsMissingOrNullExpectedVersion(String json) {
        assertValidation(json, "expectedVersion");
    }

    /** expectedVersion과 decision 오류는 함께 모아 알린다. */
    @Test void collectsFieldErrorsTogether() {
        assertValidation("{\"decision\":\"APPLIED\"}", "expectedVersion", "decision");
        assertValidation("{\"expectedVersion\":null,\"decision\":null}", "expectedVersion", "decision");
    }

    /** 10진 문자열 형식 오류는 400이며 decision 오류(422)보다 먼저 판정한다. */
    @ParameterizedTest
    @CsvSource(value = {"'+1'", "-1", "01", "1.0", "''", "' 1'", "9223372036854775808"})
    void malformedVersionIsBadRequestEvenWithInvalidDecision(String version) {
        for (String decision : new String[] {"\"DEFERRED\"", "\"APPLIED\"", "null"}) {
            var request = read("{\"expectedVersion\":\"" + version + "\",\"decision\":" + decision + "}");
            assertThatExceptionOfType(ApiException.class).isThrownBy(request::toCommand).satisfies(e -> {
                assertThat(e.code()).isEqualTo(ErrorCode.INVALID_REQUEST);
                assertThat(e.fieldErrors()).isEmpty();
            });
        }
        var omitted = read("{\"expectedVersion\":\"" + version + "\"}");
        assertThatExceptionOfType(ApiException.class).isThrownBy(omitted::toCommand)
                .satisfies(e -> assertThat(e.code()).isEqualTo(ErrorCode.INVALID_REQUEST));
    }

    /** 숫자·불리언·객체·배열 JSON은 문자열로 바꾸지 않고 역직렬화 단계에서 거절한다(400). */
    @ParameterizedTest
    @ValueSource(strings = {"0", "1.0", "true", "{}", "[]"})
    void rejectsNonStringValues(String token) {
        assertInvalidJson("{\"expectedVersion\":" + token + ",\"decision\":\"DEFERRED\"}");
        assertInvalidJson("{\"expectedVersion\":\"1\",\"decision\":" + token + "}");
    }

    /** 계약 밖 필드(읽기 전용 값 포함)·중복 키·뒤따르는 토큰을 거절한다. */
    @ParameterizedTest
    @ValueSource(strings = {"appliedRevisionId", "decidedAt", "version", "sequenceNo", "expectedDocumentVersion", "body"})
    void rejectsUnlistedFields(String field) {
        assertInvalidJson("{\"expectedVersion\":\"1\",\"decision\":\"DEFERRED\",\"" + field + "\":null}");
    }

    @Test void rejectsDuplicateKeysAndTrailingTokens() {
        assertInvalidJson("{\"expectedVersion\":\"1\",\"expectedVersion\":\"1\",\"decision\":\"DEFERRED\"}");
        assertInvalidJson("{\"expectedVersion\":\"1\",\"decision\":\"DEFERRED\",\"decision\":\"DEFERRED\"}");
        assertInvalidJson("{\"expectedVersion\":\"1\",\"decision\":\"DEFERRED\"} {}");
    }

    /** 명령 자체도 APPLIED·음수 version을 만들 수 없다. */
    @Test void commandRefusesApplied() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SuggestionDecisionCommand(1, SuggestionDecision.APPLIED));
        assertThatIllegalArgumentException().isThrownBy(() -> new SuggestionDecisionCommand(1, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SuggestionDecisionCommand(-1, SuggestionDecision.PENDING));
    }

    private SuggestionDecisionRequest read(String json) {
        return mapper.readValue(json, SuggestionDecisionRequest.class);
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

    private void assertInvalidJson(String json) {
        assertThatThrownBy(() -> read(json)).isInstanceOf(JacksonException.class);
    }
}
