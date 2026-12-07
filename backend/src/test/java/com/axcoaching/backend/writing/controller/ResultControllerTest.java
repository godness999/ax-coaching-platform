package com.axcoaching.backend.writing.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.writing.dto.ResultListQuery;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.writing.entity.DocumentType;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.ResultQueryService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

/**
 * DB-free HTTP contract of D-RS-01 (API 6.9): page shape, query rules and failures that must never look like
 * an empty list. Listing real versions and re-reads: OnboardingResultsApiMysqlTest.
 */
class ResultControllerTest {
    private static final ResultVersionResponse V1 = new ResultVersionResponse("71", "9", "CHECKPOINT_ABOUT",
            "STAGE_SUMMARY", "작가님 소개 정리 문서", 1, "작가님과 작업\n  작가님: 예시 작가 ", "2026-11-24T12:01:00.000000Z",
            "COMPOSED", null, null, true);

    private ResultQueryService service;
    private MockMvc mvc;

    @BeforeEach void setUp() {
        service = mock(ResultQueryService.class);
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new ResultController(service))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/").principal(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(new com.axcoaching.backend.auth.security.AuthPrincipal(1L, "fixture", 1L, "fixture-context"), null, java.util.List.of())))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    private static void error(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")));
    }

    @Test void listIs200PageOfResultVersions() throws Exception {
        when(service.list(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(new PageResponse<>(List.of(V1), 0, 100, "1", 1, false));
        mvc.perform(get("/api/results"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].resultId").value("71"))
                .andExpect(jsonPath("$.data.items[0].documentId").value("9"))
                .andExpect(jsonPath("$.data.items[0].version").value(1))
                .andExpect(jsonPath("$.data.items[0].body").value("작가님과 작업\n  작가님: 예시 작가 "))
                .andExpect(jsonPath("$.data.items[0].confirmedAt").value("2026-11-24T12:01:00.000000Z"))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(100))
                .andExpect(jsonPath("$.data.totalElements").value("1"))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.hasNext").value(false))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        verify(service).list(1L, new ResultListQuery(0, 100, null, null));
    }

    @Test void filtersAndPagingAreParsed() throws Exception {
        when(service.list(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(new PageResponse<>(List.of(), 2, 5, "0", 0, false));
        mvc.perform(get("/api/results").param("page", "2").param("size", "5").param("documentType", "BRAND_DOCUMENT")
                        .param("resultSource", "BRAND_FIRST_DOCUMENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value("0"));
        verify(service).list(1L, new ResultListQuery(2, 5, DocumentType.BRAND_DOCUMENT, ResultSource.BRAND_FIRST_DOCUMENT));
    }

    @Test void queryErrorsNeverReachTheService() throws Exception {
        error(mvc.perform(get("/api/results").param("documentType", "FUNDING_STORY")), 400, "INVALID_REQUEST");
        error(mvc.perform(get("/api/results").param("resultSource", "brand-document")), 400, "INVALID_REQUEST");
        error(mvc.perform(get("/api/results").param("sort", "confirmedAt")), 400, "INVALID_REQUEST");
        error(mvc.perform(get("/api/results").param("page", "1").param("page", "2")), 400, "INVALID_REQUEST");
        error(mvc.perform(get("/api/results").param("page", "x")), 400, "INVALID_REQUEST");
        error(mvc.perform(get("/api/results").param("size", "101")), 422, "VALIDATION_FAILED");
        error(mvc.perform(get("/api/results").param("page", "-1")), 422, "VALIDATION_FAILED");
        error(mvc.perform(get("/api/results").accept(MediaType.TEXT_HTML)), 400, "INVALID_REQUEST");
        verifyNoInteractions(service);
    }

    @Test void offsetBoundaryReachesTheServiceAndOffsetOverflowIs422() throws Exception {
        when(service.list(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(new PageResponse<>(List.of(), 21474836, 100, "3", 1, false));
        mvc.perform(get("/api/results").param("page", "21474836").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.page").value(21474836))
                .andExpect(jsonPath("$.data.totalElements").value("3"));
        verify(service).list(1L, new ResultListQuery(21474836, 100, null, null));

        offset422(mvc.perform(get("/api/results").param("page", "21474837").param("size", "100")));
        offset422(mvc.perform(get("/api/results").param("page", "21474837").param("documentType", "BRAND_DOCUMENT")));
        offset422(mvc.perform(get("/api/results").param("page", "1073741824").param("size", "2")));
        error(mvc.perform(get("/api/results").param("page", "2147483648").param("size", "1")), 422, "VALIDATION_FAILED");
        error(mvc.perform(get("/api/results").param("page", "21474837").param("size", "0")), 422, "VALIDATION_FAILED");
        error(mvc.perform(get("/api/results").param("page", "21474837").param("documentType", "NOPE")), 400,
                "INVALID_REQUEST");
        error(mvc.perform(get("/api/results").param("page", "21474837").param("size", "+100")), 400, "INVALID_REQUEST");
        verifyNoMoreInteractions(service);
    }

    @Test void failuresAreErrorsNotEmptyLists() throws Exception {
        when(service.list(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new DataAccessResourceFailureException("db down: secret"));
        var down = mvc.perform(get("/api/results"));
        error(down, 503, "SERVICE_UNAVAILABLE");
        down.andExpect(content().string(not(containsString("secret"))))
                .andExpect(jsonPath("$.data.items").doesNotExist());
        reset(service);
        when(service.list(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new IllegalStateException("broken row"));
        error(mvc.perform(get("/api/results")), 500, "INTERNAL_ERROR");
    }

    @Test void onlyGetIsRegistered() throws Exception {
        error(mvc.perform(post("/api/results").contentType(MediaType.APPLICATION_JSON).content("{}")), 404, "RESOURCE_NOT_FOUND");
        error(mvc.perform(get("/api/results/71")), 404, "RESOURCE_NOT_FOUND");
        error(mvc.perform(get("/api/results/71/file")), 404, "RESOURCE_NOT_FOUND");
        verifyNoInteractions(service);
    }

    /** API 3.3: a start offset {@code page × size} above Integer.MAX_VALUE is 422 on {@code page}, nothing else. */
    private static void offset422(ResultActions actions) throws Exception {
        actions.andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.error.fieldErrors[0].code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fieldErrors[0].message")
                        .value("조회할 수 없는 페이지 번호예요. 더 작은 페이지 번호를 입력해 주세요."))
                .andExpect(jsonPath("$.error.details").isEmpty())
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }
}
