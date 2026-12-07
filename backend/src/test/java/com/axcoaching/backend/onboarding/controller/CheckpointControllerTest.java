package com.axcoaching.backend.onboarding.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.onboarding.dto.CheckpointAcceptCommand;
import com.axcoaching.backend.onboarding.dto.CheckpointResponse;
import com.axcoaching.backend.onboarding.dto.CheckpointResult;
import com.axcoaching.backend.onboarding.dto.CheckpointSection;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.service.CheckpointService;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionSystemException;
import tools.jackson.databind.json.JsonMapper;

/**
 * DB-free HTTP contract of D-CP-01/02 (API 6.5): real controller, strict JSON converter, body-limit filter and
 * error handler; the service is mocked. Persistence, re-read and the decision order on real rows:
 * OnboardingResultsApiMysqlTest and OnboardingResultsMysqlTest.
 */
class CheckpointControllerTest {
    private static final String BASE = "/api/onboarding/checkpoints/";
    private static final String HASH = "0123456789abcdef".repeat(4);
    private static final CheckpointResponse READY = new CheckpointResponse("ABOUT",
            List.of(new CheckpointSection("작가님과 작업", "작가님: 예시 작가\n작업 분야: 도자")), HASH,
            "2026-11-24T12:00:00.000000Z", null, null, HASH, "READY", "1");
    private static final CheckpointResponse ACCEPTED = new CheckpointResponse("ABOUT", READY.sections(), HASH,
            "2026-11-24T12:00:00.000000Z", "2026-11-24T12:01:00.000000Z", "71", HASH, "ACCEPTED", "2");
    private static final ResultVersionResponse RESULT = new ResultVersionResponse("71", "9", "CHECKPOINT_ABOUT",
            "STAGE_SUMMARY", "작가님 소개 정리 문서", 1, "작가님과 작업\n작가님: 예시 작가", "2026-11-24T12:01:00.000000Z",
            "COMPOSED", null, null, true);

    private CheckpointService service;
    private MockMvc mvc;

