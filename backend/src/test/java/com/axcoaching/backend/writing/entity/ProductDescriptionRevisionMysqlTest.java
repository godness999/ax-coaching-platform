package com.axcoaching.backend.writing.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ResultRecorder;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W1-2-1 entity mapping of product description versions against the isolated {@code ax_coaching_isolated_test}
 * schema only (existing V7/V8 schema, no new migration; the context started with {@code ddl-auto=validate}).
 * Writes follow the sequence the W1-2 service will use (document row lock → MAX+1 → INSERT → pointer move) with
 * the existing repositories; no repository method was added. Hibernate's SQL log is captured to show which
 * columns an UPDATE writes.
 */
@SpringBootTest(properties = "logging.level.org.hibernate.SQL=DEBUG")
@Tag("mysql")
@ExtendWith(OutputCaptureExtension.class)
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionRevisionMysqlTest {
    private static final Instant T0 = Instant.parse("2026-11-27T01:00:00.123456789Z");
    private static final Instant T1 = Instant.parse("2026-11-27T01:00:01.5Z");
    private static final Instant T2 = Instant.parse("2026-11-27T01:00:02Z");
    private static final Instant T3 = Instant.parse("2026-11-27T01:00:03Z");
    private static final String STAMP = "2026-11-27 00:00:00.000000";

    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired ResultRecorder recorder;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void manualEditsAreStoredAsNewVersionsAndMoveOnlyTheCurrentPointer() {
        long document = description("rev-mysql-0001");
        long v1 = edit(document, " 제목 ", "첫 본문\n\n  둘째 줄 ", T0);

        assertThat(revisionRow(v1)).containsEntry("revision_no", 1).containsEntry("title", " 제목 ")
                .containsEntry("body", "첫 본문\n\n  둘째 줄 ").containsEntry("source_type", "MANUAL_EDIT")
                .containsEntry("ai_job_id", null).containsEntry("composition_version", null)
                .containsEntry("confirmed_at", null).containsEntry("created", "2026-11-27 01:00:00.123456");
        assertThat(documentRow(document)).containsEntry("current_revision_id", v1)
                .containsEntry("confirmed_revision_id", null).containsEntry("version", 1L)
                .containsEntry("updated", "2026-11-27 01:00:00.123456");

        Map<String, Object> first = revisionRow(v1);
        long v2 = edit(document, " 제목 ", "고친 본문", T1);
        assertThat(revisionRow(v2)).containsEntry("revision_no", 2);
        assertThat(revisionRow(v1)).as("earlier version unchanged").isEqualTo(first);
        assertThat(documentRow(document)).containsEntry("current_revision_id", v2).containsEntry("version", 2L);

        ContentRevision reread = tx.execute(status -> revisions.findByIdAndDocumentId(v1, document).orElseThrow());
        assertThat(reread.getSourceType()).isEqualTo(RevisionSourceType.MANUAL_EDIT);
        assertThat(reread.getConfirmedAt()).isNull();
    }

    @Test void firstConfirmationUpdatesOnlyConfirmedAtAndRepeatsWriteNothing(CapturedOutput output) {
        long document = description("rev-mysql-0002");
        long v1 = edit(document, "제목", "본문", T0);

        int start = output.getOut().length();
        assertThat(confirm(document, T1)).isTrue();
        List<String> updates = updates(output, start);
        assertThat(updates).filteredOn(s -> s.startsWith("update content_revision"))
                .containsExactly("update content_revision set confirmed_at=? where content_revision_id=?");
        assertThat(revisionRow(v1)).containsEntry("confirmed_at", "2026-11-27 01:00:01.500000")
                .containsEntry("body", "본문").containsEntry("title", "제목");
        assertThat(documentRow(document)).containsEntry("current_revision_id", v1)
                .containsEntry("confirmed_revision_id", v1).containsEntry("version", 2L);

        int repeat = output.getOut().length();
        assertThat(confirm(document, T3)).as("repeated confirmation").isFalse();
        assertThat(updates(output, repeat)).as("no UPDATE at all").isEmpty();
        assertThat(revisionRow(v1)).as("first confirmation time kept after re-read")
                .containsEntry("confirmed_at", "2026-11-27 01:00:01.500000");
        assertThat(documentRow(document)).containsEntry("version", 2L);
    }

    @Test void editingAfterConfirmationKeepsTheConfirmedVersionAndItsTime() {
        long document = description("rev-mysql-0003");
        long v1 = edit(document, "제목", "확정 본문", T0);
        confirm(document, T1);
        Map<String, Object> confirmedV1 = revisionRow(v1);

        long v2 = edit(document, "제목", "확정 뒤 고친 본문", T2);
        assertThat(documentRow(document)).containsEntry("current_revision_id", v2)
                .containsEntry("confirmed_revision_id", v1).containsEntry("version", 3L);
        assertThat(revisionRow(v2)).containsEntry("confirmed_at", null);

        confirm(document, T3);
        assertThat(documentRow(document)).containsEntry("confirmed_revision_id", v2).containsEntry("version", 4L);
        assertThat(revisionRow(v1)).as("past confirmed version: body and confirmed_at kept").isEqualTo(confirmedV1);
        assertThat(revisionRow(v2)).containsEntry("confirmed_at", "2026-11-27 01:00:03.000000");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_revision WHERE content_document_id = ? "
                + "AND confirmed_at IS NOT NULL", Integer.class, document)).isEqualTo(2);
    }

    @Test void schemaRejectsADuplicateNumberAndPointersToAnotherDocumentsVersion() {
        long a = description("rev-mysql-0004");
        long b = description("rev-mysql-0005");
        long va = edit(a, "제목", "A", T0);
        long vb = edit(b, "제목", "B", T0);

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(1L, a).orElseThrow();
            revisions.saveAndFlush(ContentRevision.manualEdit(document, 1, "제목", "같은 번호", T1));
        })).rootCause().hasMessageContaining("uq_content_revision_document_no");
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> jdbc.update(
                "UPDATE content_document SET current_revision_id = ? WHERE content_document_id = ?", vb, a)))
                .hasMessageContaining("fk_content_document_current_revision");
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> jdbc.update(
                "UPDATE content_document SET confirmed_revision_id = ? WHERE content_document_id = ?", vb, a)))
                .hasMessageContaining("fk_content_document_confirmed_revision");
        assertThat(documentRow(a)).containsEntry("current_revision_id", va).containsEntry("confirmed_revision_id", null);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_revision WHERE content_document_id = ?",
                Integer.class, a)).isOne();
    }

    /** {@code version} is the optimistic lock: a writer that read the document before another commit fails. */
    @Test void staleDocumentWriteFailsOnTheVersion() throws Exception {
        long document = description("rev-mysql-0006");
        long v1 = edit(document, "제목", "본문", T0);
        long v2 = edit(document, "제목", "다른 본문", T1);
        var loaded = new CountDownLatch(1);
        var proceed = new CountDownLatch(1);
        var pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> stale = pool.submit(() -> tx.executeWithoutResult(status -> {
                ContentDocument read = em.find(ContentDocument.class, document);         // plain read, version 2
                ContentRevision first = revisions.findByIdAndDocumentId(v1, document).orElseThrow();
                loaded.countDown();
                await(proceed);
                read.moveCurrent(first, T3);
                em.flush();
            }));
            assertThat(loaded.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(confirm(document, T2)).as("committed meanwhile: version 3").isTrue();
            proceed.countDown();
            assertThatThrownBy(() -> stale.get(15, TimeUnit.SECONDS)).cause()
                    .isInstanceOfAny(OptimisticLockingFailureException.class, jakarta.persistence.OptimisticLockException.class);
        } finally {
            proceed.countDown();
            pool.shutdownNow();
        }
        assertThat(documentRow(document)).containsEntry("current_revision_id", v2)
                .containsEntry("confirmed_revision_id", v2).containsEntry("version", 3L);
    }

    /** A part unchanged: COMPOSED records move both pointers, keep their confirmed_at and stay the only results. */
    @Test void onboardingResultsAreUnchangedNextToProductDescriptionVersions() {
        long document = description("rev-mysql-0007");
        edit(document, "제목", "상품 소개", T0);
        confirm(document, T1);

        var first = tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "A", "result-v1", T0));
        Map<String, Object> composedV1 = revisionRow(first.revisionId());
        var second = tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "B", "result-v1", T2));
        var same = tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "B", "result-v1", T3));
        assertThat(same.created()).isFalse();
        assertThat(revisionRow(first.revisionId())).as("composed v1 untouched").isEqualTo(composedV1);
        assertThat(jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version FROM content_document "
                + "WHERE result_source = 'BRAND_DOCUMENT'")).containsEntry("current_revision_id", second.revisionId())
                .containsEntry("confirmed_revision_id", second.revisionId()).containsEntry("version", 2L);

        List<String> listed = tx.execute(status -> revisions.findResults(1L, null, null, PageRequest.of(0, 100))
                .map(r -> r.getContentDocument().getDocumentType().name()).getContent());
        assertThat(listed).as("the confirmed product description is a result since W2-7 (WU-03 변경), ordered by confirmedAt")
                .containsExactly("BRAND_DOCUMENT", "PRODUCT_DESCRIPTION", "BRAND_DOCUMENT");
        List<?> heads = tx.execute(status -> documents.findResultHeads(1L));
        assertThat(heads).hasSize(1);
    }

    // ---- helpers --------------------------------------------------------------------------------------

    /** The W1-2 write sequence: lock the document, MAX+1, INSERT the MANUAL_EDIT version, move current. */
    private long edit(long documentId, String title, String body, Instant at) {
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

    private boolean confirm(long documentId, Instant at) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(1L, documentId).orElseThrow();
            ContentRevision current = revisions.findByIdAndDocumentId(document.getCurrentRevisionId(), documentId).orElseThrow();
            boolean changed = document.confirmCurrent(current, at);
            documents.flush();
            return changed;
        }));
    }

    private long description(String key) {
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
        return id;
    }

    private Map<String, Object> revisionRow(long id) {
        return jdbc.queryForMap("SELECT revision_no, title, body, source_type, ai_job_id, composition_version, "
                + "DATE_FORMAT(confirmed_at, '%Y-%m-%d %H:%i:%s.%f') AS confirmed_at, "
                + "DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s.%f') AS created FROM content_revision WHERE content_revision_id = ?", id);
    }

    private Map<String, Object> documentRow(long id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, "
                + "DATE_FORMAT(updated_at, '%Y-%m-%d %H:%i:%s.%f') AS updated FROM content_document WHERE content_document_id = ?", id);
    }

    private static List<String> updates(CapturedOutput output, int start) {
        List<String> statements = new ArrayList<>();
        for (String line : output.getOut().substring(start).split("\\R")) {
            int at = line.indexOf("org.hibernate.SQL");
            if (at < 0) continue;
            String sql = line.substring(line.indexOf(" : ", at) + 3).trim().toLowerCase(Locale.ROOT);
            if (sql.startsWith("update ")) statements.add(sql);
        }
        return statements;
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
