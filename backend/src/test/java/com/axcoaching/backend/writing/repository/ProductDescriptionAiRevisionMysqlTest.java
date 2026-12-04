package com.axcoaching.backend.writing.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W1-3-1 persistence of AI-generated product description versions against the isolated
 * {@code ax_coaching_isolated_test} schema only (existing V7/V8 schema, no new migration; {@code ddl-auto=validate}).
 * Jobs are real {@code PRODUCT_DESCRIPTION} rows created through {@link AiJob#accept} (mock provider values, no
 * provider call). Writes follow the sequence the W1-3 result-apply transaction will use for the version itself
 * (document row lock → MAX+1 → INSERT, then optionally move current); the job lock, purpose/target checks and the
 * "move or history only" decision are W1-3-2 service work and are not exercised here.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionAiRevisionMysqlTest {
    private static final Instant T0 = Instant.parse("2026-11-27T02:00:00.123456789Z");
    private static final Instant T1 = Instant.parse("2026-11-27T02:00:01Z");
    private static final Instant T2 = Instant.parse("2026-11-27T02:00:02Z");
    private static final Instant T3 = Instant.parse("2026-11-27T02:00:03Z");
    private static final String STAMP = "2026-11-27 00:00:00.000000";

    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired AiJobRepository jobs;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void aiDraftIsStoredExactlyWithItsJobAndFoundThroughTheJob() {
        Draft draft = description("ai-rev-mysql-001");
        long job = job(draft.productId(), "ai-rev-mysql-job-001");
        long otherJob = job(draft.productId(), "ai-rev-mysql-job-002");
        String title = "  놋쇠 그릇\t";
        String body = "\r\n두드려 만든 결\n\n  둘째 문단  \n";

        long revision = insertAi(draft.documentId(), title, body, job, T0, false);

        assertThat(revisionRow(revision)).containsEntry("revision_no", 1).containsEntry("title", title)
                .containsEntry("body", body).containsEntry("source_type", "AI_GENERATED")
                .containsEntry("ai_job_id", job).containsEntry("composition_version", null)
                .containsEntry("confirmed_at", null).containsEntry("created", "2026-11-27 02:00:00.123456");
        assertThat(documentRow(draft.documentId())).as("history-only insert changes no pointer and no version")
                .containsEntry("current_revision_id", null).containsEntry("confirmed_revision_id", null)
                .containsEntry("version", 0L);

        tx.executeWithoutResult(status -> {
            ContentRevision found = revisions.findByAiJobId(job).orElseThrow();
            assertThat(found.getContentRevisionId()).isEqualTo(revision);
            assertThat(found.getContentDocument().getContentDocumentId()).as("result link document ID")
                    .isEqualTo(draft.documentId());
            assertThat(found.getSourceType()).isEqualTo(RevisionSourceType.AI_GENERATED);
            assertThat(found.getAiJobId()).isEqualTo(job);
            assertThat(found.getTitle()).isEqualTo(title);
            assertThat(found.getBody()).isEqualTo(body);
            assertThat(found.getConfirmedAt()).isNull();
            assertThat(revisions.findByAiJobId(otherJob)).as("job without a version").isEmpty();
            assertThat(revisions.findByAiJobId(Long.MAX_VALUE)).isEmpty();
            assertThat(revisions.findByIdAndDocumentId(revision, draft.documentId())).isPresent();
        });
    }

    @Test void manualAndAiVersionsShareOneNumberSequenceAndOnlyPointerMovesBumpTheVersion() {
        Draft draft = description("ai-rev-mysql-002");
        long v1 = insertManual(draft.documentId(), "제목", "직접 쓴 본문", T0);
        assertThat(documentRow(draft.documentId())).containsEntry("current_revision_id", v1).containsEntry("version", 1L);

        long v2 = insertAi(draft.documentId(), "초안", "늦게 도착한 초안", job(draft.productId(), "ai-rev-mysql-job-003"), T1, false);
        assertThat(documentRow(draft.documentId())).as("late draft stays in history")
                .containsEntry("current_revision_id", v1).containsEntry("version", 1L);

        long v3 = insertAi(draft.documentId(), "초안", "그대로 적용한 초안", job(draft.productId(), "ai-rev-mysql-job-004"), T2, true);
        assertThat(documentRow(draft.documentId())).containsEntry("current_revision_id", v3)
                .containsEntry("confirmed_revision_id", null).containsEntry("version", 2L);
        assertThat(revisionRow(v2)).containsEntry("revision_no", 2);
        assertThat(revisionRow(v3)).containsEntry("revision_no", 3);

        tx.executeWithoutResult(status -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(1L, draft.documentId()).orElseThrow();
            ContentRevision current = revisions.findByIdAndDocumentId(v3, draft.documentId()).orElseThrow();
            assertThat(document.confirmCurrent(current, T3)).isTrue();
            documents.flush();
        });
        assertThat(revisionRow(v3)).containsEntry("confirmed_at", "2026-11-27 02:00:03.000000");
        assertThat(revisionRow(v2)).containsEntry("confirmed_at", null);
        assertThat(documentRow(draft.documentId())).containsEntry("confirmed_revision_id", v3).containsEntry("version", 3L);

        List<Long> listed = tx.execute(status -> revisions.findPageByDocumentId(draft.documentId(), PageRequest.of(0, 10))
                .map(ContentRevision::getContentRevisionId).getContent());
        assertThat(listed).containsExactly(v3, v2, v1);
        Integer max = tx.execute(status -> revisions.findMaxRevisionNo(draft.documentId()));
        assertThat(max).isEqualTo(3);
    }

    @Test void foreignKeyRejectsAJobIdThatDoesNotExist() {
        Draft draft = description("ai-rev-mysql-003");
        long existing = job(draft.productId(), "ai-rev-mysql-job-005");
        long missing = existing + 1_000;

        assertThatThrownBy(() -> insertAi(draft.documentId(), "제목", "본문", missing, T0, false))
                .rootCause().hasMessageContaining("fk_content_revision_ai_job");
        assertThat(revisionCount(draft.documentId())).isZero();
        assertThat(documentRow(draft.documentId())).containsEntry("version", 0L);
    }

    @Test void uniqueIndexAllowsOneVersionPerJobAcrossDocuments() {
        Draft a = description("ai-rev-mysql-004");
        Draft b = description("ai-rev-mysql-005");
        long job = job(a.productId(), "ai-rev-mysql-job-006");
        long first = insertAi(a.documentId(), "제목", "첫 결과", job, T0, true);

        assertThatThrownBy(() -> insertAi(a.documentId(), "제목", "같은 작업 두 번째", job, T1, false))
                .as("same document, next number").rootCause().hasMessageContaining("uq_content_revision_ai_job");
        assertThatThrownBy(() -> insertAi(b.documentId(), "제목", "다른 문서", job, T1, false))
                .as("another document").rootCause().hasMessageContaining("uq_content_revision_ai_job");

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_revision WHERE ai_job_id = ?", Integer.class, job)).isOne();
        assertThat(revisionCount(b.documentId())).isZero();
        assertThat(documentRow(a.documentId())).containsEntry("current_revision_id", first).containsEntry("version", 1L);
        Long linked = tx.execute(status -> revisions.findByAiJobId(job).orElseThrow().getContentRevisionId());
        assertThat(linked).isEqualTo(first);
    }

    /** ai_job keeps the request record: its stored version blocks deletion (RESTRICT); the reset helper still cleans up. */
    @Test void jobWithAVersionCannotBeDeletedAndTheIsolatedResetRemovesBoth() {
        Draft draft = description("ai-rev-mysql-006");
        long job = job(draft.productId(), "ai-rev-mysql-job-007");
        insertAi(draft.documentId(), "제목", "본문", job, T0, true);

        assertThatThrownBy(() -> jdbc.update("DELETE FROM ai_job WHERE ai_job_id = ?", job))
                .hasMessageContaining("fk_content_revision_ai_job");

        IsolatedRows.deleteAll(jdbc);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_revision", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_job", Integer.class)).isZero();
    }

    // ---- helpers --------------------------------------------------------------------------------------

    private record Draft(long documentId, long productId) {}

    /** Document lock → MAX+1 → INSERT the AI_GENERATED version; {@code makeCurrent} also moves the current pointer. */
    private long insertAi(long documentId, String title, String body, long aiJobId, Instant at, boolean makeCurrent) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(1L, documentId).orElseThrow();
            int next = revisions.findMaxRevisionNo(documentId) + 1;
            ContentRevision revision = revisions.saveAndFlush(
                    ContentRevision.aiGenerated(document, next, title, body, aiJobId, at));
            if (makeCurrent) {
                assertThat(document.moveCurrent(revision, at)).isTrue();
                documents.flush();
            }
            return revision.getContentRevisionId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private long insertManual(long documentId, String title, String body, Instant at) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(1L, documentId).orElseThrow();
            int next = revisions.findMaxRevisionNo(documentId) + 1;
            ContentRevision revision = revisions.saveAndFlush(ContentRevision.manualEdit(document, next, title, body, at));
            assertThat(document.moveCurrent(revision, at)).isTrue();
            documents.flush();
            return revision.getContentRevisionId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    /** A RUNNING {@code PRODUCT_DESCRIPTION} job for the product (mock provider values; nothing is called). */
    private long job(long productId, String key) {
        Long id = tx.execute(status -> {
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, productId, key, "c".repeat(64),
                    "{\"schemaVersion\":1,\"purpose\":\"PRODUCT_DESCRIPTION\"}", 1,
                    "product-description-template-v1", AiJob.MOCK_PROVIDER, "depth-template-v1", T0));
            jobs.flush();
            job.start(T0);
            jobs.flush();
            return job.getAiJobId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private Draft description(String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 1000, ?, REPEAT('a', 64), ?, ?)",
                key + "-product", STAMP, STAMP);
        long product = jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?",
                Long.class, key + "-product");
        Long id = tx.execute(status -> {
            WorkProject work = new WorkProject(em.find(CreatorProfile.class, CreatorProfile.SINGLETON_ID),
                    WorkProject.WorkType.DETAIL_PAGE, em.getReference(Product.class, product), "유기 그릇 상세페이지",
                    key + "-work00", "b".repeat(64), T0);
            em.persist(work);
            em.flush();
            return documents.saveAndFlush(ContentDocument.forProductDescription(work, em.find(Product.class, product), T0))
                    .getContentDocumentId();
        });
        assertThat(id).isNotNull();
        return new Draft(id, product);
    }

    private int revisionCount(long documentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM content_revision WHERE content_document_id = ?",
                Integer.class, documentId);
    }

    private Map<String, Object> revisionRow(long id) {
        return jdbc.queryForMap("SELECT revision_no, title, body, source_type, ai_job_id, composition_version, "
                + "DATE_FORMAT(confirmed_at, '%Y-%m-%d %H:%i:%s.%f') AS confirmed_at, "
                + "DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s.%f') AS created FROM content_revision WHERE content_revision_id = ?", id);
    }

    private Map<String, Object> documentRow(long id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version FROM content_document "
                + "WHERE content_document_id = ?", id);
    }
}
