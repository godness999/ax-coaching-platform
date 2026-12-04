package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.dto.ContentReviewResponse;
import com.axcoaching.backend.coaching.dto.ContentReviewSuggestionResponse;
import com.axcoaching.backend.coaching.dto.ReviewDetailResponse;
import com.axcoaching.backend.coaching.dto.ReviewListQuery;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.RecordingStatementInspector;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionInputReader;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import com.axcoaching.backend.writing.service.ProductDescriptionSnapshot;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * W2-2-3(API B14.3 EP-RV-02·03): {@link ContentReviewQueryService}를 격리 MySQL({@code ax_coaching_isolated_test})에서 실제
 * JPA·트랜잭션으로 검증한다. mock 제공자 값만 저장하며 외부 AI를 호출하지 않는다(작업 실행기는 격리 설정에서 꺼져 있음).
 *
 * <p>자료: 원문 버전은 W1·W2-1 Entity 팩터리로 문서 잠금 아래 저장하고 현재 글로 옮긴다. 검토 작업은 지금 입력으로 만든
 * {@link ContentReviewSnapshot}을 담아 {@code AiJob.accept → start → succeed}로 성공시키고, 검토·제안은
 * {@code ContentReview.create}·{@code ContentReviewSuggestion.create}(·{@code changeDecision}·{@code apply})로 저장한다. 실행된
 * SQL은 {@link RecordingStatementInspector}로 기록하고, 한 스냅샷 검증은 같은 inspector의 {@code beforeFirst}로 서비스
 * 트랜잭션 도중 다른 스레드의 커밋을 끼워 넣어 한다.
 *
 * <p>Spring 문맥 설정은 {@code ContentReviewRepositoriesMysqlTest}와 똑같이 둔다(같은 캐시 문맥 공유). 문맥마다 DB 연결 풀이
 * 따로 열려 있으므로, 이 클래스만의 빈 구성을 더하면 전체 {@code integrationTest}에서 격리 MySQL의 {@code max_connections}를
 * 넘겨 다른 잠금 대기 테스트가 연결을 얻지 못한다(2026-12-01 첫 구성에서 실제로 관찰).
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.axcoaching.backend.support.RecordingStatementInspector")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewQueryServiceMysqlTest extends ReviewMysqlTestSupport {
    private static final Instant T0 = Instant.parse("2026-12-01T01:00:00.123456Z");
    private static final String TITLE = "유기 그릇";

    @Autowired ContentReviewQueryService service;
    @Autowired ProductDescriptionInputReader reader;
    /** 검토 스냅샷의 문서·원문·출처를 같은 트랜잭션에서 읽는 writing 계약이다. */
    @Autowired ProductDescriptionReviewSupport writing;
    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired AiJobRepository jobs;
    @Autowired ProductDescriptionService descriptions;
    @Autowired ResultRecorder recorder;

    /** 끼워 넣기 동작이 다음 테스트로 새지 않게 비운다. */
    @AfterEach void clearHook() {
        RecordingStatementInspector.clearHook();
    }

    // ---- A. 소속·404 -----------------------------------------------------------------------------------

    /** 검토 없는 문서는 정상 빈 이력, 없는·W1이 아닌 문서와 다른 문서·없는 버전 필터, W1 밖 원문의 검토는 404다. */
    @Test void lookupsAreLimitedToW1DocumentsAndTheirOwnVersions() {
        var d = draft();
        long v1 = manual(d.documentId(), "첫 문장.");
        var other = draft();
        long foreign = manual(other.documentId(), "다른 문서.");

        PageResponse<ContentReviewResponse> empty = page(d.documentId(), 0, 20, null);
        assertThat(empty.items()).isEmpty();
        assertThat(empty.totalElements()).isEqualTo("0");
        assertThat(empty.totalPages()).isZero();
        assertThat(empty.hasNext()).isFalse();
        assertThat(page(d.documentId(), 0, 20, v1).items()).as("자기 버전 필터").isEmpty();

        assertNotFound(() -> page(ReviewMysqlFixtures.ABSENT_ID, 0, 20, null));
        assertNotFound(() -> page(d.documentId(), 0, 20, foreign));
        assertNotFound(() -> page(d.documentId(), 0, 20, ReviewMysqlFixtures.ABSENT_ID));
        assertNotFound(() -> service.reviewDetail(1L, ReviewMysqlFixtures.ABSENT_ID));

        long brand = tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서", "브랜드 본문",
                "result-v1", T0).revisionId());
        long brandDocument = jdbc.queryForObject("SELECT content_document_id FROM content_revision WHERE content_revision_id = ?",
                Long.class, brand);
        assertNotFound(() -> page(brandDocument, 0, 20, null));
        var fixtures = new ReviewMysqlFixtures(jdbc);
        long onResult = fixtures.review(brand, fixtures.job(d.productId(), "CONTENT_REVIEW"), ReviewMysqlFixtures.STAMP);
        assertNotFound(() -> service.reviewDetail(1L, onResult));
    }

    // ---- B. 페이지·정렬·필터 ----------------------------------------------------------------------------

    /** createdAt DESC·ID DESC 고정 정렬, 페이지 경계·범위 밖 빈 페이지의 실제 합계, 필터와 count 일치, 다른 문서 검토 제외. */
    @Test void historyIsOrderedPagedAndFilteredWithinTheDocument() {
        var d = draft();
        long v1 = manual(d.documentId(), "첫 문장.");
        long v2 = generated(d);
        long v3 = applied(d.documentId(), "고친 문장.");
        long r1 = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(1));
        long r2 = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(2));
        long r3 = review(d.documentId(), v2, AiJob.MOCK_PROVIDER, at(2));   // r2와 같은 시각, 더 큰 ID
        long r4 = review(d.documentId(), v3, AiJob.MOCK_PROVIDER, at(3));
        var other = draft();
        long otherReview = review(other.documentId(), manual(other.documentId(), "다른 문서."), AiJob.MOCK_PROVIDER, at(9));

        PageResponse<ContentReviewResponse> first = page(d.documentId(), 0, 2, null);
        assertThat(ids(first)).containsExactly(id(r4), id(r3));
        assertThat(first.totalElements()).isEqualTo("4");
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.hasNext()).isTrue();
        PageResponse<ContentReviewResponse> last = page(d.documentId(), 1, 2, null);
        assertThat(ids(last)).as("같은 시각은 검토 ID 내림차순").containsExactly(id(r2), id(r1));
        assertThat(last.hasNext()).isFalse();
        for (int beyond : new int[] {2, 50}) {
            PageResponse<ContentReviewResponse> past = page(d.documentId(), beyond, 2, null);
            assertThat(past.items()).isEmpty();
            assertThat(past.totalElements()).as("범위 밖 페이지도 실제 합계").isEqualTo("4");
            assertThat(past.page()).isEqualTo(beyond);
        }
        PageResponse<ContentReviewResponse> all = page(d.documentId(), 0, ReviewListQuery.MAX_SIZE, null);
        assertThat(ids(all)).containsExactly(id(r4), id(r3), id(r2), id(r1)).doesNotContain(id(otherReview));
        assertThat(all.items()).extracting(ContentReviewResponse::contentDocumentId).containsOnly(id(d.documentId()));
        assertThat(all.items()).extracting(ContentReviewResponse::sourceRevisionNo).containsExactly(3, 2, 1, 1);
        assertThat(all.items()).extracting(ContentReviewResponse::contentRevisionId)
                .containsExactly(id(v3), id(v2), id(v1), id(v1));

        PageResponse<ContentReviewResponse> onlyV1 = page(d.documentId(), 0, 20, v1);
        assertThat(ids(onlyV1)).containsExactly(id(r2), id(r1));
        assertThat(onlyV1.totalElements()).as("필터와 count가 같은 조건").isEqualTo("2");
        assertThat(ids(page(d.documentId(), 0, 20, v3))).containsExactly(id(r4));
        PageResponse<ContentReviewResponse> v2Past = page(d.documentId(), 1, 1, v2);
        assertThat(v2Past.items()).isEmpty();
        assertThat(v2Past.totalElements()).isEqualTo("1");
    }

    // ---- C. 파생값 -------------------------------------------------------------------------------------

    /**
     * 제안 수 0·1·3, mock·외부 제공자 이름의 {@code simulated}, current 이동 시 {@code isCurrentRevision}만 false, 상품·공방·작업
     * 근거 변경 시 {@code sourceChanged=true}와 원래 값 복구 시 false.
     */
    @Test void derivedValuesFollowTheCurrentPointerAndTheReviewedInputs() {
        var d = draft();
        long v1 = manual(d.documentId(), "첫 문장. 둘째 문장. 셋째 문장.");
        long none = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(1));
        long one = review(d.documentId(), v1, "baze", at(2), SuggestionDecision.PENDING);
        long three = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(3), SuggestionDecision.PENDING,
                SuggestionDecision.DEFERRED, SuggestionDecision.PENDING);

        List<ContentReviewResponse> before = page(d.documentId(), 0, 20, null).items();
        assertThat(before).extracting(ContentReviewResponse::contentReviewId).containsExactly(id(three), id(one), id(none));
        assertThat(before).extracting(ContentReviewResponse::suggestionCount).containsExactly(3, 1, 0);
        assertThat(before).extracting(ContentReviewResponse::simulated).as("합성한 외부 제공자 작업은 false")
                .containsExactly(true, false, true);
        assertThat(before).extracting(ContentReviewResponse::isCurrentRevision).containsOnly(true);
        assertThat(before).extracting(ContentReviewResponse::sourceChanged).containsOnly(false);

        long version = jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ?", Long.class,
                d.documentId());
        descriptions.saveRevision(1L, d.documentId(), new RevisionCreateCommand(version, TITLE, "직접 고친 문장."));
        List<ContentReviewResponse> moved = page(d.documentId(), 0, 20, null).items();
        assertThat(moved).extracting(ContentReviewResponse::isCurrentRevision).containsOnly(false);
        assertThat(moved).extracting(ContentReviewResponse::sourceChanged).as("본문 변경은 근거 변경이 아님").containsOnly(false);
        assertThat(moved).extracting(ContentReviewResponse::suggestionCount).containsExactly(3, 1, 0);

        assertSourceChanged(d, "UPDATE product SET material = '청동' WHERE product_id = ?", d.productId(), true);
        assertSourceChanged(d, "UPDATE product SET material = '놋쇠' WHERE product_id = ?", d.productId(), false);
        assertSourceChanged(d, "UPDATE creator_profile SET workshop_name = '새 공방' WHERE creator_profile_id = ?", 1L, true);
        assertSourceChanged(d, "UPDATE creator_profile SET workshop_name = '놋 공방' WHERE creator_profile_id = ?", 1L, false);
        assertSourceChanged(d, "UPDATE work_project SET context = '혼수용' WHERE work_project_id = ?", d.workId(), true);
        assertSourceChanged(d, "UPDATE work_project SET context = '선물용' WHERE work_project_id = ?", d.workId(), false);
        // 해시에 들어가지 않는 관리 값(version·단계)만 바뀌면 근거 변경이 아니다.
        assertSourceChanged(d, "UPDATE work_project SET version = version + 3, step = 1 WHERE work_project_id = ?", d.workId(), false);
    }

    // ---- D. 상세 ---------------------------------------------------------------------------------------

    /**
     * 상세: 과거 AI 초안 원문의 검토는 제안 세 결정과 함께 읽히고, 검토의 sourceChanged(검토 스냅샷 기준)와 원문의 sourceChanged
     * (생성 스냅샷 기준)가 서로 다르게 나온다. 반영 버전 원문은 sourceChanged가 null이고 제안이 없으면 빈 배열이다. 작업의 상품이
     * 바뀌어도 과거 검토를 그대로 읽는다.
     */
    @Test void detailCombinesTheReviewItsSourceVersionAndSuggestions() {
        var d = draft();
        long generation = generationJob(d);
        long v1 = insertAi(d.documentId(), generation);
        jdbc.update("UPDATE product SET material = '청동' WHERE product_id = ?", d.productId());
        long onAi = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(1), SuggestionDecision.PENDING,
                SuggestionDecision.PENDING, SuggestionDecision.PENDING);
        long v2 = applied(d.documentId(), "고친 문장.");
        List<Long> suggestionIds = jdbc.queryForList("SELECT content_review_suggestion_id FROM content_review_suggestion "
                + "WHERE content_review_id = ? ORDER BY sequence_no", Long.class, onAi);
        decide(suggestionIds.get(1), SuggestionDecision.DEFERRED, null);
        decide(suggestionIds.get(2), SuggestionDecision.APPLIED, v2);
        long onApplied = review(d.documentId(), v2, AiJob.MOCK_PROVIDER, at(2));

        ReviewDetailResponse detail = service.reviewDetail(1L, onAi);
        assertThat(detail.review().contentRevisionId()).isEqualTo(id(v1));
        assertThat(detail.review().isCurrentRevision()).as("과거 원문").isFalse();
        assertThat(detail.review().sourceChanged()).as("검토는 청동 기준, 지금도 청동").isFalse();
        assertThat(detail.review().suggestionCount()).isEqualTo(3);
        assertThat(detail.sourceRevision().sourceType()).isEqualTo("AI_GENERATED");
        assertThat(detail.sourceRevision().aiJobId()).as("원문 생성 작업").isEqualTo(id(generation));
        assertThat(detail.sourceRevision().sourceChanged()).as("초안은 놋쇠 기준, 지금은 청동").isTrue();
        assertThat(detail.sourceRevision().isCurrent()).isFalse();
        assertThat(detail.suggestions()).extracting(ContentReviewSuggestionResponse::sequenceNo).containsExactly(1, 2, 3);
        assertThat(detail.suggestions()).extracting(ContentReviewSuggestionResponse::decision)
                .containsExactly("PENDING", "DEFERRED", "APPLIED");
        assertThat(detail.suggestions()).extracting(ContentReviewSuggestionResponse::contentReviewId).containsOnly(id(onAi));
        assertThat(detail.suggestions().get(2).appliedRevisionId()).isEqualTo(id(v2));

        ReviewDetailResponse appliedDetail = service.reviewDetail(1L, onApplied);
        assertThat(appliedDetail.sourceRevision().sourceType()).isEqualTo("REVIEW_APPLIED");
        assertThat(appliedDetail.sourceRevision().sourceChanged()).isNull();
        assertThat(appliedDetail.sourceRevision().aiJobId()).isNull();
        assertThat(appliedDetail.sourceRevision().isCurrent()).isTrue();
        assertThat(appliedDetail.review().isCurrentRevision()).isTrue();
        assertThat(appliedDetail.suggestions()).isEmpty();

        long otherProduct = new ReviewMysqlFixtures(jdbc).document().productId();
        jdbc.update("UPDATE work_project SET product_id = ? WHERE work_project_id = ?", otherProduct, d.workId());
        assertThat(service.reviewDetail(1L, onAi)).as("작업 상품이 바뀐 문서의 과거 검토").isEqualTo(detail);
        assertThat(ids(page(d.documentId(), 0, 20, null))).containsExactly(id(onApplied), id(onAi));
    }

    // ---- E. SQL 수·트랜잭션 ------------------------------------------------------------------------------

    /**
     * 실제 SQL: 검토 2건과 6건의 이력 페이지가 같은 수의 문장을 실행하고(검토마다 늘지 않음), 작업·제안 수·상품은 한 번씩만
     * 읽는다. 빈 페이지는 작업·원문 일괄·제안·입력을 읽지 않는다. 상세는 제안 수 count를 실행하지 않고 제안 수와 무관하게 같다.
     */
    @Test void queriesStayConstantAsTheNumberOfReviewsGrows() {
        var small = draft();
        long s1 = manual(small.documentId(), "첫 문장.");
        review(small.documentId(), s1, AiJob.MOCK_PROVIDER, at(1));
        review(small.documentId(), s1, AiJob.MOCK_PROVIDER, at(2), SuggestionDecision.PENDING);
        var large = draft();
        long l1 = manual(large.documentId(), "첫 문장.");
        long l2 = applied(large.documentId(), "둘째 문장.");
        long l3 = manual(large.documentId(), "셋째 문장.");
        long[] sources = {l1, l2, l3};
        for (int i = 0; i < 6; i++) {
            review(large.documentId(), sources[i % 3], i % 2 == 0 ? AiJob.MOCK_PROVIDER : "baze", at(10 + i),
                    SuggestionDecision.PENDING, SuggestionDecision.PENDING);
        }
        var none = draft();

        List<String> smallSql = recorded(() -> page(small.documentId(), 0, 20, null));
        List<String> largeSql = recorded(() -> page(large.documentId(), 0, 20, null));
        assertThat(largeSql).as("검토 수에 비례하지 않음").hasSameSizeAs(smallSql);
        assertThat(count(largeSql, "from ai_job")).as("작업 일괄 조회 한 번").isEqualTo(1);
        assertThat(count(largeSql, "content_review_suggestion")).as("제안 수 집계 한 번").isEqualTo(1);
        assertThat(count(largeSql, "from product")).as("현재 입력의 상품 한 번").isEqualTo(1);
        assertThat(count(largeSql, "from creator_profile")).isEqualTo(1);

        List<String> emptySql = recorded(() -> page(none.documentId(), 0, 20, null));
        for (String table : new String[] {"from ai_job", "content_review_suggestion", "from product", "from creator_profile",
                "from work_project"}) {
            assertThat(count(emptySql, table)).as("빈 페이지에서 " + table).isZero();
        }

        long withThree = review(small.documentId(), s1, AiJob.MOCK_PROVIDER, at(30), SuggestionDecision.PENDING,
                SuggestionDecision.PENDING, SuggestionDecision.PENDING);
        long withNone = review(small.documentId(), s1, AiJob.MOCK_PROVIDER, at(31));
        List<String> detailSql = recorded(() -> service.reviewDetail(1L, withThree));
        assertThat(detailSql).hasSameSizeAs(recorded(() -> service.reviewDetail(1L, withNone)));
        assertThat(detailSql.stream().filter(sql -> sql.contains("content_review_suggestion") && sql.contains("count(")))
                .as("이미 읽은 제안 목록 크기를 쓴다").isEmpty();
        assertThat(count(detailSql, "from product")).isEqualTo(1);
    }

    /**
     * W2-2-4 추가 확인: 최대 size(100) 한 페이지를 검토 100건으로 꽉 채워도 검토 2건 페이지와 실행 SQL 수가 같다(검토마다 작업·
     * 원문·제안 수를 따로 읽지 않음). 원문 버전 3개·mock/외부 이름 작업·제안 0~2개를 섞어 일괄 조회 경로를 모두 지나게 한다.
     */
    @Test void aFullMaxSizePageRunsTheSameNumberOfStatements() {
        var small = draft();
        long s1 = manual(small.documentId(), "첫 문장.");
        review(small.documentId(), s1, AiJob.MOCK_PROVIDER, at(1));
        review(small.documentId(), s1, "baze", at(2), SuggestionDecision.PENDING);
        var full = draft();
        long[] sources = {manual(full.documentId(), "첫 문장."), applied(full.documentId(), "둘째 문장."),
                manual(full.documentId(), "셋째 문장.")};
        SuggestionDecision[][] suggestionSets = {{}, {SuggestionDecision.PENDING},
                {SuggestionDecision.PENDING, SuggestionDecision.DEFERRED}};
        for (int i = 0; i < ReviewListQuery.MAX_SIZE; i++) {
            review(full.documentId(), sources[i % 3], i % 2 == 0 ? AiJob.MOCK_PROVIDER : "baze", at(100 + i),
                    suggestionSets[i % 3]);
        }

        List<String> smallSql = recorded(() -> page(small.documentId(), 0, ReviewListQuery.MAX_SIZE, null));
        AtomicReference<PageResponse<ContentReviewResponse>> fullPage = new AtomicReference<>();
        List<String> fullSql = recorded(() -> fullPage.set(page(full.documentId(), 0, ReviewListQuery.MAX_SIZE, null)));
        assertThat(fullPage.get().items()).hasSize(ReviewListQuery.MAX_SIZE);
        assertThat(fullPage.get().totalElements()).isEqualTo("100");
        assertThat(fullPage.get().hasNext()).isFalse();
        assertThat(fullPage.get().items()).extracting(ContentReviewResponse::suggestionCount).contains(0, 1, 2);
        // 합계 count 문장은 Spring Data 페이지 규칙상 첫 페이지가 다 차지 않으면(2/100) 생략되고 다 차면(100/100) 한 번 실행된다.
        // 검토 수에 비례하는 문장이 아니므로 그 한 문장을 따로 확인하고, 나머지 문장 수를 비교한다.
        assertThat(countQueries(smallSql)).as("덜 찬 첫 페이지는 합계를 내용 수로 안다").isZero();
        assertThat(countQueries(fullSql)).as("꽉 찬 페이지의 합계 count 한 번").isEqualTo(1);
        assertThat(fullSql).as("검토 100건 페이지 = 2건 페이지 + 합계 count 한 문장").hasSize(smallSql.size() + 1);
        assertThat(fullSql.stream().filter(sql -> !isCountQuery(sql)).toList()).hasSameSizeAs(smallSql);
        assertThat(count(fullSql, "from ai_job")).as("작업 일괄 조회 한 번").isEqualTo(1);
        assertThat(count(fullSql, "content_review_suggestion")).as("제안 수 집계 한 번").isEqualTo(1);
        assertThat(count(fullSql, "from product")).isEqualTo(1);
    }

    /**
     * 한 읽기 전용 스냅샷: 서비스가 첫 읽기를 한 뒤 다른 스레드가 소재 변경·새 현재 글을 커밋해도 그 호출의 응답은 첫 읽기 시점의
     * 상태(현재 글 그대로·근거 변경 없음)다. 다음 호출에서 바뀐 값이 보인다. 서비스 트랜잭션은 읽기 전용이다. 끼워 넣는 시점은
     * 제안 테이블 조회 직전으로, 문서·검토·원문·작업을 읽은 뒤이고 현재 입력(프로필·상품·작업)을 읽기 전이다.
     */
    @Test void eachCallReadsOneReadOnlySnapshot() {
        var d = draft();
        long v1 = manual(d.documentId(), "첫 문장.");
        long r1 = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(1));
        List<Boolean> readOnly = new ArrayList<>();
        RecordingStatementInspector.beforeFirst(sql -> sql.contains("from content_review_suggestion"), () -> {
            readOnly.add(TransactionSynchronizationManager.isActualTransactionActive()
                    && TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            commitElsewhere(() -> {
                jdbc.update("UPDATE product SET material = '청동' WHERE product_id = ?", d.productId());
                saveText(d.documentId(), "다른 스레드가 고친 문장.");
            });
        });
        ContentReviewResponse during = page(d.documentId(), 0, 20, null).items().getFirst();
        assertThat(readOnly).containsExactly(true);
        assertThat(during.isCurrentRevision()).as("첫 읽기 시점의 current").isTrue();
        assertThat(during.sourceChanged()).as("첫 읽기 시점의 입력").isFalse();
        ContentReviewResponse after = page(d.documentId(), 0, 20, null).items().getFirst();
        assertThat(after.contentReviewId()).isEqualTo(id(r1));
        assertThat(after.isCurrentRevision()).isFalse();
        assertThat(after.sourceChanged()).isTrue();

        long v2 = jdbc.queryForObject("SELECT current_revision_id FROM content_document WHERE content_document_id = ?",
                Long.class, d.documentId());
        long r2 = review(d.documentId(), v2, AiJob.MOCK_PROVIDER, at(2));
        RecordingStatementInspector.beforeFirst(sql -> sql.contains("from content_review_suggestion"), () -> commitElsewhere(() -> {
            jdbc.update("UPDATE creator_profile SET workshop_name = '새 공방' WHERE creator_profile_id = 1");
            saveText(d.documentId(), "또 고친 문장.");
        }));
        ReviewDetailResponse detail = service.reviewDetail(1L, r2);
        assertThat(detail.review().isCurrentRevision()).isTrue();
        assertThat(detail.review().sourceChanged()).isFalse();
        assertThat(detail.sourceRevision().isCurrent()).isTrue();
        ReviewDetailResponse later = service.reviewDetail(1L, r2);
        assertThat(later.review().isCurrentRevision()).isFalse();
        assertThat(later.review().sourceChanged()).isTrue();
        assertThat(later.sourceRevision().isCurrent()).isFalse();
    }

    // ---- F. 데이터 불일치·불변 ---------------------------------------------------------------------------

    /**
     * 조회는 아무 행도 바꾸지 않는다. 작업 목적·상태·스냅샷(목적·출처 값·대상 문서)·작업 상품이 검토와 맞지 않으면 이력과 상세
     * 모두 500(IllegalStateException)이며 그 검토를 빼고 성공으로 답하지 않는다. 오류 문구에 원문·작가 값이 없다.
     */
    @Test void readsChangeNothingAndInconsistentDataIsAServerError() {
        var d = draft();
        long v1 = manual(d.documentId(), "첫 문장.");
        long r1 = review(d.documentId(), v1, AiJob.MOCK_PROVIDER, at(1), SuggestionDecision.PENDING);
        long job = jdbc.queryForObject("SELECT ai_job_id FROM content_review WHERE content_review_id = ?", Long.class, r1);
        // 손상 사례에 쓸 다른 문서·상품은 비교 기준을 잡기 전에 만든다.
        long otherDocument = draft().documentId();
        long otherProduct = new ReviewMysqlFixtures(jdbc).document().productId();
        String before = rows();
        page(d.documentId(), 0, 20, null);
        page(d.documentId(), 0, 20, v1);
        service.reviewDetail(1L, r1);
        assertThat(rows()).as("조회 전후 모든 행 동일").isEqualTo(before);

        assertBroken(d, r1, "UPDATE ai_job SET purpose = 'PRODUCT_DESCRIPTION' WHERE ai_job_id = ?", job);
        assertBroken(d, r1, "UPDATE ai_job SET status = 'RUNNING', finished_at = NULL WHERE ai_job_id = ?", job);
        assertBroken(d, r1, "UPDATE ai_job SET input_snapshot = JSON_SET(input_snapshot, '$.purpose', 'PRODUCT_DESCRIPTION') "
                + "WHERE ai_job_id = ?", job);
        assertBroken(d, r1, "UPDATE ai_job SET input_snapshot = JSON_SET(input_snapshot, "
                + "'$.sources.product.values.material', '청동') WHERE ai_job_id = ?", job);
        assertBroken(d, r1, "UPDATE ai_job SET input_snapshot = JSON_SET(input_snapshot, '$.target.contentDocumentId', '"
                + otherDocument + "') WHERE ai_job_id = ?", job);
        assertBroken(d, r1, "UPDATE ai_job SET product_id = " + otherProduct + " WHERE ai_job_id = ?", job);
        assertThat(rows()).as("각 손상 뒤 원래 값으로 되돌렸다").isEqualTo(before);

        long generation = generationJob(d);
        long wrongJob = new ReviewMysqlFixtures(jdbc).review(v1, generation, ReviewMysqlFixtures.STAMP);
        assertThatIllegalStateException().isThrownBy(() -> service.reviewDetail(1L, wrongJob)).withMessageContaining("not a content review job");
        assertThatIllegalStateException().isThrownBy(() -> page(d.documentId(), 0, 20, null));
    }

    // ---- W2-3-1 입력 스냅샷 ---------------------------------------------------------------------------

    /** 저장 원문의 세 가지 유형을 읽고 W1 생성 스냅샷의 출처·해시와 직접 비교한다. */
    @Test void capturesStoredRevisionTypesAndSharesSourcesAndHashWithW1() {
        var d = draft();
        String title = "  보관된 제목 🪴 ";
        String body = "  첫 문장 \"원문\"\r\n\n다음 줄 \\ 🪴  ";
        long manual = insertCurrent(d.documentId(), (document, next) ->
                ContentRevision.manualEdit(document, next, title, body, T0));
        long generation = generationJob(d);
        long generated = insertCurrent(d.documentId(), (document, next) ->
                ContentRevision.aiGenerated(document, next, title, body + "\t초안 ", generation, T0));
        long applied = insertCurrent(d.documentId(), (document, next) ->
                ContentRevision.reviewApplied(document, next, title, body + "\n반영 ", T0));
        var w1 = ProductDescriptionSnapshot.parse(jobs.findById(generation).orElseThrow().getInputSnapshot());

        var original = capture(d.documentId(), manual);
        var ai = capture(d.documentId(), generated);
        var edited = capture(d.documentId(), applied);
        assertThat(List.of(original.text(), ai.text(), edited.text())).containsExactly(
                new ContentReviewSnapshot.Text(manual, 1, RevisionSourceType.MANUAL_EDIT, title, body),
                new ContentReviewSnapshot.Text(generated, 2, RevisionSourceType.AI_GENERATED, title, body + "\t초안 "),
                new ContentReviewSnapshot.Text(applied, 3, RevisionSourceType.REVIEW_APPLIED, title, body + "\n반영 "));
        for (var snapshot : List.of(original, ai, edited)) {
            assertThat(snapshot.inputs()).isEqualTo(w1.inputs());
            assertThat(snapshot.inputHash()).isEqualTo(w1.inputHash());
            assertThat(ContentReviewSnapshot.parse(snapshot.canonicalJson())).isEqualTo(snapshot);
        }
        assertThat(edited.target()).isEqualTo(new ContentReviewSnapshot.Target(
                d.documentId(), d.workId(), d.productId(), w1.target().expectedDocumentVersion() + 2, applied));
    }

    /** 이름이나 확정 브랜드 문서가 없으면 null을 보존하고 저장 출처가 바뀌면 해시를 갱신한다. */
    @Test void capturesNullableStoredSourcesAndLatestConfirmedBrand() {
        var d = draft();
        jdbc.update("UPDATE product SET name = NULL WHERE product_id = ?", d.productId());
        long revision = manual(d.documentId(), "검토할 글.");
        var initial = capture(d.documentId(), revision);
        assertThat(initial.inputs().product().values()).containsEntry("name", null).containsEntry("sizeDescription", null);
        assertThat(initial.inputs().creatorProfile().values()).containsEntry("region", null);
        assertThat(initial.inputs().brandDocument()).isNull();
        assertThat(initial.canonicalJson()).contains("\"brandDocument\":null", "\"name\":null");

        jdbc.update("UPDATE product SET material = '청동' WHERE product_id = ?", d.productId());
        var changed = capture(d.documentId(), revision);
        assertThat(changed.text()).isEqualTo(initial.text());
        assertThat(changed.inputs().product().values()).containsEntry("material", "청동");
        assertThat(changed.inputHash()).isNotEqualTo(initial.inputHash());

        tx.executeWithoutResult(status ->
                recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서", "이전 브랜드 본문", "result-v1", T0));
        String brandBody = "새 브랜드 문서 🪴\n둘째 줄";
        long brandId = tx.execute(status ->
                recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서", brandBody, "result-v1", at(1)).revisionId());
        var branded = capture(d.documentId(), revision);
        assertThat(branded.inputs().brandDocument().resultId()).isEqualTo(brandId);
        assertThat(branded.inputs().brandDocument().version()).isEqualTo(2);
        assertThat(branded.inputs().brandDocument().body()).isEqualTo(brandBody);
        assertThat(branded.inputHash()).isNotEqualTo(changed.inputHash());
    }

    /** writing 조회는 다른 문서의 원문을 404로 알리고, 팩터리도 잘못 넘긴 엔티티의 조합을 거절한다. */
    @Test void rejectsRevisionsFromAnotherDocumentBeforeCapturingSources() {
        var d = draft();
        var other = draft();
        long revision = manual(other.documentId(), "다른 문서의 원문.");
        assertNotFound(() -> capture(d.documentId(), revision));

        tx.executeWithoutResult(status -> {
            var document = writing.requireDocument(1L, d.documentId());
            var foreign = writing.requireRevision(writing.requireDocument(1L, other.documentId()), revision);
            var inputs = writing.currentInputs(document);
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> ContentReviewSnapshot.of(document, foreign, inputs))
                    .withMessageContaining("another document");
        });
    }

    // ---- 자료 준비 -------------------------------------------------------------------------------------

    /** writing의 좁은 계약으로 실제 저장값을 읽어 검토 스냅샷을 구성한다. */
    private ContentReviewSnapshot capture(long documentId, long revisionId) {
        return tx.execute(status -> {
            var document = writing.requireDocument(1L, documentId);
            var revision = writing.requireRevision(document, revisionId);
            return ContentReviewSnapshot.of(document, revision, writing.currentInputs(document));
        });
    }

    /** W2-1 fixture로 상품·작업·빈 소개글을 만들고 입력 스냅샷이 읽는 프로필·작업 값을 채운다. */
    private ReviewMysqlFixtures.Document draft() {
        jdbc.update("UPDATE creator_profile SET workshop_name = '놋 공방', creator_name = '김유기', work_field = '유기', "
                + "activity_years = 30 WHERE creator_profile_id = 1");
        var document = new ReviewMysqlFixtures(jdbc).document();
        jdbc.update("UPDATE work_project SET context = '선물용', concept = '단정함', step = 3 WHERE work_project_id = ?",
                document.workId());
        return document;
    }

    private long manual(long documentId, String body) {
        return insertCurrent(documentId, (document, next) -> ContentRevision.manualEdit(document, next, TITLE, body, T0));
    }

    private long applied(long documentId, String body) {
        return insertCurrent(documentId, (document, next) -> ContentRevision.reviewApplied(document, next, TITLE, body, T0));
    }

    /** 지금 입력 스냅샷의 상품 소개글 생성 작업과 그 AI 초안(현재 글)을 만든다. */
    private long generated(ReviewMysqlFixtures.Document d) {
        return insertAi(d.documentId(), generationJob(d));
    }

    private long insertAi(long documentId, long jobId) {
        return insertCurrent(documentId, (document, next) -> ContentRevision.aiGenerated(document, next, TITLE, "초안 문장.",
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
     * 원문 {@code sourceId}를 지금 입력으로 검토한 성공 작업과 그 검토·제안(PENDING으로 만든 뒤 결정 적용)을 한 트랜잭션에 저장한다.
     * {@code provider}가 mock이 아니면 외부 제공자 이름을 쓴 합성 작업이다(실행·호출 없음).
     */
    private long review(long documentId, long sourceId, String provider, Instant at, SuggestionDecision... decisions) {
        Long id = tx.execute(status -> {
            ContentDocument document = writing.requireDocument(1L, documentId);
            ContentRevision source = writing.requireRevision(document, sourceId);
            String snapshot = ContentReviewSnapshot.of(document, source, writing.currentInputs(document)).canonicalJson();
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
            for (int i = 0; i < decisions.length; i++) {
                ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(review, i + 1, "문장" + i, "이유",
                        "고친 문장" + i, i * 4, i * 4 + 3, at);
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

    /** 다른 스레드에서 실행해 끝날 때까지 기다린다(그 안의 쓰기는 각자 커밋된다). 실패하면 그 오류를 다시 던진다. */
    private static void commitElsewhere(Runnable writes) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                writes.run();
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        thread.start();
        try {
            thread.join(30_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        if (thread.isAlive()) throw new IllegalStateException("concurrent writer did not finish");
        if (failure.get() != null) throw new IllegalStateException(failure.get());
    }

    /** W1 EP-WR-08으로 새 현재 글을 저장한다(지금 문서 version으로). */
    private void saveText(long documentId, String body) {
        long version = jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ?", Long.class,
                documentId);
        descriptions.saveRevision(1L, documentId, new RevisionCreateCommand(version, TITLE, body));
    }

    /** 근거 값 하나를 바꾼 뒤 이 문서의 모든 검토 sourceChanged가 기대값인지 본다. */
    private void assertSourceChanged(ReviewMysqlFixtures.Document d, String sql, long id, boolean expected) {
        jdbc.update(sql, id);
        assertThat(page(d.documentId(), 0, 20, null).items()).extracting(ContentReviewResponse::sourceChanged)
                .as(sql).containsOnly(expected);
    }

    /** 손상 SQL을 적용해 이력·상세가 500인지 확인하고 작업 행을 원래 값으로 되돌린다. */
    private void assertBroken(ReviewMysqlFixtures.Document d, long reviewId, String corruption, long jobId) {
        Map<String, Object> original = jdbc.queryForMap("SELECT purpose, status, finished_at, product_id, "
                + "CAST(input_snapshot AS CHAR) AS snapshot FROM ai_job WHERE ai_job_id = ?", jobId);
        jdbc.update(corruption, jobId);
        assertThatIllegalStateException().as(corruption).isThrownBy(() -> page(d.documentId(), 0, 20, null))
                .withMessageNotContaining("첫 문장").withMessageNotContaining("놋 공방");
        assertThatIllegalStateException().as(corruption).isThrownBy(() -> service.reviewDetail(1L, reviewId))
                .withMessageNotContaining("첫 문장").withMessageNotContaining("놋 공방");
        jdbc.update("UPDATE ai_job SET purpose = ?, status = ?, finished_at = ?, product_id = ?, input_snapshot = ? "
                        + "WHERE ai_job_id = ?", original.get("purpose"), original.get("status"), original.get("finished_at"),
                original.get("product_id"), original.get("snapshot"), jobId);
    }

    private PageResponse<ContentReviewResponse> page(long documentId, int page, int size, Long revisionId) {
        return service.reviewPage(1L, documentId, new ReviewListQuery(page, size, revisionId));
    }

    /** 이 스레드에서 Hibernate가 실행한 SQL만 기록한다. */
    private static List<String> recorded(Runnable call) {
        RecordingStatementInspector.start();
        try {
            call.run();
        } catch (RuntimeException e) {
            RecordingStatementInspector.stop();
            throw e;
        }
        return RecordingStatementInspector.stop();
    }

    /** 검토 이력의 합계 count 문장인지(검토 테이블의 count). 제안 수 집계(content_review_suggestion)와 구분한다. */
    private static boolean isCountQuery(String sql) {
        return sql.startsWith("select count(") && sql.contains("from content_review cr");
    }

    /** 기록된 문장 가운데 검토 이력 합계 count 문장 수. */
    private static long countQueries(List<String> statements) {
        return statements.stream().filter(ContentReviewQueryServiceMysqlTest::isCountQuery).count();
    }

    private static long count(List<String> statements, String fragment) {
        return statements.stream().filter(sql -> sql.contains(fragment)).count();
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

    private static void assertNotFound(Runnable call) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        assertThat(((ApiException) thrown).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    private static List<String> ids(PageResponse<ContentReviewResponse> page) {
        return page.items().stream().map(ContentReviewResponse::contentReviewId).toList();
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
