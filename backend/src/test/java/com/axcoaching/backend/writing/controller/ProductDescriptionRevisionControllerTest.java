package com.axcoaching.backend.writing.controller;

import static org.hamcrest.Matchers.containsString;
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

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.ContentDocumentResponse;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import com.axcoaching.backend.writing.dto.DocumentRevisionMutationResponse;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.dto.RevisionListQuery;
import com.axcoaching.backend.writing.service.ProductDescriptionGenerationService;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import com.axcoaching.backend.writing.service.ProductDescriptionService.Confirmation;
import com.axcoaching.backend.writing.service.ProductDescriptionService.SavedRevision;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

/**
 * DB-free HTTP contract of EP-WR-06/07/08/10 (API B13.4, 3.1~3.4) with a mock service: routes, how query, path
 * and body reach the service (or not), status codes, {@code Location}, the envelope and the wire format. The
 * decisions themselves (no-op, repeat, version and product checks) are the service's and are only passed
 * through here; the full DTO input matrix is in {@code ProductDescriptionRevisionDtoTest}.
 */
class ProductDescriptionRevisionControllerTest {
    private static final String DOC = "9007199254740993";   // beyond JS Number precision: must stay a string
    private static final long DOC_ID = Long.parseLong(DOC);
    private static final String WORK = "31";
    private static final String TS = "2026-11-27T03:00:00.123456Z";
    private static final String CONFIRMED_AT = "2026-11-27T04:00:00.000000Z";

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

    // ---- EP-WR-06 -------------------------------------------------------------------------------------

