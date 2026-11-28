package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import jakarta.persistence.EntityManagerFactory;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/**
 * Isolated MySQL only. Server-start initialization fills the onboarding tables, so each test first
 * clears onboarding rows of the isolated schema (never creator_profile) and the real initializer
 * restores them afterwards.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class OnboardingRepositoryMysqlTest {
    @Autowired OnboardingProgressRepository progress;
    @Autowired StoryAnswerRepository answers;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManagerFactory emf;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach void clearOnboardingRows() {
        IsolatedRows.deleteOnboarding(jdbc);
    }

    @AfterEach void restoreStartupRows() {
        IsolatedRows.deleteOnboarding(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    private void requireEmpty() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM onboarding_progress", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM story_answer", Integer.class)).isZero();
    }

    private void insertFixtures() {
        requireEmpty();
        jdbc.update("INSERT INTO onboarding_progress (onboarding_progress_id, creator_profile_id, created_at, updated_at) "
                + "VALUES (1, 1, '2026-11-23 00:00:00', '2026-11-23 00:00:00')");
        // Reverse insertion order proves that queries use sort_order rather than generated IDs.
        for (int i = 4; i >= 0; i--) {
            var key = StoryQuestionKey.values()[i];
            jdbc.update("INSERT INTO story_answer (creator_profile_id, question_key, sort_order, answer_text, "
                    + "detail_text, skipped, created_at, updated_at) VALUES (1, ?, ?, ?, ?, TRUE, "
                    + "'2026-11-23 00:00:00', '2026-11-23 00:00:00')",
                    key.name(), key.getSortOrder(), "  original " + i + "  ", "detail\n" + i);
        }
    }

    @Test void missingReadsAndLocksNeverCreateRows() {
        tx.executeWithoutResult(status -> {
            requireEmpty();
            assertThat(progress.findByProfileId(1L)).isEmpty();
            assertThat(progress.findByProfileIdForUpdate(1L)).isEmpty();
            assertThat(answers.findByProfileAndQuestionKey(1L, StoryQuestionKey.ORIGIN)).isEmpty();
            assertThat(answers.findByProfileAndQuestionKeyForUpdate(1L, StoryQuestionKey.ORIGIN)).isEmpty();
            assertThat(answers.findByProfileOrderBySortOrder(1L)).isEmpty();
            requireEmpty();
            status.setRollbackOnly();
        });
    }

    @Test void scopedOrderedReadsKeepSkippedTextAndDoNotLoadProfileOrChangeVersions() {
        tx.executeWithoutResult(status -> {
            insertFixtures();
            var before = jdbc.queryForList("SELECT * FROM story_answer ORDER BY sort_order");
            var rootBefore = jdbc.queryForMap("SELECT * FROM onboarding_progress");
            var root = progress.findByProfileIdForUpdate(1L).orElseThrow();
            assertThat(emf.getPersistenceUnitUtil().isLoaded(root, "creatorProfile")).isFalse();
            var rows = answers.findByProfileOrderBySortOrder(1L);
            assertThat(rows).extracting(a -> a.getQuestionKey()).containsExactly(StoryQuestionKey.values());
            for (var a : rows) {
                assertThat(a.isSkipped()).isTrue();
                assertThat(a.getAnswerText()).isEqualTo("  original " + a.getSortOrder() + "  ");
                assertThat(a.getDetailText()).isEqualTo("detail\n" + a.getSortOrder());
                assertThat(a.getVersion()).isZero();
                assertThat(emf.getPersistenceUnitUtil().isLoaded(a, "creatorProfile")).isFalse();
            }
            assertThat(answers.findByProfileAndQuestionKeyForUpdate(1L, StoryQuestionKey.ORIGIN)).isPresent();
            assertThat(answers.findByProfileAndQuestionKey(2L, StoryQuestionKey.ORIGIN)).isEmpty();
            assertThat(answers.findByProfileAndQuestionKeyForUpdate(2L, StoryQuestionKey.ORIGIN)).isEmpty();
            assertThat(answers.findByProfileOrderBySortOrder(2L)).isEmpty();
            answers.flush();
            progress.flush();
            assertThat(jdbc.queryForList("SELECT * FROM story_answer ORDER BY sort_order")).isEqualTo(before);
            assertThat(jdbc.queryForMap("SELECT * FROM onboarding_progress")).isEqualTo(rootBefore);
            status.setRollbackOnly();
        });
    }

    @Test void databaseRejectsInvalidCodesOrderSummaryVersionForeignKeysAndDuplicates() {
        tx.executeWithoutResult(status -> {
            insertFixtures();
            for (String sql : new String[]{
                    "UPDATE story_answer SET question_key='origin' WHERE sort_order=0",
                    "UPDATE story_answer SET sort_order=5 WHERE sort_order=0",
                    "UPDATE story_answer SET summary_text='summary' WHERE sort_order=0",
                    "UPDATE story_answer SET summarized_at='2026-11-23 00:00:00' WHERE sort_order=0",
                    "UPDATE story_answer SET version=-1 WHERE sort_order=0",
                    "UPDATE story_answer SET creator_profile_id=2 WHERE sort_order=0",
                    "UPDATE story_answer SET question_key='PRINCIPLE' WHERE sort_order=0",
                    "UPDATE story_answer SET sort_order=1 WHERE sort_order=0",
                    "UPDATE onboarding_progress SET onboarding_progress_id=2",
                    "UPDATE onboarding_progress SET creator_profile_id=2"}) {
                assertThatThrownBy(() -> jdbc.update(sql)).as(sql).isInstanceOf(DataAccessException.class);
            }
            status.setRollbackOnly();
        });
    }

    @Test void rootLockBlocksCompetingTransaction() throws Exception {
        verifyLock(() -> progress.findByProfileIdForUpdate(1L).orElseThrow());
    }

    @Test void answerLockBlocksCompetingTransaction() throws Exception {
        // Isolates this query's lock; production callers must acquire the root first.
        verifyLock(() -> answers.findByProfileAndQuestionKeyForUpdate(1L, StoryQuestionKey.ORIGIN).orElseThrow());
    }

    private void verifyLock(Runnable acquire) throws Exception {
        // The fixture transaction must commit so both independent transactions see the rows.
        tx.executeWithoutResult(status -> insertFixtures());
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var holder = pool.submit(() -> tx.executeWithoutResult(status -> {
                acquire.run();
                locked.countDown();
                try {
                    if (!release.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Lock test timed out");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                jdbc.execute("SET SESSION innodb_lock_wait_timeout = 1");
                try { acquire.run(); }
                finally { jdbc.execute("SET SESSION innodb_lock_wait_timeout = DEFAULT"); }
            })).isInstanceOf(PessimisticLockingFailureException.class);
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
            tx.executeWithoutResult(status -> acquire.run());
        } finally {
            release.countDown();
            pool.shutdown();
            if (!pool.awaitTermination(20, TimeUnit.SECONDS)) throw new IllegalStateException("Lock holder still running");
            // Only rows created after requireEmpty(), in the dedicated test schema.
            tx.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM story_answer WHERE creator_profile_id=1");
                jdbc.update("DELETE FROM onboarding_progress WHERE onboarding_progress_id=1");
            });
        }
    }
}
