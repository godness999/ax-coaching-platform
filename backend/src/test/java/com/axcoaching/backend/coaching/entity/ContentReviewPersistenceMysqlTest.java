package com.axcoaching.backend.coaching.entity;

import static com.axcoaching.backend.coaching.entity.SuggestionDecision.APPLIED;
import static com.axcoaching.backend.coaching.entity.SuggestionDecision.DEFERRED;
import static com.axcoaching.backend.coaching.entity.SuggestionDecision.PENDING;
import static com.axcoaching.backend.support.ReviewMysqlFixtures.AT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import jakarta.persistence.OptimisticLockException;
import java.time.Instant;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** V9 Entity 매핑·상태 전이와 오래된 JPA 버전의 덮어쓰기 방지를 실제 MySQL에서 검증한다. */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewPersistenceMysqlTest extends ReviewMysqlTestSupport {
    private static final String SUMMARY = "  안내 요약\n다음 줄  ";
    private static final String FACTS = "  확인할 사실\n또 한 줄 ";
    private static final String ORIGINAL = "첫 문장.";
    private static final String REASON = " 이유\n두 번째 줄 ";
    private static final String REPLACEMENT = " 대체\n문장 ";

    @Autowired PlatformTransactionManager manager;
    private long job;
    private long source;
    private long applied;

    /** 검토 원문과 반영 버전, 검토 작업의 정상 FK 대상을 먼저 저장한다. */
    @BeforeEach
    void createParents() {
        var fixtures = new ReviewMysqlFixtures(jdbc);
        var document = fixtures.document();
        source = fixtures.revision(document.documentId(), 1, "MANUAL_EDIT");
        applied = fixtures.revision(document.documentId(), 2, "REVIEW_APPLIED");
        job = fixtures.job(document.productId(), "CONTENT_REVIEW");
    }

    /** 새 영속성 컨텍스트에서 검토의 FK, 텍스트 공백, NULL, 마이크로초를 다시 읽는다. */
    @Test
    void reviewRoundTripPreservesReferencesAndReviewText() {
        long id = tx.execute(status -> {
            var review = ContentReview.create(source, job, SUMMARY, null, FACTS, AT);
            em.persist(review);
            em.flush();
            em.clear();
            return review.getContentReviewId();
        });
        tx.executeWithoutResult(status -> {
            var fetched = em.find(ContentReview.class, id);
            assertThat(fetched.getContentRevisionId()).isEqualTo(source);
            assertThat(fetched.getAiJobId()).isEqualTo(job);
            assertThat(fetched.getSummary()).isEqualTo(SUMMARY);
            assertThat(fetched.getMissingInformation()).isNull();
            assertThat(fetched.getFactsToVerify()).isEqualTo(FACTS);
            assertThat(fetched.getCreatedAt()).isEqualTo(AT);
        });
    }

    /** PENDING 초기값, 왕복 보류, no-op, 두 경로의 반영과 반영 뒤 불변을 커밋 후에 확인한다. */
    @Test
    void suggestionTransitionsPreserveTextTimestampsAndHibernateVersion() {
        long[] ids = persistSuggestions();
        long pending = ids[0];
        long deferred = ids[1];
        assertDecision(pending, PENDING, 0, null, null, AT);
        assertDecision(deferred, PENDING, 0, null, null, AT);
        tx.executeWithoutResult(status -> {
            var suggestion = em.find(ContentReviewSuggestion.class, pending);
            assertThat(suggestion.getContentReview().getContentRevisionId()).isEqualTo(source);
            assertThat(suggestion.getSequenceNo()).isOne();
            assertThat(suggestion.getOriginalText()).isEqualTo(ORIGINAL);
            assertThat(suggestion.getReason()).isEqualTo(REASON);
            assertThat(suggestion.getReplacementText()).isEqualTo(REPLACEMENT);
            assertThat(suggestion.getStartOffset()).isZero();
            assertThat(suggestion.getEndOffset()).isEqualTo(ORIGINAL.length());
        });
        change(pending, suggestion -> suggestion.changeDecision(DEFERRED, AT.plusSeconds(1)));
        assertDecision(pending, DEFERRED, 1, null, AT.plusSeconds(1), AT.plusSeconds(1));
        change(pending, suggestion -> suggestion.changeDecision(DEFERRED, AT.plusSeconds(2)));
        assertDecision(pending, DEFERRED, 1, null, AT.plusSeconds(1), AT.plusSeconds(1));
        change(pending, suggestion -> suggestion.changeDecision(PENDING, AT.plusSeconds(3)));
        assertDecision(pending, PENDING, 2, null, null, AT.plusSeconds(3));

        change(pending, suggestion -> {
            assertThatThrownBy(() -> suggestion.changeDecision(APPLIED, AT.plusSeconds(4)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> suggestion.apply(null, AT.plusSeconds(4)))
                    .isInstanceOf(NullPointerException.class).hasMessage("appliedRevisionId");
            suggestion.apply(applied, AT.plusSeconds(4));
        });
        change(deferred, suggestion -> suggestion.changeDecision(DEFERRED, AT.plusSeconds(1)));
        change(deferred, suggestion -> suggestion.apply(applied, AT.plusSeconds(5)));
        assertDecision(pending, APPLIED, 3, applied, AT.plusSeconds(4), AT.plusSeconds(4));
        assertDecision(deferred, APPLIED, 2, applied, AT.plusSeconds(5), AT.plusSeconds(5));
        change(deferred, suggestion -> {
            assertThatThrownBy(() -> suggestion.changeDecision(PENDING, AT.plusSeconds(6)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("already applied");
            assertThatThrownBy(() -> suggestion.changeDecision(DEFERRED, AT.plusSeconds(6)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("already applied");
        });
        assertDecision(deferred, APPLIED, 2, applied, AT.plusSeconds(5), AT.plusSeconds(5));
    }

    /** 외부 트랜잭션의 오래된 스냅샷과 독립 연결에서 먼저 커밋한 쓰기의 충돌을 검사한다. */
    @Test
    void staleTransactionCannotOverwriteFirstCommittedChange() {
        long id = persistSuggestions()[0];
        var firstWriter = new TransactionTemplate(manager);
        firstWriter.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        firstWriter.setTimeout(10);
        assertThatThrownBy(() -> tx.executeWithoutResult(staleTx -> {
            var stale = em.find(ContentReviewSuggestion.class, id);
            long staleConnection = jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class);
            assertThat(stale.getVersion()).isZero();
            firstWriter.executeWithoutResult(firstTx -> {
                assertThat(jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class)).isNotEqualTo(staleConnection);
                var first = em.find(ContentReviewSuggestion.class, id);
                assertThat(first.getVersion()).isEqualTo(stale.getVersion());
                first.changeDecision(DEFERRED, AT.plusSeconds(1));
                em.flush();
            });
            stale.apply(applied, AT.plusSeconds(2));
            em.flush();
        })).isInstanceOf(OptimisticLockException.class);
        assertDecision(id, DEFERRED, 1, null, AT.plusSeconds(1), AT.plusSeconds(1));
    }

    /** 정상 Entity 두 건을 저장하고 flush·clear 뒤 다음 트랜잭션에서 쓸 ID만 전달한다. */
    private long[] persistSuggestions() {
        return tx.execute(status -> {
            var review = ContentReview.create(source, job, SUMMARY, "부족한 정보", null, AT);
            em.persist(review);
            var first = ContentReviewSuggestion.create(review, 1, ORIGINAL, REASON, REPLACEMENT, 0, ORIGINAL.length(), AT);
            var second = ContentReviewSuggestion.create(review, 2, "두 번째 문장.", REASON, REPLACEMENT, 6, 14, AT);
            em.persist(first);
            em.persist(second);
            em.flush();
            em.clear();
            assertThat(em.find(ContentReview.class, review.getContentReviewId()).getMissingInformation()).isEqualTo("부족한 정보");
            assertThat(em.find(ContentReview.class, review.getContentReviewId()).getFactsToVerify()).isNull();
            return new long[]{first.getContentReviewSuggestionId(), second.getContentReviewSuggestionId()};
        });
    }

    /** 변경을 별도 영속성 컨텍스트에 반영해 Hibernate 더티 체크가 실제 UPDATE 여부를 결정하게 한다. */
    private void change(long id, Consumer<ContentReviewSuggestion> update) {
        tx.executeWithoutResult(status -> {
            update.accept(em.find(ContentReviewSuggestion.class, id));
            em.flush();
            em.clear();
        });
    }

    /** 각 변경 후 DB 상태와 초기 생성 시각을 재조회한다. */
    private void assertDecision(long id, SuggestionDecision decision, long version, Long revision,
                                Instant decidedAt, Instant updatedAt) {
        tx.executeWithoutResult(status -> {
            var fetched = em.find(ContentReviewSuggestion.class, id);
            assertThat(fetched.getDecision()).isEqualTo(decision);
            assertThat(fetched.getVersion()).isEqualTo(version);
            assertThat(fetched.getAppliedRevisionId()).isEqualTo(revision);
            assertThat(fetched.getDecidedAt()).isEqualTo(decidedAt);
            assertThat(fetched.getCreatedAt()).isEqualTo(AT);
            assertThat(fetched.getUpdatedAt()).isEqualTo(updatedAt);
        });
    }
}
