package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.writing.dto.ContentDocumentResponse;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationCommand;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationRequest;
import com.axcoaching.backend.writing.dto.SelectGeneratedRevisionCommand;
import com.axcoaching.backend.writing.service.ProductDescriptionGenerationService;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionSystemException;
import tools.jackson.databind.json.JsonMapper;

/**
 * DB-free HTTP contract of W1-3 EP-WR-05 (AI draft acceptance) and EP-WR-09 (select an AI draft) with mock services
 * (API B13.4, B13.7, 3.1~3.6, 4.4): routes, which inputs reach the service (or never do), 202 + {@code Location}, the
 * replay flags, {@code Retry-After}, the error envelope. Decisions are the services'; they are only passed through.
 */
class ProductDescriptionGenerationControllerTest {
    private static final String DOC = "9007199254740993";   // beyond JS Number precision: must stay a string
    private static final long DOC_ID = Long.parseLong(DOC);
    private static final String KEY = "019a52d0-0000-7000-8000-000000000101";
    private static final String TS = "2026-11-27T03:00:00.123456Z";
    private static final AiJobAcceptedResponse ACCEPTED =
            new AiJobAcceptedResponse("501", "PRODUCT_DESCRIPTION", "PENDING", "/api/ai-jobs/501", 2000, false);

    private final ProductDescriptionService service = mock(ProductDescriptionService.class);
    private final ProductDescriptionGenerationService generation = mock(ProductDescriptionGenerationService.class);
    private MockMvc mvc;

