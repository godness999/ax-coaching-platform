package com.axcoaching.backend.onboarding.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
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

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.onboarding.dto.CheckpointResponse;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.dto.OnboardingProgressResponse;
import com.axcoaching.backend.onboarding.dto.OnboardingStateResponse;
import com.axcoaching.backend.onboarding.dto.StoryAnswerResponse;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.onboarding.service.OnboardingQueryService;
import com.axcoaching.backend.profile.dto.CreatorProfileResponse;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionSystemException;
import tools.jackson.databind.json.JsonMapper;

/**
 * DB-free HTTP contract of D-ON-01 (API 6.1, 3.3, 3.4): the real controller, strict JSON converter, body-limit
 * filter and error handler; the service is mocked. Stored values, re-reads and DB non-change:
 * OnboardingStateApiMysqlTest.
 */
class OnboardingStateControllerTest {
    private static final String PATH = "/api/onboarding";
    private static final String TS = "2026-11-24T11:00:00.000000Z";

    private OnboardingQueryService service;
    private MockMvc mvc;

    @BeforeEach void setUp() {
        service = mock(OnboardingQueryService.class);
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new OnboardingStateController(service))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/").principal(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(new com.axcoaching.backend.auth.security.AuthPrincipal(1L, "fixture", 1L, "fixture-context"), null, java.util.List.of())))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    /** The new user's state as the service builds it (startup rows only). */
    private static OnboardingStateResponse newUser() {
        var ready = new EnumMap<CheckpointStage, Boolean>(CheckpointStage.class);
        for (CheckpointStage stage : CheckpointStage.values()) ready.put(stage, false);
        return OnboardingStateResponse.of(
                new CreatorProfileResponse("1", null, null, null, null, null, null, null, null, null, null, null, "0", TS, TS),
                new OnboardingProgressResponse(null, new OnboardingProgressResponse.Positions(null, null, null, null), false, null),
                Arrays.stream(StoryQuestionKey.values()).map(k -> new StoryAnswerResponse(String.valueOf(11 + k.ordinal()),
                        k.name(), k.getSortOrder(), null, null, false, null, null, null, false, false, "0", TS)).toList(),
                Arrays.stream(ChoiceItemKey.values()).map(k -> new ChoiceItemResponse(String.valueOf(21 + k.ordinal()),
                        k.getGroup().name(), k.name(), k.getSortOrder(), null, List.of(), null, "", false, null, false,
                        null, "0", TS)).toList(),
                Arrays.stream(CheckpointStage.values()).map(s -> new CheckpointResponse(s.name(), null, null, null, null,
                        null, "a".repeat(64), "NOT_BUILT", "0")).toList(),
                List.of(), List.of(), ready);
    }

    private static void error(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }

    /** 200 with the shared envelope and every OnboardingState field; no Location, no extra wrapper. */
    @Test void getReturns200EnvelopeWithTheWholeState() throws Exception {
        when(service.read(1L)).thenReturn(newUser());
        mvc.perform(get(PATH))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.*", org.hamcrest.Matchers.hasSize(2)))
                .andExpect(jsonPath("$.data.*", org.hamcrest.Matchers.hasSize(9)))
                .andExpect(jsonPath("$.data.profile.creatorProfileId").value("1"))
                .andExpect(jsonPath("$.data.progress.lastQuestionPath").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.storyAnswers", org.hamcrest.Matchers.hasSize(5)))
                .andExpect(jsonPath("$.data.choiceItems", org.hamcrest.Matchers.hasSize(13)))
                .andExpect(jsonPath("$.data.checkpoints", org.hamcrest.Matchers.hasSize(5)))
                .andExpect(jsonPath("$.data.products", org.hamcrest.Matchers.hasSize(0)))
                .andExpect(content().string(containsString("\"primaryProductId\":null")))
                .andExpect(jsonPath("$.data.resultHeads", org.hamcrest.Matchers.hasSize(0)))
                .andExpect(jsonPath("$.data.status.complete").value(false))
                .andExpect(jsonPath("$.data.status.firstBlocked.stageKey").value("ABOUT"))
                .andExpect(jsonPath("$.data.status.firstBlocked.reason").value("NOT_READY"))
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        verify(service).read(1L);
    }

    /** No parameters: a query string and an explicit JSON Accept change nothing. */
    @Test void queryStringIsIgnoredAndJsonAcceptIsServed() throws Exception {
        when(service.read(1L)).thenReturn(newUser());
        mvc.perform(get(PATH + "?page=1&managementPath=/work")).andExpect(status().isOk());
        mvc.perform(get(PATH).accept(MediaType.APPLICATION_JSON)).andExpect(status().isOk());
        mvc.perform(get(PATH).accept(MediaType.ALL)).andExpect(status().isOk());
        verify(service, times(3)).read(1L);
    }

    /** Missing startup rows and database failures are errors, never an empty state; nothing internal leaks. */
    @Test void serviceFailuresKeepContractStatuses() throws Exception {
        when(service.read(1L)).thenThrow(new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        error(mvc.perform(get(PATH)), 503, "INITIALIZATION_REQUIRED");

        reset(service);
        when(service.read(1L)).thenThrow(new CannotAcquireLockException("lock wait timeout"));
        error(mvc.perform(get(PATH)), 503, "SERVICE_UNAVAILABLE");

        reset(service);
        when(service.read(1L)).thenThrow(new DataAccessResourceFailureException("connection refused: secret-host"));
        error(mvc.perform(get(PATH)), 503, "SERVICE_UNAVAILABLE");
        mvc.perform(get(PATH)).andExpect(content().string(not(containsString("secret"))));

        reset(service);
        when(service.read(1L)).thenThrow(new TransactionSystemException("commit failed: secret detail"));
        error(mvc.perform(get(PATH)), 500, "INTERNAL_ERROR");
        mvc.perform(get(PATH)).andExpect(content().string(not(containsString("secret"))));

        reset(service);
        when(service.read(1L)).thenThrow(new IllegalStateException("PRODUCTS readiness disagrees: secret"));
        error(mvc.perform(get(PATH)), 500, "INTERNAL_ERROR");
        mvc.perform(get(PATH)).andExpect(content().string(not(containsString("secret"))));
    }

    /** Only GET is registered: other methods and sub-paths are 404 (API 1, 3.4) and never reach the service. */
    @Test void otherMethodsAndPathsAre404() throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(post(PATH), put(PATH), patch(PATH), delete(PATH),
                get(PATH + "/"), get(PATH + "/state"), get("/api/onboardings"))) {
            error(mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content("{}")), 404, "RESOURCE_NOT_FOUND");
        }
        verifyNoInteractions(service);
    }

    /** A non-JSON Accept is 400 with a JSON error body (API 3.4, instead of 406). */
    @Test void nonJsonAcceptIs400() throws Exception {
        error(mvc.perform(get(PATH).accept(MediaType.TEXT_PLAIN)), 400, "INVALID_REQUEST");
        error(mvc.perform(get(PATH).accept(MediaType.TEXT_HTML)), 400, "INVALID_REQUEST");
        verifyNoInteractions(service);
    }
}
