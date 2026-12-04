package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/**
 * Isolated MySQL only (requires Flyway V4, which requires the product migration). Each test starts
 * without candidate/AI rows and restores startup rows through the real initializer afterwards.
 * Fixture rows are inserted with SQL so the queries are tested independently of the services.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ChoiceRepositoryMysqlTest {
    private static final Instant T0 = Instant.parse("2026-11-23T03:00:00.123456789Z");
    private static final String TS = "2026-11-23 03:00:00.000000";

    @Autowired ChoiceItemRepository items;
    @Autowired ChoiceCandidateRepository candidates;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManagerFactory emf;
    @Autowired OnboardingInitializer initializer;

    /** IDs created by {@link #fixtures()}: BRAND_STORY has bundles 1 (past) and 2 (current). */
    private record Fixture(long story, long direction, long job1, long job2, long job3,
                           long[] past, long[] current, long otherItemCandidate) {}

    @BeforeEach void clearChoiceRows() {
        IsolatedRows.deleteChoices(jdbc);
    }

    @AfterEach void restoreStartupRows() {
        IsolatedRows.deleteChoices(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    private long itemId(ChoiceItemKey key) {
        return jdbc.queryForObject("SELECT choice_item_id FROM choice_item WHERE creator_profile_id = 1 AND item_key = ?",
                Long.class, key.name());
    }

    private long insertJob(String key) {
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, "
                + "provider, model_name, status, created_at, updated_at) VALUES (1, 'BRAND_LAYER', ?, REPEAT('a', 64), "
                + "'{}', 'depth-template-v1', 'mock', 'depth-template-v1', 'PENDING', ?, ?)", key, TS, TS);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private long insertCandidate(long itemId, int generationNo, int candidateNo, long jobId, String original) {
        jdbc.update("INSERT INTO choice_candidate (choice_item_id, generation_no, candidate_no, title, original_text, "
                + "ai_job_id, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                itemId, generationNo, candidateNo, "후보 " + candidateNo, original, jobId, TS);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private Fixture fixtures() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM choice_item", Integer.class)).isZero();
        items.insertInitialRowsIfAbsent(T0);
        long story = itemId(ChoiceItemKey.BRAND_STORY);
        long direction = itemId(ChoiceItemKey.DIRECTION);
        long job1 = insertJob("test-choice-job-0001");
        long job2 = insertJob("test-choice-job-0002");
        long job3 = insertJob("test-choice-job-0003");
        long[] past = new long[3];
        long[] current = new long[3];
        // Reverse insertion order proves that bundles are ordered by candidate_no, not by ID.
        for (int no = 2; no >= 0; no--) past[no] = insertCandidate(story, 1, no, job1, "old " + no);
        for (int no = 2; no >= 0; no--) current[no] = insertCandidate(story, 2, no, job2, "new " + no);
        long other = insertCandidate(direction, 1, 0, job3, "direction 0");
        jdbc.update("UPDATE choice_item SET current_generation_no = 2, basis_hash = REPEAT('b', 64) "
                + "WHERE choice_item_id = ?", story);
        jdbc.update("UPDATE choice_item SET current_generation_no = 1, basis_hash = REPEAT('c', 64) "
                + "WHERE choice_item_id = ?", direction);
        return new Fixture(story, direction, job1, job2, job3, past, current, other);
    }

    private void rejects(String sql, Object... args) {
        assertThatThrownBy(() -> jdbc.update(sql, args)).as(sql).isInstanceOf(DataAccessException.class);
    }

    @Test void initialRowsAreAddedOnceWithFixedGroupOrderAndKeepState() {
        tx.executeWithoutResult(status -> {
            assertThat(items.findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.DIRECTION))
                    .as("reads and locks never create rows").isEmpty();
            items.insertInitialRowsIfAbsent(T0);
            for (ChoiceItemKey key : ChoiceItemKey.values()) {
                Map<String, Object> row = jdbc.queryForMap("SELECT item_group, sort_order, current_generation_no, "
                        + "basis_hash, selected_candidate_id, approved_at, pending_ai_job_id, version "
                        + "FROM choice_item WHERE creator_profile_id = 1 AND item_key = ?", key.name());
                assertThat(row.get("item_group")).as(key.name()).isEqualTo(key.getGroup().name());
                assertThat(((Number) row.get("sort_order")).intValue()).isEqualTo(key.getSortOrder());
                assertThat(((Number) row.get("version")).longValue()).isZero();
                assertThat(row.get("current_generation_no")).isNull();
                assertThat(row.get("basis_hash")).isNull();
                assertThat(row.get("selected_candidate_id")).isNull();
                assertThat(row.get("approved_at")).isNull();
                assertThat(row.get("pending_ai_job_id")).isNull();
            }
            jdbc.update("UPDATE choice_item SET approved_at = ?, version = 3 WHERE item_key = 'DIRECTION'", TS);
            var before = jdbc.queryForList("SELECT * FROM choice_item ORDER BY choice_item_id");
            items.insertInitialRowsIfAbsent(Instant.parse("2026-11-24T00:00:00Z"));
            assertThat(jdbc.queryForList("SELECT * FROM choice_item ORDER BY choice_item_id"))
                    .as("re-running keeps existing rows byte-for-byte").isEqualTo(before);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM choice_item", Integer.class)).isEqualTo(13);
            status.setRollbackOnly();
        });
    }

    @Test void candidateLookupsAreScopedToTheItemAndExposeBundleNumbers() {
        tx.executeWithoutResult(status -> {
            Fixture f = fixtures();
            ChoiceItem item = items.findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.BRAND_STORY).orElseThrow();
            assertThat(emf.getPersistenceUnitUtil().isLoaded(item, "creatorProfile")).isFalse();
            assertThat(items.findByProfileAndItemKeyForUpdate(2L, ChoiceItemKey.BRAND_STORY)).isEmpty();

            assertThat(candidates.findByItemAndIdForUpdate(f.story(), f.otherItemCandidate()))
                    .as("another item's candidate → 404").isEmpty();
            assertThat(candidates.findByItemAndIdForUpdate(f.story(), 999_999_999L)).as("unknown → 404").isEmpty();
            ChoiceCandidate past = candidates.findByItemAndIdForUpdate(f.story(), f.past()[0]).orElseThrow();
            assertThat(item.isCurrentGeneration(past.getGenerationNo())).as("past bundle → 409").isFalse();
            ChoiceCandidate current = candidates.findByItemAndIdForUpdate(f.story(), f.current()[1]).orElseThrow();
            assertThat(item.isCurrentGeneration(current.getGenerationNo())).isTrue();

            assertThat(candidates.findBundle(f.story(), 2)).extracting(ChoiceCandidate::getOriginalText)
                    .containsExactly("new 0", "new 1", "new 2");
            assertThat(candidates.findBundle(f.story(), 1)).extracting(ChoiceCandidate::getCandidateNo)
                    .as("earlier bundle is preserved").containsExactly(0, 1, 2);
            assertThat(candidates.findBundle(f.story(), 3)).isEmpty();
            assertThat(candidates.findMaxGenerationNo(f.story())).isEqualTo(2);
            assertThat(candidates.findMaxGenerationNo(itemId(ChoiceItemKey.DESIGN_STYLE))).isZero();
            status.setRollbackOnly();
        });
    }

    @Test void bundleReadDoesNotLoadTheItem() {
        tx.executeWithoutResult(status -> {
            Fixture f = fixtures();
            var bundle = candidates.findBundle(f.story(), 2);
            assertThat(bundle).hasSize(3);
            for (ChoiceCandidate c : bundle) {
                assertThat(emf.getPersistenceUnitUtil().isLoaded(c, "choiceItem")).isFalse();
            }
            status.setRollbackOnly();
        });
    }

    @Test void selectionsOfAGroupComeInOneOrderedQueryWithEffectiveText() {
        tx.executeWithoutResult(status -> {
            Fixture f = fixtures();
            long mission = itemId(ChoiceItemKey.BRAND_MISSION);
            long essence = itemId(ChoiceItemKey.BRAND_ESSENCE);
            long m = insertCandidate(mission, 1, 0, insertJob("test-choice-job-0004"), "미션 원문");
            long e = insertCandidate(essence, 1, 0, insertJob("test-choice-job-0005"), "에센스 원문");
            jdbc.update("UPDATE choice_candidate SET edited_text = '고친 문장', edited_at = ? WHERE choice_candidate_id = ?", TS, m);
            jdbc.update("UPDATE choice_candidate SET edited_text = '', edited_at = ? WHERE choice_candidate_id = ?", TS, e);
            jdbc.update("UPDATE choice_item SET current_generation_no = 1, basis_hash = REPEAT('d', 64), "
                    + "selected_candidate_id = ?, approved_at = ? WHERE choice_item_id = ?", m, TS, mission);
            jdbc.update("UPDATE choice_item SET current_generation_no = 1, basis_hash = REPEAT('e', 64), "
                    + "selected_candidate_id = ? WHERE choice_item_id = ?", e, essence);
            jdbc.update("UPDATE choice_item SET selected_candidate_id = ? WHERE choice_item_id = ?", f.current()[2], f.story());

            var brand = items.findSelectionsByGroup(1L, ChoiceItemGroup.BRAND);
            assertThat(brand).extracting(ChoiceSelection::itemKey).containsExactly(
                    ChoiceItemKey.BRAND_MISSION, ChoiceItemKey.BRAND_ESSENCE, ChoiceItemKey.BRAND_STORY,
                    ChoiceItemKey.BRAND_TARGET, ChoiceItemKey.BRAND_POSITIONING, ChoiceItemKey.BRAND_VOICE,
                    ChoiceItemKey.BRAND_VISUAL);
            assertThat(brand).extracting(ChoiceSelection::text)
                    .as("edit wins, \"\" edit is kept, else original, no selection → \"\"")
                    .containsExactly("고친 문장", "", "new 2", "", "", "", "");
            assertThat(brand).extracting(ChoiceSelection::approved)
                    .containsExactly(true, false, false, false, false, false, false);
            assertThat(brand).extracting(ChoiceSelection::selectedGenerationNo)
                    .containsExactly(1, 1, 2, null, null, null, null);
            assertThat(brand).extracting(ChoiceSelection::selectedCandidateNo)
                    .as("DESIGN signature input (API 8.4)").containsExactly(0, 0, 2, null, null, null, null);
            assertThat(brand).extracting(ChoiceSelection::selectedTitle)
                    .as("DESIGN result body/summary input (API 8.5)")
                    .containsExactly("후보 0", "후보 0", "후보 2", null, null, null, null);
            assertThat(items.findSelectionsByGroup(1L, ChoiceItemGroup.DESIGN)).hasSize(5)
                    .allSatisfy(s -> assertThat(s.text()).isEmpty());
            assertThat(items.findSelectionsByGroup(2L, ChoiceItemGroup.BRAND)).isEmpty();
            status.setRollbackOnly();
        });
    }

    /** D-CH-05: the approved item's whole group, in sort order, locked together; other groups stay free. */
    @Test void groupLockReturnsTheGroupInSortOrderAndBlocksItsItems() throws Exception {
        tx.executeWithoutResult(status -> items.insertInitialRowsIfAbsent(T0));
        tx.executeWithoutResult(status -> {
            assertThat(items.findGroupForUpdate(1L, ChoiceItemGroup.BRAND)).extracting(ChoiceItem::getItemKey)
                    .containsExactly(ChoiceItemKey.BRAND_MISSION, ChoiceItemKey.BRAND_ESSENCE, ChoiceItemKey.BRAND_STORY,
                            ChoiceItemKey.BRAND_TARGET, ChoiceItemKey.BRAND_POSITIONING, ChoiceItemKey.BRAND_VOICE,
                            ChoiceItemKey.BRAND_VISUAL);
            assertThat(items.findGroupForUpdate(1L, ChoiceItemGroup.DESIGN)).extracting(ChoiceItem::getSortOrder)
                    .containsExactly(0, 1, 2, 3, 4);
            assertThat(items.findGroupForUpdate(1L, ChoiceItemGroup.DIRECTION)).hasSize(1);
            assertThat(items.findGroupForUpdate(2L, ChoiceItemGroup.BRAND)).isEmpty();
        });
        LockAssertions.assertBlocks(tx, jdbc, () -> items.findGroupForUpdate(1L, ChoiceItemGroup.BRAND),
                () -> items.findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.BRAND_VISUAL));
        LockAssertions.assertDoesNotBlock(tx, jdbc, () -> items.findGroupForUpdate(1L, ChoiceItemGroup.BRAND),
                () -> items.findGroupForUpdate(1L, ChoiceItemGroup.DESIGN));
    }

    @Test void pendingJobLookupFindsOnlyTheItemStillWaitingForThatJob() {
        tx.executeWithoutResult(status -> {
            Fixture f = fixtures();
            jdbc.update("UPDATE choice_item SET pending_ai_job_id = ? WHERE choice_item_id = ?", f.job3(), f.story());
            assertThat(items.findByPendingAiJobIdForUpdate(1L, f.job3())).get()
                    .extracting(ChoiceItem::getItemKey).isEqualTo(ChoiceItemKey.BRAND_STORY);
            assertThat(items.findByPendingAiJobIdForUpdate(1L, f.job1()))
                    .as("replaced/cleared pointer → result not applied").isEmpty();
            status.setRollbackOnly();
        });
    }

    @Test void databaseRejectsInvalidItemsCandidatesAndForeignKeys() {
        tx.executeWithoutResult(status -> {
            Fixture f = fixtures();
            long design = itemId(ChoiceItemKey.DESIGN_STYLE);
            // ERD-26: the selected candidate must belong to the same item (composite FK).
            rejects("UPDATE choice_item SET selected_candidate_id = ? WHERE choice_item_id = ?",
                    f.otherItemCandidate(), f.story());
            rejects("UPDATE choice_item SET selected_candidate_id = 999999999 WHERE choice_item_id = ?", f.story());
            assertThat(jdbc.update("UPDATE choice_item SET selected_candidate_id = ? WHERE choice_item_id = ?",
                    f.past()[0], f.story())).as("past bundle is a service 409, not a DB error").isEqualTo(1);

            rejects("UPDATE choice_item SET item_key = 'brand_story' WHERE choice_item_id = ?", f.story());
            rejects("UPDATE choice_item SET item_group = 'OTHER' WHERE choice_item_id = ?", f.story());
            rejects("UPDATE choice_item SET sort_order = 7 WHERE choice_item_id = ?", f.story());
            rejects("UPDATE choice_item SET current_generation_no = 0 WHERE choice_item_id = ?", f.story());
            rejects("UPDATE choice_item SET basis_hash = NULL WHERE choice_item_id = ?", f.story());
            rejects("UPDATE choice_item SET current_generation_no = 1 WHERE choice_item_id = ?", design);
            rejects("UPDATE choice_item SET version = -1 WHERE choice_item_id = ?", f.story());
            rejects("UPDATE choice_item SET creator_profile_id = 2 WHERE choice_item_id = ?", f.story());
            rejects("UPDATE choice_item SET item_key = 'BRAND_MISSION' WHERE choice_item_id = ?", f.story());
            rejects("UPDATE choice_item SET sort_order = 0 WHERE choice_item_id = ?", f.story());
            rejects("UPDATE choice_item SET pending_ai_job_id = 999999999 WHERE choice_item_id = ?", f.story());
            assertThat(jdbc.update("UPDATE choice_item SET pending_ai_job_id = ? WHERE choice_item_id = ?",
                    f.job3(), f.story())).isEqualTo(1);
            rejects("UPDATE choice_item SET pending_ai_job_id = ? WHERE choice_item_id = ?", f.job3(), f.direction());

            String insert = "INSERT INTO choice_candidate (choice_item_id, generation_no, candidate_no, title, "
                    + "original_text, ai_job_id, created_at) VALUES (?, ?, ?, '제목', '원문', ?, ?)";
            rejects(insert, f.story(), 3, 3, f.job1(), TS);
            rejects(insert, f.story(), 0, 0, f.job1(), TS);
            rejects(insert, f.story(), 2, 0, f.job2(), TS);
            rejects(insert, f.story(), 3, 0, 999_999_999L, TS);
            rejects(insert, 999_999_999L, 1, 0, f.job1(), TS);
            rejects("UPDATE choice_candidate SET edited_text = '편집' WHERE choice_candidate_id = ?", f.current()[0]);
            rejects("UPDATE choice_candidate SET edited_at = ? WHERE choice_candidate_id = ?", TS, f.current()[0]);

            // RESTRICT: referenced jobs and items cannot be deleted.
            rejects("DELETE FROM ai_job WHERE ai_job_id = ?", f.job1());
            rejects("DELETE FROM choice_item WHERE choice_item_id = ?", f.story());
            status.setRollbackOnly();
        });
    }

    @Test void itemLockBlocksCompetingTransaction() throws Exception {
        tx.executeWithoutResult(status -> fixtures());
        LockAssertions.assertBlocksCompetingTransaction(tx, jdbc,
                () -> items.findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.BRAND_STORY).orElseThrow());
    }

    @Test void pendingLookupLockBlocksCompetingTransaction() throws Exception {
        long job = tx.execute(status -> {
            Fixture f = fixtures();
            jdbc.update("UPDATE choice_item SET pending_ai_job_id = ? WHERE choice_item_id = ?", f.job3(), f.story());
            return f.job3();
        });
        LockAssertions.assertBlocksCompetingTransaction(tx, jdbc,
                () -> items.findByPendingAiJobIdForUpdate(1L, job).orElseThrow());
    }

    @Test void candidateLockBlocksCompetingTransaction() throws Exception {
        Fixture f = tx.execute(status -> fixtures());
        LockAssertions.assertBlocksCompetingTransaction(tx, jdbc,
                () -> candidates.findByItemAndIdForUpdate(f.story(), f.current()[0]).orElseThrow());
    }
}