    @BeforeEach void setUp() {
        service = mock(CheckpointService.class);
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new CheckpointController(service))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/").principal(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(new com.axcoaching.backend.auth.security.AuthPrincipal(1L, "fixture", 1L, "fixture-context"), null, java.util.List.of())))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    private ResultActions accept(String stage, String body) throws Exception {
        return mvc.perform(post(BASE + stage + "/acceptance").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String acceptBody(String version, String hash) {
        return "{\"expectedVersion\":\"" + version + "\",\"inputHash\":\"" + hash + "\"}";
    }

    private static void error(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }

    // ---- D-CP-01 ----

    @Test void buildIs200WithResultNull() throws Exception {
        when(service.build(1L, CheckpointStage.ABOUT)).thenReturn(CheckpointResult.built(READY));
        mvc.perform(post(BASE + "ABOUT/build"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.data.checkpoint.stageKey").value("ABOUT"))
                .andExpect(jsonPath("$.data.checkpoint.sections[0].heading").value("작가님과 작업"))
                .andExpect(jsonPath("$.data.checkpoint.sections[0].body").value("작가님: 예시 작가\n작업 분야: 도자"))
                .andExpect(jsonPath("$.data.checkpoint.inputHash").value(HASH))
                .andExpect(jsonPath("$.data.checkpoint.currentInputHash").value(HASH))
                .andExpect(jsonPath("$.data.checkpoint.status").value("READY"))
                .andExpect(jsonPath("$.data.checkpoint.acceptedAt").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.checkpoint.version").value("1"))
                .andExpect(jsonPath("$.data.result").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.status").doesNotExist())
                .andExpect(jsonPath("$.meta.replayed").value(false));
        verify(service).build(1L, CheckpointStage.ABOUT);
    }

    @Test void buildRejectsBadStagesAndAnyBody() throws Exception {
        for (String stage : new String[]{"about", "COMPLETE", "ABOUT ", "0"}) {
            error(mvc.perform(post(BASE + stage + "/build")), 400, "INVALID_REQUEST");
        }
        error(mvc.perform(post(BASE + "ABOUT/build").contentType(MediaType.APPLICATION_JSON).content("{}")),
                400, "INVALID_REQUEST");
        error(mvc.perform(post(BASE + "ABOUT/build").contentType(MediaType.TEXT_PLAIN).content("x")),
                400, "INVALID_REQUEST");
        error(mvc.perform(post(BASE + "ABOUT/build").accept(MediaType.TEXT_HTML)), 400, "INVALID_REQUEST");
        verifyNoInteractions(service);
    }

    @Test void buildServiceOutcomes() throws Exception {
        Object[][] cases = {
                {new ApiException(ErrorCode.STAGE_NOT_READY, List.of(), Map.of("stageKey", "START")), 422, "STAGE_NOT_READY"},
                {new ApiException(ErrorCode.INITIALIZATION_REQUIRED), 503, "INITIALIZATION_REQUIRED"},
                {new TransactionSystemException("commit failed: secret detail"), 500, "INTERNAL_ERROR"},
        };
        for (Object[] c : cases) {
            reset(service);
            when(service.build(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow((RuntimeException) c[0]);
            var result = mvc.perform(post(BASE + "START/build"));
            error(result, (int) c[1], (String) c[2]);
            result.andExpect(content().string(not(containsString("secret"))));
        }
        reset(service);
        when(service.build(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.STAGE_NOT_READY, List.of(), Map.of("stageKey", "START")));
        mvc.perform(post(BASE + "START/build")).andExpect(jsonPath("$.error.details.stageKey").value("START"));
    }

    // ---- D-CP-02 ----

    @Test void acceptanceIs200WithTheLinkedResult() throws Exception {
        when(service.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(CheckpointResult.accepted(ACCEPTED, RESULT));
        accept("ABOUT", acceptBody("1", HASH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checkpoint.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.checkpoint.acceptedResultId").value("71"))
                .andExpect(jsonPath("$.data.result.resultId").value("71"))
                .andExpect(jsonPath("$.data.result.resultSource").value("CHECKPOINT_ABOUT"))
                .andExpect(jsonPath("$.data.result.documentType").value("STAGE_SUMMARY"))
                .andExpect(jsonPath("$.data.result.version").value(1))
                .andExpect(jsonPath("$.data.status").doesNotExist());
        verify(service).accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT, 1, HASH));
    }

    @Test void acceptanceRequestErrorsNeverReachTheService() throws Exception {
        error(accept("about", acceptBody("1", HASH)), 400, "INVALID_REQUEST");
        for (String body : new String[]{"{", "", "[]", "{\"expectedVersion\":1,\"inputHash\":\"" + HASH + "\"}",
                acceptBody("01", HASH), "{\"expectedVersion\":\"1\",\"inputHash\":1}",
                "{\"expectedVersion\":\"1\",\"inputHash\":\"" + HASH + "\",\"status\":\"ACCEPTED\"}",
                "{\"expectedVersion\":\"1\",\"expectedVersion\":\"1\",\"inputHash\":\"" + HASH + "\"}"}) {
            error(accept("ABOUT", body), 400, "INVALID_REQUEST");
        }
        error(accept("ABOUT", "{}"), 422, "VALIDATION_FAILED");
        accept("ABOUT", "{}").andExpect(jsonPath("$.error.fieldErrors.length()").value(2));
        error(accept("ABOUT", acceptBody("1", HASH.toUpperCase())), 422, "VALIDATION_FAILED");
        accept("ABOUT", acceptBody("1", "abc")).andExpect(jsonPath("$.error.fieldErrors[0].field").value("inputHash"));
        error(mvc.perform(post(BASE + "ABOUT/acceptance").contentType(MediaType.TEXT_PLAIN).content("x")),
                415, "UNSUPPORTED_MEDIA_TYPE");
        error(accept("ABOUT", "{\"expectedVersion\":\"1\",\"inputHash\":\"" + HASH + "\",\"x\":\"" + "a".repeat(1_048_576) + "\"}"),
                413, "REQUEST_TOO_LARGE");
        verifyNoInteractions(service);
    }

    @Test void acceptanceServiceOutcomesMapToTheContractTable() throws Exception {
        Object[][] cases = {
                {new ApiException(ErrorCode.CHECKPOINT_NOT_BUILT), 409, "CHECKPOINT_NOT_BUILT"},
                {new ApiException(ErrorCode.CHECKPOINT_INPUT_CHANGED, List.of(), Map.of("currentInputHash", HASH)), 409,
                        "CHECKPOINT_INPUT_CHANGED"},
                {new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of("currentVersion", "3")), 409, "VERSION_CONFLICT"},
                {new ApiException(ErrorCode.STAGE_NOT_READY, List.of(), Map.of("stageKey", "ABOUT")), 422, "STAGE_NOT_READY"},
                {new ApiException(ErrorCode.SERVICE_UNAVAILABLE), 503, "SERVICE_UNAVAILABLE"},
                {new TransactionSystemException("commit failed: secret detail"), 500, "INTERNAL_ERROR"},
        };
        for (Object[] c : cases) {
            reset(service);
            when(service.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow((RuntimeException) c[0]);
            var result = accept("ABOUT", acceptBody("1", HASH));
            error(result, (int) c[1], (String) c[2]);
            result.andExpect(content().string(not(containsString("secret"))));
        }
        reset(service);
        when(service.accept(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.CHECKPOINT_INPUT_CHANGED, List.of(),
                Map.of("currentInputHash", HASH)));
        accept("ABOUT", acceptBody("1", HASH)).andExpect(jsonPath("$.error.details.currentInputHash").value(HASH));
    }

    @Test void unregisteredMethodsAndPathsAre404() throws Exception {
        error(mvc.perform(get(BASE + "ABOUT/build")), 404, "RESOURCE_NOT_FOUND");
        error(mvc.perform(put(BASE + "ABOUT/acceptance").contentType(MediaType.APPLICATION_JSON).content(acceptBody("1", HASH))),
                404, "RESOURCE_NOT_FOUND");
        error(mvc.perform(get(BASE + "ABOUT")), 404, "RESOURCE_NOT_FOUND");
        error(mvc.perform(post(BASE + "ABOUT/acceptance/undo")), 404, "RESOURCE_NOT_FOUND");
        verifyNoInteractions(service);
    }
}
