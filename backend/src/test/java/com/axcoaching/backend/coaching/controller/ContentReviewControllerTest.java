package com.axcoaching.backend.coaching.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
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

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.coaching.dto.ContentReviewAcceptanceCommand;
import com.axcoaching.backend.coaching.dto.ContentReviewResponse;
import com.axcoaching.backend.coaching.dto.ContentReviewSuggestionResponse;
import com.axcoaching.backend.coaching.dto.ReviewDetailResponse;
import com.axcoaching.backend.coaching.dto.ReviewListQuery;
import com.axcoaching.backend.coaching.service.ContentReviewAcceptanceService;
import com.axcoaching.backend.coaching.service.ContentReviewQueryService;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * API B14.3 EP-RV-01~03: DB 없이 mock 서비스로 {@link ContentReviewController}의 HTTP 계약을 확인한다.
 * 라우트, 경로 ID·query가 서비스에 어떻게 전달되는지(또는 전달되지 않는지), 상태 코드, 성공·오류 envelope, 전송 형식
 * (문자열 ID·version, UTC 시각, 명시적 null)을 본다. 판정 자체(문서·버전 소속 404, 파생값, 스냅샷 검증)는 서비스 몫이며
 * {@code ContentReviewQueryServiceTest}·{@code ContentReviewQueryServiceMysqlTest}에서 검증한다. query 입력 전체 행렬은
 * {@code ReviewListQueryTest}에 있고, 여기서는 대표 사례로 HTTP 경로에서도 같은 판정이 나오는지 확인한다.
 *
 * <p>MockMvc 구성은 W1 {@code ProductDescriptionRevisionControllerTest}와 같다(엄격 JSON 설정, 전역 오류 처리기, 요청 본문
 * 상한 필터). Spring 문맥을 만들지 않으므로 DB 연결도 열지 않는다.
 */
class ContentReviewControllerTest {
    private static final String DOC = "9007199254740993";   // JS Number 정밀도를 넘는 ID: 문자열로 유지돼야 한다
    private static final long DOC_ID = Long.parseLong(DOC);
    private static final String REVIEW = "9007199254740995";
    private static final long REVIEW_ID = Long.parseLong(REVIEW);
    private static final String TS = "2026-12-01T03:00:00.123456Z";
    private static final String UTC = "\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{6}Z";
    /** 공통 헤더 형식에 맞는 멱등 키다. */
    private static final String KEY = "review-acceptance-key-001";
    /** 10진 문자열만 담은 정상 접수 요청이다. */
    private static final String BODY = """
            {"expectedVersion":"7","contentRevisionId":"43"}
            """;

    private final ContentReviewQueryService service = mock(ContentReviewQueryService.class);
    private final ContentReviewAcceptanceService acceptance = mock(ContentReviewAcceptanceService.class);
    private MockMvc mvc;

