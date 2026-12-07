package com.axcoaching.backend.support;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Row resets for MySQL tests in the allow-listed isolated schema named by {@code TEST_DB_URL} only
 * ({@link IsolatedMysqlInitializer#requireConnectedSchema}). Deletes
 * children before parents because story_answer/onboarding_progress reference creator_profile with
 * RESTRICT FKs (and server-start initialization now creates them). Each call re-checks the connected
 * schema so a misconfigured context can never delete development rows. Restore rows with the real
 * startup initializers, not with ad-hoc inserts.
 */
public final class IsolatedRows {
    private IsolatedRows() {}

    /** Onboarding rows only (summaries and result versions, candidate/AI rows, story answers, then the root). */
    public static void deleteOnboarding(JdbcTemplate jdbc) {
        deleteResults(jdbc);
        deleteChoices(jdbc);
        jdbc.update("DELETE FROM story_answer");
        jdbc.update("DELETE FROM onboarding_progress");
    }

    /**
     * 제안은 검토와 반영 버전을, 검토는 원문 버전과 AI 작업을 참조한다.
     * 제안과 검토를 먼저 지운 뒤 정리 확인을 지우고, 문서의 순환 FK 포인터를 비운 뒤 버전과 문서를 지운다.
     * 상품·AI 작업·프로필을 정리하기 전에 호출한다.
     */
    public static void deleteResults(JdbcTemplate jdbc) {
        requireIsolatedSchema(jdbc);
        // W3-1(V13): 구성 후보는 제작 작업과 AI 작업을 참조하므로 둘보다 먼저 지운다.
        jdbc.update("DELETE FROM work_composition_candidate");
        jdbc.update("DELETE FROM content_review_suggestion");
        jdbc.update("DELETE FROM content_review");
        jdbc.update("DELETE FROM onboarding_checkpoint");
        jdbc.update("UPDATE content_document SET current_revision_id = NULL, confirmed_revision_id = NULL");
        jdbc.update("DELETE FROM content_revision");
        jdbc.update("DELETE FROM content_document");
    }

    /**
     * Candidate items/candidates and onboarding AI jobs (Flyway V4). choice_item and choice_candidate
     * reference each other (selected-candidate composite FK) and both reference ai_job, so the item
     * pointers are cleared first, then candidates, items and the onboarding-purpose jobs are deleted.
     * 검토 작업(CONTENT_REVIEW)은 이 정리 범위에 포함되지 않는다.
     */
    public static void deleteChoices(JdbcTemplate jdbc) {
        requireIsolatedSchema(jdbc);
        jdbc.update("UPDATE choice_item SET selected_candidate_id = NULL, pending_ai_job_id = NULL");
        jdbc.update("DELETE FROM choice_candidate");
        jdbc.update("DELETE FROM choice_item");
        jdbc.update("DELETE FROM ai_job WHERE purpose IN ('ONBOARDING_DIRECTION', 'BRAND_LAYER', 'DESIGN_ITEM')");
    }

    /**
     * 목적과 관계없이 모든 AI 작업을 지운다(AUTH-FINAL). 작업을 참조하는 결과(검토·버전)와 후보 행을 먼저 정리한 뒤
     * 남은 작업(검토·소개글 작업 포함)을 지운다. 앞 시험 클래스가 남긴 작업에 기대지 않고 "작업 없음"에서 시작해야 하는
     * 시험이 쓴다. 상품·프로필·계정은 남긴다.
     */
    public static void deleteAiJobs(JdbcTemplate jdbc) {
        deleteResults(jdbc);
        deleteChoices(jdbc);
        jdbc.update("DELETE FROM ai_job");
    }

    /**
     * Products and their photo rows (Flyway V3, V5), children first: replaced originals, current photos,
     * product-purpose AI jobs (ai_job.product_id), then products. Files under the image storage root are
     * not touched; tests that write files clean their own storage directory.
     * 상품을 참조하는 제작 작업·문서와 검토 데이터를 먼저 정리한 뒤 호출한다.
     */
    public static void deleteProducts(JdbcTemplate jdbc) {
        requireIsolatedSchema(jdbc);
        jdbc.update("DELETE FROM product_image_original");
        jdbc.update("DELETE FROM product_image");
        jdbc.update("DELETE FROM ai_job WHERE product_id IS NOT NULL");
        jdbc.update("DELETE FROM product");
    }

    /**
     * FK 순서로 결과·문답·제작 작업·상품·계정·프로필을 정리한다. V10 {@code user_account}는 프로필을 RESTRICT로
     * 참조하므로 프로필보다 먼저 지운다. 테스트가 만든 추가 프로필(ID 2 이상)도 함께 지워지고, 프로필 1은 호출부가
     * 시작 초기화로 다시 만든다.
     */
    public static void deleteAll(JdbcTemplate jdbc) {
        deleteOnboarding(jdbc);
        jdbc.update("DELETE FROM work_project");
        deleteProducts(jdbc);
        jdbc.update("DELETE FROM user_account");
        jdbc.update("DELETE FROM creator_profile");
    }

    private static void requireIsolatedSchema(JdbcTemplate jdbc) {
        IsolatedMysqlInitializer.requireConnectedSchema(jdbc.queryForObject("SELECT DATABASE()", String.class));
    }
}
