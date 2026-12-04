package com.axcoaching.backend.coaching.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.dto.ContentReviewSuggestionResponse;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.service.ContentReviewSnapshot;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionInputReader;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-4-2(API B14.3 EP-RV-04, B14.4, B14.7): 제안 보류·미결정 복원을 서블릿 → {@link ContentReviewController} →
 * {@code ContentReviewDecisionService} → 저장소 → 격리 MySQL({@code ax_coaching_isolated_test})까지 실제로 거쳐 확인한다.
 *
 * <p>자료는 W2-2-4 {@code ContentReviewApiMysqlTest}와 같은 방식이다: 원문 버전은 운영 Entity 팩터리로 문서 쓰기 잠금 아래
 * 저장해 현재 글로 옮기고, 검토 작업은 지금 입력의 {@link ContentReviewSnapshot}을 담아 {@code AiJob.accept → start → succeed}로
 * 성공시킨 DB 행일 뿐이다(제공자 실행 없음, 실제 외부 AI 호출 0회; 접수 API EP-RV-01도 쓰지 않는다). Spring 문맥은 같은
 * 캐시 문맥을 재사용한다(추가 속성·빈 없음 → DB 연결 풀이 늘지 않음). EP-RV-05와의 경합은 W2-4-6 범위다.
 *
 * <p>동시성 검증은 <b>실제 상태 전이가 겹치는</b> 요청(같은 {@code expectedVersion}으로 서로 다른 상태 변경이 아니라 같은 변경을
 * 동시에 시도)으로 한다: 정확히 하나만 변경에 성공하고 나머지는 잠금 뒤 최신 version을 읽어 409가 되어야 한다. 정상 no-op 두 번은
 * 결함이 아니므로 경쟁 검증에 쓰지 않는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewDecisionApiMysqlTest extends ReviewMysqlTestSupport {
    private static final Instant T0 = Instant.parse("2026-12-04T01:00:00.123456Z");
    private static final String TITLE = "유기 그릇";
    private static final String BODY = "첫 문장. 두 번째 문장. 세 번째 문장.";
    /** B14.4 ContentReviewSuggestion 필드(순서 포함). */
    private static final List<String> SUGGESTION_FIELDS = List.of("contentReviewSuggestionId", "contentReviewId",
            "sequenceNo", "originalText", "replacementText", "reason", "startOffset", "endOffset", "decision",
            "appliedRevisionId", "decidedAt", "version", "createdAt", "updatedAt");
    private static final String FORCED_FAILURE = "chk_w242_forced_failure";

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

    /** 검토 하나와 그 제안 세 개의 ID다(제안 위치는 BODY의 세 문장). */
    private record Reviewed(ReviewMysqlFixtures.Document draft, long sourceRevisionId, long reviewId, long jobId,
                            List<Long> suggestionIds) {
        long first() { return suggestionIds.get(0); }
    }

    // ---- A. 전이·응답·커밋 값 -------------------------------------------------------------------------

    /**
     * PENDING → DEFERRED → PENDING → DEFERRED를 HTTP로 거치며 매번 version이 정확히 1 오르고, 보류는 서버 시각의 결정 시각을,
     * 복원은 null을 저장한다. 응답은 DB에 커밋된 행을 Hibernate로 다시 읽은 값과 같고 필드 형태는 B14.4 그대로다. 대상 제안 밖의
     * 모든 행(문서·버전·포인터·검토·작업·다른 제안)은 변하지 않는다.
     */
    @Test void defersAndRestoresOverHttpAndMatchesTheCommittedRow() throws Exception {
        Reviewed r = reviewed();
        String before = rowsExcept(r.first());
        assertThat(row(r.first())).containsEntry("version", 0L).containsEntry("decision", "PENDING");

        Instant start = Instant.now().truncatedTo(ChronoUnit.MICROS);
        JsonNode deferred = ok(r, r.first(), 0, "DEFERRED");
        Instant end = Instant.now();
        assertThat(new ArrayList<>(deferred.propertyNames())).isEqualTo(SUGGESTION_FIELDS);
        assertThat(deferred.get("decision").asString()).isEqualTo("DEFERRED");
        assertThat(deferred.get("version").asString()).isEqualTo("1");
        assertThat(deferred.get("appliedRevisionId").isNull()).isTrue();
        Instant decidedAt = Instant.parse(deferred.get("decidedAt").asString());
        assertThat(decidedAt).isBetween(start, end);
        assertThat(deferred.get("updatedAt").asString()).isEqualTo(deferred.get("decidedAt").asString());
        assertThat(deferred).isEqualTo(committed(r.first()));
        assertThat(row(r.first())).containsEntry("version", 1L).containsEntry("decision", "DEFERRED")
                .containsEntry("applied_revision_id", null);

        JsonNode restored = ok(r, r.first(), 1, "PENDING");
        assertThat(restored.get("decision").asString()).isEqualTo("PENDING");
        assertThat(restored.get("version").asString()).isEqualTo("2");
        assertThat(restored.get("decidedAt").isNull()).isTrue();
        assertThat(Instant.parse(restored.get("updatedAt").asString())).isAfterOrEqualTo(decidedAt);
        assertThat(restored).isEqualTo(committed(r.first()));
        assertThat(row(r.first())).containsEntry("version", 2L).containsEntry("decision", "PENDING")
                .containsEntry("decided_at", null);

        JsonNode again = ok(r, r.first(), 2, "DEFERRED");
        assertThat(again.get("version").asString()).isEqualTo("3");
        assertThat(again.get("decidedAt").isNull()).isFalse();
        assertThat(again).isEqualTo(committed(r.first()));

        assertThat(rowsExcept(r.first())).as("문서·버전·포인터·검토·작업·다른 제안 불변").isEqualTo(before);
    }

    /**
     * 맞는 version으로 같은 결정을 반복하면 200이지만 아무것도 쓰지 않는다: 응답 version·결정 시각·갱신 시각이 그대로이고 DB 행
     * 전체가 변하지 않는다(PENDING 상태의 PENDING 요청과 보류한 제안의 DEFERRED 요청 모두).
     */
    @Test void repeatingTheSameDecisionWritesNothing() throws Exception {
        Reviewed r = reviewed();
        long second = r.suggestionIds().get(1);
        Map<String, Object> pendingRow = row(second);
        JsonNode pending = ok(r, second, 0, "PENDING");
        assertThat(pending.get("version").asString()).isEqualTo("0");
        assertThat(pending.get("decidedAt").isNull()).isTrue();
        assertThat(row(second)).as("PENDING no-op").isEqualTo(pendingRow);

        JsonNode deferred = ok(r, r.first(), 0, "DEFERRED");
        Map<String, Object> deferredRow = row(r.first());
        JsonNode again = ok(r, r.first(), 1, "DEFERRED");
        assertThat(again).as("보류 no-op 응답은 처음 보류한 값 그대로").isEqualTo(deferred);
        assertThat(again.get("decidedAt").asString()).isEqualTo(deferred.get("decidedAt").asString());
        assertThat(again.get("updatedAt").asString()).isEqualTo(deferred.get("updatedAt").asString());
        assertThat(row(r.first())).as("DEFERRED no-op").isEqualTo(deferredRow);
    }

    // ---- B. 오류 판정 ---------------------------------------------------------------------------------

    /**
     * 오래된 version은 같은 결정이어도 409 VERSION_CONFLICT(details 세 값)이고, 반영된 제안은 version이 맞든 어긋나든 어떤 결정이든
     * 409 SUGGESTION_ALREADY_APPLIED(version 검사보다 먼저, 반영 버전·결정 시각 불변)다. 거절된 요청은 아무것도 바꾸지 않는다.
     */
    @Test void staleVersionAndAppliedSuggestionsAreRefusedWithoutChange() throws Exception {
        Reviewed r = reviewed();
        long second = r.suggestionIds().get(1);
        String othersBefore = rowsExcept(r.first(), second);
        ok(r, r.first(), 0, "DEFERRED");
        Map<String, Object> deferredRow = row(r.first());

        for (String decision : List.of("DEFERRED", "PENDING")) {
            error(decide(r, r.first(), 0, decision), 409, "VERSION_CONFLICT")
                    .andDetails("CONTENT_REVIEW_SUGGESTION", String.valueOf(r.first()), "1");
        }
        assertThat(row(r.first())).isEqualTo(deferredRow);

        applyDirectly(second, r.sourceRevisionId());
        Map<String, Object> appliedRow = row(second);
        for (long version : new long[] {1, 0, 7}) {
            for (String decision : List.of("DEFERRED", "PENDING")) {
                error(decide(r, second, version, decision), 409, "SUGGESTION_ALREADY_APPLIED");
            }
        }
        assertThat(row(second)).containsEntry("decision", "APPLIED").isEqualTo(appliedRow);
        assertThat(rowsExcept(r.first(), second)).as("두 제안 밖의 모든 행 불변").isEqualTo(othersBefore);
    }

    /**
     * 404: 없는 검토, 없는 제안, 다른 검토 소속의 제안, 문답 결과 문서(W1이 아님)의 검토. 본문 검증(400·422)은 소속 판정(404)보다
     * 먼저이고 경로 ID 형식 오류(400)가 가장 먼저다. 어떤 경우에도 DB는 변하지 않는다.
     */
    @Test void membershipFailuresAre404AndBodyErrorsComeFirst() throws Exception {
        Reviewed r = reviewed();
        Reviewed other = reviewed();
        long brand = tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서", "브랜드 본문",
                "result-v1", T0).revisionId());
        var fx = new ReviewMysqlFixtures(jdbc);
        long brandReview = fx.review(brand, fx.job(r.draft().productId(), "CONTENT_REVIEW"), ReviewMysqlFixtures.STAMP);
        long brandSuggestion = fx.suggestion(brandReview, 1, "PENDING", null);
        String before = rows();
        String valid = "{\"expectedVersion\":\"0\",\"decision\":\"DEFERRED\"}";
        long absent = ReviewMysqlFixtures.ABSENT_ID;

        error(patchRaw(r.reviewId(), absent, valid), 404, "RESOURCE_NOT_FOUND");
        error(patchRaw(absent, r.first(), valid), 404, "RESOURCE_NOT_FOUND");
        error(patchRaw(other.reviewId(), r.first(), valid), 404, "RESOURCE_NOT_FOUND");
        error(patchRaw(brandReview, brandSuggestion, valid), 404, "RESOURCE_NOT_FOUND");
        error(patchRaw(r.reviewId(), brandSuggestion, valid), 404, "RESOURCE_NOT_FOUND");
        // 본문 오류가 소속 404보다 먼저, 경로 오류(400)가 본문 오류(422)보다 먼저.
        error(patchRaw(absent, absent, "{\"expectedVersion\":\"0\"}"), 422, "EMPTY_PATCH");
        error(patchRaw(absent, absent, "{\"expectedVersion\":\"0\",\"decision\":\"APPLIED\"}"), 422, "VALIDATION_FAILED");
        error(patchRaw(absent, absent, "{\"expectedVersion\":\"x\",\"decision\":\"DEFERRED\"}"), 400, "INVALID_REQUEST");
        error(patch("/api/reviews/0/suggestions/" + r.first()).contentType(MediaType.APPLICATION_JSON)
                .content("{}"), 400, "INVALID_REQUEST");
        error(patch("/api/reviews/" + r.reviewId() + "/suggestions/01").contentType(MediaType.APPLICATION_JSON)
                .content(valid), 400, "INVALID_REQUEST");

        assertThat(rows()).isEqualTo(before);
    }

    /** 본문 검증 오류(생략·null·APPLIED·형식)는 DB에 닿기 전에 거절되어 제안이 그대로다. */
    @Test void invalidBodiesLeaveTheSuggestionUntouched() throws Exception {
        Reviewed r = reviewed();
        String before = rows();
        error(patchRaw(r.reviewId(), r.first(), "{\"expectedVersion\":\"0\"}"), 422, "EMPTY_PATCH");
        error(patchRaw(r.reviewId(), r.first(), "{\"expectedVersion\":\"0\",\"decision\":null}"), 422, "VALIDATION_FAILED");
        error(patchRaw(r.reviewId(), r.first(), "{\"expectedVersion\":\"0\",\"decision\":\"APPLIED\"}"), 422, "VALIDATION_FAILED");
        error(patchRaw(r.reviewId(), r.first(), "{\"decision\":\"DEFERRED\"}"), 422, "VALIDATION_FAILED");
        error(patchRaw(r.reviewId(), r.first(), "{\"expectedVersion\":\"0\",\"decision\":\"DEFERRED\",\"version\":\"0\"}"),
                400, "INVALID_REQUEST");
        assertThat(rows()).isEqualTo(before);
    }

    // ---- C. 오래된 검토·근거 변경·상품 변경 ------------------------------------------------------------

    /**
     * 보류·미결정 복원은 기록일 뿐이라 EP-RV-05의 반영 가능 조건을 요구하지 않는다. (가) 원문이 더는 현재 글이 아닌 검토, (나) 검토
     * 뒤 상품 정보가 바뀌어 근거가 달라진 검토, (다) 작업 상품이 문서 상품과 달라진 검토 모두 보류하고 되돌릴 수 있다. 각 상황은 먼저
     * EP-RV-03으로 확인하며 문서·현재 글·버전·작업 행은 변하지 않는다.
     */
    @Test void staleSourceChangedBasisAndChangedProductStillAllowDeferral() throws Exception {
        // (가) 원문이 현재 글이 아님
        Reviewed stale = reviewed();
        manual(stale.draft().documentId(), "나중에 직접 고친 본문.");
        JsonNode staleReview = reviewDetail(stale.reviewId()).get("review");
        assertThat(staleReview.get("isCurrentRevision").asBoolean()).isFalse();
        assertThat(staleReview.get("sourceChanged").asBoolean()).isFalse();
        assertDeferAndRestore(stale);

        // (나) 검토 뒤 근거 변경
        Reviewed changed = reviewed();
        jdbc.update("UPDATE product SET material = '은' WHERE product_id = ?", changed.draft().productId());
        JsonNode changedReview = reviewDetail(changed.reviewId()).get("review");
        assertThat(changedReview.get("isCurrentRevision").asBoolean()).isTrue();
        assertThat(changedReview.get("sourceChanged").asBoolean()).isTrue();
        assertDeferAndRestore(changed);

        // (다) 작업 상품이 문서 상품과 다름
        Reviewed moved = reviewed();
        long elsewhere = draft().productId();
        jdbc.update("UPDATE work_project SET product_id = ? WHERE work_project_id = ?", elsewhere, moved.draft().workId());
        assertThat(jdbc.queryForObject("SELECT w.product_id <> d.product_id FROM content_document d "
                + "JOIN work_project w ON w.work_project_id = d.work_project_id WHERE d.content_document_id = ?",
                Boolean.class, moved.draft().documentId())).isTrue();
        assertThat(reviewDetail(moved.reviewId()).get("suggestions")).hasSize(3);
        assertDeferAndRestore(moved);
    }

    /** 보류 → 복원을 거치고 대상 밖 행이 변하지 않음을 확인한다. */
    private void assertDeferAndRestore(Reviewed r) throws Exception {
        String before = rowsExcept(r.first());
        assertThat(ok(r, r.first(), 0, "DEFERRED").get("decision").asString()).isEqualTo("DEFERRED");
        assertThat(ok(r, r.first(), 1, "PENDING").get("decision").asString()).isEqualTo("PENDING");
        assertThat(rowsExcept(r.first())).isEqualTo(before);
    }

    // ---- D. 잠금 범위 ---------------------------------------------------------------------------------

    /**
     * 이 경로는 제안 행만 잠근다. 다른 트랜잭션이 문서·제작 작업·상품·작업 행(ai_job)·공통 AI 게이트(creator_profile)를 쓰기
     * 잠금으로 쥐고 있어도 요청이 기다리지 않고 200으로 끝난다(기다렸다면 잠금 대기 제한으로 503).
     */
    @Test void doesNotWaitForDocumentWorkProductJobOrGateLocks() throws Exception {
        Reviewed r = reviewed();
        ReviewMysqlFixtures.Document d = r.draft();
        LockAssertions.whileHeld(tx, () -> {
            jdbc.queryForList("SELECT content_document_id FROM content_document WHERE content_document_id = ? FOR UPDATE",
                    d.documentId());
            jdbc.queryForList("SELECT work_project_id FROM work_project WHERE work_project_id = ? FOR UPDATE", d.workId());
            jdbc.queryForList("SELECT product_id FROM product WHERE product_id = ? FOR UPDATE", d.productId());
            jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE ai_job_id = ? FOR UPDATE", r.jobId());
            jdbc.queryForList("SELECT creator_profile_id FROM creator_profile WHERE creator_profile_id = 1 FOR UPDATE");
        }, () -> {
            try {
                assertThat(ok(r, r.first(), 0, "DEFERRED").get("version").asString()).isEqualTo("1");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(row(r.first())).containsEntry("version", 1L);
    }

    // ---- E. 동시성 ------------------------------------------------------------------------------------

    /**
     * 같은 제안에 같은 {@code expectedVersion}으로 같은 상태 변경을 동시에 시도하는 4개 요청을 6번 반복한다(PENDING↔DEFERRED를
     * 번갈아). 매 라운드 정확히 하나만 200으로 변경에 성공해 version이 1 오르고, 나머지는 제안 잠금을 얻은 뒤 최신 version을 읽어
     * 409 VERSION_CONFLICT({@code currentVersion}=성공 뒤 값)가 된다. 변경이 중복 적용되면 version이 2 이상 오르거나 200이 둘
     * 이상 나온다. 다른 제안은 변하지 않는다.
     */
    @Test void competingTransitionsAreAppliedExactlyOnce() throws Exception {
        Reviewed r = reviewed();
        long other = r.suggestionIds().get(1);
        Map<String, Object> otherRow = row(other);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int round = 0; round < 6; round++) {
                String decision = round % 2 == 0 ? "DEFERRED" : "PENDING";
                long version = round;
                var ready = new CountDownLatch(4);
                var go = new CountDownLatch(1);
                List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        if (!go.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("start gate");
                        return authed(decide(r, r.first(), version, decision)).andReturn().getResponse();
                    }));
                }
                assertThat(ready.await(20, TimeUnit.SECONDS)).isTrue();
                go.countDown();
                int success = 0;
                int conflict = 0;
                for (Future<MockHttpServletResponse> future : futures) {
                    MockHttpServletResponse response = future.get(30, TimeUnit.SECONDS);
                    JsonNode body = mapper.readTree(response.getContentAsString());
                    if (response.getStatus() == 200) {
                        success++;
                        assertThat(body.at("/data/version").asString()).isEqualTo(String.valueOf(round + 1));
                        assertThat(body.at("/data/decision").asString()).isEqualTo(decision);
                    } else {
                        conflict++;
                        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(409);
                        assertThat(body.at("/error/code").asString()).isEqualTo("VERSION_CONFLICT");
                        assertThat(body.at("/error/details/currentVersion").asString()).isEqualTo(String.valueOf(round + 1));
                    }
                }
                assertThat(success).as("round %d: 변경에 성공한 요청", round).isEqualTo(1);
                assertThat(conflict).isEqualTo(3);
                assertThat(row(r.first())).containsEntry("version", (long) round + 1).containsEntry("decision", decision);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(row(other)).isEqualTo(otherRow);
    }

    /**
     * 제안 행을 다른 트랜잭션이 쥐고 있는 동안 요청이 잠금 앞에서 기다리게 한 뒤, 그 사이 커밋된 상태를 요청이 읽는지 본다. 잠금
     * 전에 읽은 값(version 0, PENDING)으로 판정하면 200으로 덮어쓰지만, 잠금 뒤 최신 행을 읽으면 (가) 다른 요청이 이미 보류했다면
     * 409 VERSION_CONFLICT(currentVersion 1), (나) 다른 경로가 이미 반영했다면 409 SUGGESTION_ALREADY_APPLIED다.
     */
    @Test void aWaitingRequestReadsTheStateCommittedWhileItWaited() throws Exception {
        Reviewed r = reviewed();
        long stamp = r.first();
        MockHttpServletResponse conflict = decideWhileHolding(r, stamp, 0, "DEFERRED", () -> jdbc.update(
                "UPDATE content_review_suggestion SET decision = 'DEFERRED', decided_at = ?, updated_at = ?, "
                        + "version = version + 1 WHERE content_review_suggestion_id = ?",
                ReviewMysqlFixtures.STAMP, ReviewMysqlFixtures.STAMP, stamp));
        assertThat(conflict.getStatus()).as(conflict.getContentAsString()).isEqualTo(409);
        JsonNode body = mapper.readTree(conflict.getContentAsString());
        assertThat(body.at("/error/code").asString()).isEqualTo("VERSION_CONFLICT");
        assertThat(body.at("/error/details/currentVersion").asString()).isEqualTo("1");
        assertThat(row(stamp)).containsEntry("version", 1L).containsEntry("decision", "DEFERRED");

        long applied = r.suggestionIds().get(1);
        MockHttpServletResponse already = decideWhileHolding(r, applied, 0, "DEFERRED", () -> jdbc.update(
                "UPDATE content_review_suggestion SET decision = 'APPLIED', applied_revision_id = ?, decided_at = ?, "
                        + "updated_at = ?, version = version + 1 WHERE content_review_suggestion_id = ?",
                r.sourceRevisionId(), ReviewMysqlFixtures.STAMP, ReviewMysqlFixtures.STAMP, applied));
        assertThat(already.getStatus()).as(already.getContentAsString()).isEqualTo(409);
        assertThat(mapper.readTree(already.getContentAsString()).at("/error/code").asString())
                .isEqualTo("SUGGESTION_ALREADY_APPLIED");
        assertThat(row(applied)).containsEntry("version", 1L).containsEntry("decision", "APPLIED");
    }

    // ---- F. 롤백 --------------------------------------------------------------------------------------

    /**
     * 변경 UPDATE가 DB에서 실패하면(version이 1 이상이 되지 못하게 하는 임시 CHECK 제약으로 만든다) 500 일반 오류이고 제안은
     * version·결정·시각 모두 그대로이며 제안 잠금도 풀린다: 제약을 지운 같은 요청이 바로 200 version 1로 성공한다. 제약은 격리
     * 스키마에만 만들고 항상 지운다(트리거는 {@code *_test} 계정에 SUPER 권한이 없어 만들 수 없다).
     */
    @Test void aFailedWriteRollsBackAndReleasesTheLock() throws Exception {
        Reviewed r = reviewed();
        String before = rows();
        dropForcedFailure();
        jdbc.execute("ALTER TABLE content_review_suggestion ADD CONSTRAINT " + FORCED_FAILURE + " CHECK (version < 1)");
        try {
            error(decide(r, r.first(), 0, "DEFERRED"), 500, "INTERNAL_ERROR");
            assertThat(rows()).as("부분 반영 없음").isEqualTo(before);
            assertThat(row(r.first())).containsEntry("version", 0L).containsEntry("decision", "PENDING")
                    .containsEntry("decided_at", null);
        } finally {
            dropForcedFailure();
        }
        JsonNode retried = ok(r, r.first(), 0, "DEFERRED");
        assertThat(retried.get("version").asString()).isEqualTo("1");
        assertThat(row(r.first())).containsEntry("version", 1L).containsEntry("decision", "DEFERRED");
    }

    /** 임시 CHECK 제약이 남아 있으면 지운다(없으면 아무것도 하지 않는다). 테스트가 중간에 끊겨도 다음 실행이 정리한다. */
    private void dropForcedFailure() {
        Integer present = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.table_constraints WHERE "
                + "table_schema = DATABASE() AND table_name = 'content_review_suggestion' AND constraint_name = ?",
                Integer.class, FORCED_FAILURE);
        if (present != null && present > 0) {
            jdbc.execute("ALTER TABLE content_review_suggestion DROP CHECK " + FORCED_FAILURE);
        }
    }

    // ---- 요청·검사 도우미 ------------------------------------------------------------------------------

    /** 제안 결정을 요청한다. */
    private MockHttpServletRequestBuilder decide(Reviewed r, long suggestionId, long version, String decision) {
        return patch("/api/reviews/" + r.reviewId() + "/suggestions/" + suggestionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + version + "\",\"decision\":\"" + decision + "\"}");
    }

    private org.springframework.test.web.servlet.RequestBuilder patchRaw(long reviewId, long suggestionId, String body) {
        return patch("/api/reviews/" + reviewId + "/suggestions/" + suggestionId).contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    /** 200 응답의 {@code data}(공통 envelope, replayed=false 확인). */
    private JsonNode ok(Reviewed r, long suggestionId, long version, String decision) throws Exception {
        var result = authed(decide(r, suggestionId, version, decision)).andReturn().getResponse();
        assertThat(result.getStatus()).as(result.getContentAsString()).isEqualTo(200);
        JsonNode body = mapper.readTree(result.getContentAsString());
        assertThat(body.at("/meta/replayed").asBoolean()).isFalse();
        assertThat(body.at("/meta/requestId").asString()).startsWith("req_");
        return body.get("data");
    }

    /** 공통 오류 envelope와 상태·코드를 확인하고 details 검사 도우미를 돌려준다. */
    private ErrorCheck error(org.springframework.test.web.servlet.RequestBuilder request, int status, String code)
            throws Exception {
        var response = authed(request).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        JsonNode body = mapper.readTree(response.getContentAsString());
        assertThat(body.at("/error/code").asString()).isEqualTo(code);
        assertThat(body.at("/error/message").isString()).isTrue();
        assertThat(body.at("/error/fieldErrors").isArray()).isTrue();
        assertThat(body.at("/meta/requestId").asString()).startsWith("req_");
        assertThat(body.has("data")).isFalse();
        return new ErrorCheck(body);
    }

    private record ErrorCheck(JsonNode body) {
        /** VERSION_CONFLICT details의 세 값. */
        void andDetails(String resourceType, String resourceId, String currentVersion) {
            assertThat(body.at("/error/details/resourceType").asString()).isEqualTo(resourceType);
            assertThat(body.at("/error/details/resourceId").asString()).isEqualTo(resourceId);
            assertThat(body.at("/error/details/currentVersion").asString()).isEqualTo(currentVersion);
        }
    }

    /**
     * 다른 트랜잭션이 제안 행 잠금을 쥔 채 요청을 시작하고, 요청이 그 잠금 문장 앞에서 기다리는 것을 확인한 뒤 {@code change}를
     * 같은 트랜잭션에서 실행하고 커밋해 요청을 풀어 준다. 요청의 응답을 돌려준다.
     */
    private MockHttpServletResponse decideWhileHolding(Reviewed r, long suggestionId, long version, String decision,
                                                       Runnable change) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try {
            Future<?> holder = pool.submit(() -> tx.executeWithoutResult(status -> {
                jdbc.queryForList("SELECT content_review_suggestion_id FROM content_review_suggestion "
                        + "WHERE content_review_suggestion_id = ? FOR UPDATE", suggestionId);
                locked.countDown();
                try {
                    if (!release.await(30, TimeUnit.SECONDS)) throw new IllegalStateException("release gate");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                change.run();
            }));
            assertThat(locked.await(15, TimeUnit.SECONDS)).isTrue();
            Future<MockHttpServletResponse> request = pool.submit(
                    () -> authed(decide(r, suggestionId, version, decision)).andReturn().getResponse());
            awaitWaitingForSuggestionLock(request);
            release.countDown();
            holder.get(15, TimeUnit.SECONDS);
            return request.get(30, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    /**
     * 요청 스레드의 잠금 조회({@code ... for update})가 제안 테이블에서 대기 중인지 시간 기준(최대 15초)으로 확인한다. 요청이
     * 먼저 끝났다면 잠금을 기다린 것이 아니므로 실패한다.
     */
    private void awaitWaitingForSuggestionLock(Future<MockHttpServletResponse> request) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            if (request.isDone()) {
                throw new AssertionError("request finished while the suggestion row was locked: "
                        + request.get().getContentAsString());
            }
            Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.processlist WHERE db = DATABASE() "
                    + "AND id <> CONNECTION_ID() AND command = 'Query' AND LOWER(info) LIKE '%content_review_suggestion%' "
                    + "AND LOWER(info) LIKE '%for update%'", Integer.class);
            if (waiting != null && waiting > 0) return;
            Thread.sleep(25);
        }
        throw new AssertionError("request never reached the suggestion lock within the limit");
    }

    /** EP-RV-03 상세({@code data}). */
    private JsonNode reviewDetail(long reviewId) throws Exception {
        var response = authed(get("/api/reviews/" + reviewId)).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return mapper.readTree(response.getContentAsString()).get("data");
    }

    /** DB에 커밋된 제안을 새 영속성 컨텍스트에서 읽어 응답 DTO로 바꾼 JSON이다(응답과 같아야 한다). */
    private JsonNode committed(long suggestionId) {
        return tx.execute(status -> {
            em.clear();
            ContentReviewSuggestion suggestion = em.find(ContentReviewSuggestion.class, suggestionId);
            return mapper.readTree(mapper.writeValueAsString(ContentReviewSuggestionResponse.from(suggestion)));
        });
    }

    /** 제안 한 행의 원시 컬럼 값(결정·반영 버전·시각·version). */
    private Map<String, Object> row(long suggestionId) {
        return jdbc.queryForMap("SELECT decision, applied_revision_id, decided_at, updated_at, version "
                + "FROM content_review_suggestion WHERE content_review_suggestion_id = ?", suggestionId);
    }

    private String rows() {
        return rowsExcept();
    }

    /** 관련 모든 행의 문자열 표현(정렬 고정). {@code excluded} 제안 행은 제외한다. */
    private String rowsExcept(long... excluded) {
        StringBuilder all = new StringBuilder();
        for (String table : new String[] {"content_document", "content_revision", "content_review", "product",
                "work_project", "creator_profile"}) {
            all.append(table).append(jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1")).append('\n');
        }
        StringBuilder skip = new StringBuilder("0");
        for (long id : excluded) skip.append(',').append(id);
        all.append(jdbc.queryForList("SELECT * FROM content_review_suggestion WHERE content_review_suggestion_id NOT IN ("
                + skip + ") ORDER BY 1")).append('\n');
        all.append(jdbc.queryForList("SELECT ai_job_id, purpose, status, product_id, version, updated_at, finished_at, "
                + "input_tokens, output_tokens, CAST(input_snapshot AS CHAR) AS snapshot FROM ai_job ORDER BY ai_job_id"));
        return all.toString();
    }

    // ---- 자료 준비 ------------------------------------------------------------------------------------

    /** 새 W1 문서에 원문 버전을 현재 글로 저장하고, 그 원문의 검토와 PENDING 제안 세 개를 만든다. */
    private Reviewed reviewed() {
        ReviewMysqlFixtures.Document d = draft();
        long source = manual(d.documentId(), BODY);
        return review(d, source);
    }

    /** 프로필·작업 값을 채운 상품·작업·빈 소개글. */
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
     * 원문 {@code sourceId}를 지금 입력으로 검토한 성공 작업(mock 제공자, 실행 안 함)과 그 검토·PENDING 제안 세 개를 한 트랜잭션에
     * 저장한다. 제안 위치는 원문 본문 {@link #BODY}의 세 문장이다.
     */
    private Reviewed review(ReviewMysqlFixtures.Document d, long sourceId) {
        long[] ids = new long[5];
        tx.executeWithoutResult(status -> {
            ContentDocument document = documents.findProductDescriptionById(1L, d.documentId()).orElseThrow();
            ContentRevision source = revisions.findByIdAndDocumentId(sourceId, d.documentId()).orElseThrow();
            ProductDescriptionInputs inputs = reader.read(document);
            String snapshot = new ContentReviewSnapshot(
                    new ContentReviewSnapshot.Target(d.documentId(), document.getWorkProjectId(), document.getProductId(),
                            document.getVersion(), sourceId),
                    new ContentReviewSnapshot.Text(sourceId, source.getRevisionNo(), source.getSourceType(),
                            source.getTitle(), source.getBody()), inputs, inputs.inputHash()).canonicalJson();
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.CONTENT_REVIEW, document.getProductId(),
                    UUID.randomUUID().toString(), "d".repeat(64), snapshot, ContentReviewSnapshot.SCHEMA_VERSION,
                    "content-review-template-v1", AiJob.MOCK_PROVIDER, "depth-template-v1", T0));
            jobs.flush();
            job.start(T0);
            job.succeed(T0, null, null);
            ContentReview review = ContentReview.create(sourceId, job.getAiJobId(), "  검토 요약\n", null, "확인할 사실", T0);
            em.persist(review);
            em.flush();
            ids[0] = review.getContentReviewId();
            ids[1] = job.getAiJobId();
            String[] originals = {"첫 문장.", "두 번째 문장.", "세 번째 문장."};
            int[] offsets = {0, 6, 15};
            for (int i = 0; i < 3; i++) {
                ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(review, i + 1, originals[i], "이유",
                        "고친 " + originals[i], offsets[i], offsets[i] + originals[i].length(), T0);
                em.persist(suggestion);
                em.flush();
                ids[2 + i] = suggestion.getContentReviewSuggestionId();
            }
        });
        return new Reviewed(d, sourceId, ids[0], ids[1], List.of(ids[2], ids[3], ids[4]));
    }

    /** 반영 API(EP-RV-05)는 W2-4-3 이후라, 반영된 상태는 Entity 전이로 만든다(반영 버전은 원문 버전 ID로 대신). */
    private void applyDirectly(long suggestionId, long revisionId) {
        tx.executeWithoutResult(status -> {
            ContentReviewSuggestion suggestion = em.find(ContentReviewSuggestion.class, suggestionId);
            suggestion.apply(revisionId, T0.plusSeconds(5));
            em.flush();
        });
    }
}
