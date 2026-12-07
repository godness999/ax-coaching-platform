package com.axcoaching.backend.onboarding.controller;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.onboarding.dto.ApprovalCommand;
import com.axcoaching.backend.onboarding.dto.CandidateEditCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceCandidateResponse;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationRequest;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResult;
import com.axcoaching.backend.onboarding.dto.SelectionCommand;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.service.ChoiceApprovalService;
import com.axcoaching.backend.onboarding.service.ChoiceGenerationService;
import com.axcoaching.backend.onboarding.service.ChoiceItemService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionSystemException;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * DB-free HTTP contract of D-CH-02~05: real controller, strict JSON converter, body-limit filter and error
 * handler; services are mocked. Persistence and re-read: ChoiceApiMysqlTest.
 */
class ChoiceItemControllerTest {
    private static final String BASE = "/api/onboarding/choice-items/";
    private static final String KEY = "019a52d0-0000-7000-8000-000000000101";
    private static final AiJobAcceptedResponse ACCEPTED =
            new AiJobAcceptedResponse("501", "BRAND_LAYER", "PENDING", "/api/ai-jobs/501", 2000, false);
    private static final ChoiceItemResponse ITEM = new ChoiceItemResponse("12", "BRAND", "BRAND_STORY", 2, 2,
            List.of(new ChoiceCandidateResponse("101", 0, "시작의 순간", "요약", "원문", "", "이유", null, null,
                    "2026-11-23T05:00:00.000000Z", "2026-11-23T05:00:00.000000Z")),
            "101", "", false, null, false, null, "7", "2026-11-23T05:00:00.000000Z");

    private ChoiceGenerationService generation;
    private ChoiceItemService choices;
    private ChoiceApprovalService approvals;
    private MockMvc mvc;