    @BeforeEach void setUp() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new ProductDescriptionController(service, generation))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/").principal(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(new com.axcoaching.backend.auth.security.AuthPrincipal(1L, "fixture", 1L, "fixture-context"), null, java.util.List.of())))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    // ---- EP-WR-05 -------------------------------------------------------------------------------------

    @Test void acceptanceIs202WithLocationAndTheParsedCommand() throws Exception {
        when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(ACCEPTED);
        generate(KEY, "{\"expectedVersion\":\"3\"}")
                .andExpect(status().isAccepted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.LOCATION, "/api/ai-jobs/501"))
                .andExpect(jsonPath("$.data.aiJobId").value("501"))
                .andExpect(jsonPath("$.data.purpose").value("PRODUCT_DESCRIPTION"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.statusUrl").value("/api/ai-jobs/501"))
                .andExpect(jsonPath("$.data.pollAfterMs").value(2000))
                .andExpect(jsonPath("$.data.replayed").value(false))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")));
        var captor = ArgumentCaptor.forClass(ProductDescriptionGenerationCommand.class);
        verify(generation).accept(org.mockito.ArgumentMatchers.eq(1L), captor.capture());
        assertThat(captor.getValue()).isEqualTo(new ProductDescriptionGenerationCommand(DOC_ID, 3, KEY,
                ProductDescriptionGenerationRequest.requestHash(DOC_ID, 3)));
        verifyNoInteractions(service);
    }

    @Test void replayIsAlso202WithTheJobsCurrentStateAndMarkedReplayed() throws Exception {
        when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(
                new AiJobAcceptedResponse("501", "PRODUCT_DESCRIPTION", "FAILED", "/api/ai-jobs/501", 0, true));
        generate(KEY, "{ \"expectedVersion\" : \"3\" }")
                .andExpect(status().isAccepted())
                .andExpect(header().string(HttpHeaders.LOCATION, "/api/ai-jobs/501"))
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.pollAfterMs").value(0))
                .andExpect(jsonPath("$.data.replayed").value(true))
                .andExpect(jsonPath("$.meta.replayed").value(true));
    }

    @Test void requestHashIsTheCanonicalB13Form() {
        // {"body":{"expectedVersion":"3"},"method":"POST","path":"/api/documents/20/generations"}
        assertThat(ProductDescriptionGenerationRequest.requestHash(20, 3))
                .isEqualTo(com.axcoaching.backend.global.json.CanonicalJson.sha256Hex(Map.of("method", "POST",
                        "path", "/api/documents/20/generations", "body", Map.of("expectedVersion", "3"))))
                .matches("[0-9a-f]{64}")
                .isNotEqualTo(ProductDescriptionGenerationRequest.requestHash(21, 3))
                .isNotEqualTo(ProductDescriptionGenerationRequest.requestHash(20, 4));
    }

    @Test void requestErrorsNeverReachTheService() throws Exception {
        for (String key : new String[] {null, "", "short-key-00001", "a".repeat(65), "bad key with space 0001",
                "key.with.dots.0000001", "한글키가들어간멱등키입니다0000000"}) {
            error(generate(key, "{\"expectedVersion\":\"3\"}"), 400, "INVALID_REQUEST");
        }
        error(mvc.perform(post(generations()).header("Idempotency-Key", KEY, "second-key-00000001")
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":\"3\"}")), 400, "INVALID_REQUEST");
        for (String body : new String[] {"{", "", "null", "[]", "{\"expectedVersion\":3}", "{\"expectedVersion\":\"03\"}",
                "{\"expectedVersion\":\"-1\"}", "{\"expectedVersion\":\"1.0\"}",
                "{\"expectedVersion\":\"3\",\"expectedVersion\":\"4\"}",
                "{\"expectedVersion\":\"3\",\"expectedCurrentRevisionId\":\"9\"}",
                "{\"expectedVersion\":\"3\",\"additionalInstruction\":\"더 길게\"}",
                "{\"expectedVersion\":\"3\",\"language\":\"ko\"}",
                "{\"expectedVersion\":\"3\",\"provider\":\"baze\"}",
                "{\"expectedVersion\":\"3\",\"modelName\":\"gpt\"}",
                "{\"expectedVersion\":\"3\",\"promptVersion\":\"v2\"}",
                "{\"expectedVersion\":\"3\"} {}"}) {
            error(generate(KEY, body), 400, "INVALID_REQUEST");
        }
        error(generate(KEY, "{}"), 422, "VALIDATION_FAILED");
        generate(KEY, "{\"expectedVersion\":null}").andExpect(status().is(422))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("expectedVersion"));
        for (String id : new String[] {"0", "01", "-1", "abc", "9223372036854775808"}) {
            error(mvc.perform(post("/api/documents/" + id + "/generations").header("Idempotency-Key", KEY)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":\"3\"}")), 400, "INVALID_REQUEST");
        }
        error(mvc.perform(post(generations()).header("Idempotency-Key", KEY).contentType(MediaType.TEXT_PLAIN).content("x")),
                415, "UNSUPPORTED_MEDIA_TYPE");
        error(mvc.perform(post(generations()).header("Idempotency-Key", KEY).content("{\"expectedVersion\":\"3\"}")),
                415, "UNSUPPORTED_MEDIA_TYPE");
        error(generate(KEY, "{\"expectedVersion\":\"3\",\"x\":\"" + "a".repeat((int) RequestBodyLimitFilter.MAX_BODY_BYTES) + "\"}"),
                413, "REQUEST_TOO_LARGE");
        error(mvc.perform(post(generations()).header("Idempotency-Key", KEY).contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_HTML).content("{\"expectedVersion\":\"3\"}")), 400, "INVALID_REQUEST");
        verifyNoInteractions(generation, service);
    }

    @Test void keyIsCaseSensitiveAndUsedAsSent() throws Exception {
        when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(ACCEPTED);
        generate("Key_With-Mixed_CASE01", "{\"expectedVersion\":\"0\"}").andExpect(status().isAccepted());
        var captor = ArgumentCaptor.forClass(ProductDescriptionGenerationCommand.class);
        verify(generation).accept(org.mockito.ArgumentMatchers.eq(1L), captor.capture());
        assertThat(captor.getValue().idempotencyKey()).isEqualTo("Key_With-Mixed_CASE01");
        assertThat(captor.getValue().expectedVersion()).isZero();
    }

    @Test void serviceOutcomesMapToTheContractTable() throws Exception {
        Map<String, String> cleared = new LinkedHashMap<>();
        cleared.put("documentProductId", "12");
        cleared.put("workProductId", null);
        Object[][] cases = {
                {new ApiException(ErrorCode.RESOURCE_NOT_FOUND), 404, "RESOURCE_NOT_FOUND"},
                {new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED), 409, "IDEMPOTENCY_KEY_REUSED"},
                {new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of("resourceType", "CONTENT_DOCUMENT",
                        "resourceId", DOC, "currentVersion", "4")), 409, "VERSION_CONFLICT"},
                {new ApiException(ErrorCode.WORK_PRODUCT_CHANGED, List.of(), cleared), 409, "WORK_PRODUCT_CHANGED"},
                {new ApiException(ErrorCode.INSUFFICIENT_INPUT, List.of(
                        new ApiError.FieldError("productName", "INSUFFICIENT_INPUT", "상품 이름을 먼저 입력해 주세요."),
                        new ApiError.FieldError("productDetail", "INSUFFICIENT_INPUT", "m")), Map.of()), 422, "INSUFFICIENT_INPUT"},
                {new ApiException(ErrorCode.INPUT_TOO_LARGE), 422, "INPUT_TOO_LARGE"},
                {new ApiException(ErrorCode.AI_NOT_CONFIGURED), 503, "AI_NOT_CONFIGURED"},
                {new ApiException(ErrorCode.AI_QUEUE_FULL), 503, "AI_QUEUE_FULL"},
                {new ApiException(ErrorCode.INITIALIZATION_REQUIRED), 503, "INITIALIZATION_REQUIRED"},
                {new CannotAcquireLockException("Lock wait timeout exceeded; SQL [select ... for update]"), 503,
                        "SERVICE_UNAVAILABLE"},
                {new TransactionSystemException("commit failed: secret detail"), 500, "INTERNAL_ERROR"},
                {new IllegalStateException("idempotency key lost the INSERT race but no committed job has it"), 500,
                        "INTERNAL_ERROR"},
        };
        for (Object[] c : cases) {
            reset(generation);
            when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow((RuntimeException) c[0]);
            ResultActions result = generate(KEY, "{\"expectedVersion\":\"3\"}");
            error(result, (int) c[1], (String) c[2]);
            result.andExpect(content().string(not(containsString("secret"))))
                    .andExpect(content().string(not(containsString("for update"))))
                    .andExpect(content().string(not(containsString("INSERT race"))));
        }
        reset(generation);
        when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow((RuntimeException) cases[3][0]);
        generate(KEY, "{\"expectedVersion\":\"3\"}").andExpect(jsonPath("$.error.details.documentProductId").value("12"))
                .andExpect(content().string(containsString("\"workProductId\":null")));
        reset(generation);
        when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow((RuntimeException) cases[4][0]);
        generate(KEY, "{\"expectedVersion\":\"3\"}")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("productName"))
                .andExpect(jsonPath("$.error.fieldErrors[0].code").value("INSUFFICIENT_INPUT"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("productDetail"));
    }

    @Test void rateLimitCarriesRetryAfter() throws Exception {
        when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.AI_RATE_LIMITED, List.of(),
                Map.of("retryAfterSeconds", "42")));
        ResultActions result = generate(KEY, "{\"expectedVersion\":\"3\"}");
        error(result, 429, "AI_RATE_LIMITED");
        result.andExpect(header().string(HttpHeaders.RETRY_AFTER, "42"))
                .andExpect(jsonPath("$.error.details.retryAfterSeconds").value("42"));
    }

    // ---- EP-WR-09 -------------------------------------------------------------------------------------

    @Test void selectionIs200WithTheDocumentDetail() throws Exception {
        when(service.selectGenerated(1L, DOC_ID, new SelectGeneratedRevisionCommand(3, 8L))).thenReturn(selected());
        for (int i = 0; i < 2; i++) {   // first selection and the no-op look the same on the wire
            select("{\"expectedVersion\":\"3\",\"contentRevisionId\":\"8\"}").andExpect(status().isOk())
                    .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                    .andExpect(jsonPath("$.data.document.contentDocumentId").value(DOC))
                    .andExpect(jsonPath("$.data.document.currentRevisionId").value("8"))
                    .andExpect(jsonPath("$.data.document.confirmedRevisionId").value("7"))
                    .andExpect(jsonPath("$.data.currentRevision.sourceType").value("AI_GENERATED"))
                    .andExpect(jsonPath("$.data.currentRevision.aiJobId").value("501"))
                    .andExpect(jsonPath("$.data.currentRevision.sourceChanged").value(true))
                    .andExpect(jsonPath("$.data.confirmedRevision.contentRevisionId").value("7"))
                    .andExpect(jsonPath("$.meta.replayed").value(false));
        }
        verifyNoInteractions(generation);
    }

    @Test void selectionErrors() throws Exception {
        when(service.selectGenerated(org.mockito.ArgumentMatchers.eq(1L), anyLong(), any())).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND),
                new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of("currentVersion", "4")),
                new ApiException(ErrorCode.WORK_PRODUCT_CHANGED, List.of(), Map.of("documentProductId", "12",
                        "workProductId", "99")),
                new ApiException(ErrorCode.REVISION_NOT_AI_GENERATED),
                new CannotAcquireLockException("lock wait timeout"));
        String json = "{\"expectedVersion\":\"3\",\"contentRevisionId\":\"8\"}";
        error(select(json), 404, "RESOURCE_NOT_FOUND");
        error(select(json), 409, "VERSION_CONFLICT").andExpect(jsonPath("$.error.details.currentVersion").value("4"));
        error(select(json), 409, "WORK_PRODUCT_CHANGED");
        error(select(json), 422, "REVISION_NOT_AI_GENERATED");
        error(select(json), 503, "SERVICE_UNAVAILABLE");
    }

    @Test void selectionBodyAndPathErrorsNeverReachTheService() throws Exception {
        for (String bad : List.of("{\"expectedVersion\":\"3\",\"contentRevisionId\":8}",
                "{\"expectedVersion\":\"3\",\"contentRevisionId\":\"0\"}",
                "{\"expectedVersion\":\"x\",\"contentRevisionId\":\"8\"}",
                "{\"expectedVersion\":\"3\",\"contentRevisionId\":\"8\",\"contentRevisionId\":\"9\"}",
                "{\"expectedVersion\":\"3\",\"contentRevisionId\":\"8\",\"body\":\"복사\"}", "")) {
            error(select(bad), 400, "INVALID_REQUEST");
        }
        error(select("{}"), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("expectedVersion"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("contentRevisionId"));
        error(mvc.perform(put("/api/documents/abc/current-revision").contentType(MediaType.APPLICATION_JSON).content("{}")),
                400, "INVALID_REQUEST");
        error(mvc.perform(put(currentRevision()).contentType(MediaType.TEXT_PLAIN).content("{}")), 415,
                "UNSUPPORTED_MEDIA_TYPE");
        error(mvc.perform(put(currentRevision()).contentType(MediaType.APPLICATION_JSON).content("{\"x\":\""
                + "a".repeat((int) RequestBodyLimitFilter.MAX_BODY_BYTES) + "\"}")), 413, "REQUEST_TOO_LARGE");
        verifyNoInteractions(service, generation);
    }

    @Test void unregisteredMethodsAre404() throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(get(generations()), put(generations()), delete(generations()),
                patch(generations()), get(currentRevision()), post(currentRevision()), patch(currentRevision()),
                delete(currentRevision()), post(generations() + "/1"))) {
            error(mvc.perform(request), 404, "RESOURCE_NOT_FOUND");
        }
        verifyNoInteractions(service, generation);
    }

    // ---- helpers --------------------------------------------------------------------------------------

    private static String generations() {
        return "/api/documents/" + DOC + "/generations";
    }

    private static String currentRevision() {
        return "/api/documents/" + DOC + "/current-revision";
    }

    private ResultActions generate(String key, String json) throws Exception {
        MockHttpServletRequestBuilder request = post(generations()).contentType(MediaType.APPLICATION_JSON).content(json);
        if (key != null) request.header("Idempotency-Key", key);
        return mvc.perform(request);
    }

    private ResultActions select(String json) throws Exception {
        return mvc.perform(put(currentRevision()).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static DocumentDetailResponse selected() {
        ContentRevisionResponse ai = new ContentRevisionResponse("8", DOC, 3, "AI 제목", "AI 본문", "AI_GENERATED", "501",
                null, TS, true, false, true);
        ContentRevisionResponse confirmed = new ContentRevisionResponse("7", DOC, 2, "확정 제목", "확정 본문", "MANUAL_EDIT",
                null, TS, TS, false, true, null);
        return new DocumentDetailResponse(new ContentDocumentResponse(DOC, "12", "31", "PRODUCT_DESCRIPTION", null, "8", "7",
                null, "DRAFT_WITH_CONFIRMED_VERSION", true, "4", TS, TS), ai, confirmed);
    }

    private static ResultActions error(ResultActions actions, int status, String code) throws Exception {
        return actions.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.error.message").isString())
                .andExpect(jsonPath("$.error.fieldErrors").isArray())
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.data").doesNotExist());
    }
}
