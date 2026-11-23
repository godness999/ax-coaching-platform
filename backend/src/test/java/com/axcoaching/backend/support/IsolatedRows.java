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

    /** Onboarding rows only (story answers, then the root). */
    public static void deleteOnboarding(JdbcTemplate jdbc) {
        requireIsolatedSchema(jdbc);
        jdbc.update("DELETE FROM story_answer");
        jdbc.update("DELETE FROM onboarding_progress");
    }

    /** Every row of the current tables, in FK order. */
    public static void deleteAll(JdbcTemplate jdbc) {
        deleteOnboarding(jdbc);
        jdbc.update("DELETE FROM creator_profile");
    }

    private static void requireIsolatedSchema(JdbcTemplate jdbc) {
        if (!IsolatedMysqlInitializer.SCHEMA.equals(jdbc.queryForObject("SELECT DATABASE()", String.class))) {
            throw new IllegalStateException("Refusing to delete rows outside the isolated test schema");
        }
    }
}
