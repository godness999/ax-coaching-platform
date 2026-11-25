package com.axcoaching.backend.writing.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.DocumentType;
import com.axcoaching.backend.writing.entity.ResultSource;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Isolated MySQL only (Flyway V7, {@code ddl-auto=validate}). Result documents and versions through the
 * repositories, the V7 constraints, the document lock and the D-RS-01 list query. {@link #record} follows
 * the record sequence the writing service will use (ERD 8.9) so the repository contract is exercised end
 * to end without the service; the onboarding root lock and the approval/acceptance transaction belong to
 * the service tests. Each test starts and ends without result rows.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ResultRepositoryMysqlTest {
    private static final Instant T1 = Instant.parse("2026-11-24T05:00:01.123456789Z");
    private static final Instant T2 = Instant.parse("2026-11-24T05:00:02Z");
    private static final Instant T3 = Instant.parse("2026-11-24T05:00:03Z");
    private static final String TS = "2026-11-24 05:00:00.000000";

    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManagerFactory emf;
    @PersistenceContext EntityManager em;

    @BeforeEach void clear() {
        IsolatedRows.deleteResults(jdbc);
    }

    @AfterEach void cleanUp() {
        IsolatedRows.deleteResults(jdbc);
        IsolatedRows.deleteProducts(jdbc);
    }

    /**
     * One record in its own transaction: lock the source's document; equal body to the confirmed version →
     * reuse it; otherwise insert the document on first use, insert MAX+1 and move both pointers.
     */
    private long record(ResultSource source, String body, Instant at) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findResultDocumentForUpdate(1L, source).orElse(null);
            if (document != null) {
                ContentRevision confirmed = revisions.findByIdAndDocumentId(
                        document.getConfirmedRevisionId(), document.getContentDocumentId()).orElseThrow();
                if (confirmed.hasBody(body)) return confirmed.getContentRevisionId();
            } else {
                document = documents.saveAndFlush(
                        ContentDocument.forResult(em.getReference(CreatorProfile.class, 1L), source, at));
            }
            int next = revisions.findMaxRevisionNo(document.getContentDocumentId()) + 1;
            ContentRevision revision = revisions.saveAndFlush(
                    ContentRevision.composed(document, next, "우리 공방 결과", body, "result-v1", at));
            document.recordComposed(revision, at);
            documents.flush();
            return revision.getContentRevisionId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private List<Map<String, Object>> versions(ResultSource source) {
        return jdbc.queryForList("SELECT r.content_revision_id, r.revision_no, r.title, r.body, r.confirmed_at, r.created_at "
                + "FROM content_revision r JOIN content_document d ON d.content_document_id = r.content_document_id "
                + "WHERE d.result_source = ? ORDER BY r.revision_no", source.name());
    }

    private Map<String, Object> document(ResultSource source) {
        return jdbc.queryForMap("SELECT content_document_id, document_type, current_revision_id, confirmed_revision_id, "
                + "version FROM content_document WHERE creator_profile_id = 1 AND result_source = ?", source.name());
    }

    @Test void migrationV7IsAppliedAndValidated() {
        // The context started with ddl-auto=validate, so the V7 entities match the applied tables. Later
        // migrations (V8: content_document.work_project_id) build on V7, so V7 is checked, not "the latest".
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1 "
                + "AND version = '7'", Integer.class)).isOne();
    }

    /** ERD-32/39: same body → no new version; A → B → A → v1/v2/v3; earlier rows unchanged. */
    @Test void sameBodyAddsNoVersionAndAToBToAKeepsEveryVersion() {
        long v1 = record(ResultSource.BRAND_DOCUMENT, "A", T1);
        List<Map<String, Object>> first = versions(ResultSource.BRAND_DOCUMENT);
        assertThat(document(ResultSource.BRAND_DOCUMENT)).containsEntry("version", 1L)
                .containsEntry("current_revision_id", v1).containsEntry("confirmed_revision_id", v1)
                .containsEntry("document_type", "BRAND_DOCUMENT");

        assertThat(record(ResultSource.BRAND_DOCUMENT, "A", T2)).as("same body: previous version reused").isEqualTo(v1);
        assertThat(versions(ResultSource.BRAND_DOCUMENT)).isEqualTo(first);
        assertThat(document(ResultSource.BRAND_DOCUMENT)).containsEntry("version", 1L);

        long v2 = record(ResultSource.BRAND_DOCUMENT, "B", T2);
        long v3 = record(ResultSource.BRAND_DOCUMENT, "A", T3);
        List<Map<String, Object>> all = versions(ResultSource.BRAND_DOCUMENT);
        assertThat(all).extracting(r -> r.get("revision_no")).containsExactly(1, 2, 3);
        assertThat(all).extracting(r -> r.get("body")).containsExactly("A", "B", "A");
        assertThat(all.getFirst()).as("v1 row is unchanged").isEqualTo(first.getFirst());
        assertThat(List.of(v1, v2, v3)).doesNotHaveDuplicates();
        assertThat(document(ResultSource.BRAND_DOCUMENT)).containsEntry("version", 3L)
                .containsEntry("current_revision_id", v3).containsEntry("confirmed_revision_id", v3);
    }

    /** ERD-33/42: each source is its own document and numbering, even with the same list category. */
    @Test void everySourceHasItsOwnDocumentAndVersionNumbers() {
        for (ResultSource source : ResultSource.values()) record(source, source.name() + " 본문", T1);
        record(ResultSource.CHECKPOINT_START, "다시 정리한 본문", T2);
        record(ResultSource.BRAND_FIRST_DOCUMENT, "첫 브랜드 문서 v2", T2);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_document", Integer.class)).isEqualTo(8);
        for (ResultSource source : ResultSource.values()) {
            int expected = source == ResultSource.CHECKPOINT_START || source == ResultSource.BRAND_FIRST_DOCUMENT ? 2 : 1;
            assertThat(versions(source)).as(source.name()).extracting(r -> r.get("revision_no"))
                    .hasSize(expected).startsWith(1);
            assertThat(document(source)).containsEntry("document_type", source.getDocumentType().name());
        }
        assertThat(versions(ResultSource.BRAND_DOCUMENT)).as("same category, other source untouched").hasSize(1);
    }

    /** ERD-41 (repository part): the document row lock serializes records of one source only. */
    @Test void documentLockBlocksTheSameSourceOnly() throws Exception {
        record(ResultSource.CHECKPOINT_ABOUT, "a", T1);
        record(ResultSource.CHECKPOINT_START, "s", T1);
        LockAssertions.assertBlocksCompetingTransaction(tx, jdbc,
                () -> documents.findResultDocumentForUpdate(1L, ResultSource.CHECKPOINT_ABOUT).orElseThrow());
        LockAssertions.assertDoesNotBlock(tx, jdbc,
                () -> documents.findResultDocumentForUpdate(1L, ResultSource.CHECKPOINT_ABOUT).orElseThrow(),
                () -> documents.findResultDocumentForUpdate(1L, ResultSource.CHECKPOINT_START).orElseThrow());
        tx.executeWithoutResult(status ->
                assertThat(documents.findResultDocumentForUpdate(1L, ResultSource.DESIGN_SYSTEM)).isEmpty());
        assertThat(revisions.findMaxRevisionNo(Long.MAX_VALUE)).as("no versions → 0").isZero();
    }

    /** D-RS-01: confirmed result versions only, confirmedAt then ID order, filters, paging, re-read. */
    @Test void resultListOrdersFiltersPagesAndExcludesNonResults() {
        long brand = record(ResultSource.BRAND_DOCUMENT, "브랜드", T2);
        long about = record(ResultSource.CHECKPOINT_ABOUT, "작가 정리", T1);
        long design = record(ResultSource.DESIGN_SYSTEM, "디자인", T2);
        long first = record(ResultSource.BRAND_FIRST_DOCUMENT, "첫 문서", T3);
        long brand2 = record(ResultSource.BRAND_DOCUMENT, "브랜드 v2", T3);

        // Not results: an unconfirmed product-text style version on a result document, and a product text.
        long brandDocument = (Long) document(ResultSource.BRAND_DOCUMENT).get("content_document_id");
        jdbc.update("INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, created_at) "
                + "VALUES (?, 99, '미확정', '미확정', 'MANUAL_EDIT', ?)", brandDocument, TS);
        jdbc.update("INSERT INTO product (creator_profile_id, created_at, updated_at) VALUES (1, ?, ?)", TS, TS);
        long product = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO content_document (creator_profile_id, product_id, document_type, created_at, updated_at) "
                + "VALUES (1, ?, 'PRODUCT_DESCRIPTION', ?, ?)", product, TS, TS);
        long productText = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, "
                + "confirmed_at, created_at) VALUES (?, 1, '상품 글', '상품 글', 'MANUAL_EDIT', ?, ?)", productText, TS, TS);
        long productRevision = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        List<Long> expected = List.of(about, Math.min(brand, design), Math.max(brand, design), first, brand2);
        tx.executeWithoutResult(status -> {
            Page<ContentRevision> all = revisions.findResults(1L, null, null, PageRequest.of(0, 100));
            assertThat(all.getContent()).extracting(ContentRevision::getContentRevisionId).isEqualTo(expected);
            assertThat(all.getTotalElements()).isEqualTo(5);
            assertThat(all.getContent()).allSatisfy(r -> {
                assertThat(emf.getPersistenceUnitUtil().isLoaded(r, "contentDocument")).as("fetched, no N+1").isTrue();
                assertThat(r.getContentDocument().getResultSource()).isNotNull();
            });
            assertThat(all.getContent()).extracting(r -> r.getContentDocument().getResultSource()).containsExactly(
                    ResultSource.CHECKPOINT_ABOUT,
                    brand < design ? ResultSource.BRAND_DOCUMENT : ResultSource.DESIGN_SYSTEM,
                    brand < design ? ResultSource.DESIGN_SYSTEM : ResultSource.BRAND_DOCUMENT,
                    ResultSource.BRAND_FIRST_DOCUMENT, ResultSource.BRAND_DOCUMENT);

            assertThat(revisions.findResults(1L, DocumentType.BRAND_DOCUMENT, null, PageRequest.of(0, 100)).getContent())
                    .as("both brand sources share the category").extracting(ContentRevision::getContentRevisionId)
                    .containsExactly(brand, first, brand2);
            assertThat(revisions.findResults(1L, null, ResultSource.BRAND_DOCUMENT, PageRequest.of(0, 100)).getContent())
                    .extracting(ContentRevision::getRevisionNo).as("all past versions").containsExactly(1, 2);
            assertThat(revisions.findResults(1L, DocumentType.STAGE_SUMMARY, ResultSource.BRAND_DOCUMENT,
                    PageRequest.of(0, 100)).getContent()).as("contradicting filters → empty").isEmpty();
            assertThat(revisions.findResults(2L, null, null, PageRequest.of(0, 100)).getTotalElements()).isZero();

            Page<ContentRevision> second = revisions.findResults(1L, null, null, PageRequest.of(1, 2));
            assertThat(second.getContent()).extracting(ContentRevision::getContentRevisionId)
                    .isEqualTo(expected.subList(2, 4));
            assertThat(second.getTotalElements()).isEqualTo(5);
            assertThat(second.getTotalPages()).isEqualTo(3);
            assertThat(second.hasNext()).isTrue();

            assertThat(revisions.findResultById(1L, about)).get()
                    .satisfies(r -> assertThat(emf.getPersistenceUnitUtil().isLoaded(r, "contentDocument")).isTrue())
                    .extracting(ContentRevision::getBody).isEqualTo("작가 정리");
            assertThat(revisions.findResultById(1L, productRevision)).as("product text is not a result").isEmpty();
            assertThat(revisions.findResultById(2L, about)).isEmpty();
        });
        tx.executeWithoutResult(status -> assertThat(revisions.findResults(1L, null, null, PageRequest.of(0, 100))
                .getContent()).as("re-read in a new transaction").extracting(ContentRevision::getContentRevisionId)
                .isEqualTo(expected));
    }

    /** ERD-10/33/38 and the V7 CHECKs, each as a separate rejected statement. */
    @Test void constraintsRejectInconsistentRows() {
        long brand = record(ResultSource.BRAND_DOCUMENT, "브랜드", T1);
        long about = record(ResultSource.CHECKPOINT_ABOUT, "작가", T1);
        long brandDocument = (Long) document(ResultSource.BRAND_DOCUMENT).get("content_document_id");

        String insertDocument = "INSERT INTO content_document (creator_profile_id, document_type, result_source, "
                + "created_at, updated_at) VALUES (1, ?, ?, '" + TS + "', '" + TS + "')";
        rejects(insertDocument, "BRAND_DOCUMENT", "BRAND_DOCUMENT");                 // (profile, source) UNIQUE
        rejects(insertDocument, "BRAND_DOCUMENT", "DESIGN_SYSTEM");                  // source → type mapping
        rejects(insertDocument, "STAGE_SUMMARY", "BRAND_FIRST_DOCUMENT");
        rejects(insertDocument, "BRAND_DOCUMENT", null);                             // NULL source needs a product type
        rejects(insertDocument, "STAGE_SUMMARY", null);
        rejects(insertDocument, "PRODUCT_DESCRIPTION", "CHECKPOINT_START");
        rejects(insertDocument, "STAGE_SUMMARY", "checkpoint_start");                // codes are case sensitive
        rejects(insertDocument, "NOTES", null);
        rejects("INSERT INTO content_document (creator_profile_id, document_type, result_source, created_at, updated_at) "
                + "VALUES (2, 'STAGE_SUMMARY', 'CHECKPOINT_DESIGN', ?, ?)", TS, TS); // profile FK

        String insertRevision = "INSERT INTO content_revision (content_document_id, revision_no, title, body, "
                + "source_type, composition_version, confirmed_at, created_at) VALUES (?, ?, 't', 'b', ?, ?, ?, '" + TS + "')";
        rejects(insertRevision, brandDocument, 1, "COMPOSED", "result-v1", TS);     // (document, revision_no) UNIQUE
        rejects(insertRevision, brandDocument, 0, "COMPOSED", "result-v1", TS);     // revision_no >= 1
        rejects(insertRevision, brandDocument, 5, "COMPOSED", null, TS);            // COMPOSED needs a template version
        rejects(insertRevision, brandDocument, 5, "COMPOSED", "result-v1", null);   // COMPOSED is confirmed
        rejects(insertRevision, brandDocument, 5, "MANUAL_EDIT", "result-v1", TS);  // only COMPOSED has a template
        rejects(insertRevision, brandDocument, 5, "PASTED", null, TS);
        rejects(insertRevision, Long.MAX_VALUE, 1, "COMPOSED", "result-v1", TS);    // document FK

        rejects("UPDATE content_document SET current_revision_id = ? WHERE content_document_id = ?", about, brandDocument);
        rejects("UPDATE content_document SET confirmed_revision_id = ? WHERE content_document_id = ?", about, brandDocument);
        rejects("DELETE FROM content_revision WHERE content_revision_id = ?", brand); // pointed to (RESTRICT)
        rejects("DELETE FROM content_document WHERE content_document_id = ?", brandDocument);

        assertThat(document(ResultSource.BRAND_DOCUMENT)).containsEntry("confirmed_revision_id", brand);
        assertThat(versions(ResultSource.BRAND_DOCUMENT)).hasSize(1);
    }

    private void rejects(String sql, Object... args) {
        assertThatThrownBy(() -> jdbc.update(sql, args)).as(sql + " " + java.util.Arrays.toString(args))
                .isInstanceOf(DataAccessException.class);
    }
}