    @BeforeEach void setUp() {
        generation = mock(ChoiceGenerationService.class);
        choices = mock(ChoiceItemService.class);
        approvals = mock(ChoiceApprovalService.class);
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new ChoiceItemController(generation, choices, approvals))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/").principal(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(new com.axcoaching.backend.auth.security.AuthPrincipal(1L, "fixture", 1L, "fixture-context"), null, java.util.List.of())))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    private ResultActions json(MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions generate(String item, String key, String body) throws Exception {
        var request = post(BASE + item + "/generations");
        if (key != null) request.header("Idempotency-Key", key);
        return json(request, body);
    }

    private static void error(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.requestId").value(org.hamcrest.Matchers.startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(header().doesNotExist("Location"));
    }

    // ---- D-CH-02 ----

    @Test void generationIs202WithLocationAndTheParsedCommand() throws Exception {
        when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(ACCEPTED);
        generate("BRAND_STORY", KEY, "{\"expectedVersion\":\"1\"}")
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/ai-jobs/501"))
                .andExpect(jsonPath("$.data.aiJobId").value("501"))
                .andExpect(jsonPath("$.data.purpose").value("BRAND_LAYER"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.statusUrl").value("/api/ai-jobs/501"))
                .andExpect(jsonPath("$.data.pollAfterMs").value(2000))
                .andExpect(jsonPath("$.data.replayed").value(false))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        var captor = ArgumentCaptor.forClass(ChoiceGenerationCommand.class);
        verify(generation).accept(org.mockito.ArgumentMatchers.eq(1L), captor.capture());
        assertThat(captor.getValue()).isEqualTo(new ChoiceGenerationCommand(ChoiceItemKey.BRAND_STORY, 1, KEY,
                ChoiceGenerationRequest.requestHash(ChoiceItemKey.BRAND_STORY, 1)));
    }

    @Test void replayIsAlso202ButMarkedReplayed() throws Exception {
        when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(
                new AiJobAcceptedResponse("501", "BRAND_LAYER", "SUCCEEDED", "/api/ai-jobs/501", 0, true));
        generate("BRAND_STORY", KEY, "{\"expectedVersion\":\"1\"}")
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/ai-jobs/501"))
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.pollAfterMs").value(0))
                .andExpect(jsonPath("$.data.replayed").value(true))
                .andExpect(jsonPath("$.meta.replayed").value(true));
    }

    @Test void requestErrorsNeverReachTheService() throws Exception {
        for (String key : new String[]{null, "", "short-key", "a".repeat(65), "bad key with space 0001"}) {
            error(generate("DIRECTION", key, "{\"expectedVersion\":\"1\"}"), 400, "INVALID_REQUEST");
        }
        error(mvc.perform(post(BASE + "DIRECTION/generations").header("Idempotency-Key", KEY, "second-key-00000001")
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":\"1\"}")), 400, "INVALID_REQUEST");
        for (String item : new String[]{"brand_story", "BRAND", "DESIGN_ITEM"}) {
            error(generate(item, KEY, "{\"expectedVersion\":\"1\"}"), 400, "INVALID_REQUEST");
        }
        for (String body : new String[]{"{", "", "null", "[]", "{\"expectedVersion\":1}", "{\"expectedVersion\":\"01\"}",
                "{\"expectedVersion\":\"1\",\"expectedVersion\":\"2\"}", "{\"expectedVersion\":\"1\",\"aiJobId\":\"5\"}",
                "{\"expectedVersion\":\"1\"} {}"}) {
            error(generate("DIRECTION", KEY, body), 400, "INVALID_REQUEST");
        }
        error(generate("DIRECTION", KEY, "{}"), 422, "VALIDATION_FAILED");
        generate("DIRECTION", KEY, "{\"expectedVersion\":null}")
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("expectedVersion"));
        error(mvc.perform(post(BASE + "DIRECTION/generations").header("Idempotency-Key", KEY)
                .contentType(MediaType.TEXT_PLAIN).content("x")), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(generate("DIRECTION", KEY, "{\"expectedVersion\":\"1\",\"x\":\"" + "a".repeat(1_048_576) + "\"}"),
                413, "REQUEST_TOO_LARGE");
        error(mvc.perform(post(BASE + "DIRECTION/generations").header("Idempotency-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_HTML).content("{\"expectedVersion\":\"1\"}")),
                400, "INVALID_REQUEST");
        verifyNoInteractions(generation, choices);
    }

    @Test void serviceOutcomesMapToTheContractTable() throws Exception {
        Object[][] cases = {
                {new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED), 409, "IDEMPOTENCY_KEY_REUSED"},
                {new ApiException(ErrorCode.AI_JOB_IN_PROGRESS, List.of(), Map.of("aiJobId", "300")), 409, "AI_JOB_IN_PROGRESS"},
                {new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of("currentVersion", "4")), 409, "VERSION_CONFLICT"},
                {new ApiException(ErrorCode.PREREQUISITE_NOT_READY, List.of(), Map.of("stage", "START")), 422, "PREREQUISITE_NOT_READY"},
                {new ApiException(ErrorCode.INPUT_TOO_LARGE), 422, "INPUT_TOO_LARGE"},
                {new ApiException(ErrorCode.AI_NOT_CONFIGURED), 503, "AI_NOT_CONFIGURED"},
                {new ApiException(ErrorCode.AI_QUEUE_FULL), 503, "AI_QUEUE_FULL"},
                {new ApiException(ErrorCode.INITIALIZATION_REQUIRED), 503, "INITIALIZATION_REQUIRED"},
        };
        for (Object[] c : cases) {
            reset(generation);
            when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow((ApiException) c[0]);
            error(generate("DIRECTION", KEY, "{\"expectedVersion\":\"1\"}"), (int) c[1], (String) c[2]);
        }
        reset(generation);
        when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.AI_JOB_IN_PROGRESS, List.of(), Map.of("aiJobId", "300")));
        generate("DIRECTION", KEY, "{\"expectedVersion\":\"1\"}").andExpect(jsonPath("$.error.details.aiJobId").value("300"));
    }

    @Test void rateLimitCarriesRetryAfter() throws Exception {
        when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.AI_RATE_LIMITED, List.of(),
                Map.of("retryAfterSeconds", "15")));
        var result = generate("DIRECTION", KEY, "{\"expectedVersion\":\"1\"}");
        error(result, 429, "AI_RATE_LIMITED");
        result.andExpect(header().string("Retry-After", "15"))
                .andExpect(jsonPath("$.error.details.retryAfterSeconds").value("15"));
    }

    @Test void commitFailureIsNeverReportedAsAccepted() throws Exception {
        when(generation.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new TransactionSystemException("commit failed: secret detail"));
        var result = generate("DIRECTION", KEY, "{\"expectedVersion\":\"1\"}");
        error(result, 500, "INTERNAL_ERROR");
        result.andExpect(content().string(not(containsString("secret"))));
    }

    @Test void unregisteredMethodsAndPathsAre404() throws Exception {
        error(mvc.perform(get(BASE + "DIRECTION/generations")), 404, "RESOURCE_NOT_FOUND");
        error(json(put(BASE + "DIRECTION/approval"), "{\"expectedVersion\":\"1\"}"), 404, "RESOURCE_NOT_FOUND");
        error(mvc.perform(get(BASE + "DIRECTION/approval")), 404, "RESOURCE_NOT_FOUND");
        error(json(post(BASE + "DIRECTION/selection"), "{\"expectedVersion\":\"1\",\"candidateId\":\"1\"}"), 404,
                "RESOURCE_NOT_FOUND");
        error(json(patch(BASE + "DIRECTION/candidates/1/edit"), "{\"expectedVersion\":\"1\",\"editedText\":\"\"}"), 404,
                "RESOURCE_NOT_FOUND");
        verifyNoInteractions(generation, choices, approvals);
    }

    // ---- D-CH-03 ----

    @Test void selectionIs200WithChoiceItemResult() throws Exception {
        when(choices.select(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(ChoiceItemResult.withoutResults(ITEM));
        json(put(BASE + "BRAND_STORY/selection"), "{\"expectedVersion\":\"6\",\"candidateId\":\"101\"}")
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.data.choiceItem.choiceItemId").value("12"))
                .andExpect(jsonPath("$.data.choiceItem.selectedCandidateId").value("101"))
                .andExpect(jsonPath("$.data.choiceItem.text").value(""))
                .andExpect(jsonPath("$.data.choiceItem.approvedAt").value(nullValue()))
                .andExpect(jsonPath("$.data.choiceItem.candidates[0].editedText").value(""))
                .andExpect(jsonPath("$.data.choiceItem.candidates[0].attributes").value(nullValue()))
                .andExpect(jsonPath("$.data.choiceItem.version").value("7"))
                .andExpect(jsonPath("$.data.results").isEmpty())
                .andExpect(jsonPath("$.meta.replayed").value(false));
        verify(choices).select(1L, new SelectionCommand(ChoiceItemKey.BRAND_STORY, 6, 101));
    }

    @Test void selectionErrors() throws Exception {
        for (String body : new String[]{"{\"expectedVersion\":\"6\",\"candidateId\":101}",
                "{\"expectedVersion\":\"6\",\"candidateId\":\"0\"}", "{\"expectedVersion\":\"6\",\"candidateId\":\"1\",\"text\":\"x\"}"}) {
            error(json(put(BASE + "BRAND_STORY/selection"), body), 400, "INVALID_REQUEST");
        }
        error(json(put(BASE + "BRAND_STORY/selection"), "{\"expectedVersion\":\"6\"}"), 422, "VALIDATION_FAILED");
        verifyNoInteractions(choices);
        for (ErrorCode code : new ErrorCode[]{ErrorCode.RESOURCE_NOT_FOUND, ErrorCode.CANDIDATE_NOT_CURRENT,
                ErrorCode.VERSION_CONFLICT}) {
            reset(choices);
            when(choices.select(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(code));
            error(json(put(BASE + "BRAND_STORY/selection"), "{\"expectedVersion\":\"6\",\"candidateId\":\"9\"}"),
                    code.status, code.name());
        }
    }

    // ---- D-CH-04 ----

    @Test void editIs200AndKeepsTheTextVerbatim() throws Exception {
        when(choices.edit(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(ChoiceItemResult.withoutResults(ITEM));
        json(put(BASE + "BRAND_STORY/candidates/101/edit"), "{\"expectedVersion\":\"6\",\"editedText\":\"  \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.results").isEmpty());
        verify(choices).edit(1L, new CandidateEditCommand(ChoiceItemKey.BRAND_STORY, 101, 6, "  "));
    }

    @Test void editErrors() throws Exception {
        error(json(put(BASE + "BRAND_STORY/candidates/abc/edit"), "{\"expectedVersion\":\"6\",\"editedText\":\"\"}"),
                400, "INVALID_REQUEST");
        error(json(put(BASE + "BRAND_STORY/candidates/01/edit"), "{\"expectedVersion\":\"6\",\"editedText\":\"\"}"),
                400, "INVALID_REQUEST");
        error(json(put(BASE + "BRAND_STORY/candidates/101/edit"), "{\"expectedVersion\":\"6\",\"editedText\":null}"),
                422, "VALIDATION_FAILED");
        error(json(put(BASE + "BRAND_STORY/candidates/101/edit"),
                "{\"expectedVersion\":\"6\",\"editedText\":\"" + "가".repeat(5_001) + "\"}"), 422, "VALIDATION_FAILED");
        verifyNoInteractions(choices);
        when(choices.edit(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.CANDIDATE_NOT_SELECTED));
        error(json(put(BASE + "BRAND_STORY/candidates/101/edit"), "{\"expectedVersion\":\"6\",\"editedText\":\"x\"}"),
                422, "CANDIDATE_NOT_SELECTED");
        reset(choices);
        when(choices.edit(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new TransactionSystemException("commit failed"));
        error(json(put(BASE + "BRAND_STORY/candidates/101/edit"), "{\"expectedVersion\":\"6\",\"editedText\":\"x\"}"),
                500, "INTERNAL_ERROR");
    }

    // ---- D-CH-05 ----

    private static final ResultVersionResponse RESULT = new ResultVersionResponse("88", "40", "BRAND_DOCUMENT",
            "BRAND_DOCUMENT", "새벽공방 브랜드 문서", 2, "브랜드의 약속 (미션·비전·가치)\n문장", "2026-11-24T05:20:00.000000Z",
            "COMPOSED", null, null, true);

    @Test void approvalIs200WithTheNewlyRecordedResults() throws Exception {
        when(approvals.approve(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(ChoiceItemResult.withResults(ITEM, List.of(RESULT)));
        json(post(BASE + "BRAND_VISUAL/approval"), "{\"expectedVersion\":\"6\"}")
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.data.choiceItem.itemKey").value("BRAND_STORY"))
                .andExpect(jsonPath("$.data.results.length()").value(1))
                .andExpect(jsonPath("$.data.results[0].resultId").value("88"))
                .andExpect(jsonPath("$.data.results[0].documentId").value("40"))
                .andExpect(jsonPath("$.data.results[0].resultSource").value("BRAND_DOCUMENT"))
                .andExpect(jsonPath("$.data.results[0].version").value(2))
                .andExpect(jsonPath("$.data.results[0].body").value("브랜드의 약속 (미션·비전·가치)\n문장"))
                .andExpect(jsonPath("$.data.status").doesNotExist())
                .andExpect(jsonPath("$.meta.replayed").value(false));
        verify(approvals).approve(1L, new ApprovalCommand(ChoiceItemKey.BRAND_VISUAL, 6));
    }

    @Test void repeatedApprovalIs200WithEmptyResults() throws Exception {
        when(approvals.approve(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(ChoiceItemResult.withoutResults(ITEM));
        json(post(BASE + "DIRECTION/approval"), "{\"expectedVersion\":\"7\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.results").isArray())
                .andExpect(jsonPath("$.data.results").isEmpty());
    }

    @Test void approvalRequestErrorsNeverReachTheService() throws Exception {
        for (String item : new String[]{"direction", "BRAND", "DESIGN_ITEM"}) {
            error(json(post(BASE + item + "/approval"), "{\"expectedVersion\":\"1\"}"), 400, "INVALID_REQUEST");
        }
        for (String body : new String[]{"{", "", "[]", "{\"expectedVersion\":1}", "{\"expectedVersion\":\"01\"}",
                "{\"expectedVersion\":\"1\",\"expectedVersion\":\"1\"}", "{\"expectedVersion\":\"1\",\"approved\":true}",
                "{\"expectedVersion\":\"1\",\"text\":\"문장\"}"}) {
            error(json(post(BASE + "DIRECTION/approval"), body), 400, "INVALID_REQUEST");
        }
        error(json(post(BASE + "DIRECTION/approval"), "{}"), 422, "VALIDATION_FAILED");
        error(mvc.perform(post(BASE + "DIRECTION/approval").contentType(MediaType.TEXT_PLAIN).content("x")),
                415, "UNSUPPORTED_MEDIA_TYPE");
        verifyNoInteractions(approvals);
    }

    @Test void approvalServiceOutcomesMapToTheContractTable() throws Exception {
        Object[][] cases = {
                {new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of("currentVersion", "8")), 409, "VERSION_CONFLICT"},
                {new ApiException(ErrorCode.PREREQUISITE_NOT_READY, List.of(), Map.of("itemKey", "BRAND_MISSION")), 422,
                        "PREREQUISITE_NOT_READY"},
                {new ApiException(ErrorCode.CHOICE_NOT_SELECTED), 422, "CHOICE_NOT_SELECTED"},
                {new ApiException(ErrorCode.INITIALIZATION_REQUIRED), 503, "INITIALIZATION_REQUIRED"},
                {new ApiException(ErrorCode.SERVICE_UNAVAILABLE), 503, "SERVICE_UNAVAILABLE"},
                {new TransactionSystemException("commit failed: secret detail"), 500, "INTERNAL_ERROR"},
        };
        for (Object[] c : cases) {
            reset(approvals);
            when(approvals.approve(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow((RuntimeException) c[0]);
            var result = json(post(BASE + "DIRECTION/approval"), "{\"expectedVersion\":\"1\"}");
            error(result, (int) c[1], (String) c[2]);
            result.andExpect(content().string(not(containsString("secret"))));
        }
        reset(approvals);
        when(approvals.approve(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.VALIDATION_FAILED,
                List.of(new com.axcoaching.backend.global.error.ApiError.FieldError("text", "VALIDATION_FAILED", "5자 이상")),
                Map.of()));
        error(json(post(BASE + "BRAND_VOICE/approval"), "{\"expectedVersion\":\"1\"}"), 422, "VALIDATION_FAILED");
        json(post(BASE + "BRAND_VOICE/approval"), "{\"expectedVersion\":\"1\"}")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("text"));
    }
}
