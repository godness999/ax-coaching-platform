package com.axcoaching.backend.support;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import java.sql.SQLException;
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
 * 격리 스키마에서 기존 결과물과 V9 검토가 함께 있을 때의 정리 순서를 검증한다.
 * 사진은 메타데이터만 만들며 FK 검사는 실행 전후에 켜 둔다.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class IsolatedRowsMysqlTest {
    private static final String STAMP = "2026-11-23 04:00:00.000000";
    private static final String[] TABLES = {
            "content_review_suggestion", "content_review", "onboarding_checkpoint", "content_revision",
            "content_document", "work_project", "product_image_original", "product_image", "ai_job", "product",
            "choice_candidate", "choice_item", "story_answer", "onboarding_progress", "user_account", "creator_profile"};

    @Autowired JdbcTemplate jdbc;
    @Autowired OnboardingInitializer initializer;

    /** 각 사례의 시작과 끝에 실제 초기화로 공통 격리 상태를 복원한다. */
    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    /** FK가 각 부모 삭제를 막는 상태에서 공통 정리가 전부 지우고 초기화가 시작 행을 복원한다. */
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
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, product_id, purpose, idempotency_key, request_hash, input_snapshot, "
                + "prompt_version, provider, model_name, created_at, updated_at) VALUES (1, ?, 'PRODUCT_DESCRIPTION', "
                + "'rows-product-job-0001', REPEAT('b', 64), '{}', 'v1', 'mock', 'm', ?, ?)", productId, STAMP, STAMP);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, "
                + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (1, 'DETAIL_PAGE', "
                + "'유기 그릇 상세페이지', ?, 'rows-work-key-000001', REPEAT('c', 64), ?, ?)", productId, STAMP, STAMP);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, 'PRINT', 'rows-work-key-000002', "
                + "REPEAT('d', 64), ?, ?)", STAMP, STAMP);
        long workId = id("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = 'rows-work-key-000001'");
        var fixtures = new ReviewMysqlFixtures(jdbc);
        long document = fixtures.document(productId, workId);
        long source = fixtures.revision(document, 1, "MANUAL_EDIT");
        long applied = fixtures.revision(document, 2, "REVIEW_APPLIED");
        long reviewJob = fixtures.job(productId, "CONTENT_REVIEW");
        long review = fixtures.review(source, reviewJob, STAMP);
        fixtures.suggestion(review, 1, "APPLIED", applied);
        jdbc.update("UPDATE content_revision SET confirmed_at = ? WHERE content_revision_id = ?", STAMP, source);
        jdbc.update("UPDATE content_document SET current_revision_id = ?, confirmed_revision_id = ? "
                + "WHERE content_document_id = ?", applied, source, document);
        // AUTH-FINAL: V10 계정은 프로필을 RESTRICT FK로 참조한다. 공통 정리가 계정을 프로필보다 먼저 지우는지 함께 본다.
        jdbc.update("INSERT INTO user_account (login_id, password_hash, creator_profile_id, created_at, updated_at) "
                + "VALUES ('rows-account', 'not-a-real-hash', 1, ?, ?)", STAMP, STAMP);
        assertThat(jdbc.queryForObject("SELECT @@SESSION.foreign_key_checks", Integer.class)).isOne();
        assertThat(count("content_review")).isOne();
        assertThat(count("content_review_suggestion")).isOne();
        assertThat(count("content_revision")).isEqualTo(2);
        assertThat(count("onboarding_checkpoint")).isEqualTo(5);
        rejectParentDelete("DELETE FROM content_review WHERE content_review_id = ?", review,
                "fk_content_review_suggestion_review");
        rejectParentDelete("DELETE FROM ai_job WHERE ai_job_id = ?", reviewJob, "fk_content_review_ai_job");
        assertThat(count("content_document WHERE work_project_id = " + workId)).as("work draft document").isOne();
        assertThatThrownBy(() -> jdbc.update("DELETE FROM work_project"))
                .as("the document's RESTRICT FK protects the work draft").isInstanceOf(DataIntegrityViolationException.class);

        assertThat(count("work_project WHERE product_id = " + productId)).as("work draft with a product").isOne();
        assertThat(count("work_project WHERE product_id IS NULL")).as("work draft without a product").isOne();
        assertThat(count("product_image_original")).isOne();
        assertThat(count("product_image")).isOne();
        assertThat(count("ai_job WHERE product_id = " + productId + " AND purpose = 'PRODUCT_DESCRIPTION'")).isOne();
        assertThat(count("ai_job WHERE product_id = " + productId + " AND purpose = 'CONTENT_REVIEW'")).isOne();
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
        assertThat(jdbc.queryForObject("SELECT @@SESSION.foreign_key_checks", Integer.class)).isOne();
        initializer.afterSingletonsInstantiated();
        assertThat(count("creator_profile WHERE creator_profile_id = 1 AND version = 0")).isOne();
        assertThat(count("onboarding_progress WHERE creator_profile_id = 1")).isOne();
        assertThat(count("story_answer")).isEqualTo(5);
        assertThat(count("choice_item")).isEqualTo(13);
        assertThat(count("onboarding_checkpoint")).isEqualTo(5);
        assertThat(count("content_review")).isZero();
        assertThat(count("content_review_suggestion")).isZero();
    }

    /** 결과 정리의 신규 FK 하위 행은 지우되 작업·상품·AI 작업 정리는 기존 별도 경로에 맡긴다. */
    @Test void deleteResultsKeepsProductWorkAndReviewJob() {
        var fixtures = new ReviewMysqlFixtures(jdbc);
        var document = fixtures.document();
        long source = fixtures.revision(document.documentId(), 1, "MANUAL_EDIT");
        long job = fixtures.job(document.productId(), "CONTENT_REVIEW");
        fixtures.suggestion(fixtures.review(source, job, STAMP), 1, "PENDING", null);

        IsolatedRows.deleteResults(jdbc);
        for (String table : new String[]{"content_review_suggestion", "content_review", "onboarding_checkpoint",
                "content_revision", "content_document"}) {
            assertThat(count(table)).as(table).isZero();
        }
        assertThat(count("work_project")).isOne();
        assertThat(count("product")).isOne();
        assertThat(count("ai_job WHERE ai_job_id = " + job)).isOne();
        assertThat(count("onboarding_progress")).isOne();
    }

    /**
     * AUTH-FINAL: 작업 전체 정리는 목적과 관계없이 모든 AI 작업(검토·소개글·문답)과 그 작업을 참조하는 결과·후보 행을 FK 순서로
     * 지우고, 상품·제작 작업·프로필·계정은 남긴다({@code AiJobRepositoryMysqlTest}의 독립 초기 상태용).
     */
    @Test void deleteAiJobsRemovesJobsOfEveryPurposeAndKeepsOwners() {
        var fixtures = new ReviewMysqlFixtures(jdbc);
        var document = fixtures.document();
        long source = fixtures.revision(document.documentId(), 1, "MANUAL_EDIT");
        fixtures.suggestion(fixtures.review(source, fixtures.job(document.productId(), "CONTENT_REVIEW"), STAMP),
                1, "PENDING", null);
        fixtures.job(document.productId(), "PRODUCT_DESCRIPTION");
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, "
                + "prompt_version, provider, model_name, created_at, updated_at) VALUES (1, 'BRAND_LAYER', "
                + "'rows-onboarding-job-01', REPEAT('e', 64), '{}', 'v1', 'mock', 'm', ?, ?)", STAMP, STAMP);
        jdbc.update("INSERT INTO user_account (login_id, password_hash, creator_profile_id, created_at, updated_at) "
                + "VALUES ('rows-account', 'not-a-real-hash', 1, ?, ?)", STAMP, STAMP);
        assertThat(count("ai_job")).isEqualTo(3);

        IsolatedRows.deleteAiJobs(jdbc);

        for (String table : new String[]{"ai_job", "content_review_suggestion", "content_review", "content_revision",
                "content_document", "choice_candidate"}) {
            assertThat(count(table)).as(table).isZero();
        }
        assertThat(count("product")).isOne();
        assertThat(count("work_project")).isOne();
        assertThat(count("user_account")).isOne();
        assertThat(count("creator_profile")).isOne();
    }

    /** 의도한 자식 FK의 MySQL 오류인지 확인해 다른 제약 실패를 걸러낸다. */
    private void rejectParentDelete(String sql, long id, String constraint) {
        assertThatThrownBy(() -> jdbc.update(sql, id)).isInstanceOfSatisfying(DataIntegrityViolationException.class,
                failure -> {
                    assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class, cause -> {
                        assertThat(cause.getErrorCode()).isEqualTo(1451);
                        assertThat(cause.getMessage()).contains(constraint);
                    });
                });
    }

    /** 기존 상품·사진·제작 작업의 키로 관련 행을 조회한다. */
    private long id(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    /** 정리 전후의 대상 행 수를 확인한다. */
    private int count(String tableAndFilter) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + tableAndFilter, Integer.class);
    }
}
