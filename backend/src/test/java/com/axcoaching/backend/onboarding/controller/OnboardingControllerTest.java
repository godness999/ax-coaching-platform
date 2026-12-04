package com.axcoaching.backend.onboarding.controller;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.dto.OnboardingProgressResponse;
import com.axcoaching.backend.onboarding.dto.ProgressUpdateCommand;
import com.axcoaching.backend.onboarding.dto.StoryAnswerPatchCommand;
import com.axcoaching.backend.onboarding.dto.StoryAnswerResponse;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.onboarding.service.OnboardingProgressService;
import com.axcoaching.backend.onboarding.service.StoryAnswerPatchResult;
import com.axcoaching.backend.onboarding.service.StoryAnswerService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.CannotAcquireLockException;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * DB-free HTTP contract of D-ON-02 and D-ST-01~03: real controllers, strict JSON converter, body-limit
 * filter and error handler; services are mocked.
 * Persistence, re-read and concurrency: OnboardingApiMysqlTest.
 */
class OnboardingControllerTest {
    private static final String PROGRESS = "/api/onboarding/progress";
    private static final String STORY = "/api/onboarding/story-answers/";
    private static final OnboardingProgressResponse PROGRESS_BODY = new OnboardingProgressResponse(
            "/questions/start?q=2", new OnboardingProgressResponse.Positions(null, "?q=2", null, null), false,
            "2026-11-23T01:02:03.123456Z");
    private static final StoryAnswerResponse ANSWER = new StoryAnswerResponse("11", "ORIGIN", 0, "처음 배운 날이에요",
            null, true, "처음 배운 날이에요", "2026-11-23T01:02:03.123456Z", null, true, true, "3",
            "2026-11-23T01:02:03.123456Z");
    private static final ChoiceItemResponse DIRECTION = new ChoiceItemResponse("21", "DIRECTION", "DIRECTION", 0, 1,
            List.of(), "101", "작은 기쁨을 전하는 공방", false, null, true, null, "5", "2026-11-23T01:02:03.123456Z");

    private OnboardingProgressService progress;
    private StoryAnswerService story;
    private MockMvc mvc;

