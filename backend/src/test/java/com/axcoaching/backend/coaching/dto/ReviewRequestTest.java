package com.axcoaching.backend.coaching.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

/** 라우트 없이 EP-RV-01의 운영 JSON 설정과 요청 본문 검증을 확인한다. */
class ReviewRequestTest {
    private final JsonMapper mapper;

    /** 운영과 같은 엄격한 JSON 설정을 사용한다. */
    ReviewRequestTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    /** 필드 순서와 공백에 관계없이 문자열을 읽고 0 version과 최대 BIGINT ID를 보존한다. */
    @Test void acceptsDecimalStringsWithoutPrecisionLoss() {
        var request = read("""
                { "contentRevisionId": "9223372036854775807", "expectedVersion": "0" }
                """);

        assertThat(request).isEqualTo(new ReviewRequest("0", "9223372036854775807"));
        assertThat(request.validate()).isEqualTo(new ReviewRequest.Validated(0, Long.MAX_VALUE));
        assertThat(read("""
                {"expectedVersion":"9223372036854775807","contentRevisionId":"1"}
                """).validate()).isEqualTo(new ReviewRequest.Validated(Long.MAX_VALUE, 1));
    }

    /** 필수 필드가 모두 누락되거나 null이면 두 필드를 함께 알린다. */
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"expectedVersion\":null,\"contentRevisionId\":null}"})
    void reportsBothRequiredFields(String json) {
        assertMissing(json, "expectedVersion", "contentRevisionId");
    }

    /** 한 필드만 비어 있으면 해당 필드만 오류로 알린다. */
    @Test void reportsOnlyTheMissingOrNullField() {
        assertMissing("{\"contentRevisionId\":\"1\"}", "expectedVersion");
        assertMissing("{\"expectedVersion\":null,\"contentRevisionId\":\"1\"}", "expectedVersion");
        assertMissing("{\"expectedVersion\":\"0\"}", "contentRevisionId");
        assertMissing("{\"expectedVersion\":\"0\",\"contentRevisionId\":null}", "contentRevisionId");
    }

    /** 10진 형식·범위는 W1과 같고 필수 값 오류와 섞이면 형식 오류를 우선한다. */
    @ParameterizedTest
    @CsvSource(value = {
            "'+1',1", "-1,1", "01,1", "1.0,1", "'',1", "' 1',1", "9223372036854775808,1",
            "0,0", "0,+1", "0,-1", "0,01", "0,9223372036854775808", ",01", "01,"
    })
    void rejectsMalformedOrOutOfRangeDecimals(String version, String revisionId) {
        var request = read(mapper.writeValueAsString(new ReviewRequest(version, revisionId)));

        assertThatExceptionOfType(ApiException.class).isThrownBy(request::validate)
                .satisfies(e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.INVALID_REQUEST);
                    assertThat(e.fieldErrors()).isEmpty();
                });
    }

    /** 각 필드의 숫자형·불리언 JSON을 문자열로 바꾸지 않고 역직렬화에서 거절한다. */
    @ParameterizedTest
    @ValueSource(strings = {"0", "1.0", "true"})
    void rejectsNonStringScalars(String token) {
        assertInvalidJson("{\"expectedVersion\":" + token + ",\"contentRevisionId\":\"1\"}");
        assertInvalidJson("{\"expectedVersion\":\"0\",\"contentRevisionId\":" + token + "}");
    }

    /** 본문·추가 지시·제공자 등 계약 외 필드를 거절한다. */
    @ParameterizedTest
    @ValueSource(strings = {"title", "body", "additionalInstruction", "expectedDocumentVersion", "provider", "modelName"})
    void rejectsUnlistedFields(String field) {
        assertInvalidJson("{\"expectedVersion\":\"0\",\"contentRevisionId\":\"1\",\"" + field + "\":null}");
    }

    /** 같은 값의 중복 키와 유효한 요청 뒤에 붙은 다른 JSON 토큰도 거절한다. */
    @Test void rejectsDuplicateKeysAndTrailingTokens() {
        assertInvalidJson("{\"expectedVersion\":\"0\",\"expectedVersion\":\"0\",\"contentRevisionId\":\"1\"}");
        assertInvalidJson("{\"expectedVersion\":\"0\",\"contentRevisionId\":\"1\",\"contentRevisionId\":\"1\"}");
        assertInvalidJson("{\"expectedVersion\":\"0\",\"contentRevisionId\":\"1\"} {}");
    }

    /** 운영 설정에서 검토 요청 본문을 역직렬화한다. */
    private ReviewRequest read(String json) {
        return mapper.readValue(json, ReviewRequest.class);
    }

    /** 422 본문 오류에 필수 필드가 계약 순서와 공통 코드로 들어가는지 확인한다. */
    private void assertMissing(String json, String... fields) {
        var request = read(json);
        assertThatExceptionOfType(ApiException.class).isThrownBy(request::validate)
                .satisfies(e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(e.fieldErrors()).extracting(ApiError.FieldError::field).containsExactly(fields);
                    assertThat(e.fieldErrors()).extracting(ApiError.FieldError::code).containsOnly("VALIDATION_FAILED");
                });
    }

    /** 공통 매퍼가 검증 전에 잘못된 JSON 요청을 거절하는지 확인한다. */
    private void assertInvalidJson(String json) {
        assertThatThrownBy(() -> read(json)).isInstanceOf(JacksonException.class);
    }
}
