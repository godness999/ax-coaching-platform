package com.axcoaching.backend.work.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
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

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.work.dto.WorkCreateCommand;
import com.axcoaching.backend.work.dto.WorkListQuery;
import com.axcoaching.backend.work.dto.WorkPatchCommand;
import com.axcoaching.backend.work.dto.WorkProjectResponse;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.service.WorkProjectService;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import tools.jackson.databind.json.JsonMapper;

/** DB-free HTTP contract of D-WK-01~04 with a mock service (status, headers, envelope, binding, errors). */
class WorkProjectControllerTest {
    private static final String PATH = "/api/work-projects";
    private static final String ID = "9007199254740993"; // beyond JS Number precision: must stay a string
    private static final String KEY = "4b0c3f0e-5d2a-4b8e-9a51-2f5f0c7d1a10";

    private final WorkProjectService service = mock(WorkProjectService.class);
    private MockMvc mvc;

    @BeforeEach void setUp() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new WorkProjectController(service))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/").principal(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(new com.axcoaching.backend.auth.security.AuthPrincipal(1L, "fixture", 1L, "fixture-context"), null, java.util.List.of())))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    // ---- D-WK-02 -------------------------------------------------------------------------------------

    @Test void creationIs201WithLocationAndResendIs200Replayed() throws Exception {
        var command = new WorkCreateCommand(WorkProject.WorkType.DETAIL_PAGE, 12L, "예시 상품 상세페이지");
        when(service.create(1L, KEY, command)).thenReturn(
                new WorkProjectService.CreationResult(response("0", null), false),
                new WorkProjectService.CreationResult(response("2", "나중에 고친 이야기"), true));
        String body = "{\"workType\":\"DETAIL_PAGE\",\"productId\":\"12\",\"title\":\"예시 상품 상세페이지\"}";

        create(KEY, body).andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, PATH + "/" + ID))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.data.workProjectId").value(ID))
                .andExpect(jsonPath("$.data.productId").value("12"))
                .andExpect(jsonPath("$.data.productAvailable").value(true))
                .andExpect(jsonPath("$.data.version").value("0"))
                .andExpect(jsonPath("$.data.step").value(0))
                .andExpect(jsonPath("$.data.concept").value((Object) null))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")));

        create(KEY, body).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.meta.replayed").value(true))
                .andExpect(jsonPath("$.data.version").value("2"))
                .andExpect(jsonPath("$.data.context").value("나중에 고친 이야기"));
    }

    @Test void creationKeyIsRequiredAndCheckedBeforeTheBody() throws Exception {
        for (String key : new String[] {null, "", "short", "has space-key-0001", "a".repeat(65), KEY + "," + KEY}) {
            var request = post(PATH).contentType(MediaType.APPLICATION_JSON).content("{\"workType\":\"POSTER\"}");
            if (key != null) request.header("Idempotency-Key", key);
            mvc.perform(request).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        }
        verifyNoInteractions(service);
    }

    @Test void creationBodyErrors() throws Exception {
        create(KEY, "{\"workType\":\"POSTER\",\"title\":\"  \"}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("workType"))
                .andExpect(jsonPath("$.error.fieldErrors[0].code").value("VALIDATION_FAILED"));
        for (String body : List.of("{\"workType\":\"PRINT\",\"status\":\"DRAFT\"}", "{\"workType\":\"PRINT\",\"step\":0}",
                "{\"workType\":\"PRINT\",\"workType\":\"PRINT\"}", "{\"workType\":\"PRINT\",\"productId\":12}",
                "{\"workType\":\"PRINT\",\"productId\":\"012\"}", "", "[]", "{\"workType\":\"PRINT\"} {}")) {
            create(KEY, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        }
        mvc.perform(post(PATH).header("Idempotency-Key", KEY).contentType(MediaType.TEXT_PLAIN).content("{}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_MEDIA_TYPE"));
        verifyNoInteractions(service);
    }

    @Test void creationServiceErrorsKeepTheEnvelopeWithoutData() throws Exception {
        when(service.create(org.mockito.ArgumentMatchers.eq(1L), eq(KEY), any())).thenThrow(new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED),
                new ApiException(ErrorCode.VALIDATION_FAILED, List.of(new ApiError.FieldError("productId",
                        "VALIDATION_FAILED", "선택한 상품을 찾을 수 없어요.")), Map.of()));
        create(KEY, "{\"workType\":\"PRINT\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"))
                .andExpect(jsonPath("$.data").doesNotExist());
        create(KEY, "{\"workType\":\"PRINT\",\"productId\":\"999\"}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("productId"));
    }

    // ---- D-WK-01 / D-WK-03 ---------------------------------------------------------------------------

    @Test void listUsesDefaultsAndReturnsThePageShape() throws Exception {
        when(service.list(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(new PageResponse<>(List.of(response("1", null)), 0, 100, "1", 1, false));
        mvc.perform(get(PATH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].workProjectId").value(ID))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(100))
                .andExpect(jsonPath("$.data.totalElements").value("1"))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.hasNext").value(false))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        verify(service).list(1L, new WorkListQuery(0, 100));

        mvc.perform(get(PATH).param("page", "2").param("size", "1")).andExpect(status().isOk());
        verify(service).list(1L, new WorkListQuery(2, 1));
    }

    @Test void emptyListIsAnEmptyArray() throws Exception {
        when(service.list(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(new PageResponse<>(List.of(), 0, 100, "0", 0, false));
        mvc.perform(get(PATH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value("0"));
    }

    @Test void listQueryErrors() throws Exception {
        mvc.perform(get(PATH).param("size", "101")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("size"));
        mvc.perform(get(PATH).param("page", "-1")).andExpect(status().isUnprocessableContent());
        mvc.perform(get(PATH).param("page", "abc")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).param("sort", "createdAt,asc")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).param("page", "0").param("page", "1")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test void offsetBoundaryReachesTheServiceAndOffsetOverflowIs422() throws Exception {
        when(service.list(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(new PageResponse<>(List.of(), 21474836, 100, "0", 0, false));
        mvc.perform(get(PATH).param("page", "21474836").param("size", "100")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.page").value(21474836))
                .andExpect(jsonPath("$.data.size").value(100));
        verify(service).list(1L, new WorkListQuery(21474836, 100));

        offset422(mvc.perform(get(PATH).param("page", "21474837").param("size", "100")));
        offset422(mvc.perform(get(PATH).param("page", "21474837")));  // default size 100
        offset422(mvc.perform(get(PATH).param("page", "2147483647")));
        mvc.perform(get(PATH).param("page", "2147483648")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].message").value("0 이상의 페이지 번호를 입력해 주세요."));
        mvc.perform(get(PATH).param("page", "21474837").param("size", "101")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("size"));
        mvc.perform(get(PATH).param("page", "21474837").param("size", "1.0")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).param("page", "21474837", "21474837")).andExpect(status().isBadRequest());
        verifyNoMoreInteractions(service);
    }

    @Test void initializationAndStorageFailuresAreNeverAnEmptyList() throws Exception {
        when(service.list(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new ApiException(ErrorCode.INITIALIZATION_REQUIRED),
                new CannotCreateTransactionException("database down"));
        mvc.perform(get(PATH)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"))
                .andExpect(jsonPath("$.data").doesNotExist());
        mvc.perform(get(PATH)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(content().string(not(org.hamcrest.Matchers.containsString("database down"))));
    }

    @Test void getByIdAndPathErrors() throws Exception {
        when(service.get(1L, 9007199254740993L)).thenReturn(response("3", null));
        when(service.get(1L, 5L)).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        mvc.perform(get(PATH + "/" + ID)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.workProjectId").value(ID))
                .andExpect(jsonPath("$.data.version").value("3"));
        mvc.perform(get(PATH + "/5")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("RESOURCE_NOT_FOUND"));
        for (String id : List.of("0", "012", "-1", "abc", "9223372036854775808")) {
            mvc.perform(get(PATH + "/" + id)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        }
    }

    // ---- D-WK-04 -------------------------------------------------------------------------------------

    @Test void patchPassesTheValidatedCommandAndReturns200() throws Exception {
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), eq(31L), any())).thenReturn(response("3", "작은 선물을 찾는 분께"));
        mvc.perform(patch(PATH + "/31").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":\"2\",\"context\":\"작은 선물을 찾는 분께\",\"title\":null,\"step\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value("3"))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        var captor = ArgumentCaptor.forClass(WorkPatchCommand.class);
        verify(service).update(org.mockito.ArgumentMatchers.eq(1L), eq(31L), captor.capture());
        var command = captor.getValue();
        assertThat(command.expectedVersion()).isEqualTo(2L);
        assertThat(command.title().present()).isTrue();
        assertThat(command.title().value()).isNull();
        assertThat(command.productId().present()).as("omitted").isFalse();
        assertThat(command.step().value()).isEqualTo(3);
    }

    @Test void patchErrors() throws Exception {
        patchJson("31", "{\"expectedVersion\":\"2\"}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("EMPTY_PATCH"));
        patchJson("31", "{\"expectedVersion\":\"2\",\"step\":4}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("step"));
        for (String body : List.of("{\"expectedVersion\":\"2\",\"step\":\"1\"}", "{\"expectedVersion\":2,\"step\":1}",
                "{\"expectedVersion\":\"2\",\"workType\":\"PRINT\"}", "{\"expectedVersion\":\"2\",\"step\":1,\"step\":2}")) {
            patchJson("31", body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        }
        patchJson("0", "{\"expectedVersion\":\"2\",\"step\":1}").andExpect(status().isBadRequest());
        mvc.perform(patch(PATH + "/31").contentType(MediaType.TEXT_PLAIN).content("{}"))
                .andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(service);
    }

    @Test void patchServiceErrorsMapToTheirStatus() throws Exception {
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), eq(31L), any())).thenThrow(
                new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of("resourceType", "WORK_PROJECT",
                        "resourceId", "31", "currentVersion", "4")),
                new ApiException(ErrorCode.PRODUCT_NOT_READY),
                new ApiException(ErrorCode.WORK_STEP_INCOMPLETE, List.of(
                        new ApiError.FieldError("title", "WORK_STEP_INCOMPLETE", "작업 이름을 적어 주세요.")), Map.of()),
                new CannotAcquireLockException("lock wait timeout"),
                new TransactionSystemException("commit failed"));

        patchJson("31", "{\"expectedVersion\":\"3\",\"step\":1}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"))
                .andExpect(jsonPath("$.error.details.currentVersion").value("4"))
                .andExpect(jsonPath("$.error.details.resourceType").value("WORK_PROJECT"));
        patchJson("31", "{\"expectedVersion\":\"4\",\"step\":1}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("PRODUCT_NOT_READY"));
        patchJson("31", "{\"expectedVersion\":\"4\",\"step\":2}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("WORK_STEP_INCOMPLETE"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("title"));
        patchJson("31", "{\"expectedVersion\":\"4\",\"step\":1}").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("SERVICE_UNAVAILABLE"));
        // A failed commit is never reported as a success.
        patchJson("31", "{\"expectedVersion\":\"4\",\"step\":1}")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test void unregisteredMethodsAndNonJsonAcceptAreRejected() throws Exception {
        mvc.perform(delete(PATH + "/31")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("RESOURCE_NOT_FOUND"));
        mvc.perform(put(PATH + "/31").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch(PATH).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
        mvc.perform(get(PATH).accept(MediaType.TEXT_PLAIN)).andExpect(status().isBadRequest());
        verify(service, org.mockito.Mockito.never()).update(org.mockito.ArgumentMatchers.eq(1L), anyLong(), any());
    }

    // ---- helpers ------------------------------------------------------------------------------------

    private ResultActions create(String key, String body) throws Exception {
        return mvc.perform(post(PATH).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions patchJson(String id, String body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(PATH + "/" + id)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static WorkProjectResponse response(String version, String context) {
        return new WorkProjectResponse(ID, "DETAIL_PAGE", "예시 상품 상세페이지", "12", true, context, null, "DRAFT", 0,
                version, "2026-11-23T01:02:03.123456Z", "2026-11-23T01:02:03.123456Z");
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
