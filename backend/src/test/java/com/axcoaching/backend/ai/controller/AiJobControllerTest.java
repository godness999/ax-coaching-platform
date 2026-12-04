package com.axcoaching.backend.ai.controller;

import com.axcoaching.backend.ai.dto.AiJobResponse;
import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.service.AiJobService;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionSystemException;
import tools.jackson.databind.json.JsonMapper;
import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** DB-free HTTP contract of D-AI-01/02 with a mocked service. Persistence: ChoiceApiMysqlTest. */
class AiJobControllerTest {
    private static final String TS = "2026-11-23T06:00:00.000000Z";
    private static final AiJobResponse SUCCEEDED = new AiJobResponse("501", null, "BRAND_LAYER", "SUCCEEDED", true,
            "depth-template-v1", null, null, null, TS, TS, null, null, AiJobResultResponse.choiceCandidates(12L, 2), 0,
            false, "2", TS, TS);
    private static final AiJobResponse CANCELLED = new AiJobResponse("501", null, "BRAND_LAYER", "CANCELLED", true,
            "depth-template-v1", null, null, TS, null, TS, null, null, null, 0, false, "1", TS, TS);

    private AiJobService service;
    private MockMvc mvc;

    @BeforeEach void setUp() {
        service = mock(AiJobService.class);
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new AiJobController(service))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/").principal(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(new com.axcoaching.backend.auth.security.AuthPrincipal(1L, "fixture", 1L, "fixture-context"), null, java.util.List.of())))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    private static void error(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }

    @Test void statusIs200WithEveryFieldAndNoSnapshot() throws Exception {
        when(service.get(1L, 501L)).thenReturn(SUCCEEDED);
        mvc.perform(get("/api/ai-jobs/501"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.aiJobId").value("501"))
                .andExpect(jsonPath("$.data.productId").value(nullValue()))
                .andExpect(jsonPath("$.data.simulated").value(true))
                .andExpect(jsonPath("$.data.result.type").value("CHOICE_CANDIDATES"))
                .andExpect(jsonPath("$.data.result.resourceIds.choiceItemId").value("12"))
                .andExpect(jsonPath("$.data.result.resourceIds.generationNo").value(2))
                .andExpect(jsonPath("$.data.result.url").value("/api/onboarding"))
                .andExpect(jsonPath("$.data.pollAfterMs").value(0))
                .andExpect(jsonPath("$.data.version").value("2"))
                .andExpect(jsonPath("$.data.inputSnapshot").doesNotExist())
                .andExpect(jsonPath("$.data.idempotencyKey").doesNotExist())
                .andExpect(jsonPath("$.data.requestHash").doesNotExist())
                .andExpect(content().string(containsString("\"errorCode\":null")));
    }

    @Test void malformedIdsAre400AndUnknownJobs404() throws Exception {
        for (String id : new String[]{"0", "01", "-1", "abc", "9223372036854775808"}) {
            error(mvc.perform(get("/api/ai-jobs/" + id)), 400, "INVALID_REQUEST");
            error(mvc.perform(post("/api/ai-jobs/" + id + "/cancellation")), 400, "INVALID_REQUEST");
        }
        verifyNoInteractions(service);
        when(service.get(org.mockito.ArgumentMatchers.eq(1L), anyLong())).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        when(service.cancel(org.mockito.ArgumentMatchers.eq(1L), anyLong())).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        error(mvc.perform(get("/api/ai-jobs/7")), 404, "RESOURCE_NOT_FOUND");
        error(mvc.perform(post("/api/ai-jobs/7/cancellation")), 404, "RESOURCE_NOT_FOUND");
    }

    @Test void cancellationTakesNoBody() throws Exception {
        when(service.cancel(1L, 501L)).thenReturn(CANCELLED);
        mvc.perform(post("/api/ai-jobs/501/cancellation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelRequestedAt").value(TS))
                .andExpect(jsonPath("$.data.errorCode").value(nullValue()))
                .andExpect(header().doesNotExist("Location"));
        mvc.perform(post("/api/ai-jobs/501/cancellation").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
        error(mvc.perform(post("/api/ai-jobs/501/cancellation").contentType(MediaType.APPLICATION_JSON).content("{}")),
                400, "INVALID_REQUEST");
        verify(service, times(2)).cancel(1L, 501L);
    }

    @Test void unregisteredMethodsAre404() throws Exception {
        error(mvc.perform(delete("/api/ai-jobs/501")), 404, "RESOURCE_NOT_FOUND");
        error(mvc.perform(get("/api/ai-jobs/501/cancellation")), 404, "RESOURCE_NOT_FOUND");
        error(mvc.perform(get("/api/ai-jobs")), 404, "RESOURCE_NOT_FOUND");
        verifyNoInteractions(service);
    }

    @Test void commitAndLockFailuresAreNeverSuccess() throws Exception {
        when(service.cancel(1L, 501L)).thenThrow(new TransactionSystemException("commit failed: secret"));
        error(mvc.perform(post("/api/ai-jobs/501/cancellation")), 500, "INTERNAL_ERROR");
        reset(service);
        when(service.cancel(1L, 501L)).thenThrow(new CannotAcquireLockException("lock wait timeout"));
        error(mvc.perform(post("/api/ai-jobs/501/cancellation")), 503, "SERVICE_UNAVAILABLE");
    }
}
