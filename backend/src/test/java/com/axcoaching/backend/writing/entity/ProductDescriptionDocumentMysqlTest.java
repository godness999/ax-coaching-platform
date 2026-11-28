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
import com.axcoaching.backend.writing.repository.ResultHeadRow;
import com.axcoaching.backend.writing.service.RecordedResult;
import com.axcoaching.backend.writing.service.ResultRecorder;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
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
 * Flyway V8 and the W1 {@link ContentDocument} mapping against the isolated {@code ax_coaching_isolated_test}
 * schema only (ERD 4.9, ERD-49/50/51/52; API B13.3). There is no product-description repository or service
 * yet (W1-1 next units), so documents are written through the EntityManager with flush/clear and re-read; the
 * onboarding result path uses the existing {@link ResultRecorder} and repositories unchanged. The context
 * started with {@code ddl-auto=validate}, so the entity mapping matches the migrated table. Every rejected
 * statement runs in its own transaction.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionDocumentMysqlTest {
    private static final Instant T0 = Instant.parse("2026-11-26T03:00:00.123456789Z");
    private static final Instant T0_STORED = Instant.parse("2026-11-26T03:00:00.123456Z");
    private static final Instant T1 = Instant.parse("2026-11-26T03:00:01Z");
    private static final String STAMP = "2026-11-26 00:00:00.000000";

    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;
    @Autowired ResultRecorder recorder;
    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired Flyway flyway;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    /** ERD-49: V8 is the latest applied migration and adds exactly the contracted column, UNIQUE and FK. */
    @Test void migrationV8AddsANullableUniqueRestrictWorkDraftReference() {
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = 1 "
                + "ORDER BY installed_rank", String.class)).containsExactly("1", "2", "3", "4", "5", "6", "7", "8");
        assertThat(jdbc.queryForMap("SELECT DATA_TYPE, IS_NULLABLE, COLUMN_DEFAULT FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'content_document' AND COLUMN_NAME = 'work_project_id'"))
                .containsEntry("DATA_TYPE", "bigint").containsEntry("IS_NULLABLE", "YES").containsEntry("COLUMN_DEFAULT", null);
        assertThat(jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = 'content_document' AND INDEX_NAME = 'uq_content_document_work_project' AND NON_UNIQUE = 0",
                String.class)).containsExactly("work_project_id");
        assertThat(jdbc.queryForMap("SELECT REFERENCED_TABLE_NAME, UPDATE_RULE, DELETE_RULE "
                + "FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() "
                + "AND CONSTRAINT_NAME = 'fk_content_document_work_project'"))
                .containsEntry("REFERENCED_TABLE_NAME", "work_project")
                .containsEntry("UPDATE_RULE", "RESTRICT").containsEntry("DELETE_RULE", "RESTRICT");
    }

    /**
     * W1-1-6, read-only: the applied history of the isolated schema is exactly V1~V8, all successful, nothing
     * pending, and every stored checksum matches the migration file now on the classpath (Flyway validate).
     * Applying V1~V8 to an empty schema is not done here: the isolated profile forbids clean/drop/schema
     * creation and tests may only reset rows.
     */
    @Test void appliedHistoryIsV1ToV8WithMatchingChecksums() {
        var validation = flyway.validateWithResult();
        assertThat(validation.validationSuccessful).as(String.valueOf(validation.invalidMigrations)).isTrue();
        assertThat(flyway.info().applied()).extracting(info -> info.getVersion().getVersion())
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8");
        assertThat(flyway.info().applied()).allMatch(info -> info.getState().isApplied() && !info.getState().isFailed());
        assertThat(flyway.info().pending()).isEmpty();
        for (MigrationInfo info : flyway.info().applied()) {
            assertThat(info.getChecksum()).as("V" + info.getVersion()).isNotNull();
        }
    }

    /** V8 keeps every V7 constraint and index of content_document and adds no CHECK (service invariants). */
    @Test void migrationV8KeepsTheV7ConstraintsAndIndexes() {
        assertThat(jdbc.queryForList("SELECT CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'content_document' AND CONSTRAINT_TYPE = 'CHECK'",
                String.class)).containsExactlyInAnyOrder("ck_content_document_type", "ck_content_document_result_source",
                "ck_content_document_source_type", "ck_content_document_version");
        assertThat(jdbc.queryForList("SELECT CONSTRAINT_NAME FROM information_schema.REFERENTIAL_CONSTRAINTS "
                + "WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'content_document'", String.class))
                .containsExactlyInAnyOrder("fk_content_document_profile", "fk_content_document_product",
                        "fk_content_document_current_revision", "fk_content_document_confirmed_revision",
                        "fk_content_document_work_project");
        assertThat(jdbc.queryForList("SELECT DISTINCT INDEX_NAME FROM information_schema.STATISTICS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'content_document'", String.class))
                .containsExactlyInAnyOrder("PRIMARY", "uq_content_document_profile_source", "ix_content_document_product_list",
                        "ix_content_document_current_revision", "ix_content_document_confirmed_revision",
                        "uq_content_document_work_project");
    }

    @Test void productDescriptionIsStoredEmptyWithItsWorkDraftAndProduct() {
        long productId = product("doc-mysql-product-0001");
        long workId = work(productId, "doc-mysql-work-000001");

        long documentId = createDescription(workId, productId, T0);

        assertThat(jdbc.queryForMap("SELECT creator_profile_id, product_id, work_project_id, document_type, result_source, "
                + "funding_plan_id, current_revision_id, confirmed_revision_id, archived_at, version, "
                + "DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s.%f') AS created, "
                + "DATE_FORMAT(updated_at, '%Y-%m-%d %H:%i:%s.%f') AS updated "
                + "FROM content_document WHERE content_document_id = ?", documentId))
                .containsEntry("creator_profile_id", 1L).containsEntry("product_id", productId)
                .containsEntry("work_project_id", workId).containsEntry("document_type", "PRODUCT_DESCRIPTION")
                .containsEntry("result_source", null).containsEntry("funding_plan_id", null)
                .containsEntry("current_revision_id", null).containsEntry("confirmed_revision_id", null)
                .containsEntry("archived_at", null).containsEntry("version", 0L)
                .containsEntry("created", "2026-11-26 03:00:00.123456").containsEntry("updated", "2026-11-26 03:00:00.123456");

        ContentDocument reread = tx.execute(status -> {
            em.clear();
            ContentDocument document = em.find(ContentDocument.class, documentId);
            document.getWorkProjectId();
            document.getProductId();
            return document;
        });
        assertThat(reread.isWorkProductDescription()).isTrue();
        assertThat(reread.isResultDocument()).isFalse();
        assertThat(reread.getWorkProjectId()).isEqualTo(workId);
        assertThat(reread.getProductId()).isEqualTo(productId);
        assertThat(reread.getVersion()).isZero();
        assertThat(reread.getCreatedAt()).isEqualTo(T0_STORED).isEqualTo(reread.getUpdatedAt());
        assertThat(jdbc.queryForObject("SELECT version FROM work_project WHERE work_project_id = ?", Long.class, workId))
                .as("creating the document does not write the work draft row").isZero();
    }

    /** ERD-50: one document per work draft; two drafts of the same product each get their own document. */
    @Test void secondDocumentForTheSameWorkDraftIsRejectedButAnotherDraftOfTheSameProductIsNot() {
        long productId = product("doc-mysql-product-0002");
        long first = work(productId, "doc-mysql-work-000002");
        long second = work(productId, "doc-mysql-work-000003");
        createDescription(first, productId, T0);

        assertThatThrownBy(() -> createDescription(first, productId, T1))
                .rootCause().hasMessageContaining("uq_content_document_work_project");
        assertThat(count("content_document WHERE work_project_id = " + first)).isOne();

        createDescription(second, productId, T1);
        assertThat(count("content_document WHERE product_id = " + productId)).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT work_project_id FROM content_document WHERE product_id = ? "
                + "ORDER BY work_project_id", Long.class, productId)).containsExactly(first, second);
    }

    /** A missing work draft is rejected by the FK; a referenced work draft cannot be deleted (ERD-52). */
    @Test void foreignKeyRejectsUnknownWorkDraftsAndProtectsReferencedOnes() {
        long productId = product("doc-mysql-product-0003");
        long workId = work(productId, "doc-mysql-work-000004");
        long documentId = createDescription(workId, productId, T0);

        rejects("fk_content_document_work_project",
                "UPDATE content_document SET work_project_id = 999999999 WHERE content_document_id = ?", documentId);
        rejects("fk_content_document_work_project", "INSERT INTO content_document (creator_profile_id, product_id, "
                + "work_project_id, document_type, created_at, updated_at) VALUES (1, ?, 999999999, 'PRODUCT_DESCRIPTION', ?, ?)",
                productId, STAMP, STAMP);
        rejects("fk_content_document_work_project", "DELETE FROM work_project WHERE work_project_id = ?", workId);
        rejects("fk_content_document_work_project",
                "UPDATE work_project SET work_project_id = 999999999 WHERE work_project_id = ?", workId);

        assertThat(jdbc.queryForObject("SELECT work_project_id FROM content_document WHERE content_document_id = ?",
                Long.class, documentId)).as("every rejected statement rolled back").isEqualTo(workId);
        assertThat(count("content_document")).isOne();
    }

    /**
     * Regression (ERD-51): onboarding result documents keep {@code work_project_id = NULL}, the existing
     * {@link ResultRecorder} still creates/reuses/adds versions, and the result queries (D-RS-01,
     * {@code resultHeads}, the source lock) never see a product description.
     */
    @Test void onboardingResultRecordingIsUnchangedAndNeverSeesProductDescriptions() {
        long productId = product("doc-mysql-product-0004");
        long workId = work(productId, "doc-mysql-work-000005");
        long descriptionId = createDescription(workId, productId, T0);

        RecordedResult first = record("브랜드 문서 A", T0);
        RecordedResult same = record("브랜드 문서 A", T1);
        RecordedResult changed = record("브랜드 문서 B", T1);
        assertThat(first.created()).isTrue();
        assertThat(same.created()).as("same body reuses the confirmed version").isFalse();
        assertThat(same.revisionId()).isEqualTo(first.revisionId());
        assertThat(changed.created()).isTrue();

        assertThat(jdbc.queryForMap("SELECT work_project_id, product_id, document_type, result_source, version "
                + "FROM content_document WHERE result_source = 'BRAND_DOCUMENT'"))
                .containsEntry("work_project_id", null).containsEntry("product_id", null)
                .containsEntry("document_type", "BRAND_DOCUMENT").containsEntry("version", 2L);

        List<String> listed = tx.execute(status -> revisions.findResults(1L, null, null, PageRequest.of(0, 100))
                .map(r -> r.getContentDocument().getDocumentType().name()).getContent());
        assertThat(listed).containsExactly("BRAND_DOCUMENT", "BRAND_DOCUMENT");
        List<ResultHeadRow> heads = tx.execute(status -> documents.findResultHeads(1L));
        assertThat(heads).extracting(ResultHeadRow::resultSource).containsExactly(ResultSource.BRAND_DOCUMENT);
        assertThat(heads).extracting(ResultHeadRow::revisionId).containsExactly(changed.revisionId());

        assertThat(jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version FROM content_document "
                + "WHERE content_document_id = ?", descriptionId))
                .as("the product description is untouched by result recording")
                .containsEntry("current_revision_id", null).containsEntry("confirmed_revision_id", null)
                .containsEntry("version", 0L);
    }

    /** The persisted work draft and product rows, loaded in the same transaction as the new document. */
    private long createDescription(long workId, long productId, Instant at) {
        Long id = tx.execute(status -> {
            WorkProject work = em.find(WorkProject.class, workId);
            Product product = em.find(Product.class, productId);
            ContentDocument document = ContentDocument.forProductDescription(work, product, at);
            em.persist(document);
            em.flush();
            return document.getContentDocumentId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private RecordedResult record(String body, Instant at) {
        return tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "우리 공방 브랜드 문서", body,
                "result-v1", at));
    }

    private long product(String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 120000, ?, ?, ?, ?)",
                key, "a".repeat(64), STAMP, STAMP);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private long work(long productId, String key) {
        return tx.execute(status -> {
            WorkProject work = new WorkProject(em.find(CreatorProfile.class, CreatorProfile.SINGLETON_ID),
                    WorkProject.WorkType.DETAIL_PAGE, em.getReference(Product.class, productId), "유기 그릇 상세페이지",
                    key, "b".repeat(64), T0);
            em.persist(work);
            em.flush();
            return work.getWorkProjectId();
        });
    }

    /** One statement per transaction; the failure must name the expected constraint. */
    private void rejects(String expected, String sql, Object... args) {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> jdbc.update(sql, args)))
                .as(sql).hasMessageContaining(expected);
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }
}
