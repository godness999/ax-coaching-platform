package com.axcoaching.backend.coaching.repository;

import static com.axcoaching.backend.coaching.entity.SuggestionDecision.DEFERRED;
import static com.axcoaching.backend.coaching.entity.SuggestionDecision.PENDING;
import static com.axcoaching.backend.support.ReviewMysqlFixtures.ABSENT_ID;
import static com.axcoaching.backend.support.ReviewMysqlFixtures.AT;
import static com.axcoaching.backend.support.ReviewMysqlFixtures.STAMP;
import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.support.RecordingStatementInspector;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ContextConfiguration;

/** W2-1 저장소의 실제 MySQL 조회·단건 잠금을 검증한다. 여러 행 반영 트랜잭션은 W2-4에서 검증한다. */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.axcoaching.backend.support.RecordingStatementInspector")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewRepositoriesMysqlTest extends ReviewMysqlTestSupport {
    private static final String LATER = "2026-11-30 04:00:01.123456";

    @Autowired ContentReviewRepository reviews;
    @Autowired ContentReviewSuggestionRepository suggestions;
    private ReviewMysqlFixtures fixtures;

    /** Spring 시작 행 위에 사례별 필요한 문서·검토를 만든다. */
    @BeforeEach
    void prepareFixtures() {
        fixtures = new ReviewMysqlFixtures(jdbc);
    }

    /** 문서 기준 이력은 이전 원문을 포함하고 다른 문서를 제외하며, 동일 시각은 PK로 순서를 확정한다. */
    @Test
    void reviewHistoryIsDocumentScopedWithStableOrderAndAccurateFilteredCounts() {
        var document = fixtures.document();
        long old = revision(document, 1);
        long current = revision(document, 2);
        jdbc.update("UPDATE content_document SET current_revision_id = ?, version = 1 WHERE content_document_id = ?",
                current, document.documentId());
        var other = fixtures.document();
        long foreign = revision(other, 1);
        long noReviews = fixtures.document().documentId();
        long olderReview = review(document, old, STAMP);
        long lowerTie = review(document, current, LATER);
        review(other, foreign, LATER);
        long higherTie = review(document, current, LATER);

        long id = document.documentId();
        assertPage(reviews.findPageByDocumentId(id, null, PageRequest.of(0, 2)), 3, true, higherTie, lowerTie);
        assertPage(reviews.findPageByDocumentId(id, null, PageRequest.of(1, 2)), 3, false, olderReview);
        assertPage(reviews.findPageByDocumentId(id, null, PageRequest.of(2, 2)), 3, false);
        assertPage(reviews.findPageByDocumentId(id, current, PageRequest.of(0, 1)), 2, true, higherTie);
        assertPage(reviews.findPageByDocumentId(id, current, PageRequest.of(1, 1)), 2, false, lowerTie);
        assertPage(reviews.findPageByDocumentId(id, old, PageRequest.of(0, 2)), 1, false, olderReview);
        assertPage(reviews.findPageByDocumentId(id, foreign, PageRequest.of(0, 2)), 0, false);
        assertPage(reviews.findPageByDocumentId(noReviews, null, PageRequest.of(0, 2)), 0, false);
    }

    /** 상세 기본키와 작업 UNIQUE 조회는 대상이 없을 때 빈 Optional을 반환한다. */
    @Test
    void reviewFindByJobAndIdReturnsOnlyExistingReview() {
        var document = fixtures.document();
        long job = fixtures.job(document.productId(), "CONTENT_REVIEW");
        long source = revision(document, 1);
        long review = fixtures.review(source, job, STAMP);
        assertThat(reviews.findByAiJobId(job)).get().extracting(ContentReview::getContentReviewId).isEqualTo(review);
        assertThat(reviews.findById(review)).get().extracting(ContentReview::getContentRevisionId).isEqualTo(source);
        assertThat(reviews.findByAiJobId(fixtures.job(document.productId(), "CONTENT_REVIEW"))).isEmpty();
        assertThat(reviews.findByAiJobId(ABSENT_ID)).isEmpty();
        assertThat(reviews.findById(ABSENT_ID)).isEmpty();
    }

    /** 제안 정렬·소속·선택 조회와 0개 검토가 생략되는 일괄 집계 계약을 확인한다. */
    @Test
    void suggestionReadsAndCountsHonorReviewMembership() {
        var document = fixtures.document();
        long source = revision(document, 1);
        long review = review(document, source, STAMP);
        long other = review(document, source, STAMP);
        long empty = review(document, source, STAMP);
        long third = fixtures.suggestion(review, 3, "PENDING", null);
        long first = fixtures.suggestion(review, 1, "PENDING", null);
        long second = fixtures.suggestion(review, 2, "DEFERRED", null);
        long foreign = fixtures.suggestion(other, 1, "PENDING", null);

        assertThat(suggestions.findAllByReviewIdInSequenceOrder(review))
                .extracting(ContentReviewSuggestion::getContentReviewSuggestionId).containsExactly(first, second, third);
        assertThat(suggestions.findAllByReviewIdInSequenceOrder(empty)).isEmpty();
        assertThat(suggestions.findByReviewIdAndSuggestionId(review, first)).get()
                .extracting(ContentReviewSuggestion::getSequenceNo).isEqualTo(1);
        assertThat(suggestions.findByReviewIdAndSuggestionId(review, foreign)).isEmpty();
        assertThat(suggestions.findByReviewIdAndSuggestionId(review, ABSENT_ID)).isEmpty();
        assertThat(suggestions.findAllByReviewIdAndSuggestionIdIn(review, List.of(third, first, foreign, ABSENT_ID)))
                .extracting(ContentReviewSuggestion::getContentReviewSuggestionId).containsExactlyInAnyOrder(first, third);
        assertThat(suggestions.countByReviewId(review)).isEqualTo(3);
        assertThat(suggestions.countByReviewId(other)).isOne();
        assertThat(suggestions.countByReviewId(empty)).isZero();
        assertThat(suggestions.countByReviewIds(List.of(review, other, empty)))
                .containsExactlyInAnyOrder(new ContentReviewSuggestionCount(review, 3), new ContentReviewSuggestionCount(other, 1));
    }

    /** 반복 반영 판정에 쓰이는 조회가 검토와 반영 버전이 같은 제안만 반환하는지 확인한다. */
    @Test
    void appliedSuggestionLookupSeparatesVersionsAndReviews() {
        var document = fixtures.document();
        long source = revision(document, 1);
        long review = review(document, source, STAMP);
        long other = review(document, source, STAMP);
        long appliedA = fixtures.revision(document.documentId(), 2, "REVIEW_APPLIED");
        long appliedB = fixtures.revision(document.documentId(), 3, "REVIEW_APPLIED");
        long first = fixtures.suggestion(review, 1, "APPLIED", appliedA);
        long second = fixtures.suggestion(review, 2, "APPLIED", appliedB);
        fixtures.suggestion(review, 3, "DEFERRED", null);
        fixtures.suggestion(other, 1, "APPLIED", appliedA);
        assertThat(suggestions.findAllByReviewIdAndAppliedRevisionId(review, appliedA))
                .extracting(ContentReviewSuggestion::getContentReviewSuggestionId).containsExactly(first);
        assertThat(suggestions.findAllByReviewIdAndAppliedRevisionId(review, appliedB))
                .extracting(ContentReviewSuggestion::getContentReviewSuggestionId).containsExactly(second);
        assertThat(suggestions.findAllByReviewIdAndAppliedRevisionId(review, ABSENT_ID)).isEmpty();
    }

    /** B의 FOR UPDATE가 실행 중일 때만 A를 커밋시키고 같은 B 트랜잭션이 완료되는지 검증한다. */
    @Test
    @Timeout(45)
    void sameSuggestionBlocksUntilHolderCommits() throws Exception {
        var document = fixtures.document();
        long review = review(document, revision(document, 1), STAMP);
        long id = fixtures.suggestion(review, 1, "PENDING", null);
        var holderConnection = new CompletableFuture<Long>();
        var competitorConnection = new CompletableFuture<Long>();
        var requestStarted = new CompletableFuture<Void>();
        var executor = Executors.newSingleThreadExecutor();
        try {
            var competitor = executor.submit(() -> {
                requestStarted.get(10, TimeUnit.SECONDS);
                changeAfterHolderCommits(id, competitorConnection);
                return null;
            });
            LockAssertions.whileHeld(tx, () -> {
                holderConnection.complete(jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class));
                var row = suggestions.findByIdForUpdate(id).orElseThrow();
                assertThat(row.getVersion()).isZero();
                row.changeDecision(DEFERRED, AT.plusSeconds(1));
                em.flush();
            }, () -> {
                requestStarted.complete(null);
                long connection = competitorConnection.orTimeout(4, TimeUnit.SECONDS).join();
                assertThat(connection).isNotEqualTo(holderConnection.join());
                awaitLockRead(connection);
                assertThat(competitor.isDone()).isFalse();
            });
            competitor.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(suggestions.findByReviewIdAndSuggestionId(review, id)).get().satisfies(row -> {
            assertThat(row.getDecision()).isEqualTo(PENDING);
            assertThat(row.getVersion()).isEqualTo(2);
        });
    }

    /** 독립 커넥션의 한 트랜잭션에서 잠금 읽기와 변경을 마치고 세션 제한을 복구한다. */
    private void changeAfterHolderCommits(long id, CompletableFuture<Long> connection) {
        tx.executeWithoutResult(status -> {
            jdbc.execute("SET SESSION innodb_lock_wait_timeout = 8");
            try {
                connection.complete(jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class));
                var row = suggestions.findByIdForUpdate(id).orElseThrow();
                assertThat(row.getDecision()).isEqualTo(DEFERRED);
                assertThat(row.getVersion()).isEqualTo(1);
                row.changeDecision(PENDING, AT.plusSeconds(2));
                em.flush();
            } finally {
                jdbc.execute("SET SESSION innodb_lock_wait_timeout = DEFAULT");
            }
        });
    }

    /** DB가 B의 잠금 문장을 실행 중인지 폴링한다. 고정 지연만으로 대기를 판단하지 않는다. */
    private void awaitLockRead(long connection) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < deadline) {
            if (jdbc.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID = ? AND COMMAND = 'Query'
                      AND LOWER(INFO) LIKE '%content_review_suggestion%' AND LOWER(INFO) LIKE '%for update%'
                    """, Long.class, connection) == 1) return;
            try {
                TimeUnit.MILLISECONDS.sleep(20);
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError("잠금 대기 확인이 중단됐다", failure);
            }
        }
        throw new AssertionError("A가 잠금을 보유하는 동안 B의 FOR UPDATE를 확인하지 못했다");
    }

    /** latch로 제안 A의 잠금을 유지하는 동안 B와 다섯 부모 행의 단순 잠금 읽기가 끝나는지 검증한다. */
    @Test
    @Timeout(45)
    void suggestionLockSqlUsesOnlyPkAndDoesNotLockOtherRows() throws Exception {
        var document = fixtures.document();
        long source = revision(document, 1);
        long job = fixtures.job(document.productId(), "CONTENT_REVIEW");
        long review = fixtures.review(source, job, STAMP);
        long first = fixtures.suggestion(review, 1, "PENDING", null);
        long second = fixtures.suggestion(review, 2, "PENDING", null);

        tx.executeWithoutResult(status -> assertSinglePkLockSql(first));
        LockAssertions.assertDoesNotBlock(tx, jdbc, () -> suggestions.findByIdForUpdate(first).orElseThrow(), () -> {
            assertThat(suggestions.findByIdForUpdate(second)).isPresent();
            lockRow("content_review", review);
            lockRow("content_revision", source);
            lockRow("content_document", document.documentId());
            lockRow("work_project", document.workId());
            lockRow("ai_job", job);
        });
        tx.executeWithoutResult(status -> assertThat(suggestions.findByIdForUpdate(ABSENT_ID)).isEmpty());
    }

    /** Hibernate가 한 PK 조건의 FOR UPDATE 한 문장만 발행하는지 관찰한다. */
    private void assertSinglePkLockSql(long id) {
        RecordingStatementInspector.start();
        List<String> recorded;
        try {
            assertThat(suggestions.findByIdForUpdate(id)).isPresent();
        } finally {
            recorded = RecordingStatementInspector.stop();
        }
        assertThat(recorded).singleElement().satisfies(sql -> {
            assertThat(sql).matches("(?s).*from content_review_suggestion\\s+(\\w+)\\s+where\\s+\\1"
                    + "\\.content_review_suggestion_id\\s*=\\s*\\?\\s+for update(?: of \\1)?\\s*");
            assertThat(sql).doesNotContain(" join ");
        });
    }

    /** 부모는 PK로 읽어 잠그기만 하고 수정에 따른 FK 잠금 검증은 분리한다. 이름은 고정 호출부에서 전달한다. */
    private void lockRow(String table, long id) {
        String pk = table + "_id";
        assertThat(jdbc.queryForObject("SELECT " + pk + " FROM " + table + " WHERE " + pk + " = ? FOR UPDATE",
                Long.class, id)).isEqualTo(id);
    }

    /** 정렬 없는 Pageable에 대해 행 순서와 count 계약을 동시에 확인한다. */
    private static void assertPage(Page<ContentReview> page, long total, boolean hasNext, Long... ids) {
        assertThat(page.getContent()).extracting(ContentReview::getContentReviewId).containsExactly(ids);
        assertThat(page.getTotalElements()).isEqualTo(total);
        assertThat(page.hasNext()).isEqualTo(hasNext);
    }

    /** 정상 직접 수정 버전을 추가한다. */
    private long revision(ReviewMysqlFixtures.Document document, int number) {
        return fixtures.revision(document.documentId(), number, "MANUAL_EDIT");
    }

    /** 검토당 별도의 성공한 AI 작업과 지정한 결과 저장 시각을 사용한다. */
    private long review(ReviewMysqlFixtures.Document document, long revision, String at) {
        return fixtures.review(revision, fixtures.job(document.productId(), "CONTENT_REVIEW"), at);
    }
}
