package com.axcoaching.backend.support;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import static org.assertj.core.api.Assertions.*;

/**
 * {@link IsolatedRows#deleteAll} against populated rows of the current tables (Flyway V1~V6, plus a V8
 * work draft product description in content_document) in the
 * isolated {@code ax_coaching_isolated_test} schema only. Database rows only: no image files are written,
 * so the storage root is not involved. FK checks stay on; the RESTRICT FKs decide the delete order.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class IsolatedRowsMysqlTest {
    private static final String STAMP = "2026-11-23 04:00:00.000000";
    private static final String[] TABLES = {
            "content_document", "work_project", "product_image_original", "product_image", "ai_job", "product",
            "choice_candidate", "choice_item", "story_answer", "onboarding_progress", "creator_profile"};

    @Autowired JdbcTemplate jdbc;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void deleteAllRemovesPopulatedProductPhotoAndAiRowsWithForeignKeysOn() {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 120000, "
                + "'rows-product-key-0001', REPEAT('a', 64), ?, ?)", STAMP, STAMP);
        long productId = id("SELECT product_id FROM product WHERE creation_idempotency_key = 'rows-product-key-0001'");
        jdbc.update("INSERT INTO product_image (product_id, storage_key, original_filename, content_type, byte_size, "
                + "sort_order, cut_code, created_at, updated_at) VALUES (?, 'rows/current.png', 'current.png', "
                + "'image/png', 10, 0, 'FRONT', ?, ?)", productId, STAMP, STAMP);
        long imageId = id("SELECT product_image_id FROM product_image WHERE storage_key = 'rows/current.png'");
        jdbc.update("INSERT INTO product_image_original (product_image_id, storage_key, original_filename, "
                + "content_type, byte_size, uploaded_at, created_at) VALUES (?, 'rows/replaced.png', 'replaced.png', "
                + "'image/png', 20, ?, ?)", imageId, STAMP, STAMP);
        jdbc.update("INSERT INTO ai_job (product_id, purpose, idempotency_key, request_hash, input_snapshot, "
                + "prompt_version, provider, model_name, created_at, updated_at) VALUES (?, 'PRODUCT_DESCRIPTION', "
                + "'rows-product-job-0001', REPEAT('b', 64), '{}', 'v1', 'mock', 'm', ?, ?)", productId, STAMP, STAMP);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, "
                + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (1, 'DETAIL_PAGE', "
                + "'유기 그릇 상세페이지', ?, 'rows-work-key-000001', REPEAT('c', 64), ?, ?)", productId, STAMP, STAMP);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, 'PRINT', 'rows-work-key-000002', "
                + "REPEAT('d', 64), ?, ?)", STAMP, STAMP);
        long workId = id("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = 'rows-work-key-000001'");
        // V8: a work draft's product description references both the work draft and the product.
        jdbc.update("INSERT INTO content_document (creator_profile_id, product_id, work_project_id, document_type, "
                + "created_at, updated_at) VALUES (1, ?, ?, 'PRODUCT_DESCRIPTION', ?, ?)", productId, workId, STAMP, STAMP);
        assertThat(count("content_document WHERE work_project_id = " + workId)).as("work draft document").isOne();
        assertThatThrownBy(() -> jdbc.update("DELETE FROM work_project"))
                .as("the document's RESTRICT FK protects the work draft").isInstanceOf(DataIntegrityViolationException.class);

        assertThat(count("work_project WHERE product_id = " + productId)).as("work draft with a product").isOne();
        assertThat(count("work_project WHERE product_id IS NULL")).as("work draft without a product").isOne();
        assertThat(count("product_image_original")).isOne();
        assertThat(count("product_image")).isOne();
        assertThat(count("ai_job WHERE product_id = " + productId)).isOne();
        assertThat(count("product")).isOne();
        assertThat(count("creator_profile")).isOne();
        assertThat(count("story_answer")).as("startup onboarding rows").isEqualTo(5);
        assertThat(count("choice_item")).isEqualTo(13);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM product"))
                .as("RESTRICT FKs are active, so the order matters").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM product_image"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM creator_profile"))
                .isInstanceOf(DataIntegrityViolationException.class);

        IsolatedRows.deleteAll(jdbc);

        for (String table : TABLES) {
            assertThat(count(table)).as(table).isZero();
        }
    }

    private long id(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private int count(String tableAndFilter) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + tableAndFilter, Integer.class);
    }
}