    @Test void listPassesTheParsedQueryAndReturnsThePage() throws Exception {
        when(service.revisionPage(org.mockito.ArgumentMatchers.eq(1L), eq(DOC_ID), any())).thenReturn(new PageResponse<>(List.of(
                revision("9", 3, true, false, null), revision("7", 1, false, true, CONFIRMED_AT)), 0, 20, "2", 1, false));

        mvc.perform(get(revisions())).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.data.items[0].contentRevisionId").value("9"))
                .andExpect(jsonPath("$.data.items[0].contentDocumentId").value(DOC))
                .andExpect(jsonPath("$.data.items[0].revisionNo").value(3))
                .andExpect(jsonPath("$.data.items[0].isCurrent").value(true))
                .andExpect(jsonPath("$.data.items[0].isLatestConfirmed").value(false))
                .andExpect(jsonPath("$.data.items[1].isLatestConfirmed").value(true))
                .andExpect(jsonPath("$.data.items[1].confirmedAt").value(CONFIRMED_AT))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value("2"))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.hasNext").value(false))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(content().string(containsString("\"totalElements\":\"2\"")));
        verify(service).revisionPage(1L, DOC_ID, new RevisionListQuery(0, 20, false));

        mvc.perform(get(revisions()).param("page", "2").param("size", "100").param("confirmedOnly", "true"))
                .andExpect(status().isOk());
        verify(service).revisionPage(1L, DOC_ID, new RevisionListQuery(2, 100, true));
        mvc.perform(get(revisions()).param("size", "1").param("confirmedOnly", "false")).andExpect(status().isOk());
        verify(service).revisionPage(1L, DOC_ID, new RevisionListQuery(0, 1, false));
    }

    @Test void emptyAndBeyondTheLastPageAre200WithTheirTotals() throws Exception {
        when(service.revisionPage(org.mockito.ArgumentMatchers.eq(1L), eq(DOC_ID), any())).thenReturn(
                new PageResponse<>(List.of(), 0, 20, "0", 0, false),
                new PageResponse<>(List.of(), 5, 2, "4", 2, false));
        mvc.perform(get(revisions())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value("0"))
                .andExpect(jsonPath("$.data.totalPages").value(0));
        mvc.perform(get(revisions()).param("page", "5").param("size", "2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.page").value(5))
                .andExpect(jsonPath("$.data.totalElements").value("4"))
                .andExpect(jsonPath("$.data.totalPages").value(2));
    }

    @Test void malformedQueriesAre400AndOutOfRangeValuesAre422BeforeTheService() throws Exception {
        for (var request : List.of(get(revisions()).param("page", "abc"), get(revisions()).param("size", "1.0"),
                get(revisions()).param("page", "01"), get(revisions()).param("size", ""),
                get(revisions()).param("confirmedOnly", "TRUE"), get(revisions()).param("confirmedOnly", "1"),
                get(revisions()).param("confirmedOnly", ""), get(revisions()).param("confirmedOnly", "true", "false"),
                get(revisions()).param("page", "0", "1"), get(revisions()).param("sort", "revisionNo"),
                get(revisions()).param("confirmedOnly", "yes").param("size", "101"))) {
            error(mvc.perform(request), 400, "INVALID_REQUEST");
        }
        error(mvc.perform(get(revisions()).param("size", "101")), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("size"));
        error(mvc.perform(get(revisions()).param("size", "0")), 422, "VALIDATION_FAILED");
        error(mvc.perform(get(revisions()).param("page", "-1").param("size", "-1")), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("size"));
        verifyNoInteractions(service);
    }

    @Test void offsetBoundaryReachesTheServiceAndOffsetOverflowIs422() throws Exception {
        when(service.revisionPage(org.mockito.ArgumentMatchers.eq(1L), eq(DOC_ID), any())).thenReturn(new PageResponse<>(List.of(), 107374182, 20, "2", 1, false));
        mvc.perform(get(revisions()).param("page", "107374182")).andExpect(status().isOk())  // default size 20
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.page").value(107374182))
                .andExpect(jsonPath("$.data.totalElements").value("2"));
        verify(service).revisionPage(1L, DOC_ID, new RevisionListQuery(107374182, 20, false));

        offset422(mvc.perform(get(revisions()).param("page", "107374183")));  // default size 20
        offset422(mvc.perform(get(revisions()).param("page", "21474837").param("size", "100").param("confirmedOnly", "true")));
        offset422(mvc.perform(get(revisions()).param("page", "2147483647")));
        error(mvc.perform(get(revisions()).param("page", "2147483648").param("size", "1")), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].message").value("0 이상의 페이지 번호를 입력해 주세요."));
        error(mvc.perform(get(revisions()).param("page", "21474837").param("size", "101")), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("size"));
        error(mvc.perform(get(revisions()).param("page", "21474837").param("size", "100").param("confirmedOnly", "TRUE")),
                400, "INVALID_REQUEST");
        error(mvc.perform(get(revisions()).param("page", "21474837").param("size", "100", "100")), 400, "INVALID_REQUEST");
        verifyNoMoreInteractions(service);
    }

    @Test void listOfAnUnknownOrNonW1DocumentIs404() throws Exception {
        when(service.revisionPage(org.mockito.ArgumentMatchers.eq(1L), eq(DOC_ID), any())).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        error(mvc.perform(get(revisions())), 404, "RESOURCE_NOT_FOUND");
    }

    // ---- EP-WR-07 -------------------------------------------------------------------------------------

    @Test void versionDetailWritesEveryFieldIncludingNulls() throws Exception {
        when(service.revisionDetail(1L, DOC_ID, 7L)).thenReturn(revision("7", 1, false, false, CONFIRMED_AT));

        mvc.perform(get(revisions() + "/7")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contentRevisionId").value("7"))
                .andExpect(jsonPath("$.data.contentDocumentId").value(DOC))
                .andExpect(jsonPath("$.data.revisionNo").value(1))
                .andExpect(jsonPath("$.data.title").value(" 제목 "))
                .andExpect(jsonPath("$.data.body").value("본문\n\n  둘째 줄 "))
                .andExpect(jsonPath("$.data.sourceType").value("MANUAL_EDIT"))
                .andExpect(jsonPath("$.data.confirmedAt").value(CONFIRMED_AT))
                .andExpect(jsonPath("$.data.createdAt").value(TS))
                .andExpect(jsonPath("$.data.isCurrent").value(false))
                .andExpect(jsonPath("$.data.isLatestConfirmed").value(false))      // past confirmed version
                .andExpect(content().string(containsString("\"aiJobId\":null")))
                .andExpect(content().string(containsString("\"sourceChanged\":null")))
                .andExpect(jsonPath("$.data.compositionVersion").doesNotExist())
                .andExpect(jsonPath("$.data.contentDocument").doesNotExist());

        when(service.revisionDetail(1L, DOC_ID, 8L)).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        error(mvc.perform(get(revisions() + "/8")), 404, "RESOURCE_NOT_FOUND");
    }

    // ---- EP-WR-08 -------------------------------------------------------------------------------------

    @Test void createdVersionIs201WithLocationAndNoOpIs200WithoutIt() throws Exception {
        String title = "  제목 ";
        String bodyText = "\n첫 문단\n\n  둘째 문단 \r\n";
        when(service.saveRevision(1L, DOC_ID, new RevisionCreateCommand(3, title, bodyText)))
                .thenReturn(new SavedRevision(mutation("12", 4L), true), new SavedRevision(mutation("12", 4L), false));
        String json = "{\"expectedVersion\":\"3\",\"title\":\"  제목 \",\"body\":\"\\n첫 문단\\n\\n  둘째 문단 \\r\\n\"}";

        save(json).andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, "/api/documents/" + DOC + "/revisions/12"))
                .andExpect(jsonPath("$.data.document.contentDocumentId").value(DOC))
                .andExpect(jsonPath("$.data.document.version").value("4"))
                .andExpect(jsonPath("$.data.document.currentRevisionId").value("12"))
                .andExpect(jsonPath("$.data.document.confirmedRevisionId").value("7"))
                .andExpect(jsonPath("$.data.document.state").value("DRAFT_WITH_CONFIRMED_VERSION"))
                .andExpect(jsonPath("$.data.revision.contentRevisionId").value("12"))
                .andExpect(jsonPath("$.data.revision.isCurrent").value(true))
                .andExpect(jsonPath("$.data.revision.isLatestConfirmed").value(false))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        save(json).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.data.revision.contentRevisionId").value("12"))
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }

    @Test void saveBodyErrorsAre400Or422AndNeverReachTheService() throws Exception {
        for (String bad : List.of("{\"expectedVersion\":3,\"title\":\"t\",\"body\":\"b\"}",
                "{\"expectedVersion\":\"03\",\"title\":\"t\",\"body\":\"b\"}",
                "{\"expectedVersion\":\"3\",\"title\":1,\"body\":\"b\"}",
                "{\"expectedVersion\":\"3\",\"title\":\"t\",\"body\":\"b\",\"body\":\"c\"}",
                "{\"expectedVersion\":\"3\",\"title\":\"t\",\"body\":\"b\",\"expectedCurrentRevisionId\":\"7\"}",
                "{\"expectedVersion\":\"3\",\"title\":\"t\"", "", "[]", "null")) {
            error(save(bad), 400, "INVALID_REQUEST");
        }
        error(save("{}"), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("expectedVersion"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("title"))
                .andExpect(jsonPath("$.error.fieldErrors[2].field").value("body"));
        error(save("{\"expectedVersion\":\"3\",\"title\":\" \\n\",\"body\":\"" + "가".repeat(50_001) + "\"}"),
                422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("title"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("body"));
        error(save("{\"expectedVersion\":\"3\",\"title\":\"" + "가".repeat(301) + "\",\"body\":\"b\"}"), 422,
                "VALIDATION_FAILED");
        error(mvc.perform(post("/api/documents/0/revisions").contentType(MediaType.APPLICATION_JSON).content("{}")),
                400, "INVALID_REQUEST");
        verifyNoInteractions(service);
    }

    @Test void mediaTypeAndSizeLimits() throws Exception {
        String valid = "{\"expectedVersion\":\"3\",\"title\":\"t\",\"body\":\"b\"}";
        error(mvc.perform(post(revisions()).contentType(MediaType.TEXT_PLAIN).content(valid)), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(mvc.perform(post(revisions()).content(valid)), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(mvc.perform(put(confirmation()).contentType(MediaType.APPLICATION_FORM_URLENCODED).content("a=b")), 415,
                "UNSUPPORTED_MEDIA_TYPE");
        String big = "{\"expectedVersion\":\"3\",\"title\":\"t\",\"body\":\""
                + "a".repeat((int) RequestBodyLimitFilter.MAX_BODY_BYTES) + "\"}";
        error(save(big), 413, "REQUEST_TOO_LARGE");
        error(mvc.perform(put(confirmation()).contentType(MediaType.APPLICATION_JSON).content(big)), 413, "REQUEST_TOO_LARGE");
        verifyNoInteractions(service);
    }

    @Test void saveServiceErrorsKeepTheirCodesAndDetails() throws Exception {
        Map<String, String> cleared = new LinkedHashMap<>();
        cleared.put("documentProductId", "12");
        cleared.put("workProductId", null);
        when(service.saveRevision(org.mockito.ArgumentMatchers.eq(1L), anyLong(), any())).thenThrow(
                new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), new LinkedHashMap<>(Map.of(
                        "resourceType", "CONTENT_DOCUMENT", "resourceId", DOC, "currentVersion", "5"))),
                new ApiException(ErrorCode.WORK_PRODUCT_CHANGED, List.of(), cleared),
                new ApiException(ErrorCode.RESOURCE_NOT_FOUND),
                new CannotAcquireLockException("Lock wait timeout exceeded; SQL [select ... for update]"),
                new IllegalStateException("version 8 of document 41 is missing"));
        String valid = "{\"expectedVersion\":\"3\",\"title\":\"t\",\"body\":\"b\"}";

        error(save(valid), 409, "VERSION_CONFLICT")
                .andExpect(jsonPath("$.error.details.resourceType").value("CONTENT_DOCUMENT"))
                .andExpect(jsonPath("$.error.details.resourceId").value(DOC))
                .andExpect(jsonPath("$.error.details.currentVersion").value("5"));
        error(save(valid), 409, "WORK_PRODUCT_CHANGED")
                .andExpect(jsonPath("$.error.details.documentProductId").value("12"))
                .andExpect(content().string(containsString("\"workProductId\":null")));
        error(save(valid), 404, "RESOURCE_NOT_FOUND");
        error(save(valid), 503, "SERVICE_UNAVAILABLE")
                .andExpect(content().string(not(containsString("for update"))));
        error(save(valid), 500, "INTERNAL_ERROR")
                .andExpect(content().string(not(containsString("document 41"))));
    }

    // ---- EP-WR-10 -------------------------------------------------------------------------------------

    @Test void firstAndRepeatedConfirmationAreBoth200WithTheDocumentDetail() throws Exception {
        DocumentDetailResponse detail = confirmed();
        when(service.confirm(1L, DOC_ID, new ConfirmRevisionCommand(2, 7L)))
                .thenReturn(new Confirmation(detail, true), new Confirmation(detail, false));
        String json = "{\"expectedVersion\":\"2\",\"contentRevisionId\":\"7\"}";

        for (int i = 0; i < 2; i++) {
            confirm(json).andExpect(status().isOk())
                    .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                    .andExpect(jsonPath("$.data.document.state").value("CONFIRMED"))
                    .andExpect(jsonPath("$.data.document.currentRevisionId").value("7"))
                    .andExpect(jsonPath("$.data.document.confirmedRevisionId").value("7"))
                    .andExpect(jsonPath("$.data.currentRevision.isCurrent").value(true))
                    .andExpect(jsonPath("$.data.confirmedRevision.isLatestConfirmed").value(true))
                    .andExpect(jsonPath("$.data.confirmedRevision.confirmedAt").value(CONFIRMED_AT))
                    .andExpect(jsonPath("$.meta.replayed").value(false));
        }
    }

    @Test void confirmationErrors() throws Exception {
        when(service.confirm(org.mockito.ArgumentMatchers.eq(1L), anyLong(), any())).thenThrow(new ApiException(ErrorCode.DOCUMENT_EMPTY),
                new ApiException(ErrorCode.CURRENT_REVISION_CHANGED),
                new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of("currentVersion", "3")),
                new ApiException(ErrorCode.WORK_PRODUCT_CHANGED, List.of(), Map.of("documentProductId", "12",
                        "workProductId", "99")),
                new ApiException(ErrorCode.RESOURCE_NOT_FOUND),
                new CannotAcquireLockException("lock wait timeout"));
        String json = "{\"expectedVersion\":\"2\",\"contentRevisionId\":\"7\"}";
        error(confirm(json), 409, "DOCUMENT_EMPTY");
        error(confirm(json), 409, "CURRENT_REVISION_CHANGED");
        error(confirm(json), 409, "VERSION_CONFLICT");
        error(confirm(json), 409, "WORK_PRODUCT_CHANGED").andExpect(jsonPath("$.error.details.workProductId").value("99"));
        error(confirm(json), 404, "RESOURCE_NOT_FOUND");
        error(confirm(json), 503, "SERVICE_UNAVAILABLE");
    }

    @Test void confirmationBodyAndPathErrorsNeverReachTheService() throws Exception {
        for (String bad : List.of("{\"expectedVersion\":\"2\",\"contentRevisionId\":7}",
                "{\"expectedVersion\":\"2\",\"contentRevisionId\":\"0\"}",
                "{\"expectedVersion\":\"x\",\"contentRevisionId\":\"7\"}",
                "{\"expectedVersion\":\"2\",\"contentRevisionId\":\"7\",\"confirmedAt\":\"2026-11-27T00:00:00Z\"}", "")) {
            error(confirm(bad), 400, "INVALID_REQUEST");
        }
        error(confirm("{}"), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("expectedVersion"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("contentRevisionId"));
        error(mvc.perform(put("/api/documents/abc/confirmation").contentType(MediaType.APPLICATION_JSON).content("{}")),
                400, "INVALID_REQUEST");
        verifyNoInteractions(service);
    }

    // ---- common --------------------------------------------------------------------------------------

    @Test void malformedPathIdsAre400() throws Exception {
        for (String id : new String[] {"0", "01", "-1", "abc", "1.0", "9223372036854775808", "%201"}) {
            error(mvc.perform(get("/api/documents/" + id + "/revisions")), 400, "INVALID_REQUEST");
            error(mvc.perform(get("/api/documents/" + id + "/revisions/7")), 400, "INVALID_REQUEST");
            error(mvc.perform(get(revisions() + "/" + id)), 400, "INVALID_REQUEST");
        }
        verifyNoInteractions(service);
    }

    @Test void unregisteredMethodsAre404() throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(put(revisions()), delete(revisions()), patch(revisions()),
                put(revisions() + "/7"), post(revisions() + "/7"), delete(revisions() + "/7"),
                get(confirmation()), post(confirmation()), delete(confirmation()),
                // EP-WR-05/09 (W1-3) register only POST generations and PUT current-revision
                get("/api/documents/" + DOC + "/current-revision"), post("/api/documents/" + DOC + "/current-revision"),
                get("/api/documents/" + DOC + "/generations"), put("/api/documents/" + DOC + "/generations"))) {
            error(mvc.perform(request), 404, "RESOURCE_NOT_FOUND");
        }
        mvc.perform(get(revisions()).accept(MediaType.TEXT_PLAIN)).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    // ---- helpers --------------------------------------------------------------------------------------

    private static String revisions() {
        return "/api/documents/" + DOC + "/revisions";
    }

    private static String confirmation() {
        return "/api/documents/" + DOC + "/confirmation";
    }

    private ResultActions save(String json) throws Exception {
        return mvc.perform(post(revisions()).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions confirm(String json) throws Exception {
        return mvc.perform(put(confirmation()).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static ContentRevisionResponse revision(String id, int no, boolean current, boolean latest, String confirmedAt) {
        return new ContentRevisionResponse(id, DOC, no, " 제목 ", "본문\n\n  둘째 줄 ", "MANUAL_EDIT", null, confirmedAt,
                TS, current, latest, null);
    }

    private static DocumentRevisionMutationResponse mutation(String revisionId, long version) {
        return new DocumentRevisionMutationResponse(new ContentDocumentResponse(DOC, "12", WORK, "PRODUCT_DESCRIPTION",
                null, revisionId, "7", null, "DRAFT_WITH_CONFIRMED_VERSION", true, Long.toString(version), TS, TS),
                revision(revisionId, 2, true, false, null));
    }

    private static DocumentDetailResponse confirmed() {
        ContentRevisionResponse v = revision("7", 1, true, true, CONFIRMED_AT);
        return new DocumentDetailResponse(new ContentDocumentResponse(DOC, "12", WORK, "PRODUCT_DESCRIPTION", null, "7",
                "7", null, "CONFIRMED", true, "2", TS, TS), v, v);
    }

    private static ResultActions error(ResultActions actions, int status, String code) throws Exception {
        return actions.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.error.message").isString())
                .andExpect(jsonPath("$.error.fieldErrors").isArray())
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.data").doesNotExist());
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