    @BeforeEach void setUp() {
        progress = mock(OnboardingProgressService.class);
        story = mock(StoryAnswerService.class);
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new OnboardingProgressController(progress), new StoryAnswerController(story))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/").principal(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(new com.axcoaching.backend.auth.security.AuthPrincipal(1L, "fixture", 1L, "fixture-context"), null, java.util.List.of())))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    private ResultActions json(MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions putProgress(String body) throws Exception {
        return json(put(PROGRESS), body);
    }

    private static void error(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.requestId").value(org.hamcrest.Matchers.startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }

    // ---- D-ON-02 ----

    @Test void progressReturns200EnvelopeWithAllPositionKeysAndNoVersion() throws Exception {
        when(progress.update(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(PROGRESS_BODY);
        putProgress("{\"lastQuestionPath\":\"/questions/start?q=2\",\"positions\":{\"START\":\"?q=2\"}}")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.data.lastQuestionPath").value("/questions/start?q=2"))
                .andExpect(jsonPath("$.data.positions.START").value("?q=2"))
                .andExpect(content().string(containsString("\"ABOUT\":null")))
                .andExpect(content().string(containsString("\"DESIGN\":null")))
                .andExpect(jsonPath("$.data.brandIntroSeen").value(false))
                .andExpect(jsonPath("$.data.positionUpdatedAt").value("2026-11-23T01:02:03.123456Z"))
                .andExpect(jsonPath("$.data.version").doesNotExist())
                .andExpect(jsonPath("$.data.status").doesNotExist())
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(header().doesNotExist("Location"));
        var captor = ArgumentCaptor.forClass(ProgressUpdateCommand.class);
        verify(progress).update(org.mockito.ArgumentMatchers.eq(1L), captor.capture());
        assertThat(captor.getValue().positions()).isEqualTo(Map.of("START", "?q=2"));
        assertThat(captor.getValue().brandIntroSeen().present()).isFalse();
    }

    @Test void progressParsingErrorsAre400AndNeverReachService() throws Exception {
        for (String body : new String[]{"{", "", "null", "[]", "{} {}",
                "{\"positionUpdatedAt\":null,\"brandIntroSeen\":true}",
                "{\"version\":\"1\",\"brandIntroSeen\":true}",
                "{\"managementPath\":\"/work\"}",
                "{\"positions\":{\"about\":\"?step=1\"}}",
                "{\"positions\":{\"PRODUCTS\":\"?x=1\"}}",
                "{\"positions\":{\"START\":\"?q=1\",\"START\":\"?q=2\"}}",
                "{\"lastQuestionPath\":\"/questions/a\",\"lastQuestionPath\":\"/questions/b\"}",
                "{\"brandIntroSeen\":\"true\"}", "{\"brandIntroSeen\":1}",
                "{\"lastQuestionPath\":7}", "{\"positions\":[]}"}) {
            error(putProgress(body), 400, "INVALID_REQUEST");
        }
        verifyNoInteractions(progress);
    }

    @Test void progressRuleViolationsAre422WithFieldErrors() throws Exception {
        for (String body : new String[]{"{}", "{\"lastQuestionPath\":null}", "{\"lastQuestionPath\":\"/work\"}",
                "{\"lastQuestionPath\":\"/questions/welcome\"}", "{\"lastQuestionPath\":\"/questions/welcome?x=1\"}",
                "{\"lastQuestionPath\":\"/questions/start?q=<1>\"}", "{\"lastQuestionPath\":\"/questionsx/start\"}",
                "{\"brandIntroSeen\":false}", "{\"brandIntroSeen\":null}", "{\"positions\":null}",
                "{\"positions\":{\"START\":\"q=1\"}}", "{\"positions\":{\"BRAND\":null}}",
                "{\"positions\":{\"DESIGN\":\"?" + "a".repeat(100) + "\"}}"}) {
            error(putProgress(body), 422, "VALIDATION_FAILED");
        }
        putProgress("{\"lastQuestionPath\":\"/work\",\"brandIntroSeen\":false,\"positions\":{\"ABOUT\":\"x\"}}")
                .andExpect(jsonPath("$.error.fieldErrors[*].field",
                        contains("lastQuestionPath", "positions.ABOUT", "brandIntroSeen")));
        verifyNoInteractions(progress);
    }

    @Test void progressServiceOutcomesKeepContractStatuses() throws Exception {
        when(progress.update(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        error(putProgress("{\"brandIntroSeen\":true}"), 503, "INITIALIZATION_REQUIRED");
        reset(progress);
        when(progress.update(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new CannotAcquireLockException("lock wait timeout"));
        error(putProgress("{\"brandIntroSeen\":true}"), 503, "SERVICE_UNAVAILABLE");
    }

    // ---- D-ST-01 ----

    @Test void patchPassesTheParsedCommandAndReturnsStoryAnswerResultWithDirectionItem() throws Exception {
        when(story.patch(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(new StoryAnswerPatchResult(ANSWER, DIRECTION));
        json(patch(STORY + "ORIGIN"), "{\"expectedVersion\":\"2\",\"answerText\":\"처음 배운 날이에요\",\"detailText\":null}")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.data.storyAnswer.storyAnswerId").value("11"))
                .andExpect(jsonPath("$.data.storyAnswer.version").value("3"))
                .andExpect(jsonPath("$.data.storyAnswer.valid").value(true))
                .andExpect(jsonPath("$.data.directionItem.choiceItemId").value("21"))
                .andExpect(jsonPath("$.data.directionItem.itemKey").value("DIRECTION"))
                .andExpect(jsonPath("$.data.directionItem.approved").value(false))
                .andExpect(jsonPath("$.data.directionItem.approvedAt").value(nullValue()))
                .andExpect(jsonPath("$.data.directionItem.version").value("5"))
                .andExpect(jsonPath("$.data.status").doesNotExist())
                .andExpect(jsonPath("$.data.*", hasSize(2)))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(header().doesNotExist("Location"));
        var captor = ArgumentCaptor.forClass(StoryAnswerPatchCommand.class);
        verify(story).patch(org.mockito.ArgumentMatchers.eq(1L), captor.capture());
        var command = captor.getValue();
        assertThat(command.questionKey()).isEqualTo(StoryQuestionKey.ORIGIN);
        assertThat(command.expectedVersion()).isEqualTo(2L);
        assertThat(command.answerText().value()).isEqualTo("처음 배운 날이에요");
        assertThat(command.detailText().present()).as("explicit null is a change").isTrue();
        assertThat(command.detailText().value()).isNull();
        assertThat(command.skipped().present()).as("omitted is kept").isFalse();
    }

    @Test void patchWithoutReleaseReturnsDirectionItemNull() throws Exception {
        when(story.patch(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(new StoryAnswerPatchResult(ANSWER, null));
        json(patch(STORY + "MONTHLY_GOAL"), "{\"expectedVersion\":\"0\",\"answerText\":\"30\"}")
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"directionItem\":null")))
                .andExpect(jsonPath("$.data.storyAnswer.questionKey").value("ORIGIN"));
    }

    @Test void patchParsingAndPathErrorsAre400AndNeverReachService() throws Exception {
        for (String body : new String[]{"{", "", "null", "[]", "{} {}", "{\"expectedVersion\":0,\"skipped\":true}",
                "{\"expectedVersion\":\"01\",\"skipped\":true}", "{\"expectedVersion\":\"-1\",\"skipped\":true}",
                "{\"expectedVersion\":\"9223372036854775808\",\"skipped\":true}",
                "{\"expectedVersion\":\"0\",\"skipped\":\"true\"}", "{\"expectedVersion\":\"0\",\"skipped\":1}",
                "{\"expectedVersion\":\"0\",\"answerText\":7}", "{\"expectedVersion\":\"0\",\"answerText\":[\"a\"]}",
                "{\"expectedVersion\":\"0\",\"answerText\":\"a\",\"answerText\":\"b\"}",
                "{\"expectedVersion\":\"0\",\"version\":\"0\",\"skipped\":true}",
                "{\"expectedVersion\":\"0\",\"summaryText\":\"x\"}", "{\"expectedVersion\":\"0\",\"valid\":true}",
                "{\"expectedVersion\":\"0\",\"questionKey\":\"ORIGIN\",\"skipped\":true}"}) {
            error(json(patch(STORY + "ORIGIN"), body), 400, "INVALID_REQUEST");
        }
        for (String code : new String[]{"origin", "Origin", "UNKNOWN", "0", "ORIGIN%20"}) {
            error(json(patch(STORY + code), "{\"expectedVersion\":\"0\",\"skipped\":true}"), 400, "INVALID_REQUEST");
        }
        verifyNoInteractions(story);
    }

    @Test void patchRuleViolationsAre422AndNeverReachService() throws Exception {
        for (String body : new String[]{"{\"skipped\":true}", "{\"expectedVersion\":null,\"skipped\":true}"}) {
            json(patch(STORY + "ORIGIN"), body).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.fieldErrors[0].field").value("expectedVersion"));
        }
        error(json(patch(STORY + "ORIGIN"), "{\"expectedVersion\":\"0\"}"), 422, "EMPTY_PATCH");
        error(json(patch(STORY + "ORIGIN"), "{\"expectedVersion\":\"0\",\"skipped\":null}"), 422, "VALIDATION_FAILED");
        error(json(patch(STORY + "ORIGIN"), "{\"expectedVersion\":\"0\",\"answerText\":\"" + "가".repeat(5_001) + "\"}"),
                422, "VALIDATION_FAILED");
        error(json(patch(STORY + "ORIGIN"), "{\"expectedVersion\":\"0\",\"detailText\":\"\\ud800\"}"),
                422, "VALIDATION_FAILED");
        for (String goal : new String[]{"0", "1000000", "abc", "1.5", "-3", "030"}) {
            json(patch(STORY + "MONTHLY_GOAL"), "{\"expectedVersion\":\"0\",\"answerText\":\"" + goal + "\"}")
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.fieldErrors[0].field").value("answerText"));
        }
        json(patch(STORY + "ORIGIN"), "{\"answerText\":\"" + "가".repeat(5_001) + "\",\"skipped\":null}")
                .andExpect(jsonPath("$.error.fieldErrors[*].field", contains("expectedVersion", "answerText", "skipped")));
        verifyNoInteractions(story);
    }

    @Test void patchServiceOutcomesKeepContractStatusesAndDetails() throws Exception {
        String body = "{\"expectedVersion\":\"3\",\"skipped\":true}";
        when(story.patch(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.VERSION_CONFLICT, List.of(),
                Map.of("resourceType", "STORY_ANSWER", "resourceId", "11", "currentVersion", "4")));
        error(json(patch(STORY + "ORIGIN"), body), 409, "VERSION_CONFLICT");
        json(patch(STORY + "ORIGIN"), body)
                .andExpect(jsonPath("$.error.details.resourceType").value("STORY_ANSWER"))
                .andExpect(jsonPath("$.error.details.currentVersion").value("4"));

        reset(story);
        when(story.patch(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        error(json(patch(STORY + "ORIGIN"), body), 503, "INITIALIZATION_REQUIRED");

        reset(story);
        when(story.patch(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new CannotAcquireLockException("lock wait timeout"));
        error(json(patch(STORY + "ORIGIN"), body), 503, "SERVICE_UNAVAILABLE");

        reset(story);
        when(story.patch(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new TransactionSystemException("commit failed: secret detail"));
        error(json(patch(STORY + "ORIGIN"), body), 500, "INTERNAL_ERROR");
        json(patch(STORY + "ORIGIN"), body).andExpect(content().string(not(containsString("secret"))));
    }

    // ---- D-ST-02 / D-ST-03 ----

    @Test void summaryAndFollowupPassPathKeyAndVersionAndReturnStoryAnswer() throws Exception {
        when(story.summarize(1L, StoryQuestionKey.ORIGIN, 2L)).thenReturn(ANSWER);
        json(post(STORY + "ORIGIN/summary"), "{\"expectedVersion\":\"2\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.storyAnswerId").value("11"))
                .andExpect(jsonPath("$.data.questionKey").value("ORIGIN"))
                .andExpect(jsonPath("$.data.sortOrder").value(0))
                .andExpect(jsonPath("$.data.version").value("3"))
                .andExpect(jsonPath("$.data.valid").value(true))
                .andExpect(jsonPath("$.data.summaryCurrent").value(true))
                .andExpect(content().string(containsString("\"detailText\":null")))
                .andExpect(content().string(containsString("\"followupText\":null")))
                .andExpect(jsonPath("$.data.directionItem").doesNotExist())
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(header().doesNotExist("Location"));

        when(story.recordFollowup(1L, StoryQuestionKey.CUSTOMER, 0L)).thenReturn(ANSWER);
        json(post(STORY + "CUSTOMER/followup"), "{\"expectedVersion\":\"0\"}").andExpect(status().isOk());
        verify(story).summarize(1L, StoryQuestionKey.ORIGIN, 2L);
        verify(story).recordFollowup(1L, StoryQuestionKey.CUSTOMER, 0L);
    }

    @Test void pathCodesAreExactUppercaseCodesAndFollowupSubsetIs422() throws Exception {
        for (String code : new String[]{"origin", "Origin", "UNKNOWN", "0", "ORIGIN%20"}) {
            error(json(post(STORY + code + "/summary"), "{\"expectedVersion\":\"0\"}"), 400, "INVALID_REQUEST");
            error(json(post(STORY + code + "/followup"), "{\"expectedVersion\":\"0\"}"), 400, "INVALID_REQUEST");
        }
        for (String code : new String[]{"IMPRESSION", "MONTHLY_GOAL"}) {
            json(post(STORY + code + "/followup"), "{\"expectedVersion\":\"0\"}")
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.fieldErrors[0].field").value("questionKey"));
        }
        // Format errors outrank the unsupported-question rule.
        error(json(post(STORY + "IMPRESSION/followup"), "{\"expectedVersion\":\"01\"}"), 400, "INVALID_REQUEST");
        verifyNoInteractions(story);
    }

    @Test void versionBodyErrorsAre400Or422AndNeverReachService() throws Exception {
        for (String path : new String[]{STORY + "ORIGIN/summary", STORY + "ORIGIN/followup"}) {
            for (String body : new String[]{"{", "", "null", "[]", "{\"expectedVersion\":0}",
                    "{\"expectedVersion\":\"-1\"}", "{\"expectedVersion\":\"1.0\"}", "{\"expectedVersion\":\"01\"}",
                    "{\"expectedVersion\":\"9223372036854775808\"}", "{\"expectedVersion\":\"1\",\"answerText\":\"x\"}",
                    "{\"expectedVersion\":\"1\",\"expectedVersion\":\"2\"}", "{\"expectedVersion\":\"1\",\"version\":\"1\"}"}) {
                error(json(post(path), body), 400, "INVALID_REQUEST");
            }
            for (String body : new String[]{"{}", "{\"expectedVersion\":null}"}) {
                json(post(path), body).andExpect(status().isUnprocessableContent())
                        .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                        .andExpect(jsonPath("$.error.fieldErrors[0].field").value("expectedVersion"));
            }
        }
        verifyNoInteractions(story);
    }

    @Test void storyServiceOutcomesKeepContractStatusesAndDetails() throws Exception {
        when(story.summarize(org.mockito.ArgumentMatchers.eq(1L), any(), anyLong())).thenThrow(new ApiException(ErrorCode.VERSION_CONFLICT, List.of(),
                Map.of("resourceType", "STORY_ANSWER", "resourceId", "11", "currentVersion", "4")));
        error(json(post(STORY + "ORIGIN/summary"), "{\"expectedVersion\":\"3\"}"), 409, "VERSION_CONFLICT");
        json(post(STORY + "ORIGIN/summary"), "{\"expectedVersion\":\"3\"}")
                .andExpect(jsonPath("$.error.details.resourceType").value("STORY_ANSWER"))
                .andExpect(jsonPath("$.error.details.resourceId").value("11"))
                .andExpect(jsonPath("$.error.details.currentVersion").value("4"));

        reset(story);
        when(story.summarize(org.mockito.ArgumentMatchers.eq(1L), any(), anyLong())).thenThrow(new ApiException(ErrorCode.VALIDATION_FAILED,
                List.of(new ApiError.FieldError("answerText", "VALIDATION_FAILED", "정리하려면 답을 먼저 적어 주세요.")),
                Map.of()));
        json(post(STORY + "ORIGIN/summary"), "{\"expectedVersion\":\"0\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("answerText"));

        reset(story);
        when(story.recordFollowup(org.mockito.ArgumentMatchers.eq(1L), any(), anyLong())).thenThrow(new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        error(json(post(STORY + "ORIGIN/followup"), "{\"expectedVersion\":\"0\"}"), 503, "INITIALIZATION_REQUIRED");
    }

    @Test void commitFailureIsNeverReportedAsSuccess() throws Exception {
        when(progress.update(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new TransactionSystemException("commit failed: secret detail"));
        when(story.summarize(org.mockito.ArgumentMatchers.eq(1L), any(), anyLong())).thenThrow(new TransactionSystemException("commit failed: secret"));
        when(story.recordFollowup(org.mockito.ArgumentMatchers.eq(1L), any(), anyLong())).thenThrow(new TransactionSystemException("commit failed: secret"));
        for (var result : List.of(putProgress("{\"brandIntroSeen\":true}"),
                json(post(STORY + "ORIGIN/summary"), "{\"expectedVersion\":\"0\"}"),
                json(post(STORY + "ORIGIN/followup"), "{\"expectedVersion\":\"0\"}"))) {
            error(result, 500, "INTERNAL_ERROR");
            result.andExpect(content().string(not(containsString("secret"))));
        }
    }

    // ---- routes, media types, limits ----

    @Test void storyAnswerPatchD_ST_01IsRegisteredOnlyForPatchOnTheAnswerPath() throws Exception {
        when(story.patch(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(new StoryAnswerPatchResult(ANSWER, null));
        for (String code : new String[]{"ORIGIN", "MONTHLY_GOAL"}) {
            json(patch(STORY + code), "{\"expectedVersion\":\"0\",\"skipped\":true}").andExpect(status().isOk());
        }
        verify(story, times(2)).patch(org.mockito.ArgumentMatchers.eq(1L), any());
        reset(story);
        for (var request : List.of(get(STORY + "ORIGIN"), put(STORY + "ORIGIN"), post(STORY + "ORIGIN"),
                delete(STORY + "ORIGIN"), patch(STORY + "ORIGIN/summary"), patch("/api/onboarding/story-answers"))) {
            error(mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":\"0\"}")),
                    404, "RESOURCE_NOT_FOUND");
        }
        error(mvc.perform(patch(STORY + "ORIGIN").contentType(MediaType.TEXT_PLAIN).content("{}")),
                415, "UNSUPPORTED_MEDIA_TYPE");
        error(json(patch(STORY + "ORIGIN").accept(MediaType.TEXT_PLAIN), "{\"expectedVersion\":\"0\",\"skipped\":true}"),
                400, "INVALID_REQUEST");
        verifyNoInteractions(story);
    }

    @Test void mediaTypeMethodAndPathErrorsUseContractCodes() throws Exception {
        error(mvc.perform(put(PROGRESS).contentType(MediaType.TEXT_PLAIN).content("{}")), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(mvc.perform(put(PROGRESS).content("{\"brandIntroSeen\":true}")), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(mvc.perform(post(STORY + "ORIGIN/summary").contentType(MediaType.TEXT_PLAIN).content("{}")),
                415, "UNSUPPORTED_MEDIA_TYPE");
        error(json(put(PROGRESS).accept(MediaType.TEXT_PLAIN), "{\"brandIntroSeen\":true}"), 400, "INVALID_REQUEST");
        for (var request : List.of(get(PROGRESS), patch(PROGRESS), post(PROGRESS), delete(PROGRESS),
                get(STORY + "ORIGIN/summary"), put(STORY + "ORIGIN/summary"), get(STORY + "ORIGIN/followup"),
                get(STORY + "ORIGIN"), post(STORY + "ORIGIN/unknown"))) {
            error(mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content("{}")), 404, "RESOURCE_NOT_FOUND");
        }
        verifyNoInteractions(progress, story);
    }

    @Test void bodyLimitIsOneMebibyte() throws Exception {
        when(progress.update(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(PROGRESS_BODY);
        String prefix = "{\"brandIntroSeen\":true}";
        int exact = (int) RequestBodyLimitFilter.MAX_BODY_BYTES;
        String atLimit = prefix + " ".repeat(exact - prefix.getBytes(StandardCharsets.UTF_8).length);
        putProgress(atLimit).andExpect(status().isOk());
        error(putProgress(atLimit + " "), 413, "REQUEST_TOO_LARGE");
        verify(progress, times(1)).update(org.mockito.ArgumentMatchers.eq(1L), any());
        verify(story, never()).summarize(org.mockito.ArgumentMatchers.eq(1L), eq(StoryQuestionKey.ORIGIN), anyLong());
    }
}
