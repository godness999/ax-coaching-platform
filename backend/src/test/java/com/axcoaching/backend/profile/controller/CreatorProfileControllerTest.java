package com.axcoaching.backend.profile.controller;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.profile.dto.CreatorProfileResponse;
import com.axcoaching.backend.profile.dto.ProfilePatchCommand;
import com.axcoaching.backend.profile.service.CreatorProfileService;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionSystemException;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * DB-free HTTP contract of D-PF-01/02: real controller, strict JSON converter, body-limit filter and
 * error handler; the service is mocked. Persistence and concurrency: CreatorProfileApiMysqlTest.
 */
class CreatorProfileControllerTest {
    private static final String PATH = "/api/creator-profile";
    private static final CreatorProfileResponse PROFILE = new CreatorProfileResponse("1", null, "칠보", null, null,
            null, 12, null, "C", null, null, null, "3", "2026-11-23T00:00:00.000000Z", "2026-11-23T01:02:03.123456Z");

    private CreatorProfileService service;
    private MockMvc mvc;

    @BeforeEach void setUp() {
        service = mock(CreatorProfileService.class);
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new CreatorProfileController(service))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/").principal(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(new com.axcoaching.backend.auth.security.AuthPrincipal(1L, "fixture", 1L, "fixture-context"), null, java.util.List.of())))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    private ResultActions patchJson(String body) throws Exception {
        return mvc.perform(patch(PATH).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static void error(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.requestId").value(org.hamcrest.Matchers.startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }

    @Test void getReturnsEnvelopeWithAllFieldsAndContractTypes() throws Exception {
        when(service.get(1L)).thenReturn(PROFILE);
        mvc.perform(get(PATH)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.data.creatorProfileId").value("1"))
                .andExpect(jsonPath("$.data.version").value("3"))
                .andExpect(jsonPath("$.data.activityYears").value(12))
                .andExpect(jsonPath("$.data.creatorName").value(nullValue()))
                .andExpect(content().string(containsString("\"introduction\":null")))
                .andExpect(jsonPath("$.data.updatedAt").value("2026-11-23T01:02:03.123456Z"))
                .andExpect(jsonPath("$.data.status").doesNotExist())
                .andExpect(jsonPath("$.meta.requestId").value(org.hamcrest.Matchers.startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test void getMissingRowIs503() throws Exception {
        when(service.get(1L)).thenThrow(new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        error(mvc.perform(get(PATH)), 503, "INITIALIZATION_REQUIRED");
    }

    @Test void patchPassesValidatedCommandAndReturns200() throws Exception {
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(PROFILE);
        patchJson("""
                {"expectedVersion":"2","creatorName":null,"workField":"  ","activityYears":12}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value("3"))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        var captor = ArgumentCaptor.forClass(ProfilePatchCommand.class);
        verify(service).update(org.mockito.ArgumentMatchers.eq(1L), captor.capture());
        var command = captor.getValue();
        assertThat(command.expectedVersion()).isEqualTo(2L);
        assertThat(command.creatorName().present()).isTrue();
        assertThat(command.creatorName().value()).isNull();
        assertThat(command.workField().value()).as("blank → null").isNull();
        assertThat(command.region().present()).as("omitted").isFalse();
    }

    @Test void patchServiceOutcomesKeepContractStatuses() throws Exception {
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.VERSION_CONFLICT, List.of(),
                Map.of("resourceType", "CREATOR_PROFILE", "resourceId", "1", "currentVersion", "4")));
        error(patchJson("{\"expectedVersion\":\"3\",\"creatorName\":\"유기\"}"), 409, "VERSION_CONFLICT");
        patchJson("{\"expectedVersion\":\"3\",\"creatorName\":\"유기\"}")
                .andExpect(jsonPath("$.error.details.currentVersion").value("4"))
                .andExpect(jsonPath("$.error.details.resourceType").value("CREATOR_PROFILE"));

        reset(service);
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        error(patchJson("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}"), 503, "INITIALIZATION_REQUIRED");

        reset(service);
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new CannotAcquireLockException("lock wait timeout"));
        error(patchJson("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}"), 503, "SERVICE_UNAVAILABLE");
    }

    @Test void commitFailureIsNeverReportedAsSuccess() throws Exception {
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new TransactionSystemException("commit failed: secret detail"));
        error(patchJson("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}"), 500, "INTERNAL_ERROR");
        patchJson("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}")
                .andExpect(content().string(not(containsString("secret"))));
    }

    @Test void parsingErrorsAre400AndNeverReachService() throws Exception {
        for (String body : new String[]{"{", "", "null", "[]", "{\"expectedVersion\":\"1\"} {}",
                "{\"expectedVersion\":\"1\",\"version\":\"1\"}",
                "{\"expectedVersion\":\"1\",\"creatorProfileId\":\"1\"}",
                "{\"expectedVersion\":\"1\",\"updatedAt\":null}",
                "{\"expectedVersion\":\"1\",\"unknown\":1}",
                "{\"expectedVersion\":\"1\",\"creatorName\":\"a\",\"creatorName\":\"b\"}",
                "{\"expectedVersion\":1,\"creatorName\":\"a\"}",
                "{\"expectedVersion\":\"01\",\"creatorName\":\"a\"}",
                "{\"expectedVersion\":\"1\",\"activityYears\":\"3\"}",
                "{\"expectedVersion\":\"1\",\"activityYears\":2.5}",
                "{\"expectedVersion\":\"1\",\"creatorName\":7}"}) {
            error(patchJson(body), 400, "INVALID_REQUEST");
        }
        verifyNoInteractions(service);
    }

    @Test void validationErrorsAre422WithFieldErrors() throws Exception {
        error(patchJson("{\"expectedVersion\":\"1\"}"), 422, "EMPTY_PATCH");
        error(patchJson("{\"creatorName\":\"유기\"}"), 422, "VALIDATION_FAILED");
        patchJson("{\"expectedVersion\":\"1\",\"activityYears\":0,\"regionCode\":\"R\",\"creatorName\":\""
                + "가".repeat(101) + "\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[*].field",
                        contains("creatorName", "activityYears", "regionCode")))
                .andExpect(jsonPath("$.error.fieldErrors[0].code").value("VALIDATION_FAILED"));
        verifyNoInteractions(service);
    }

    @Test void mediaTypeMethodAndPathErrorsUseContractCodes() throws Exception {
        error(mvc.perform(patch(PATH).contentType(MediaType.TEXT_PLAIN).content("{}")), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(mvc.perform(patch(PATH).content("{\"expectedVersion\":\"1\",\"creatorName\":\"a\"}")),
                415, "UNSUPPORTED_MEDIA_TYPE");
        error(mvc.perform(get(PATH).accept(MediaType.TEXT_PLAIN)), 400, "INVALID_REQUEST");
        for (var request : List.of(put(PATH), post(PATH), delete(PATH))) {
            error(mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content("{}")), 404, "RESOURCE_NOT_FOUND");
        }
        error(mvc.perform(get("/api/creator-profiles")), 404, "RESOURCE_NOT_FOUND");
        verifyNoInteractions(service);
    }

    @Test void bodyLimitIsOneMebibyte() throws Exception {
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(PROFILE);
        String prefix = "{\"expectedVersion\":\"1\",\"creatorName\":\"유기\"}";
        int exact = (int) RequestBodyLimitFilter.MAX_BODY_BYTES;
        String atLimit = prefix + " ".repeat(exact - prefix.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        patchJson(atLimit).andExpect(status().isOk());
        error(patchJson(atLimit + " "), 413, "REQUEST_TOO_LARGE");
        verify(service, times(1)).update(org.mockito.ArgumentMatchers.eq(1L), any());
    }
}