    /** 운영과 같은 엄격 JSON 변환기·전역 오류 처리기·본문 상한 필터로 컨트롤러 하나만 세운다. */
    @BeforeEach void setUp() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new ContentReviewController(service, acceptance))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    /** 정규 JSON의 원문 해시와 키·version·원문 ID를 확인하고 202 신규·재생 응답을 검증한다. */
    @Test void acceptsAndReplaysWithTheSameCanonicalCommand() throws Exception {
        String job = "9007199254740997";
        String location = "/api/ai-jobs/" + job;
        when(acceptance.accept(any())).thenReturn(
                new AiJobAcceptedResponse(job, "CONTENT_REVIEW", "PENDING", location, 2000, false),
                new AiJobAcceptedResponse(job, "CONTENT_REVIEW", "SUCCEEDED", location, 0, true));

        mvc.perform(acceptanceRequest(DOC, KEY, BODY)).andExpect(status().isAccepted())
                .andExpect(header().string("Location", location))
                .andExpect(jsonPath("$.data.aiJobId").value(job))
                .andExpect(jsonPath("$.data.purpose").value("CONTENT_REVIEW"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.statusUrl").value(location))
                .andExpect(jsonPath("$.data.pollAfterMs").value(2000))
                .andExpect(jsonPath("$.data.replayed").value(false))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")));
        mvc.perform(acceptanceRequest(DOC, KEY, "{ \"contentRevisionId\" : \"43\", \"expectedVersion\" : \"7\" }"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", location))
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.pollAfterMs").value(0))
                .andExpect(jsonPath("$.data.replayed").value(true))
                .andExpect(jsonPath("$.meta.replayed").value(true));

        String canonical = """
                {"body":{"contentRevisionId":"43","expectedVersion":"7"},"method":"POST","path":"%s"}
                """.formatted(reviews()).strip();
        String expectedHash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        var captor = ArgumentCaptor.forClass(ContentReviewAcceptanceCommand.class);
        verify(acceptance, times(2)).accept(captor.capture());
        assertThat(captor.getAllValues()).containsOnly(new ContentReviewAcceptanceCommand(DOC_ID, 7, 43, KEY, expectedHash));
        verifyNoInteractions(service);
    }

    /** 경로·헤더·JSON 오류를 공통 envelope로 반환하고 접수 서비스를 호출하지 않는다. */
    @Test void rejectsInvalidAcceptanceRequestsAtTheHttpBoundary() throws Exception {
        for (String id : List.of("0", "01", "-1", "abc", "9223372036854775808")) {
            error(mvc.perform(acceptanceRequest(id, KEY, "{}")), 400, "INVALID_REQUEST");
        }
        for (String key : new String[] {null, "", "short", "a".repeat(65), "review.key.with.dots", " " + KEY}) {
            error(mvc.perform(acceptanceRequest(DOC, key, "{}")), 400, "INVALID_REQUEST");
        }
        error(mvc.perform(acceptanceRequest(DOC, KEY, BODY).header("Idempotency-Key", "second-acceptance-key")),
                400, "INVALID_REQUEST");
        for (String body : List.of("", "{", "null", "[]", BODY + " {}", BODY.replace("\"7\"", "7"),
                BODY.replace("\"43\"", "43"), BODY.replace("\"7\"", "\"-1\""),
                BODY.replace("\"43\"", "\"01\""), BODY.replace("\"43\"", "\"0\""),
                BODY.replace("\"7\"", "\"9223372036854775808\""), BODY.replace("\"43\"", "\"9223372036854775808\""),
                BODY.replace("\"7\"", "\"7\",\"expectedVersion\":\"8\""))) {
            error(mvc.perform(acceptanceRequest(DOC, KEY, body)), 400, "INVALID_REQUEST");
        }
        for (String field : List.of("title", "body", "additionalInstruction", "expectedDocumentVersion", "provider",
                "modelName", "promptVersion", "inputHash", "productId", "workProjectId")) {
            String body = BODY.replace("}", ",\"" + field + "\":\"unexpected\"}");
            error(mvc.perform(acceptanceRequest(DOC, KEY, body)), 400, "INVALID_REQUEST");
        }
        error(mvc.perform(acceptanceRequest(DOC, KEY, "{}")), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("expectedVersion"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("contentRevisionId"));
        error(mvc.perform(acceptanceRequest(DOC, KEY, BODY.replace("\"7\"", "null"))), 422, "VALIDATION_FAILED");
        error(mvc.perform(acceptanceRequest(DOC, KEY, BODY.replace("\"43\"", "null"))), 422, "VALIDATION_FAILED");
        error(mvc.perform(post(reviews()).header("Idempotency-Key", KEY).contentType(MediaType.TEXT_PLAIN).content(BODY)),
                415, "UNSUPPORTED_MEDIA_TYPE");
        error(mvc.perform(post(reviews()).header("Idempotency-Key", KEY).content(BODY)), 415, "UNSUPPORTED_MEDIA_TYPE");
        verifyNoInteractions(acceptance, service);
    }

    /** 접수 중 발생한 잠금 오류도 공통 오류 상태와 envelope를 사용한다. */
    @Test void acceptanceLockErrorUsesTheSharedHandler() throws Exception {
        when(acceptance.accept(any())).thenThrow(new CannotAcquireLockException("Lock wait timeout exceeded"));
        error(mvc.perform(acceptanceRequest(DOC, KEY, BODY)), 503, "SERVICE_UNAVAILABLE");
        verifyNoInteractions(service);
    }

    /** 경로와 헤더를 각각 바꿔 접수 경계의 판정 순서를 검증한다. */
    private static MockHttpServletRequestBuilder acceptanceRequest(String id, String key, String body) {
        var request = post("/api/documents/" + id + "/reviews").contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return request;
    }

    // ---- EP-RV-02 -------------------------------------------------------------------------------------

    /**
     * 기본 query(0, 20, 필터 없음)와 지정 query(page·size·contentRevisionId, 최대 size 100)가 파싱된 값 그대로 서비스에 한 번씩
     * 전달되고, 응답은 200 성공 envelope의 {@code Page<ContentReview>}(문자열 ID·합계, 정수 번호·개수, UTC 시각, 명시적 null)다.
     */
    @Test void listPassesTheParsedQueryOnceAndWritesThePage() throws Exception {
        when(service.reviewPage(eq(DOC_ID), any())).thenReturn(new PageResponse<>(List.of(
                review("12", "104", 4, 3, true, true, false, null, "확인할 사실"),
                review("11", "101", 1, 0, false, false, true, "부족한 정보", null)), 0, 20, "2", 1, false));

        mvc.perform(get(reviews())).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].contentReviewId").value("12"))
                .andExpect(jsonPath("$.data.items[0].contentDocumentId").value(DOC))
                .andExpect(jsonPath("$.data.items[0].contentRevisionId").value("104"))
                .andExpect(jsonPath("$.data.items[0].sourceRevisionNo").value(4))
                .andExpect(jsonPath("$.data.items[0].aiJobId").value("9007199254740997"))
                .andExpect(jsonPath("$.data.items[0].summary").value("  검토 요약\n"))
                .andExpect(jsonPath("$.data.items[0].factsToVerify").value("확인할 사실"))
                .andExpect(jsonPath("$.data.items[0].suggestionCount").value(3))
                .andExpect(jsonPath("$.data.items[0].simulated").value(true))
                .andExpect(jsonPath("$.data.items[0].isCurrentRevision").value(true))
                .andExpect(jsonPath("$.data.items[0].sourceChanged").value(false))
                .andExpect(jsonPath("$.data.items[0].createdAt").value(matchesPattern(UTC)))
                .andExpect(jsonPath("$.data.items[1].missingInformation").value("부족한 정보"))
                .andExpect(jsonPath("$.data.items[1].simulated").value(false))
                .andExpect(jsonPath("$.data.items[1].isCurrentRevision").value(false))
                .andExpect(jsonPath("$.data.items[1].sourceChanged").value(true))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value("2"))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.hasNext").value(false))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                // 64비트 값은 JSON 문자열, 비어 있는 선택 필드는 생략하지 않고 null로 쓴다.
                .andExpect(content().string(containsString("\"contentDocumentId\":\"" + DOC + "\"")))
                .andExpect(content().string(containsString("\"totalElements\":\"2\"")))
                .andExpect(content().string(containsString("\"missingInformation\":null")))
                .andExpect(content().string(containsString("\"factsToVerify\":null")));
        verify(service, times(1)).reviewPage(DOC_ID, new ReviewListQuery(0, 20, null));

        mvc.perform(get(reviews()).param("page", "2").param("size", "100").param("contentRevisionId", "9007199254740999"))
                .andExpect(status().isOk());
        verify(service, times(1)).reviewPage(DOC_ID, new ReviewListQuery(2, 100, 9007199254740999L));
        mvc.perform(get(reviews()).param("size", "1")).andExpect(status().isOk());
        verify(service, times(1)).reviewPage(DOC_ID, new ReviewListQuery(0, 1, null));
        verifyNoMoreInteractions(service);
    }

    /** 검토 없는 문서와 마지막 페이지 너머는 200 {@code items: []}이며 서비스가 준 합계를 그대로 쓴다. */
    @Test void emptyAndBeyondTheLastPageAre200WithTheirTotals() throws Exception {
        when(service.reviewPage(eq(DOC_ID), any())).thenReturn(
                new PageResponse<>(List.of(), 0, 20, "0", 0, false),
                new PageResponse<>(List.of(), 5, 2, "4", 2, false));
        mvc.perform(get(reviews())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value("0"))
                .andExpect(jsonPath("$.data.totalPages").value(0))
                .andExpect(jsonPath("$.data.hasNext").value(false))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        mvc.perform(get(reviews()).param("page", "5").param("size", "2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.page").value(5))
                .andExpect(jsonPath("$.data.totalElements").value("4"));
    }

    /**
     * 형식 오류(숫자 아님·선행 0·소수·빈 값, contentRevisionId의 0·선행 0·부호·공백·Long 초과), 알 수 없는·반복 파라미터는
     * 400, 범위 위반은 422(벗어난 필드 모두)이며 어느 경우에도 서비스를 부르지 않는다. 형식과 범위 오류가 섞이면 형식 400이
     * 먼저다(ID 형식 → page·size 형식 → 범위).
     */
    @Test void malformedQueriesAre400AndOutOfRangeValuesAre422BeforeTheService() throws Exception {
        for (var request : List.of(get(reviews()).param("page", "abc"), get(reviews()).param("size", "1.0"),
                get(reviews()).param("page", "01"), get(reviews()).param("size", ""),
                get(reviews()).param("contentRevisionId", "0"), get(reviews()).param("contentRevisionId", "07"),
                get(reviews()).param("contentRevisionId", "-7"), get(reviews()).param("contentRevisionId", "+7"),
                get(reviews()).param("contentRevisionId", " 7"), get(reviews()).param("contentRevisionId", ""),
                get(reviews()).param("contentRevisionId", "9223372036854775808"),
                get(reviews()).param("contentRevisionId", "7", "7"), get(reviews()).param("page", "0", "1"),
                get(reviews()).param("sort", "createdAt"), get(reviews()).param("confirmedOnly", "true"),
                // 섞인 경우: 형식 400이 범위 422보다 먼저다.
                get(reviews()).param("contentRevisionId", "0").param("size", "101"),
                get(reviews()).param("page", "-1").param("size", "abc"),
                get(reviews()).param("unknown", "1").param("size", "101"))) {
            error(mvc.perform(request), 400, "INVALID_REQUEST");
        }
        error(mvc.perform(get(reviews()).param("size", "101")), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("size"))
                .andExpect(jsonPath("$.error.fieldErrors[0].message").value("1~100 사이의 개수를 입력해 주세요."));
        error(mvc.perform(get(reviews()).param("size", "0")), 422, "VALIDATION_FAILED");
        error(mvc.perform(get(reviews()).param("page", "-1").param("size", "-1").param("contentRevisionId", "7")),
                422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("size"));
        verifyNoInteractions(service);
    }

    /** 시작 위치 {@code page × size}가 Integer.MAX_VALUE 이하이면 서비스까지 가고, 넘으면 page 하나의 422다(3.3절). */
    @Test void offsetBoundaryReachesTheServiceAndOffsetOverflowIs422() throws Exception {
        when(service.reviewPage(eq(DOC_ID), any())).thenReturn(new PageResponse<>(List.of(), 21474836, 100, "3", 1, false));
        mvc.perform(get(reviews()).param("page", "21474836").param("size", "100")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.page").value(21474836))
                .andExpect(jsonPath("$.data.totalElements").value("3"));
        verify(service, times(1)).reviewPage(DOC_ID, new ReviewListQuery(21474836, 100, null));

        offset422(mvc.perform(get(reviews()).param("page", "21474837").param("size", "100")));
        offset422(mvc.perform(get(reviews()).param("page", "107374183")));   // 기본 size 20
        offset422(mvc.perform(get(reviews()).param("page", "2147483647").param("contentRevisionId", "7")));
        error(mvc.perform(get(reviews()).param("page", "21474837").param("size", "101")), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("size"));
        error(mvc.perform(get(reviews()).param("page", "21474837").param("size", "100").param("contentRevisionId", "0")),
                400, "INVALID_REQUEST");
        verifyNoMoreInteractions(service);
    }

    /** 서비스의 404(없는·W1이 아닌 문서, 다른 문서의 버전 필터)와 잠금·데이터 불일치 오류가 공통 오류 envelope로 나간다. */
    @Test void listServiceErrorsUseTheCommonErrorEnvelope() throws Exception {
        when(service.reviewPage(anyLong(), any())).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND),
                new CannotAcquireLockException("Lock wait timeout exceeded; SQL [select * from content_review]"),
                new IllegalStateException("snapshot text of AI job 70 differs from source version 104 놋 공방"));
        error(mvc.perform(get(reviews()).param("contentRevisionId", "7")), 404, "RESOURCE_NOT_FOUND");
        error(mvc.perform(get(reviews())), 503, "SERVICE_UNAVAILABLE")
                .andExpect(content().string(not(containsString("content_review"))));
        error(mvc.perform(get(reviews())), 500, "INTERNAL_ERROR")
                .andExpect(content().string(not(containsString("AI job 70"))))
                .andExpect(content().string(not(containsString("놋 공방"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))));
        verify(service, times(1)).reviewPage(DOC_ID, new ReviewListQuery(0, 20, 7L));
        verify(service, times(2)).reviewPage(DOC_ID, new ReviewListQuery(0, 20, null));
    }

    // ---- EP-RV-03 -------------------------------------------------------------------------------------

    /**
     * 정상 reviewId가 서비스에 한 번 전달되고, 200 {@code ReviewDetail}의 세 부분(검토·W1 원문 버전·제안 순번 오름차순)이
     * 모든 필드와 명시적 null을 포함해 그대로 나간다.
     */
    @Test void detailWritesTheReviewItsSourceVersionAndSuggestions() throws Exception {
        ContentReviewResponse head = review(REVIEW, "104", 4, 3, true, false, false, null, null);
        ContentRevisionResponse source = new ContentRevisionResponse("104", DOC, 4, "유기 그릇", "첫 문장. 두 번째 문장.",
                "AI_GENERATED", "9007199254740991", null, TS, false, false, true);
        when(service.reviewDetail(REVIEW_ID)).thenReturn(new ReviewDetailResponse(head, source, List.of(
                suggestion("31", 1, "PENDING", null, null, "0"),
                suggestion("32", 2, "DEFERRED", null, TS, "1"),
                suggestion("33", 3, "APPLIED", "105", TS, "2"))));

        mvc.perform(get(review())).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.data.review.contentReviewId").value(REVIEW))
                .andExpect(jsonPath("$.data.review.contentDocumentId").value(DOC))
                .andExpect(jsonPath("$.data.review.suggestionCount").value(3))
                .andExpect(jsonPath("$.data.review.isCurrentRevision").value(false))
                .andExpect(jsonPath("$.data.sourceRevision.contentRevisionId").value("104"))
                .andExpect(jsonPath("$.data.sourceRevision.revisionNo").value(4))
                .andExpect(jsonPath("$.data.sourceRevision.sourceType").value("AI_GENERATED"))
                .andExpect(jsonPath("$.data.sourceRevision.aiJobId").value("9007199254740991"))
                .andExpect(jsonPath("$.data.sourceRevision.isCurrent").value(false))
                .andExpect(jsonPath("$.data.sourceRevision.isLatestConfirmed").value(false))
                .andExpect(jsonPath("$.data.sourceRevision.sourceChanged").value(true))
                .andExpect(jsonPath("$.data.suggestions.length()").value(3))
                .andExpect(jsonPath("$.data.suggestions[0].contentReviewSuggestionId").value("31"))
                .andExpect(jsonPath("$.data.suggestions[0].contentReviewId").value(REVIEW))
                .andExpect(jsonPath("$.data.suggestions[0].sequenceNo").value(1))
                .andExpect(jsonPath("$.data.suggestions[0].startOffset").value(0))
                .andExpect(jsonPath("$.data.suggestions[0].endOffset").value(5))
                .andExpect(jsonPath("$.data.suggestions[0].decision").value("PENDING"))
                .andExpect(jsonPath("$.data.suggestions[0].version").value("0"))
                .andExpect(jsonPath("$.data.suggestions[1].decision").value("DEFERRED"))
                .andExpect(jsonPath("$.data.suggestions[1].decidedAt").value(matchesPattern(UTC)))
                .andExpect(jsonPath("$.data.suggestions[2].decision").value("APPLIED"))
                .andExpect(jsonPath("$.data.suggestions[2].appliedRevisionId").value("105"))
                .andExpect(jsonPath("$.data.suggestions[2].version").value("2"))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(content().string(containsString("\"confirmedAt\":null")))
                .andExpect(content().string(containsString("\"appliedRevisionId\":null")))
                .andExpect(content().string(containsString("\"decidedAt\":null")))
                .andExpect(content().string(containsString("\"version\":\"0\"")));
        verify(service, times(1)).reviewDetail(REVIEW_ID);
        verifyNoMoreInteractions(service);
    }

    /** 제안 없는 검토는 {@code suggestions: []}(생략·null 아님)이고, 붙은 query는 상세 판정에 쓰지 않는다. */
    @Test void detailWithoutSuggestionsHasAnEmptyArray() throws Exception {
        ContentReviewResponse head = review(REVIEW, "104", 4, 0, true, true, true, null, null);
        ContentRevisionResponse source = new ContentRevisionResponse("104", DOC, 4, "유기 그릇", "본문", "REVIEW_APPLIED",
                null, null, TS, true, false, null);
        when(service.reviewDetail(REVIEW_ID)).thenReturn(new ReviewDetailResponse(head, source, List.of()));
        mvc.perform(get(review()).param("page", "abc")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestions").isArray())
                .andExpect(jsonPath("$.data.suggestions").isEmpty())
                .andExpect(content().string(containsString("\"suggestions\":[]")))
                .andExpect(content().string(containsString("\"sourceChanged\":null")))
                .andExpect(content().string(containsString("\"aiJobId\":null")));
        verify(service, times(1)).reviewDetail(REVIEW_ID);
    }

    /** 서비스의 404(없는 검토·W1 문서의 검토가 아님)와 데이터 불일치 500이 공통 오류 envelope로, 내부 문구 없이 나간다. */
    @Test void detailServiceErrorsUseTheCommonErrorEnvelope() throws Exception {
        when(service.reviewDetail(anyLong())).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND),
                new IllegalStateException("AI job 70 of review 12 is not a content review job; body=첫 문장"));
        error(mvc.perform(get(review())), 404, "RESOURCE_NOT_FOUND")
                .andExpect(jsonPath("$.meta.replayed").value(false));
        error(mvc.perform(get(review())), 500, "INTERNAL_ERROR")
                .andExpect(content().string(not(containsString("AI job"))))
                .andExpect(content().string(not(containsString("첫 문장"))));
        verify(service, times(2)).reviewDetail(REVIEW_ID);
    }

    // ---- 공통 ------------------------------------------------------------------------------------------

    /** 잘못된 경로 ID(0·선행 0·부호·숫자 아님·소수·Long 초과·공백)는 두 라우트 모두 400이고 서비스를 부르지 않는다. */
    @Test void malformedPathIdsAre400() throws Exception {
        for (String id : new String[] {"0", "01", "-1", "+1", "abc", "1.0", "9223372036854775808", "%201"}) {
            error(mvc.perform(get("/api/documents/" + id + "/reviews")), 400, "INVALID_REQUEST");
            error(mvc.perform(get("/api/reviews/" + id)), 400, "INVALID_REQUEST");
        }
        // 경로 ID 오류는 query 오류보다 먼저다.
        error(mvc.perform(get("/api/documents/0/reviews").param("size", "101")), 400, "INVALID_REQUEST");
        verifyNoInteractions(service);
    }

    /**
     * 등록되지 않은 메서드·경로(EP-RV-04 PATCH, EP-RV-05 apply, 그 밖의 메서드)는 404이며 서비스를
     * 부르지 않는다. JSON이 아닌 응답만 받겠다는 요청은 W1 조회와 같이 400이다.
     */
    @Test void unregisteredMethodsAre404() throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(
                put(reviews()), delete(reviews()),
                patch(reviews()), post(review()), put(review()), delete(review()), patch(review()),
                patch(review() + "/suggestions/31").contentType(MediaType.APPLICATION_JSON).content("{}"),
                post(review() + "/apply").contentType(MediaType.APPLICATION_JSON).content("{}"),
                get(review() + "/suggestions"), get("/api/reviews"))) {
            error(mvc.perform(request), 404, "RESOURCE_NOT_FOUND");
        }
        mvc.perform(get(reviews()).accept(MediaType.TEXT_PLAIN)).andExpect(status().isBadRequest());
        verifyNoInteractions(service, acceptance);
    }

    // ---- 도우미 ----------------------------------------------------------------------------------------

    private static String reviews() {
        return "/api/documents/" + DOC + "/reviews";
    }

    private static String review() {
        return "/api/reviews/" + REVIEW;
    }

    /** 서비스가 만들었을 법한 검토 응답 하나(문서는 {@link #DOC}, 작업 ID는 JS 정밀도 밖 값). */
    private static ContentReviewResponse review(String id, String revisionId, int revisionNo, int suggestions,
                                                boolean simulated, boolean current, boolean sourceChanged,
                                                String missing, String facts) {
        return new ContentReviewResponse(id, DOC, revisionId, revisionNo, "9007199254740997", "  검토 요약\n", missing,
                facts, suggestions, simulated, current, sourceChanged, TS);
    }

    /** 검토 {@link #REVIEW}의 제안 하나(결정별 반영 버전·결정 시각 조합은 호출자가 맞춘다). */
    private static ContentReviewSuggestionResponse suggestion(String id, int sequence, String decision, String applied,
                                                              String decidedAt, String version) {
        int start = (sequence - 1) * 6;
        return new ContentReviewSuggestionResponse(id, REVIEW, sequence, "첫 문장.", "고친 문장.", "이유", start, start + 5,
                decision, applied, decidedAt, version, TS, TS);
    }

    /** 공통 오류 envelope(3.4절): code·message·fieldErrors 배열·requestId, data 없음. */
    private static ResultActions error(ResultActions actions, int status, String code) throws Exception {
        return actions.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.error.message").isString())
                .andExpect(jsonPath("$.error.fieldErrors").isArray())
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    /** 3.3절: 시작 위치가 Integer.MAX_VALUE를 넘으면 page 필드 하나의 422다. */
    private static void offset422(ResultActions actions) throws Exception {
        error(actions, 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.error.fieldErrors[0].message")
                        .value("조회할 수 없는 페이지 번호예요. 더 작은 페이지 번호를 입력해 주세요."))
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }
}
