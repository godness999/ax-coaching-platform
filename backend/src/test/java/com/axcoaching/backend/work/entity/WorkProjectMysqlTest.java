package com.axcoaching.backend.work.entity;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/**
 * Flyway V6 and the {@link WorkProject} mapping against the isolated {@code ax_coaching_isolated_test}
 * schema only (no production repository yet: EntityManager + flush/clear + re-read). Every rejected
 * statement runs in its own transaction, so a failed transaction is never reused.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class WorkProjectMysqlTest {
    private static final Instant T0 = Instant.parse("2026-11-23T01:02:03.123456789Z");
    private static final Instant T0_STORED = Instant.parse("2026-11-23T01:02:03.123456Z");
    private static final Instant T1 = Instant.parse("2026-11-23T02:03:04.654321987Z");
    private static final Instant T1_STORED = Instant.parse("2026-11-23T02:03:04.654321Z");
    private static final String HASH = "a".repeat(64);

    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void createdWithoutProductIsDraftStepZeroVersionZeroWithUtcMicroseconds() {
        long id = create(WorkProject.WorkType.SNS_IMAGE, null, null, "work-mysql-key-000001");

        WorkProject work = reread(id);
        assertThat(work.getWorkType()).isEqualTo(WorkProject.WorkType.SNS_IMAGE);
        assertThat(work.getStatus()).isEqualTo(WorkProject.Status.DRAFT);
        assertThat(work.getStep()).isZero();
        assertThat(work.getVersion()).isZero();
        assertThat(work.getTitle()).isNull();
        assertThat(work.getProductId()).isNull();
        assertThat(work.getContext()).isNull();
        assertThat(work.getConcept()).isNull();
        assertThat(work.getCreatedAt()).isEqualTo(T0_STORED);
        assertThat(work.getUpdatedAt()).isEqualTo(T0_STORED);
        assertThat(jdbc.queryForMap("SELECT work_type, status, step, version, creator_profile_id, "
                + "DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s.%f') AS created FROM work_project WHERE work_project_id = ?", id))
                .containsEntry("work_type", "SNS_IMAGE").containsEntry("status", "DRAFT")
                .containsEntry("step", 0).containsEntry("version", 0L).containsEntry("creator_profile_id", 1L)
                .as("UTC wall clock with microseconds").containsEntry("created", "2026-11-23 01:02:03.123456");
    }

    @Test void everyWorkTypeRoundTrips() {
        int n = 0;
        for (WorkProject.WorkType type : WorkProject.WorkType.values()) {
            long id = create(type, null, "작업", "work-mysql-type-%06d".formatted(n++));
            assertThat(reread(id).getWorkType()).isEqualTo(type);
        }
    }

    @Test void productIsLinkedChangedAndClearedById() {
        long first = product("work-mysql-product-0001");
        long second = product("work-mysql-product-0002");
        long id = create(WorkProject.WorkType.DETAIL_PAGE, first, "유기 그릇 상세페이지", "work-mysql-key-000002");
        assertThat(reread(id).getProductId()).isEqualTo(first);

        assertThat(change(id, "유기 그릇 상세페이지", second, null, null, 0, T1)).isTrue();
        assertThat(reread(id).getProductId()).isEqualTo(second);

        assertThat(change(id, "유기 그릇 상세페이지", null, null, null, 0, T1.plusSeconds(1))).isTrue();
        assertThat(reread(id).getProductId()).isNull();
        assertThat(jdbc.queryForObject("SELECT product_id FROM work_project WHERE work_project_id = ?", Long.class, id))
                .isNull();
    }

    @Test void realChangeIncrementsVersionAndUpdatedAt() {
        long productId = product("work-mysql-product-0003");
        long id = create(WorkProject.WorkType.WEB_LAYOUT, productId, "웹 시안", "work-mysql-key-000003");

        assertThat(change(id, "웹 시안", productId, "작은 선물을 찾는 분께", "제작 과정 중심", 3, T1)).isTrue();

        WorkProject work = reread(id);
        assertThat(work.getVersion()).isEqualTo(1L);
        assertThat(work.getUpdatedAt()).isEqualTo(T1_STORED);
        assertThat(work.getCreatedAt()).as("unchanged").isEqualTo(T0_STORED);
        assertThat(work.draft()).isEqualTo(
                new WorkProject.Draft("웹 시안", productId, "작은 선물을 찾는 분께", "제작 과정 중심", 3));
    }

    @Test void identicalSaveIsNoOpKeepingVersionAndUpdatedAt() {
        long productId = product("work-mysql-product-0004");
        long id = create(WorkProject.WorkType.PRINT, productId, "명함", "work-mysql-key-000004");
        change(id, "명함", productId, "공방 소개", null, 1, T1);

        // A fresh product reference with the same ID must not be treated as a change.
        assertThat(change(id, "명함", productId, "공방 소개", null, 1, T1.plusSeconds(60))).isFalse();

        WorkProject work = reread(id);
        assertThat(work.getVersion()).isEqualTo(1L);
        assertThat(work.getUpdatedAt()).isEqualTo(T1_STORED);
    }

    @Test void tinyintStepMapsTheWholeStoredRange() {
        long id = create(WorkProject.WorkType.DETAIL_PAGE, null, "작업", "work-mysql-key-000005");
        assertThat(change(id, "작업", null, null, null, WorkProject.MAX_STORED_STEP, T1)).isTrue();
        assertThat(reread(id).getStep()).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT DATA_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = 'work_project' AND COLUMN_NAME = 'step'", String.class)).isEqualTo("tinyint");
    }

    @Test void duplicateCreationKeyIsRejectedByUniqueThroughTheEntity() {
        create(WorkProject.WorkType.DETAIL_PAGE, null, "작업", "work-mysql-key-000006");

        assertThatThrownBy(() -> create(WorkProject.WorkType.PRINT, null, "다른 작업", "work-mysql-key-000006"))
                .rootCause().hasMessageContaining("uq_work_project_creation_idempotency_key");
        assertThat(rows()).isOne();

        create(WorkProject.WorkType.PRINT, null, "다른 작업", "WORK-MYSQL-KEY-000006");
        assertThat(rows()).as("ASCII binary: the key is case-sensitive").isEqualTo(2);
    }

    @Test void databaseRejectsInvalidCodesStepsVersionAndReferences() {
        long id = create(WorkProject.WorkType.DETAIL_PAGE, null, "작업", "work-mysql-key-000007");

        rejects("ck_work_project_work_type", "UPDATE work_project SET work_type = 'POSTER' WHERE work_project_id = ?", id);
        rejects("ck_work_project_work_type", "UPDATE work_project SET work_type = 'detail_page' WHERE work_project_id = ?", id);
        rejects("ck_work_project_status", "UPDATE work_project SET status = 'DONE' WHERE work_project_id = ?", id);
        rejects("ck_work_project_step", "UPDATE work_project SET step = 8 WHERE work_project_id = ?", id);
        rejects("ck_work_project_step", "UPDATE work_project SET step = -1 WHERE work_project_id = ?", id);
        rejects("ck_work_project_version", "UPDATE work_project SET version = -1 WHERE work_project_id = ?", id);
        rejects("fk_work_project_product", "UPDATE work_project SET product_id = 999999999 WHERE work_project_id = ?", id);
        rejects("fk_work_project_creator_profile",
                "UPDATE work_project SET creator_profile_id = 999999999 WHERE work_project_id = ?", id);
        rejects("creation_request_hash", "UPDATE work_project SET creation_request_hash = NULL WHERE work_project_id = ?", id);
        rejects("creation_idempotency_key",
                "UPDATE work_project SET creation_idempotency_key = NULL WHERE work_project_id = ?", id);

        assertThat(jdbc.queryForMap("SELECT work_type, status, step, version, product_id, creator_profile_id "
                + "FROM work_project WHERE work_project_id = ?", id))
                .as("every rejected statement rolled back")
                .containsEntry("work_type", "DETAIL_PAGE").containsEntry("status", "DRAFT").containsEntry("step", 0)
                .containsEntry("version", 0L).containsEntry("product_id", null).containsEntry("creator_profile_id", 1L);
    }

    @Test void referencedProductCannotBeDeleted() {
        long productId = product("work-mysql-product-0005");
        create(WorkProject.WorkType.DETAIL_PAGE, productId, "작업", "work-mysql-key-000008");
        rejects("fk_work_project_product", "DELETE FROM product WHERE product_id = ?", productId);
    }

    /** Persists in its own committed transaction and returns the generated ID. */
    private long create(WorkProject.WorkType type, Long productId, String title, String key) {
        return tx.execute(status -> {
            CreatorProfile profile = em.find(CreatorProfile.class, CreatorProfile.SINGLETON_ID);
            Product product = productId == null ? null : em.getReference(Product.class, productId);
            WorkProject work = new WorkProject(profile, type, product, title, key, HASH, T0);
            em.persist(work);
            em.flush();
            return work.getWorkProjectId();
        });
    }

    /** Applies a change in its own transaction with a fresh product reference. */
    private boolean change(long id, String title, Long productId, String context, String concept, int step,
            Instant at) {
        return tx.execute(status -> {
            WorkProject work = em.find(WorkProject.class, id);
            Product product = productId == null ? null : em.getReference(Product.class, productId);
            boolean changed = work.changeDraft(title, product, context, concept, step, at);
            em.flush();
            return changed;
        });
    }

    /** Flush + clear, then a new read in a new transaction (no first-level cache hit). */
    private WorkProject reread(long id) {
        return tx.execute(status -> {
            em.flush();
            em.clear();
            WorkProject work = em.find(WorkProject.class, id);
            assertThat(work).isNotNull();
            work.getProductId(); // resolve while the session is open
            return work;
        });
    }

    private long product(String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 120000, ?, ?, ?, ?)",
                key, HASH, "2026-11-23 00:00:00.000000", "2026-11-23 00:00:00.000000");
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    /** One statement per transaction; the failure must name the expected constraint or column. */
    private void rejects(String expected, String sql, Object... args) {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> jdbc.update(sql, args)))
                .as(sql).hasMessageContaining(expected);
    }

    private int rows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM work_project", Integer.class);
    }
}
