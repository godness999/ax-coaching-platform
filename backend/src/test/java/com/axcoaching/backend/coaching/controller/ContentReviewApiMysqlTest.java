package com.axcoaching.backend.coaching.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.RequestBuilder;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.coaching.service.ContentReviewSnapshot;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionInputReader;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs;
import com.axcoaching.backend.writing.service.ProductDescriptionSnapshot;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-2-4(API B14.3 EP-RV-02·03, B14.4): 검토 이력·상세 라우트를 서블릿 → {@link ContentReviewController} →
 * {@code ContentReviewQueryService} → 저장소 → 격리 MySQL({@code ax_coaching_isolated_test})까지 실제로 거쳐 HTTP 계약을 확인한다.
 *
 * <p>자료: 원문 버전은 운영 코드와 같은 Entity 팩터리({@code ContentRevision.manualEdit·aiGenerated·reviewApplied})로 문서 쓰기
 * 잠금 아래 저장해 현재 글로 옮긴다. 검토 작업은 지금 입력으로 만든 {@link ContentReviewSnapshot}을 담아
 * {@code AiJob.accept → start → succeed}로 성공시킨 DB 행일 뿐이며 제공자를 실행하지 않는다(격리 설정 {@code ai.provider=mock},
 * 작업 실행기 꺼짐; 실제 외부 AI 호출 0회). {@code simulated=false} 확인용 작업은 외부 제공자 이름만 적은 합성 행이다.
 * 검토 접수 API(EP-RV-01)는 W2-3 범위라 쓰지 않는다.
 *
 * <p>Spring 문맥 설정은 W1·W2 MockMvc 통합 테스트({@code ReviewAppliedCompatibilityApiMysqlTest},
 * {@code ProductDescriptionApiMysqlTest} 등)와 똑같이 둔다({@code @SpringBootTest} + {@code @AutoConfigureMockMvc} + 격리
 * 초기화기, 추가 속성·빈 없음). 캐시된 같은 문맥을 다시 쓰므로 DB 연결 풀이 하나 더 생기지 않는다(W2-2-3에서 문맥이 하나 더
 * 생겨 격리 MySQL {@code max_connections}=151을 넘긴 이력의 재발 방지). 행 정리는 상위 {@link ReviewMysqlTestSupport}
 * ({@code IsolatedRows})가 각 테스트 전후로 한다. W2-2-3 서비스 세부 판정을 같은 수준으로 반복하지 않고 대표 사례로 HTTP
 * 계약과 실제 연결을 본다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewApiMysqlTest extends ReviewMysqlTestSupport {
    private static final Instant T0 = Instant.parse("2026-12-01T01:00:00.123456Z");
    private static final String UTC = "\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{6}Z";
    private static final String TITLE = "유기 그릇";
    private static final String BODY = "첫 문장. 두 번째 문장. 세 번째 문장.";
    /** B14.4 ContentReview(W2) 필드(순서 포함). */
    private static final List<String> REVIEW_FIELDS = List.of("contentReviewId", "contentDocumentId", "contentRevisionId",
            "sourceRevisionNo", "aiJobId", "summary", "missingInformation", "factsToVerify", "suggestionCount", "simulated",
            "isCurrentRevision", "sourceChanged", "createdAt");
    /** B14.4 ContentReviewSuggestion 필드(순서 포함). */
    private static final List<String> SUGGESTION_FIELDS = List.of("contentReviewSuggestionId", "contentReviewId",
            "sequenceNo", "originalText", "replacementText", "reason", "startOffset", "endOffset", "decision",
            "appliedRevisionId", "decidedAt", "version", "createdAt", "updatedAt");
    /** W1 ContentRevision 필드(순서 포함). 상세의 원문 버전은 이 형태를 그대로 쓴다. */
    private static final List<String> REVISION_FIELDS = List.of("contentRevisionId", "contentDocumentId", "revisionNo",
            "title", "body", "sourceType", "aiJobId", "confirmedAt", "createdAt", "isCurrent", "isLatestConfirmed",
            "sourceChanged");
    private static final List<String> PAGE_FIELDS = List.of("items", "page", "size", "totalElements", "totalPages", "hasNext");

    @Autowired MockMvc mvc;

    /** AUTH-1-2B: 프로필 1에 붙인 시험 계정의 실제 로그인 세션. 모든 요청에 세션·문맥·CSRF를 붙인다. */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private AuthMockMvc auth;

    @BeforeEach void loginAsProfileOne() throws Exception {
        TestAccounts.resetLoginLimits(limits);
        auth = AuthMockMvc.login(mvc, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("m1")),
                TestAccounts.PASSWORD);
    }

    private ResultActions authed(RequestBuilder request) throws Exception {
        return mvc.perform(auth.on(request));
    }
    @Autowired JsonMapper mapper;
    @Autowired ProductDescriptionInputReader reader;
    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired AiJobRepository jobs;
    @Autowired ResultRecorder recorder;

    // ---- A. 검토 이력(EP-RV-02) ------------------------------------------------------------------------

    /**
     * 빈 문서·검토 없는 문서는 200 {@code items: []}·합계 "0", 검토가 있으면 고정 정렬(createdAt DESC, 같은 시각은 ID DESC)로
     * 페이지가 나뉘고 범위 밖 페이지도 실제 합계를 쓴다. 원문 필터와 그 합계, 다른 문서 검토 제외, 항목의 전체 필드 형태를 본다.
     */
    @Test void historyIsPagedOrderedAndFilteredOverHttp() throws Exception {
        var d = draft();
        String doc = id(d.documentId());
        JsonNode empty = page(doc, "");
        assertThat(new ArrayList<>(empty.propertyNames())).isEqualTo(PAGE_FIELDS);
        assertThat(empty.get("items").isArray()).isTrue();
        assertThat(empty.get("items").isEmpty()).as("버전도 없는 빈 문서").isTrue();
        assertThat(empty.get("totalElements").asString()).isEqualTo("0");
        assertThat(empty.get("totalPages").asInt()).isZero();
        assertThat(empty.get("hasNext").asBoolean()).isFalse();

        long v1 = manual(d.documentId(), BODY);
        assertThat(page(doc, "").get("items").isEmpty()).as("버전은 있지만 검토 없는 문서").isTrue();
        assertThat(page(doc, "?contentRevisionId=" + v1).get("totalElements").asString()).isEqualTo("0");

        long v2 = generated(d);
        long v3 = applied(d.documentId(), "고친 첫 문장. 두 번째 문장.");
        long r1 = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(1));
        long r2 = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(2), SuggestionDecision.PENDING);
        long r3 = review(d.documentId(), v2, AiJob.MOCK_PROVIDER, at(2));   // r2와 같은 시각, 더 큰 ID
        long r4 = review(d.documentId(), v3, AiJob.MOCK_PROVIDER, at(3));
        var other = draft();
        long otherReview = review(other.documentId(), manual(other.documentId(), BODY), AiJob.MOCK_PROVIDER, at(9));

        JsonNode first = page(doc, "?page=0&size=2");
        assertThat(ids(first)).containsExactly(id(r4), id(r3));
        assertThat(first.get("page").asInt()).isZero();
        assertThat(first.get("size").asInt()).isEqualTo(2);
        assertThat(first.get("totalElements").asString()).isEqualTo("4");
        assertThat(first.get("totalPages").asInt()).isEqualTo(2);
        assertThat(first.get("hasNext").asBoolean()).isTrue();
        JsonNode next = page(doc, "?page=1&size=2");
        assertThat(ids(next)).as("같은 시각은 검토 ID 내림차순").containsExactly(id(r2), id(r1));
        assertThat(next.get("hasNext").asBoolean()).isFalse();
        JsonNode beyond = page(doc, "?page=7&size=2");
        assertThat(beyond.get("items").isEmpty()).isTrue();
        assertThat(beyond.get("page").asInt()).isEqualTo(7);
        assertThat(beyond.get("totalElements").asString()).as("범위 밖 페이지도 실제 합계").isEqualTo("4");

        JsonNode all = page(doc, "?size=100");
        assertThat(ids(all)).containsExactly(id(r4), id(r3), id(r2), id(r1)).doesNotContain(id(otherReview));
        assertThat(field(all, "contentRevisionId")).containsExactly(id(v3), id(v2), id(v1), id(v1));
        assertThat(field(all, "contentDocumentId")).containsOnly(doc);
        for (JsonNode item : all.get("items")) {
            assertThat(new ArrayList<>(item.propertyNames())).isEqualTo(REVIEW_FIELDS);
            assertThat(item.get("contentReviewId").isString()).isTrue();
            assertThat(item.get("aiJobId").isString()).isTrue();
            assertThat(item.get("sourceRevisionNo").isInt()).isTrue();
            assertThat(item.get("suggestionCount").isInt()).isTrue();
            assertThat(item.get("createdAt").asString()).matches(UTC);
            assertThat(item.get("missingInformation").isNull()).as("명시적 null").isTrue();
        }
        assertThat(all.get("items").get(0).get("sourceRevisionNo").asInt()).isEqualTo(3);
        assertThat(all.get("items").get(2).get("suggestionCount").asInt()).isEqualTo(1);
        assertThat(all.get("items").get(0).get("createdAt").asString()).isEqualTo("2026-12-01T01:00:03.123456Z");

        JsonNode onlyV1 = page(doc, "?contentRevisionId=" + v1);
        assertThat(ids(onlyV1)).containsExactly(id(r2), id(r1));
        assertThat(onlyV1.get("totalElements").asString()).as("필터와 같은 조건의 합계").isEqualTo("2");
        JsonNode v2Beyond = page(doc, "?contentRevisionId=" + v2 + "&page=1&size=1");
        assertThat(v2Beyond.get("items").isEmpty()).isTrue();
        assertThat(v2Beyond.get("totalElements").asString()).isEqualTo("1");
        assertThat(ids(page(id(other.documentId()), ""))).containsExactly(id(otherReview));
    }

    /**
     * 404: 없는 문서, 문답 결과 문서(W1이 아님), 다른 문서의 버전·없는 버전 필터. 400·422: 잘못된 경로 ID·query 형식·알 수 없는
     * ·반복 파라미터, 범위·시작 위치 위반. 판정 순서는 경로 → query 형식 → 범위 → (서비스) 문서 → 필터다.
     */
    @Test void historyErrorsFollowTheContractOrder() throws Exception {
        var d = draft();
        String doc = id(d.documentId());
        manual(d.documentId(), BODY);
        var other = draft();
        long foreign = manual(other.documentId(), BODY);
        long brand = tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서", "브랜드 본문",
                "result-v1", T0).revisionId());
        long brandDocument = jdbc.queryForObject("SELECT content_document_id FROM content_revision WHERE content_revision_id = ?",
                Long.class, brand);

        error(get("/api/documents/" + ReviewMysqlFixtures.ABSENT_ID + "/reviews"), 404, "RESOURCE_NOT_FOUND");
        error(get("/api/documents/" + brandDocument + "/reviews"), 404, "RESOURCE_NOT_FOUND");
        error(get(reviews(doc) + "?contentRevisionId=" + foreign), 404, "RESOURCE_NOT_FOUND");
        error(get(reviews(doc) + "?contentRevisionId=" + ReviewMysqlFixtures.ABSENT_ID), 404, "RESOURCE_NOT_FOUND");
        error(get(reviews(doc) + "?contentRevisionId=" + brand), 404, "RESOURCE_NOT_FOUND");
        // 없는 문서가 먼저: 필터가 어떤 버전이든 문서 404.
        error(get("/api/documents/" + ReviewMysqlFixtures.ABSENT_ID + "/reviews?contentRevisionId=" + foreign), 404,
                "RESOURCE_NOT_FOUND");

        for (String path : List.of("/api/documents/0/reviews", "/api/documents/01/reviews", "/api/documents/abc/reviews",
                "/api/documents/0/reviews?size=101", reviews(doc) + "?page=abc", reviews(doc) + "?size=1.5",
                reviews(doc) + "?contentRevisionId=0", reviews(doc) + "?contentRevisionId=-1",
                reviews(doc) + "?contentRevisionId=1&contentRevisionId=1", reviews(doc) + "?page=0&page=0",
                reviews(doc) + "?sort=createdAt", reviews(doc) + "?contentRevisionId=0&size=101",
                "/api/documents/" + ReviewMysqlFixtures.ABSENT_ID + "/reviews?page=x")) {
            error(get(path), 400, "INVALID_REQUEST");
        }
        error(get(reviews(doc) + "?size=101"), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("size"));
        error(get(reviews(doc) + "?page=-1&size=0"), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("size"));
        error(get(reviews(doc) + "?page=21474837&size=100"), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("page"));
        // 범위 422는 문서 확인(404)보다 먼저다(query 판정이 서비스 앞).
        error(get("/api/documents/" + ReviewMysqlFixtures.ABSENT_ID + "/reviews?size=0"), 422, "VALIDATION_FAILED");
        assertThat(page(doc, "?page=21474836&size=100").get("items").isEmpty()).as("시작 위치 경계는 200").isTrue();
    }

    // ---- B. 검토 상세(EP-RV-03) ------------------------------------------------------------------------

    /**
     * 과거 AI 초안 원문의 검토: 세 부분(검토·W1 원문 버전·제안)의 전체 필드, 제안 3개 sequenceNo ASC와 PENDING·DEFERRED·APPLIED
     * 응답, 검토 sourceChanged(검토 스냅샷 기준)와 원문 sourceChanged(생성 스냅샷 기준)의 독립성, isCurrentRevision false.
     * 반영 버전·직접 수정 원문의 검토(제안 0개 {@code []}, 현재 글), 작업 상품 변경 뒤에도 같은 응답, 없는·W1 밖 검토 404.
     */
    @Test void detailReturnsTheFullContractForEachSourceType() throws Exception {
        var d = draft();
        String doc = id(d.documentId());
        long generation = generationJob(d);
        long v1 = insertAi(d.documentId(), generation);
        // 초안을 만든 뒤 소재가 바뀌었다: 원문 AI 초안은 근거 변경, 그 뒤 받은 검토는 지금 입력 기준이라 변경 없음.
        jdbc.update("UPDATE product SET material = '청동' WHERE product_id = ?", d.productId());
        long onAi = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(1), SuggestionDecision.PENDING,
                SuggestionDecision.PENDING, SuggestionDecision.PENDING);
        long v2 = applied(d.documentId(), "고친 첫 문장. 두 번째 문장.");
        List<Long> suggestionIds = jdbc.queryForList("SELECT content_review_suggestion_id FROM content_review_suggestion "
                + "WHERE content_review_id = ? ORDER BY sequence_no", Long.class, onAi);
        decide(suggestionIds.get(1), SuggestionDecision.DEFERRED, null);
        decide(suggestionIds.get(2), SuggestionDecision.APPLIED, v2);
        long onApplied = review(d.documentId(), v2, AiJob.MOCK_PROVIDER, at(2));
        long v3 = manual(d.documentId(), "직접 고친 본문.");
        long onManual = review(d.documentId(), v3, "baze", at(3), SuggestionDecision.PENDING);

        MvcResult result = authed(get("/api/reviews/" + onAi)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andReturn();
        JsonNode detail = data(result);
        assertThat(new ArrayList<>(detail.propertyNames())).containsExactly("review", "sourceRevision", "suggestions");
        JsonNode review = detail.get("review");
        assertThat(new ArrayList<>(review.propertyNames())).isEqualTo(REVIEW_FIELDS);
        assertThat(review.get("contentReviewId").asString()).isEqualTo(id(onAi));
        assertThat(review.get("contentDocumentId").asString()).isEqualTo(doc);
        assertThat(review.get("contentRevisionId").asString()).isEqualTo(id(v1));
        assertThat(review.get("sourceRevisionNo").asInt()).isEqualTo(1);
        assertThat(review.get("aiJobId").asString()).isEqualTo(id(jobOf(onAi)));
        assertThat(review.get("summary").asString()).as("저장 문구 그대로").isEqualTo("  검토 요약\n");
        assertThat(review.get("missingInformation").isNull()).isTrue();
        assertThat(review.get("factsToVerify").asString()).isEqualTo("확인할 사실");
        assertThat(review.get("suggestionCount").asInt()).isEqualTo(3);
        assertThat(review.get("simulated").asBoolean()).isTrue();
        assertThat(review.get("isCurrentRevision").asBoolean()).as("과거 원문").isFalse();
        assertThat(review.get("sourceChanged").asBoolean()).as("검토는 청동 기준, 지금도 청동").isFalse();
        assertThat(review.get("createdAt").asString()).isEqualTo("2026-12-01T01:00:01.123456Z");

        JsonNode source = detail.get("sourceRevision");
        assertThat(new ArrayList<>(source.propertyNames())).isEqualTo(REVISION_FIELDS);
        assertThat(source.get("contentRevisionId").asString()).isEqualTo(id(v1));
        assertThat(source.get("sourceType").asString()).isEqualTo("AI_GENERATED");
        assertThat(source.get("aiJobId").asString()).as("원문 생성 작업").isEqualTo(id(generation));
        assertThat(source.get("sourceChanged").asBoolean()).as("초안은 놋쇠 기준, 지금은 청동").isTrue();
        assertThat(source.get("isCurrent").asBoolean()).isFalse();
        assertThat(source.get("isLatestConfirmed").asBoolean()).isFalse();
        assertThat(source.get("confirmedAt").isNull()).isTrue();

        JsonNode suggestions = detail.get("suggestions");
        assertThat(suggestions.size()).isEqualTo(3);
        for (int i = 0; i < 3; i++) {
            JsonNode s = suggestions.get(i);
            assertThat(new ArrayList<>(s.propertyNames())).isEqualTo(SUGGESTION_FIELDS);
            assertThat(s.get("contentReviewSuggestionId").asString()).isEqualTo(id(suggestionIds.get(i)));
            assertThat(s.get("contentReviewId").asString()).isEqualTo(id(onAi));
            assertThat(s.get("sequenceNo").asInt()).isEqualTo(i + 1);
            assertThat(s.get("startOffset").isInt()).isTrue();
            assertThat(s.get("endOffset").asInt()).isGreaterThan(s.get("startOffset").asInt());
            assertThat(s.get("version").isString()).isTrue();
            assertThat(s.get("createdAt").asString()).matches(UTC);
            assertThat(s.get("updatedAt").asString()).matches(UTC);
        }
        assertThat(field(suggestions, "decision")).containsExactly("PENDING", "DEFERRED", "APPLIED");
        assertThat(suggestions.get(0).get("appliedRevisionId").isNull()).isTrue();
        assertThat(suggestions.get(0).get("decidedAt").isNull()).isTrue();
        assertThat(suggestions.get(0).get("version").asString()).isEqualTo("0");
        assertThat(suggestions.get(1).get("appliedRevisionId").isNull()).isTrue();
        assertThat(suggestions.get(1).get("decidedAt").asString()).matches(UTC);
        assertThat(suggestions.get(1).get("version").asString()).isEqualTo("1");
        assertThat(suggestions.get(2).get("appliedRevisionId").asString()).isEqualTo(id(v2));
        assertThat(suggestions.get(2).get("decidedAt").asString()).matches(UTC);

        JsonNode appliedDetail = detail(onApplied);
        assertThat(appliedDetail.get("sourceRevision").get("sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(appliedDetail.get("sourceRevision").get("aiJobId").isNull()).isTrue();
        assertThat(appliedDetail.get("sourceRevision").get("sourceChanged").isNull()).isTrue();
        assertThat(appliedDetail.get("review").get("isCurrentRevision").asBoolean()).as("v3 저장 뒤 과거 글").isFalse();
        assertThat(appliedDetail.get("suggestions").isArray()).isTrue();
        assertThat(appliedDetail.get("suggestions").isEmpty()).isTrue();
        assertThat(authed(get("/api/reviews/" + onApplied)).andReturn().getResponse().getContentAsString())
                .contains("\"suggestions\":[]");

        JsonNode manualDetail = detail(onManual);
        assertThat(manualDetail.get("sourceRevision").get("sourceType").asString()).isEqualTo("MANUAL_EDIT");
        assertThat(manualDetail.get("sourceRevision").get("isCurrent").asBoolean()).isTrue();
        assertThat(manualDetail.get("review").get("isCurrentRevision").asBoolean()).as("현재 글의 검토").isTrue();
        assertThat(manualDetail.get("review").get("simulated").asBoolean()).as("외부 제공자 이름의 합성 작업").isFalse();
        assertThat(manualDetail.get("suggestions").size()).isEqualTo(1);

        // 작업 상품이 바뀐 문서의 과거 검토도 같은 응답(문서 상품은 그대로라 근거·관계 판정이 바뀌지 않음).
        long otherProduct = new ReviewMysqlFixtures(jdbc).document().productId();
        jdbc.update("UPDATE work_project SET product_id = ? WHERE work_project_id = ?", otherProduct, d.workId());
        assertThat(detail(onAi)).as("작업 상품 변경 뒤").isEqualTo(detail);
        assertThat(ids(page(doc, ""))).containsExactly(id(onManual), id(onApplied), id(onAi));

        error(get("/api/reviews/" + ReviewMysqlFixtures.ABSENT_ID), 404, "RESOURCE_NOT_FOUND");
        long brand = tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서", "브랜드 본문",
                "result-v1", T0).revisionId());
        var fixtures = new ReviewMysqlFixtures(jdbc);
        long onResult = fixtures.review(brand, fixtures.job(d.productId(), "CONTENT_REVIEW"), ReviewMysqlFixtures.STAMP);
        error(get("/api/reviews/" + onResult), 404, "RESOURCE_NOT_FOUND");
        for (String bad : List.of("0", "01", "-1", "abc", "9223372036854775808")) {
            error(get("/api/reviews/" + bad), 400, "INVALID_REQUEST");
        }
    }

    // ---- C. 파생값·오류·불변 ------------------------------------------------------------------------------

    /**
     * 파생값이 HTTP 응답에 그대로 드러난다: simulated(mock true·외부 이름 false), 새 현재 글 저장 뒤 isCurrentRevision false,
     * 근거(소재) 변경 뒤 sourceChanged true와 복구 뒤 false. 이력과 상세가 같은 값을 쓴다.
     */
    @Test void derivedValuesAreVisibleInBothEndpoints() throws Exception {
        var d = draft();
        String doc = id(d.documentId());
        long v1 = manual(d.documentId(), BODY);
        long mock = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(1));
        long external = review(d.documentId(), v1, "baze", at(2));

        JsonNode before = page(doc, "");
        assertThat(field(before, "contentReviewId")).containsExactly(id(external), id(mock));
        assertThat(bools(before, "simulated")).containsExactly(false, true);
        assertThat(bools(before, "isCurrentRevision")).containsOnly(true);
        assertThat(bools(before, "sourceChanged")).containsOnly(false);

        manual(d.documentId(), "새 현재 글.");
        assertThat(bools(page(doc, ""), "isCurrentRevision")).containsOnly(false);
        assertThat(bools(page(doc, ""), "sourceChanged")).as("본문 변경은 근거 변경이 아님").containsOnly(false);
        assertThat(detail(mock).get("sourceRevision").get("isCurrent").asBoolean()).isFalse();

        jdbc.update("UPDATE product SET material = '청동' WHERE product_id = ?", d.productId());
        assertThat(bools(page(doc, ""), "sourceChanged")).containsOnly(true);
        assertThat(detail(external).get("review").get("sourceChanged").asBoolean()).isTrue();
        assertThat(detail(external).get("sourceRevision").get("sourceChanged").isNull()).as("직접 수정 원문은 null").isTrue();
        jdbc.update("UPDATE product SET material = '놋쇠' WHERE product_id = ?", d.productId());
        assertThat(bools(page(doc, ""), "sourceChanged")).containsOnly(false);
    }

    /**
     * 정상 조회·404·400 뒤에도 업무 행은 그대로다. 손상된 스냅샷(목적·출처 값·대상 문서), 스냅샷 원문 사본(본문·제목·번호)이
     * 저장된 원문과 다른 경우, 작업 상품 불일치, 생성 작업을 가리키는 검토는 이력·상세 모두 500 {@code INTERNAL_ERROR}이며 응답에
     * 내부 예외 문구·원문·작가 값이 없다. 원문 사본은 {@code inputHash} 대상이 아니므로 사본만 바꾸면 스냅샷 자체 검증(해시)은
     * 통과하고, 저장 원문과의 대조가 이를 잡는다(B14.5 ‘text는 해시에 넣지 않음’).
     */
    @Test void inconsistentDataIs500WithoutLeakingAndReadsChangeNothing() throws Exception {
        var d = draft();
        String doc = id(d.documentId());
        long v1 = manual(d.documentId(), BODY);
        long r1 = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(1), SuggestionDecision.PENDING);
        long job = jobOf(r1);
        long otherDocument = draft().documentId();
        long otherProduct = new ReviewMysqlFixtures(jdbc).document().productId();
        String before = rows();
        page(doc, "");
        page(doc, "?contentRevisionId=" + v1);
        detail(r1);
        error(get("/api/reviews/" + ReviewMysqlFixtures.ABSENT_ID), 404, "RESOURCE_NOT_FOUND");
        error(get(reviews(doc) + "?size=0"), 422, "VALIDATION_FAILED");
        assertThat(rows()).as("조회·오류 응답 전후 모든 행 동일").isEqualTo(before);

        assertBroken(doc, r1, job, "UPDATE ai_job SET purpose = 'PRODUCT_DESCRIPTION' WHERE ai_job_id = ?", false);
        assertBroken(doc, r1, job, "UPDATE ai_job SET input_snapshot = JSON_SET(input_snapshot, "
                + "'$.sources.product.values.material', '청동') WHERE ai_job_id = ?", false);
        assertBroken(doc, r1, job, "UPDATE ai_job SET input_snapshot = JSON_SET(input_snapshot, '$.target.contentDocumentId', '"
                + otherDocument + "') WHERE ai_job_id = ?", false);
        assertBroken(doc, r1, job, "UPDATE ai_job SET product_id = " + otherProduct + " WHERE ai_job_id = ?", false);
        // 원문 사본 불일치: 해시는 맞지만(스냅샷 읽기 통과) 저장 원문과 다르다.
        assertBroken(doc, r1, job, "UPDATE ai_job SET input_snapshot = JSON_SET(input_snapshot, '$.text.body', "
                + "'다른 본문. 두 번째 문장.') WHERE ai_job_id = ?", true);
        assertBroken(doc, r1, job, "UPDATE ai_job SET input_snapshot = JSON_SET(input_snapshot, '$.text.title', '다른 제목') "
                + "WHERE ai_job_id = ?", true);
        assertBroken(doc, r1, job, "UPDATE ai_job SET input_snapshot = JSON_SET(input_snapshot, '$.text.revisionNo', 2) "
                + "WHERE ai_job_id = ?", true);
        assertBroken(doc, r1, job, "UPDATE ai_job SET input_snapshot = JSON_SET(input_snapshot, '$.text.sourceType', "
                + "'AI_GENERATED') WHERE ai_job_id = ?", true);
        assertThat(rows()).as("각 손상 뒤 원래 값으로 되돌렸다").isEqualTo(before);

        long wrongJob = new ReviewMysqlFixtures(jdbc).review(v1, generationJob(d), ReviewMysqlFixtures.STAMP);
        internalError(get("/api/reviews/" + wrongJob));
        internalError(get(reviews(doc)));
    }

    // ---- 자료 준비 -------------------------------------------------------------------------------------

    /** W2-1 fixture로 상품·작업·빈 소개글을 만들고 입력 스냅샷이 읽는 프로필·작업 값을 채운다. */
    private ReviewMysqlFixtures.Document draft() {
        jdbc.update("UPDATE creator_profile SET workshop_name = '놋 공방', creator_name = '김유기', work_field = '유기', "
                + "activity_years = 30 WHERE creator_profile_id = 1");
        var document = new ReviewMysqlFixtures(jdbc).document();
        jdbc.update("UPDATE work_project SET context = '선물용', concept = '단정함', step = 3 WHERE work_project_id = ?",
                document.workId());
        return document;
    }

    /** 직접 수정 버전을 현재 글로 저장한다. */
    private long manual(long documentId, String body) {
        return insertCurrent(documentId, (document, next) -> ContentRevision.manualEdit(document, next, TITLE, body, T0));
    }

    /** 검토 반영 버전을 현재 글로 저장한다(반영 API는 W2-4라 Entity 팩터리를 직접 쓴다). */
    private long applied(long documentId, String body) {
        return insertCurrent(documentId, (document, next) -> ContentRevision.reviewApplied(document, next, TITLE, body, T0));
    }

    /** 지금 입력 스냅샷의 상품 소개글 생성 작업과 그 AI 초안(현재 글)을 만든다. */
    private long generated(ReviewMysqlFixtures.Document d) {
        return insertAi(d.documentId(), generationJob(d));
    }

    /** 주어진 생성 작업의 AI 초안을 현재 글로 저장한다. */
    private long insertAi(long documentId, long jobId) {
        return insertCurrent(documentId, (document, next) -> ContentRevision.aiGenerated(document, next, TITLE, BODY,
                jobId, T0));
    }

    /** EP-WR-05와 같은 방식으로 지금 입력의 {@code PRODUCT_DESCRIPTION} 스냅샷을 담은 mock 작업 행(실행 안 함). */
    private long generationJob(ReviewMysqlFixtures.Document d) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionById(1L, d.documentId()).orElseThrow();
            String snapshot = ProductDescriptionSnapshot.of(document, reader.read(document)).write();
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, d.productId(), key(), "c".repeat(64),
                    snapshot, ProductDescriptionSnapshot.SCHEMA_VERSION, "product-description-template-v1",
                    AiJob.MOCK_PROVIDER, "depth-template-v1", T0));
            jobs.flush();
            return job.getAiJobId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    /** 문서 쓰기 잠금 아래 다음 번호로 버전을 저장하고 현재 글로 옮긴다(EP-WR-08과 같은 MAX+1). */
    private long insertCurrent(long documentId, BiFunction<ContentDocument, Integer, ContentRevision> factory) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(1L, documentId).orElseThrow();
            int next = revisions.findMaxRevisionNo(documentId) + 1;
            ContentRevision revision = revisions.saveAndFlush(factory.apply(document, next));
            assertThat(document.moveCurrent(revision, revision.getCreatedAt())).isTrue();
            documents.flush();
            return revision.getContentRevisionId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    /**
     * 원문 {@code sourceId}를 지금 입력으로 검토한 성공 작업과 그 검토·제안(PENDING으로 만든 뒤 결정 적용)을 한 트랜잭션에
     * 저장한다. 제안 위치는 원문 본문 {@link #BODY}의 세 문장 위치다. {@code provider}가 mock이 아니면 외부 제공자 이름을 쓴
     * 합성 작업이다(실행·호출 없음).
     */
    private long review(long documentId, long sourceId, String provider, Instant at, SuggestionDecision... decisions) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionById(1L, documentId).orElseThrow();
            ContentRevision source = revisions.findByIdAndDocumentId(sourceId, documentId).orElseThrow();
            ProductDescriptionInputs inputs = reader.read(document);
            String snapshot = new ContentReviewSnapshot(
                    new ContentReviewSnapshot.Target(documentId, document.getWorkProjectId(), document.getProductId(),
                            document.getVersion(), sourceId),
                    new ContentReviewSnapshot.Text(sourceId, source.getRevisionNo(), source.getSourceType(),
                            source.getTitle(), source.getBody()), inputs, inputs.inputHash()).canonicalJson();
            boolean mock = AiJob.MOCK_PROVIDER.equals(provider);
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.CONTENT_REVIEW, document.getProductId(), key(), "d".repeat(64),
                    snapshot, ContentReviewSnapshot.SCHEMA_VERSION, mock ? "content-review-template-v1" : "content-review-baze-v1",
                    provider, mock ? "depth-template-v1" : "synthetic-test-model", at));
            jobs.flush();
            job.start(at);
            job.succeed(at, mock ? null : 10L, mock ? null : 20L);
            ContentReview review = ContentReview.create(sourceId, job.getAiJobId(), "  검토 요약\n", null, "확인할 사실", at);
            em.persist(review);
            em.flush();
            String[] originals = {"첫 문장.", "두 번째 문장.", "세 번째 문장."};
            int[] offsets = {0, 6, 15};
            for (int i = 0; i < decisions.length; i++) {
                ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(review, i + 1, originals[i], "이유",
                        "고친 " + originals[i], offsets[i], offsets[i] + originals[i].length(), at);
                em.persist(suggestion);
                em.flush();
                if (decisions[i] == SuggestionDecision.DEFERRED) suggestion.changeDecision(SuggestionDecision.DEFERRED, at);
                if (decisions[i] == SuggestionDecision.APPLIED) suggestion.apply(sourceId, at);
            }
            em.flush();
            return review.getContentReviewId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    /** 저장된 제안 하나의 결정을 Entity 전이로 바꾼다(APPLIED는 반영 버전 ID 필요). */
    private void decide(long suggestionId, SuggestionDecision decision, Long appliedRevisionId) {
        tx.executeWithoutResult(status -> {
            ContentReviewSuggestion suggestion = em.find(ContentReviewSuggestion.class, suggestionId);
            if (decision == SuggestionDecision.APPLIED) suggestion.apply(appliedRevisionId, at(5));
            else suggestion.changeDecision(decision, at(5));
            em.flush();
        });
    }

    // ---- HTTP·검사 도우미 ------------------------------------------------------------------------------

    /** EP-RV-02 200 응답의 {@code data}(Page). */
    private JsonNode page(String doc, String query) throws Exception {
        return data(authed(get(reviews(doc) + query)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.meta.replayed").value(false)).andReturn());
    }

    /** EP-RV-03 200 응답의 {@code data}(ReviewDetail). */
    private JsonNode detail(long reviewId) throws Exception {
        return data(authed(get("/api/reviews/" + reviewId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.replayed").value(false)).andReturn());
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    /** 공통 오류 envelope(3.4절)와 상태·코드를 확인한다. */
    private ResultActions error(org.springframework.test.web.servlet.RequestBuilder request, int status, String code)
            throws Exception {
        return authed(request).andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.error.message").isString())
                .andExpect(jsonPath("$.error.fieldErrors").isArray())
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    /** 500 일반 오류이며 내부 예외 문구(ID 포함 영문)·원문·작가 값이 응답에 없다. */
    private void internalError(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        error(request, 500, "INTERNAL_ERROR")
                .andExpect(content().string(not(containsString("AI job"))))
                .andExpect(content().string(not(containsString("snapshot"))))
                .andExpect(content().string(not(containsString("Exception"))))
                .andExpect(content().string(not(containsString("첫 문장"))))
                .andExpect(content().string(not(containsString("놋 공방"))))
                .andExpect(content().string(not(containsString("김유기"))));
    }

    /**
     * 손상 SQL을 적용해 이력·상세가 500인지 확인하고 작업 행을 원래 값으로 되돌린다. {@code hashStillValid}이면 손상한 스냅샷이
     * 엄격 읽기·해시 재계산을 통과함을 먼저 확인한다(원문 사본은 해시 대상이 아님).
     */
    private void assertBroken(String doc, long reviewId, long jobId, String corruption, boolean hashStillValid)
            throws Exception {
        Map<String, Object> original = jdbc.queryForMap("SELECT purpose, status, finished_at, product_id, "
                + "CAST(input_snapshot AS CHAR) AS snapshot FROM ai_job WHERE ai_job_id = ?", jobId);
        jdbc.update(corruption, jobId);
        if (hashStillValid) {
            String stored = jdbc.queryForObject("SELECT CAST(input_snapshot AS CHAR) FROM ai_job WHERE ai_job_id = ?",
                    String.class, jobId);
            assertThatCode(() -> ContentReviewSnapshot.parse(stored)).as(corruption).doesNotThrowAnyException();
        }
        internalError(get(reviews(doc)));
        internalError(get("/api/reviews/" + reviewId));
        jdbc.update("UPDATE ai_job SET purpose = ?, status = ?, finished_at = ?, product_id = ?, input_snapshot = ? "
                        + "WHERE ai_job_id = ?", original.get("purpose"), original.get("status"), original.get("finished_at"),
                original.get("product_id"), original.get("snapshot"), jobId);
    }

    /** 검토 행의 작업 ID. */
    private long jobOf(long reviewId) {
        return jdbc.queryForObject("SELECT ai_job_id FROM content_review WHERE content_review_id = ?", Long.class, reviewId);
    }

    /** 조회가 바꿀 수 있는 모든 관련 행의 문자열 표현(정렬 고정). */
    private String rows() {
        StringBuilder all = new StringBuilder();
        for (String table : new String[] {"content_document", "content_revision", "content_review",
                "content_review_suggestion", "product", "work_project", "creator_profile"}) {
            all.append(table).append(jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1")).append('\n');
        }
        all.append(jdbc.queryForList("SELECT ai_job_id, purpose, status, product_id, version, updated_at, finished_at, "
                + "CAST(input_snapshot AS CHAR) AS snapshot FROM ai_job ORDER BY ai_job_id"));
        return all.toString();
    }

    private static String reviews(String doc) {
        return "/api/documents/" + doc + "/reviews";
    }

    private static List<String> ids(JsonNode page) {
        return field(page, "contentReviewId");
    }

    /** Page면 items의, 배열이면 그 원소의 문자열 필드 값 목록. */
    private static List<String> field(JsonNode node, String name) {
        List<String> values = new ArrayList<>();
        for (JsonNode item : node.isArray() ? node : node.get("items")) values.add(item.get(name).asString());
        return values;
    }

    private static List<Boolean> bools(JsonNode page, String name) {
        List<Boolean> values = new ArrayList<>();
        for (JsonNode item : page.get("items")) values.add(item.get(name).asBoolean());
        return values;
    }

    private static String id(long value) {
        return String.valueOf(value);
    }

    private static Instant at(int seconds) {
        return T0.plusSeconds(seconds);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }
}
