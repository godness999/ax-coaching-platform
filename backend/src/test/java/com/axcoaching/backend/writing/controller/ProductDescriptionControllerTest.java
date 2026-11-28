package com.axcoaching.backend.writing.controller;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.anyLong;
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

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.writing.dto.ContentDocumentResponse;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import com.axcoaching.backend.writing.dto.WorkDocumentResponse;
import com.axcoaching.backend.writing.service.ProductDescriptionGenerationService;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionSystemException;
import tools.jackson.databind.json.JsonMapper;

/** DB-free HTTP contract of EP-WR-12, EP-WR-13 and EP-WR-03 (API B13.4) with a mock service. */
class ProductDescriptionControllerTest {
    private static final String DOC = "9007199254740993"; // beyond JS Number precision: must stay a string
    private static final String WORK = "9007199254740995";
    private static final String TS = "2026-11-26T03:00:00.123456Z";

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

    // ---- EP-WR-12 -------------------------------------------------------------------------------------

    @Test void firstPreparationIs201WithLocationAndRepeatIs200WithoutReplay() throws Exception {
        long work = Long.parseLong(WORK);
        when(service.prepare(1L, work)).thenReturn(new ProductDescriptionService.PreparedDocument(empty(true), true),
                new ProductDescriptionService.PreparedDocument(empty(true), false));

        prepare().andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, "/api/documents/" + DOC))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.data.document.contentDocumentId").value(DOC))
                .andExpect(jsonPath("$.data.document.workProjectId").value(WORK))
                .andExpect(jsonPath("$.data.document.state").value("EMPTY"))
                .andExpect(jsonPath("$.data.document.version").value("0"))
                .andExpect(jsonPath("$.data.currentRevision").value((Object) null))
                .andExpect(jsonPath("$.data.confirmedRevision").value((Object) null))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")));

        prepare().andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.data.document.contentDocumentId").value(DOC))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        verify(service, times(2)).prepare(1L, work);
    }

    @Test void preparationTakesNoBodyAndNoIdempotencyKey() throws Exception {
        long work = Long.parseLong(WORK);
        when(service.prepare(1L, work)).thenReturn(new ProductDescriptionService.PreparedDocument(empty(true), false));
        mvc.perform(post(path()).contentType(MediaType.APPLICATION_JSON)).andExpect(status().isOk());
        mvc.perform(post(path()).header("Idempotency-Key", "not a valid key")) // header is not read
                .andExpect(status().isOk());
        for (String body : List.of("{}", " ", "{\"expectedVersion\":\"0\"}")) {
            error(mvc.perform(post(path()).contentType(MediaType.APPLICATION_JSON).content(body)), 400, "INVALID_REQUEST");
        }
        verify(service, times(2)).prepare(1L, work);
    }

    @Test void preparationErrorsKeepTheirCodesFieldErrorsAndDetails() throws Exception {
        long work = Long.parseLong(WORK);
        when(service.prepare(1L, work)).thenThrow(
                new ApiException(ErrorCode.VALIDATION_FAILED, List.of(new ApiError.FieldError("workType",
                        "VALIDATION_FAILED", "상세페이지 작업에서만 상품 소개글을 쓸 수 있어요.")), Map.of()),
                new ApiException(ErrorCode.PRODUCT_NOT_READY),
                new ApiException(ErrorCode.WORK_STEP_INCOMPLETE, List.of(
                        new ApiError.FieldError("step", "WORK_STEP_INCOMPLETE", "a"),
                        new ApiError.FieldError("concept", "WORK_STEP_INCOMPLETE", "b")), Map.of()),
                new ApiException(ErrorCode.RESOURCE_NOT_FOUND));

        error(prepare(), 422, "VALIDATION_FAILED").andExpect(jsonPath("$.error.fieldErrors[0].field").value("workType"));
        error(prepare(), 422, "PRODUCT_NOT_READY").andExpect(jsonPath("$.error.fieldErrors").isEmpty());
        error(prepare(), 422, "WORK_STEP_INCOMPLETE")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("step"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("concept"));
        error(prepare(), 404, "RESOURCE_NOT_FOUND");
    }

    @Test void changedOrClearedWorkProductIs409WithBothDetailKeys() throws Exception {
        long work = Long.parseLong(WORK);
        Map<String, String> cleared = new LinkedHashMap<>();
        cleared.put("documentProductId", "12");
        cleared.put("workProductId", null);
        when(service.prepare(1L, work)).thenThrow(
                new ApiException(ErrorCode.WORK_PRODUCT_CHANGED, List.of(),
                        Map.of("documentProductId", "12", "workProductId", "99")),
                new ApiException(ErrorCode.WORK_PRODUCT_CHANGED, List.of(), cleared));

        error(prepare(), 409, "WORK_PRODUCT_CHANGED")
                .andExpect(jsonPath("$.error.details.documentProductId").value("12"))
                .andExpect(jsonPath("$.error.details.workProductId").value("99"));
        error(prepare(), 409, "WORK_PRODUCT_CHANGED")
                .andExpect(jsonPath("$.error.details.documentProductId").value("12"))
                .andExpect(jsonPath("$.error.details.workProductId").value((Object) null))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"workProductId\":null")));
    }

    /** A-part error shape is unchanged by the nullable detail values (string details, empty map, envelope). */
    @Test void aPartErrorShapeIsUnchanged() throws Exception {
        long work = Long.parseLong(WORK);
        when(service.prepare(1L, work)).thenThrow(new ApiException(ErrorCode.VERSION_CONFLICT, List.of(),
                Map.of("resourceType", "WORK_PROJECT", "resourceId", "31", "currentVersion", "4")),
                new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        error(prepare(), 409, "VERSION_CONFLICT")
                .andExpect(jsonPath("$.error.details.currentVersion").value("4"))
                .andExpect(jsonPath("$.error.details.resourceId").isString())
                .andExpect(jsonPath("$.error.fieldErrors").isArray())
                .andExpect(jsonPath("$.meta.replayed").value(false));
        error(prepare(), 503, "INITIALIZATION_REQUIRED")
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"details\":{}")));
    }

    // ---- EP-WR-13 -------------------------------------------------------------------------------------

    @Test void workDocumentIsDocumentOrNullAndReportsAChangedProduct() throws Exception {
        long work = Long.parseLong(WORK);
        when(service.workDocument(1L, work)).thenReturn(new WorkDocumentResponse(WORK, null),
                new WorkDocumentResponse(WORK, empty(false)));

        mvc.perform(get(path())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.workProjectId").value(WORK))
                .andExpect(jsonPath("$.data.document").value((Object) null))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"document\":null")))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        mvc.perform(get(path())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.document.document.state").value("EMPTY"))
                .andExpect(jsonPath("$.data.document.document.productMatchesWork").value(false))
                .andExpect(jsonPath("$.data.document.currentRevision").value((Object) null));

        when(service.workDocument(1L, work)).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        error(mvc.perform(get(path())), 404, "RESOURCE_NOT_FOUND");
    }

    // ---- EP-WR-03 -------------------------------------------------------------------------------------

    @Test void documentDetailCarriesBothVersionsWithStringIdsAndUtcTimes() throws Exception {
        long doc = Long.parseLong(DOC);
        var document = new ContentDocumentResponse(DOC, "12", WORK, "PRODUCT_DESCRIPTION", null, "8", "7", null,
                "DRAFT_WITH_CONFIRMED_VERSION", true, "3", TS, TS);
        var current = new ContentRevisionResponse("8", DOC, 2, "제목", " 본문\n", "MANUAL_EDIT", null, null, TS,
                true, false, null);
        var confirmed = new ContentRevisionResponse("7", DOC, 1, "제목", "본문", "MANUAL_EDIT", null,
                "2026-11-26T05:00:00.000000Z", TS, false, true, null);
        when(service.document(1L, doc)).thenReturn(new DocumentDetailResponse(document, current, confirmed));

        mvc.perform(get("/api/documents/" + DOC)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.document.contentDocumentId").value(DOC))
                .andExpect(jsonPath("$.data.document.version").value("3"))
                .andExpect(jsonPath("$.data.document.fundingPlanId").value((Object) null))
                .andExpect(jsonPath("$.data.document.archivedAt").value((Object) null))
                .andExpect(jsonPath("$.data.document.createdAt").value(TS))
                .andExpect(jsonPath("$.data.document.resultSource").doesNotExist())
                .andExpect(jsonPath("$.data.document.creatorProfileId").doesNotExist())
                .andExpect(jsonPath("$.data.currentRevision.contentRevisionId").value("8"))
                .andExpect(jsonPath("$.data.currentRevision.revisionNo").value(2))
                .andExpect(jsonPath("$.data.currentRevision.body").value(" 본문\n"))
                .andExpect(jsonPath("$.data.currentRevision.isCurrent").value(true))
                .andExpect(jsonPath("$.data.currentRevision.sourceChanged").value((Object) null))
                .andExpect(jsonPath("$.data.currentRevision.compositionVersion").doesNotExist())
                .andExpect(jsonPath("$.data.confirmedRevision.isLatestConfirmed").value(true))
                .andExpect(jsonPath("$.data.confirmedRevision.confirmedAt").value("2026-11-26T05:00:00.000000Z"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"aiJobId\":null")));

        when(service.document(1L, doc)).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        error(mvc.perform(get("/api/documents/" + DOC)), 404, "RESOURCE_NOT_FOUND");
    }

    // ---- common --------------------------------------------------------------------------------------

    /**
     * API 3.2: a request body over 1 MiB is 413 REQUEST_TOO_LARGE, also on this body-less route (the size limit
     * of {@link RequestBodyLimitFilter} applies before the "no body" rule), never 500.
     */
    @Test void bodyOverTheLimitIs413NotAServerError() throws Exception {
        String big = "a".repeat((int) RequestBodyLimitFilter.MAX_BODY_BYTES + 1);
        error(mvc.perform(post(path()).contentType(MediaType.APPLICATION_JSON).content(big)), 413, "REQUEST_TOO_LARGE");
        error(mvc.perform(post(path()).contentType(MediaType.APPLICATION_OCTET_STREAM).content(big)), 413, "REQUEST_TOO_LARGE");
        verifyNoInteractions(service);
    }

    @Test void malformedPathIdsAre400BeforeTheServiceAndTheBody() throws Exception {
        for (String id : new String[] {"0", "01", "-1", "abc", "1.0", "9223372036854775808", "%201"}) {
            error(mvc.perform(post("/api/work-projects/" + id + "/document")), 400, "INVALID_REQUEST");
            error(mvc.perform(post("/api/work-projects/" + id + "/document").contentType(MediaType.APPLICATION_JSON)
                    .content("{}")), 400, "INVALID_REQUEST");
            error(mvc.perform(get("/api/work-projects/" + id + "/document")), 400, "INVALID_REQUEST");
            error(mvc.perform(get("/api/documents/" + id)), 400, "INVALID_REQUEST");
        }
        verifyNoInteractions(service);
    }

    @Test void unregisteredMethodsAre404AndNonJsonAcceptIs400() throws Exception {
        for (var request : List.of(put(path()), patch(path()), delete(path()), post("/api/documents/" + DOC),
                put("/api/documents/" + DOC), delete("/api/documents/" + DOC), get("/api/documents"))) {
            error(mvc.perform(request), 404, "RESOURCE_NOT_FOUND");
        }
        mvc.perform(get(path()).accept(MediaType.TEXT_PLAIN)).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test void commitAndLockFailuresAreNeverSuccess() throws Exception {
        long work = Long.parseLong(WORK);
        when(service.prepare(1L, work)).thenThrow(new TransactionSystemException("commit failed: secret"));
        error(prepare(), 500, "INTERNAL_ERROR")
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))));
        reset(service);
        when(service.prepare(1L, work)).thenThrow(new CannotAcquireLockException("lock wait timeout"));
        error(prepare(), 503, "SERVICE_UNAVAILABLE");
        when(service.prepare(org.mockito.ArgumentMatchers.eq(1L), anyLong())).thenThrow(new IllegalStateException("version 8 of document 41 is missing"));
        error(prepare(), 500, "INTERNAL_ERROR");
    }

    // ---- helpers --------------------------------------------------------------------------------------

    private static String path() {
        return "/api/work-projects/" + WORK + "/document";
    }

    private ResultActions prepare() throws Exception {
        return mvc.perform(post(path()));
    }

    private static DocumentDetailResponse empty(boolean productMatchesWork) {
        return new DocumentDetailResponse(new ContentDocumentResponse(DOC, "12", WORK, "PRODUCT_DESCRIPTION", null,
                null, null, null, "EMPTY", productMatchesWork, "0", TS, TS), null, null);
    }

    private static ResultActions error(ResultActions actions, int status, String code) throws Exception {
        return actions.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.error.message").isString())
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.data").doesNotExist());
    }
}
