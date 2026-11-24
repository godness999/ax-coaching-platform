package com.axcoaching.backend.support;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Row resets for MySQL tests in the dedicated {@link IsolatedMysqlInitializer#SCHEMA} only. Deletes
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
     * Stage summaries and result documents/versions (Flyway V7). onboarding_checkpoint references
     * content_revision, and content_document's current/confirmed composite FKs reference its versions while
     * the versions reference the document, so: summaries, then the pointers are cleared, then versions and
     * documents. Run before products, AI jobs and the profile (document/version FKs).
     */
    public static void deleteResults(JdbcTemplate jdbc) {
        requireIsolatedSchema(jdbc);
        jdbc.update("DELETE FROM onboarding_checkpoint");
        jdbc.update("UPDATE content_document SET current_revision_id = NULL, confirmed_revision_id = NULL");
        jdbc.update("DELETE FROM content_revision");
        jdbc.update("DELETE FROM content_document");
    }

    /**
     * Candidate items/candidates and onboarding AI jobs (Flyway V4). choice_item and choice_candidate
     * reference each other (selected-candidate composite FK) and both reference ai_job, so the item
     * pointers are cleared first, then candidates, items and the onboarding-purpose jobs are deleted.
     */
    public static void deleteChoices(JdbcTemplate jdbc) {
        requireIsolatedSchema(jdbc);
        jdbc.update("UPDATE choice_item SET selected_candidate_id = NULL, pending_ai_job_id = NULL");
        jdbc.update("DELETE FROM choice_candidate");
        jdbc.update("DELETE FROM choice_item");
        jdbc.update("DELETE FROM ai_job WHERE purpose IN ('ONBOARDING_DIRECTION', 'BRAND_LAYER', 'DESIGN_ITEM')");
    }

    /**
     * Products and their photo rows (Flyway V3, V5), children first: replaced originals, current photos,
     * product-purpose AI jobs (ai_job.product_id), then products. Files under the image storage root are
     * not touched; tests that write files clean their own storage directory.
     */
    public static void deleteProducts(JdbcTemplate jdbc) {
        requireIsolatedSchema(jdbc);
        jdbc.update("DELETE FROM product_image_original");
        jdbc.update("DELETE FROM product_image");
        jdbc.update("DELETE FROM ai_job WHERE product_id IS NOT NULL");
        jdbc.update("DELETE FROM product");
    }

    /** Every row of the current tables, in FK order (work drafts reference product and creator_profile). */
    public static void deleteAll(JdbcTemplate jdbc) {
        deleteOnboarding(jdbc);
        jdbc.update("DELETE FROM work_project");
        deleteProducts(jdbc);
        jdbc.update("DELETE FROM creator_profile");
    }

    private static void requireIsolatedSchema(JdbcTemplate jdbc) {
        if (!IsolatedMysqlInitializer.SCHEMA.equals(jdbc.queryForObject("SELECT DATABASE()", String.class))) {
            throw new IllegalStateException("Refusing to delete rows outside the isolated test schema");
        }
    }
}
