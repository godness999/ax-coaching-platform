package com.axcoaching.backend.global;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-4-2A: 전역 오류 처리기를 통한 실제 HTTP 응답의 {@code error.details} 타입을 확인한다. 값만 비교하지 않고 JSON 노드 종류
 * (문자열·null·배열)를 직접 본다. 테스트 소스 안의 고정 컨트롤러만 쓰며 제품에는 라우트를 등록하지 않는다. 기존 문자열·null
 * details, 429 {@code Retry-After}, details 없는 오류가 변하지 않았음과 새 배열 details의 전체 envelope를 함께 검증한다.
 */
class ApiErrorDetailsHttpTest {
    private static final Map<String, Supplier<ApiException>> CASES = new LinkedHashMap<>();

    static {
        CASES.put("conflict", () -> new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), orderedStrings(
                "resourceType", "CONTENT_REVIEW_SUGGESTION", "resourceId", "9007199254740993",
                "currentVersion", "9223372036854775807")));
        CASES.put("product-changed", () -> {
            Map<String, String> details = new LinkedHashMap<>();
            details.put("documentProductId", "12");
            details.put("workProductId", null);
            return new ApiException(ErrorCode.WORK_PRODUCT_CHANGED, List.of(), details);
        });
        CASES.put("rate", () -> new ApiException(ErrorCode.AI_RATE_LIMITED, List.of(), Map.of("retryAfterSeconds", "7")));
        CASES.put("rate-zero", () -> new ApiException(ErrorCode.AI_RATE_LIMITED, List.of(), Map.of("retryAfterSeconds", "0")));
        CASES.put("rate-text", () -> new ApiException(ErrorCode.AI_RATE_LIMITED, List.of(), Map.of("retryAfterSeconds", "abc")));
        CASES.put("rate-none", () -> new ApiException(ErrorCode.AI_RATE_LIMITED));
        CASES.put("rate-array", () -> new ApiException(ErrorCode.AI_RATE_LIMITED, List.of(),
                Map.of("retryAfterSeconds", List.of("7"))));
        CASES.put("not-rate", () -> new ApiException(ErrorCode.VERSION_CONFLICT, List.of(),
                Map.of("retryAfterSeconds", "7")));
        CASES.put("already", () -> new ApiException(ErrorCode.SUGGESTION_ALREADY_APPLIED, List.of(), orderedMixed(
                "suggestionIds", List.of("12", "13"), "appliedRevisionIds", List.of("8"))));
        CASES.put("already-single", () -> new ApiException(ErrorCode.SUGGESTION_ALREADY_APPLIED, List.of(), orderedMixed(
                "suggestionIds", List.of("12"), "appliedRevisionIds", List.of("8"))));
        CASES.put("already-plain", () -> new ApiException(ErrorCode.SUGGESTION_ALREADY_APPLIED));
        CASES.put("mixed", () -> {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("resourceType", "CONTENT_REVIEW_SUGGESTION");
            details.put("suggestionIds", List.of("12", "13"));
            details.put("workProductId", null);
            details.put("appliedRevisionIds", List.of("8"));
            return new ApiException(ErrorCode.SUGGESTION_ALREADY_APPLIED, List.of(), details);
        });
        CASES.put("fields", () -> new ApiException(ErrorCode.VALIDATION_FAILED,
                List.of(new ApiError.FieldError("suggestions", "VALIDATION_FAILED", "개수를 확인해 주세요.")),
                orderedMixed("hint", "x", "ids", List.of("1"))));
        CASES.put("empty-patch", () -> new ApiException(ErrorCode.EMPTY_PATCH));
        CASES.put("range", () -> new ApiException(ErrorCode.SUGGESTION_RANGE_INVALID));
        CASES.put("source", () -> new ApiException(ErrorCode.REVIEW_SOURCE_CHANGED));
    }

    private final JsonMapper mapper;
    private MockMvc mvc;

    ApiErrorDetailsHttpTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new FixtureController())
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper)).build();
    }

    /** 테스트 전용 고정 컨트롤러: 이름에 맞는 예외를 던진다(제품 라우트 아님). */
    @RestController static class FixtureController {
        @GetMapping("/fixture/{name}") void fail(@PathVariable String name) {
            throw CASES.get(name).get();
        }
    }

    /** 기존 문자열 details는 JSON 문자열 그대로이고 큰 ID·version도 숫자로 바뀌지 않으며 키 순서가 보존된다. */
    @Test void existingStringDetailsStayJsonStrings() throws Exception {
        MockHttpServletResponse response = perform("conflict");
        JsonNode details = body(response).at("/error/details");

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(names(details)).containsExactly("resourceType", "resourceId", "currentVersion");
        for (JsonNode value : details) assertThat(value.isString()).as(value.toString()).isTrue();
        assertThat(details.get("resourceType").asString()).isEqualTo("CONTENT_REVIEW_SUGGESTION");
        assertThat(details.get("resourceId").asString()).isEqualTo("9007199254740993");
        assertThat(details.get("currentVersion").asString()).isEqualTo("9223372036854775807");
    }

    /** nullable details는 키와 함께 JSON null로 나가고 같은 details의 문자열은 그대로다. */
    @Test void nullableDetailsStayJsonNull() throws Exception {
        MockHttpServletResponse response = perform("product-changed");
        JsonNode details = body(response).at("/error/details");

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(names(details)).containsExactly("documentProductId", "workProductId");
        assertThat(details.get("documentProductId").isString()).isTrue();
        assertThat(details.get("workProductId").isNull()).isTrue();
    }

    /** 429 AI_RATE_LIMITED: 코드·상태·{@code Retry-After} 헤더·문자열 {@code retryAfterSeconds}가 그대로다. */
    @Test void rateLimitKeepsStatusHeaderAndStringDetail() throws Exception {
        MockHttpServletResponse response = perform("rate");
        JsonNode error = body(response).get("error");

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader("Retry-After")).isEqualTo("7");
        assertThat(error.get("code").asString()).isEqualTo("AI_RATE_LIMITED");
        assertThat(error.get("message").asString()).isEqualTo(ErrorCode.AI_RATE_LIMITED.message);
        assertThat(error.at("/details/retryAfterSeconds").isString()).isTrue();
        assertThat(error.at("/details/retryAfterSeconds").asString()).isEqualTo("7");
        assertThat(names(error.get("details"))).containsExactly("retryAfterSeconds");
    }

    /**
     * 헤더 조건이 그대로다: 정수 초가 아니거나 0이거나 없거나 다른 오류 코드이면 헤더를 쓰지 않는다. 배열 값을 문자열로 바꿔 헤더에
     * 넣지 않으며(헤더 없음) 응답은 정상 429와 배열 details다.
     */
    @Test void retryAfterHeaderConditionsAreUnchanged() throws Exception {
        for (String name : List.of("rate-zero", "rate-text", "rate-none", "rate-array")) {
            MockHttpServletResponse response = perform(name);
            assertThat(response.getStatus()).as(name).isEqualTo(429);
            assertThat(response.getHeader("Retry-After")).as(name).isNull();
        }
        JsonNode array = body(perform("rate-array")).at("/error/details/retryAfterSeconds");
        assertThat(array.isArray()).isTrue();
        assertThat(array.get(0).asString()).isEqualTo("7");
        MockHttpServletResponse other = perform("not-rate");
        assertThat(other.getStatus()).isEqualTo(409);
        assertThat(other.getHeader("Retry-After")).isNull();
    }

    /** SUGGESTION_ALREADY_APPLIED의 details는 실제 JSON 배열이다(이중 직렬화·쉼표 문자열 아님). */
    @Test void arrayDetailsAreRealJsonArraysInTheFullEnvelope() throws Exception {
        MockHttpServletResponse response = perform("already");
        JsonNode root = body(response);

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(names(root)).containsExactly("error", "meta");
        JsonNode error = root.get("error");
        assertThat(names(error)).containsExactly("code", "message", "fieldErrors", "details");
        assertThat(error.get("code").asString()).isEqualTo("SUGGESTION_ALREADY_APPLIED");
        assertThat(error.get("message").asString()).isEqualTo(ErrorCode.SUGGESTION_ALREADY_APPLIED.message);
        assertThat(error.get("fieldErrors").isArray()).isTrue();
        assertThat(error.get("fieldErrors")).isEmpty();
        JsonNode details = error.get("details");
        assertThat(details.isObject()).isTrue();
        assertThat(names(details)).containsExactly("suggestionIds", "appliedRevisionIds");
        assertThat(details.get("suggestionIds").isArray()).isTrue();
        assertThat(details.get("appliedRevisionIds").isArray()).isTrue();
        assertThat(texts(details.get("suggestionIds"))).containsExactly("12", "13");
        assertThat(texts(details.get("appliedRevisionIds"))).containsExactly("8");
        for (JsonNode id : details.get("suggestionIds")) assertThat(id.isString()).isTrue();
        for (JsonNode id : details.get("appliedRevisionIds")) assertThat(id.isString()).isTrue();
        assertThat(response.getContentAsString()).contains("\"suggestionIds\":[\"12\",\"13\"]")
                .contains("\"appliedRevisionIds\":[\"8\"]");
        JsonNode meta = root.get("meta");
        assertThat(names(meta)).containsExactly("requestId", "replayed");
        assertThat(meta.get("requestId").asString()).startsWith("req_");
        assertThat(meta.get("replayed").isBoolean()).isTrue();
        assertThat(meta.get("replayed").asBoolean()).isFalse();
        assertThat(root.has("data")).isFalse();
    }

    /** 원소가 하나여도 배열이다(문자열로 펴지 않는다). */
    @Test void singleElementArraysStayArrays() throws Exception {
        JsonNode details = body(perform("already-single")).at("/error/details");

        assertThat(details.get("suggestionIds").isArray()).isTrue();
        assertThat(details.get("suggestionIds")).hasSize(1);
        assertThat(details.get("suggestionIds").get(0).asString()).isEqualTo("12");
        assertThat(details.get("appliedRevisionIds").isArray()).isTrue();
        assertThat(details.get("appliedRevisionIds")).hasSize(1);
    }

    /** 문자열·배열·null이 섞인 details도 종류와 순서가 그대로 나간다. */
    @Test void mixedDetailsKeepEachKind() throws Exception {
        JsonNode details = body(perform("mixed")).at("/error/details");

        assertThat(names(details)).containsExactly("resourceType", "suggestionIds", "workProductId", "appliedRevisionIds");
        assertThat(details.get("resourceType").isString()).isTrue();
        assertThat(details.get("suggestionIds").isArray()).isTrue();
        assertThat(details.get("workProductId").isNull()).isTrue();
        assertThat(details.get("appliedRevisionIds").isArray()).isTrue();
    }

    /** details가 없는 오류는 여전히 빈 객체({@code {}})이고 fieldErrors·meta 계약이 그대로다(EP-RV-04의 details 없는 409 포함). */
    @Test void errorsWithoutDetailsKeepTheEmptyObject() throws Exception {
        for (String name : List.of("rate-none", "already-plain", "empty-patch", "range", "source")) {
            MockHttpServletResponse response = perform(name);
            JsonNode root = body(response);
            JsonNode error = root.get("error");
            assertThat(names(root)).as(name).containsExactly("error", "meta");
            assertThat(names(error)).as(name).containsExactly("code", "message", "fieldErrors", "details");
            assertThat(error.get("details").isObject()).as(name).isTrue();
            assertThat(error.get("details")).as(name).isEmpty();
            assertThat(error.get("fieldErrors").isArray()).as(name).isTrue();
            assertThat(response.getContentAsString()).as(name).contains("\"details\":{}");
        }
        assertThat(perform("already-plain").getStatus()).isEqualTo(409);
        assertThat(perform("empty-patch").getStatus()).isEqualTo(422);
        assertThat(perform("range").getStatus()).isEqualTo(422);
        assertThat(perform("source").getStatus()).isEqualTo(409);
    }

    /** 필드 오류와 배열 details를 함께 보내도 둘 다 그대로 나간다. */
    @Test void fieldErrorsAndArrayDetailsTravelTogether() throws Exception {
        MockHttpServletResponse response = perform("fields");
        JsonNode error = body(response).get("error");

        assertThat(response.getStatus()).isEqualTo(422);
        assertThat(error.at("/fieldErrors/0/field").asString()).isEqualTo("suggestions");
        assertThat(error.at("/fieldErrors/0/code").asString()).isEqualTo("VALIDATION_FAILED");
        assertThat(error.at("/details/hint").asString()).isEqualTo("x");
        assertThat(error.at("/details/ids").isArray()).isTrue();
    }

    /** 처리되지 않은 예외는 details 없이 일반 500이고 내부 문구가 새지 않는다(기존 경로 회귀). */
    @Test void unexpectedErrorsAreStillGenericAndDetailsFree() throws Exception {
        CASES.put("boom", () -> { throw new IllegalStateException("SECRET internal"); });
        MockHttpServletResponse response = perform("boom");

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).doesNotContain("SECRET").contains("\"details\":{}");
        assertThat(body(response).at("/error/code").asString()).isEqualTo("INTERNAL_ERROR");
    }

    private MockHttpServletResponse perform(String name) throws Exception {
        return mvc.perform(get("/fixture/" + name)).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response) throws Exception {
        return mapper.readTree(response.getContentAsString());
    }

    private static List<String> names(JsonNode node) {
        return new ArrayList<>(node.propertyNames());
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        for (JsonNode item : array) values.add(item.asString());
        return values;
    }

    private static Map<String, String> orderedStrings(String... keysAndValues) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) map.put(keysAndValues[i], keysAndValues[i + 1]);
        return map;
    }

    private static Map<String, Object> orderedMixed(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        return map;
    }
}
