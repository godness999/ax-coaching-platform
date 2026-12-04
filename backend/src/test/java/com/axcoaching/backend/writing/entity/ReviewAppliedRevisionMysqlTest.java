package com.axcoaching.backend.writing.entity;

import static com.axcoaching.backend.support.ReviewMysqlFixtures.AT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.writing.dto.SelectGeneratedRevisionCommand;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import java.time.Instant;
import java.util.function.Consumer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;

/** 반영 버전의 저장과 최초 확정 시각을 검증한다. W2-2 응답 변환 및 W2-4 일괄 반영은 후속 범위다. */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ReviewAppliedRevisionMysqlTest extends ReviewMysqlTestSupport {
    private static final String TITLE = "유기 그릇";
    private static final String ORIGINAL = "첫 문장.";
    private static final String APPLIED = "고친 문장.";
    private static final String MANUAL = "직접 고친 문장.";

    @Autowired ProductDescriptionService descriptions;

    private record Trace(long review, long suggestion, long revision) {}

    /** 별도 커밋과 DB 재조회로 현재 글과 기존 확정본이 독립적으로 움직이는지 확인한다. */
    @Test
    void appliedVersionBecomesCurrentBeforeConfirmationAndKeepsHistoricalRevisions() {
        var fixtures = new ReviewMysqlFixtures(jdbc);
        var parents = fixtures.document();
        long documentId = parents.documentId();
        long generationJob = fixtures.job(parents.productId(), "PRODUCT_DESCRIPTION");
        long reviewJob = fixtures.job(parents.productId(), "CONTENT_REVIEW");
        assertDocument(documentId, null, null, 0, AT);
        long first = insertGeneratedAndMoveCurrent(documentId, generationJob);
        assertDocument(documentId, first, null, 1, at(1));
        assertRevision(first, 1, RevisionSourceType.AI_GENERATED, ORIGINAL, generationJob, at(1), null);
        change(documentId, document -> assertThat(document.confirmCurrent(em.find(ContentRevision.class, first), at(2))).isTrue());
        assertDocument(documentId, first, first, 2, at(2));

        var trace = insertAppliedAndMoveCurrent(documentId, first, reviewJob);
        long second = trace.revision();
        assertDocument(documentId, second, first, 3, at(3));
        assertRevision(first, 1, RevisionSourceType.AI_GENERATED, ORIGINAL, generationJob, at(1), at(2));
        assertRevision(second, 2, RevisionSourceType.REVIEW_APPLIED, APPLIED, null, at(3), null);
        assertThatThrownBy(() -> descriptions.selectGenerated(1L, documentId, new SelectGeneratedRevisionCommand(3, second)))
                .isInstanceOfSatisfying(ApiException.class,
                        failure -> assertThat(failure.code()).isEqualTo(ErrorCode.REVISION_NOT_AI_GENERATED));
        change(documentId, document -> assertThat(document.moveCurrent(em.find(ContentRevision.class, second), at(4))).isFalse());
        assertDocument(documentId, second, first, 3, at(3));

        change(documentId, document -> assertThat(document.confirmCurrent(em.find(ContentRevision.class, second), at(5))).isTrue());
        assertDocument(documentId, second, second, 4, at(5));
        assertRevision(first, 1, RevisionSourceType.AI_GENERATED, ORIGINAL, generationJob, at(1), at(2));
        assertRevision(second, 2, RevisionSourceType.REVIEW_APPLIED, APPLIED, null, at(3), at(5));
        change(documentId, document -> assertThat(document.confirmCurrent(em.find(ContentRevision.class, second), at(6))).isFalse());
        assertDocument(documentId, second, second, 4, at(5));

        long third = tx.execute(status -> {
            var document = em.find(ContentDocument.class, documentId);
            var revision = ContentRevision.manualEdit(document, 3, TITLE, MANUAL, at(7));
            em.persist(revision);
            assertThat(document.moveCurrent(revision, at(7))).isTrue();
            em.flush();
            em.clear();
            return revision.getContentRevisionId();
        });
        assertDocument(documentId, third, second, 5, at(7));
        assertRevision(first, 1, RevisionSourceType.AI_GENERATED, ORIGINAL, generationJob, at(1), at(2));
        assertRevision(second, 2, RevisionSourceType.REVIEW_APPLIED, APPLIED, null, at(3), at(5));
        assertRevision(third, 3, RevisionSourceType.MANUAL_EDIT, MANUAL, null, at(7), null);
        assertThat(jdbc.queryForMap("""
                SELECT s.decision, s.applied_revision_id, r.content_revision_id, r.ai_job_id,
                    original.content_document_id AS original_document, applied.content_document_id AS applied_document
                FROM content_review_suggestion s
                JOIN content_review r ON r.content_review_id = s.content_review_id
                JOIN content_revision original ON original.content_revision_id = r.content_revision_id
                JOIN content_revision applied ON applied.content_revision_id = s.applied_revision_id
                WHERE s.content_review_suggestion_id = ? AND r.content_review_id = ?
                """, trace.suggestion(), trace.review()))
                .containsEntry("decision", SuggestionDecision.APPLIED.name()).containsEntry("applied_revision_id", second)
                .containsEntry("content_revision_id", first).containsEntry("ai_job_id", reviewJob)
                .containsEntry("original_document", documentId).containsEntry("applied_document", documentId);
    }

    /** W1 AI 초안을 DB에 저장한 뒤 W1 현재 글 포인터를 옮긴다. */
    private long insertGeneratedAndMoveCurrent(long id, long job) {
        return tx.execute(status -> {
            var document = em.find(ContentDocument.class, id);
            var revision = ContentRevision.aiGenerated(document, 1, TITLE, ORIGINAL, job, at(1));
            em.persist(revision);
            assertThat(document.moveCurrent(revision, at(1))).isTrue();
            em.flush();
            em.clear();
            return revision.getContentRevisionId();
        });
    }

    /** Entity 수준의 반영 추적 그래프만 저장한다. 실제 EP-RV-05 처리 순서와 잠금은 W2-4에서 검증한다. */
    private Trace insertAppliedAndMoveCurrent(long id, long source, long job) {
        return tx.execute(status -> {
            var document = em.find(ContentDocument.class, id);
            var review = ContentReview.create(source, job, "표현 검토", null, null, at(3));
            em.persist(review);
            var suggestion = ContentReviewSuggestion.create(review, 1, ORIGINAL, "명확한 표현", APPLIED, 0, ORIGINAL.length(), at(3));
            em.persist(suggestion);
            var revision = ContentRevision.reviewApplied(document, 2, TITLE, APPLIED, at(3));
            em.persist(revision);
            suggestion.apply(revision.getContentRevisionId(), at(3));
            assertThat(document.moveCurrent(revision, at(3))).isTrue();
            em.flush();
            em.clear();
            return new Trace(review.getContentReviewId(), suggestion.getContentReviewSuggestionId(), revision.getContentRevisionId());
        });
    }

    /** 포인터 동작마다 flush·clear하여 문서 version 변화가 실제 쓰기에서 발생하는지 확인한다. */
    private void change(long id, Consumer<ContentDocument> update) {
        tx.executeWithoutResult(status -> {
            update.accept(em.find(ContentDocument.class, id));
            em.flush();
            em.clear();
        });
    }

    /** 커밋 후 현재·확정 포인터와 수정 시각을 읽어 no-op 및 확정본 보호를 확인한다. */
    private void assertDocument(long id, Long current, Long confirmed, long version, Instant updated) {
        tx.executeWithoutResult(status -> {
            var document = em.find(ContentDocument.class, id);
            assertThat(document.getCurrentRevisionId()).isEqualTo(current);
            assertThat(document.getConfirmedRevisionId()).isEqualTo(confirmed);
            assertThat(document.getVersion()).isEqualTo(version);
            assertThat(document.getUpdatedAt()).isEqualTo(updated);
        });
    }

    /** 각 버전의 원문과 최초 확정 시각, V7에서 요구하는 출처별 컬럼을 재조회한다. */
    private void assertRevision(long id, int number, RevisionSourceType type, String body, Long job,
                                Instant created, Instant confirmed) {
        tx.executeWithoutResult(status -> {
            var revision = em.find(ContentRevision.class, id);
            assertThat(revision.getRevisionNo()).isEqualTo(number);
            assertThat(revision.getSourceType()).isEqualTo(type);
            assertThat(revision.getTitle()).isEqualTo(TITLE);
            assertThat(revision.getBody()).isEqualTo(body);
            assertThat(revision.getAiJobId()).isEqualTo(job);
            assertThat(revision.getCompositionVersion()).isNull();
            assertThat(revision.getCreatedAt()).isEqualTo(created);
            assertThat(revision.getConfirmedAt()).isEqualTo(confirmed);
        });
    }

    /** 작업 단계마다 다른 마이크로초 포함 시각을 사용한다. */
    private static Instant at(int seconds) {
        return AT.plusSeconds(seconds);
    }
}
