package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.CheckpointAcceptCommand;
import com.axcoaching.backend.onboarding.dto.CheckpointResponse;
import com.axcoaching.backend.onboarding.dto.CheckpointResult;
import com.axcoaching.backend.onboarding.dto.StoryAnswerPatchRequest;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.CheckpointStatus;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.onboarding.repository.OnboardingCheckpointRepository;
import com.axcoaching.backend.profile.dto.CreatorProfileResponse;
import com.axcoaching.backend.profile.dto.ProfilePatchRequest;
import com.axcoaching.backend.profile.service.CreatorProfileService;
import com.axcoaching.backend.profile.service.ProfileWriteLock;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.*;

/**
 * Isolated MySQL only. D-PF-02 takes the onboarding root before {@code creator_profile} (API 8.9), so a profile
 * change serializes with D-CP-01/02 and D-ST-01 on one row, through the real services and transactions.
 *
 * <p>Each race fixes its order explicitly: a {@link Holder} runs the first request in a transaction on its own
 * thread and keeps it open (locks held, nothing committed); the second request is started on another thread and
 * must still be waiting {@value #STILL_WAITING_MS} ms later; then the holder commits and the second request's
 * outcome is checked. Both orders are run for every pair. The test account cannot read
 * {@code performance_schema}/{@code INNODB_TRX}, so which rows a waiting request already holds is observed from a
 * third transaction with {@code FOR UPDATE NOWAIT} (it never waits: it fails at once when another transaction
 * holds the row). These tests fix the interleavings that matter; they are not a proof that no other interleaving
 * can deadlock (that rests on every creator_profile writer taking the root first, API 8.9).
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProfileOnboardingLockMysqlTest {
    private static final long STILL_WAITING_MS = 1500;
    private static final int ER_LOCK_NOWAIT = 3572;
    private static final String ROOT = "onboarding_progress WHERE onboarding_progress_id = 1";
    private static final String PROFILE = "creator_profile WHERE creator_profile_id = 1";

    @Autowired CreatorProfileService profiles;
    @Autowired ProfileWriteLock rootLock;
    @Autowired CheckpointService checkpoints;
    @Autowired CheckpointInputReader inputs;
    @Autowired OnboardingCheckpointRepository checkpointRows;
    @Autowired StoryAnswerService stories;
    @Autowired OnboardingInitializer initializer;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired JsonMapper mapper;

    private ExecutorService pool;

    @BeforeEach void freshRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        pool = Executors.newCachedThreadPool();
    }

    @AfterEach void restore() throws Exception {
        pool.shutdownNow();
        if (!pool.awaitTermination(30, SECONDS)) throw new IllegalStateException("lock test threads still running");
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // --- order control ----------------------------------------------------------------------------------

    /** Runs {@code work} in a transaction on its own thread and keeps that transaction open until {@link #commit}. */
    private final class Holder<T> {
        private final CountDownLatch locked = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final Future<T> result;

        Holder(Supplier<T> work) throws Exception {
            result = pool.submit(() -> tx.execute(status -> {
                T value = work.get();
                locked.countDown();
                await(release);
                return value;
            }));
            long deadline = System.nanoTime() + SECONDS.toNanos(10);
            while (!locked.await(20, MILLISECONDS)) {
                if (result.isDone()) result.get(); // surfaces the holder's own failure
                if (System.nanoTime() > deadline) throw new IllegalStateException("holder did not finish its work");
            }
        }

        T commit() throws Exception {
            release.countDown();
            return result.get(20, SECONDS);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, SECONDS)) throw new IllegalStateException("holder was never released");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private <T> Future<T> start(Callable<T> call) {
        return pool.submit(call);
    }

    private static void assertStillWaiting(Future<?> competitor) {
        assertThatThrownBy(() -> competitor.get(STILL_WAITING_MS, MILLISECONDS))
                .as("the second request must wait for the holder's root lock").isInstanceOf(TimeoutException.class);
    }

    /** Whether another transaction holds a lock on the row; checked with NOWAIT in a third transaction. */
    private boolean lockedElsewhere(String row) {
        try {
            tx.executeWithoutResult(status -> jdbc.queryForList("SELECT * FROM " + row + " FOR UPDATE NOWAIT"));
            return false;
        } catch (DataAccessException e) {
            if (e.getMostSpecificCause() instanceof SQLException sql && sql.getErrorCode() == ER_LOCK_NOWAIT) return true;
            throw e;
        }
    }

    private void awaitLockedElsewhere(String row) throws InterruptedException {
        long deadline = System.nanoTime() + SECONDS.toNanos(10);
        while (!lockedElsewhere(row)) {
            if (System.nanoTime() > deadline) throw new AssertionError("nobody took the lock on " + row);
            Thread.sleep(20);
        }
    }

    private static ApiException apiFailure(Future<?> request) {
        var thrown = catchThrowable(() -> request.get(20, SECONDS));
        assertThat(thrown).isInstanceOf(ExecutionException.class);
        assertThat(thrown.getCause()).isInstanceOf(ApiException.class);
        return (ApiException) thrown.getCause();
    }

    // --- fixtures ---------------------------------------------------------------------------------------

    private CreatorProfileResponse patchProfile(long expectedVersion, String fields) {
        return profiles.update(1L, mapper.readValue("{\"expectedVersion\":\"" + expectedVersion + "\"," + fields + "}",
                ProfilePatchRequest.class).toCommand());
    }

    private Map<String, Object> profileRow() {
        return jdbc.queryForMap("SELECT * FROM " + PROFILE);
    }

    /** ABOUT ready (creatorName + workField, profile version 1) and its summary built. */
    private CheckpointResponse readyAndBuiltAbout() {
        patchProfile(0, "\"creatorName\":\"유기\",\"workField\":\"칠보\"");
        return checkpoints.build(1L, CheckpointStage.ABOUT).checkpoint();
    }

    private CheckpointAcceptCommand acceptAbout(CheckpointResponse shown) {
        return new CheckpointAcceptCommand(CheckpointStage.ABOUT, Long.parseLong(shown.version()), shown.inputHash());
    }

    private String currentAboutHash() {
        return tx.execute(status -> inputs.read(1L, CheckpointStage.ABOUT).inputHash());
    }

    private CheckpointStatus aboutStatus() {
        return tx.execute(status -> checkpointRows.findByProfileAndStageForUpdate(1L, CheckpointStage.ABOUT)
                .orElseThrow().status(inputs.read(1L, CheckpointStage.ABOUT).inputHash()));
    }

    private int aboutResultDocuments() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM content_document WHERE result_source = 'CHECKPOINT_ABOUT'",
                Integer.class);
    }

    private StoryAnswerPatchResult patchStory(StoryQuestionKey key, String json) {
        return stories.patch(1L, mapper.readValue(json, StoryAnswerPatchRequest.class).toCommand(key.name()));
    }

    private Map<String, Object> storyRow(StoryQuestionKey key) {
        return jdbc.queryForMap("SELECT * FROM story_answer WHERE question_key = ?", key.name());
    }

    // --- lock order ---------------------------------------------------------------------------------------

    @Test void profilePatchTakesTheRootBeforeTheProfileRow() throws Exception {
        // The production root lock locks only the root row (no fetch join onto creator_profile).
        var root = new Holder<>(() -> { rootLock.acquire(1L); return null; });
        assertThat(lockedElsewhere(ROOT)).isTrue();
        assertThat(lockedElsewhere(PROFILE)).isFalse();
        // Root held elsewhere: D-PF-02 waits at its first lock and holds nothing on creator_profile meanwhile.
        var waiting = start(() -> patchProfile(0, "\"creatorName\":\"기다린 이름\""));
        assertStillWaiting(waiting);
        assertThat(lockedElsewhere(PROFILE)).as("no profile lock before the root").isFalse();
        assertThat(profileRow()).containsEntry("version", 0L).containsEntry("creator_name", null);
        root.commit();
        assertThat(waiting.get(20, SECONDS).version()).isEqualTo("1");

        // Profile row held elsewhere (e.g. an FK check of a product insert): D-PF-02 has already taken the root
        // and waits at the profile row, so onboarding writes queue behind it on the root.
        var profileRowHolder = new Holder<>(() -> jdbc.queryForList("SELECT * FROM " + PROFILE + " FOR UPDATE"));
        var second = start(() -> patchProfile(1, "\"workField\":\"유기 공예\""));
        awaitLockedElsewhere(ROOT);
        assertStillWaiting(second);
        assertThatThrownBy(() -> LockAssertions.withShortLockWait(tx, jdbc, () -> checkpoints.build(1L, CheckpointStage.ABOUT)))
                .as("an onboarding write waits on the root the PATCH holds").isInstanceOf(PessimisticLockingFailureException.class);
        profileRowHolder.commit();
        assertThat(second.get(20, SECONDS).version()).isEqualTo("2");
        assertThat(lockedElsewhere(ROOT)).as("released at commit").isFalse();
    }

    @Test void lockFailuresRollBackTheWholePatchAndReleaseTheRoot() throws Exception {
        assertThatThrownBy(() -> rootLock.acquire(1L)).as("MANDATORY: never locks outside the caller's transaction")
                .isInstanceOf(IllegalTransactionStateException.class);
        var before = profileRow();

        // Root lock timeout: nothing read or written.
        LockAssertions.whileHeld(tx, () -> jdbc.queryForList("SELECT * FROM " + ROOT + " FOR UPDATE"),
                () -> assertThatThrownBy(() -> LockAssertions.withShortLockWait(tx, jdbc,
                        () -> patchProfile(0, "\"creatorName\":\"바뀌면 안 됨\"")))
                        .isInstanceOf(PessimisticLockingFailureException.class));
        assertThat(profileRow()).isEqualTo(before);

        // Profile lock timeout after the root was taken: rolled back, and the root is free again even while the
        // profile holder is still running.
        LockAssertions.whileHeld(tx, () -> jdbc.queryForList("SELECT * FROM " + PROFILE + " FOR UPDATE"), () -> {
            assertThatThrownBy(() -> LockAssertions.withShortLockWait(tx, jdbc,
                    () -> patchProfile(0, "\"creatorName\":\"바뀌면 안 됨\"")))
                    .isInstanceOf(PessimisticLockingFailureException.class);
            assertThat(lockedElsewhere(ROOT)).isFalse();
        });
        assertThat(profileRow()).isEqualTo(before);
        assertThat(patchProfile(0, "\"creatorName\":\"유기\"").version()).isEqualTo("1");
    }

    // --- ① D-PF-02 × D-CP-02 (ABOUT) ---------------------------------------------------------------------

    @Test void aboutAcceptanceWaitingForAProfilePatchSeesTheNewInputsAndIs409() throws Exception {
        var shown = readyAndBuiltAbout();
        assertThat(shown.status()).isEqualTo("READY");

        var patch = new Holder<>(() -> patchProfile(1, "\"creatorName\":\"유기 명장\""));
        var accept = start(() -> checkpoints.accept(1L, acceptAbout(shown)));
        assertStillWaiting(accept);
        assertThat(patch.commit().version()).isEqualTo("2");

        var error = apiFailure(accept);
        assertThat(error.code()).isEqualTo(ErrorCode.CHECKPOINT_INPUT_CHANGED);
        assertThat(error.details()).containsEntry("currentInputHash", currentAboutHash());
        assertThat(currentAboutHash()).isNotEqualTo(shown.inputHash());
        assertThat(aboutStatus()).isEqualTo(CheckpointStatus.STALE);
        assertThat(aboutResultDocuments()).as("nothing recorded for the stale summary").isZero();

        // Rebuilt with the committed profile, the summary can be accepted.
        var rebuilt = checkpoints.build(1L, CheckpointStage.ABOUT).checkpoint();
        assertThat(rebuilt.sections().getFirst().body()).contains("유기 명장");
        assertThat(checkpoints.accept(1L, acceptAbout(rebuilt)).checkpoint().status()).isEqualTo("ACCEPTED");
    }

    @Test void aboutAcceptanceBeforeAProfilePatchBecomesNeedsRecheck() throws Exception {
        var shown = readyAndBuiltAbout();

        var accept = new Holder<>(() -> checkpoints.accept(1L, acceptAbout(shown)));
        var patch = start(() -> patchProfile(1, "\"creatorName\":\"유기 명장\""));
        assertStillWaiting(patch);
        CheckpointResult accepted = accept.commit();
        assertThat(accepted.checkpoint().status()).isEqualTo("ACCEPTED");
        assertThat(accepted.checkpoint().inputHash()).isEqualTo(shown.inputHash());
        assertThat(patch.get(20, SECONDS).version()).isEqualTo("2");

        assertThat(aboutStatus()).isEqualTo(CheckpointStatus.NEEDS_RECHECK);
        assertThat(aboutResultDocuments()).as("the accepted version is kept").isEqualTo(1);
        var resend = catchThrowable(() -> checkpoints.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT,
                Long.parseLong(accepted.checkpoint().version()), shown.inputHash())));
        assertThat(resend).isInstanceOf(ApiException.class);
        assertThat(((ApiException) resend).code()).as("not the repeat path: inputs changed")
                .isEqualTo(ErrorCode.CHECKPOINT_INPUT_CHANGED);
    }

    // --- ② D-PF-02 × D-CP-01 ---------------------------------------------------------------------------------

    @Test void buildWaitingForAProfilePatchHashesTheCommittedProfile() throws Exception {
        var first = readyAndBuiltAbout();

        var patch = new Holder<>(() -> patchProfile(1, "\"workshopName\":\"유기공방\""));
        var build = start(() -> checkpoints.build(1L, CheckpointStage.ABOUT));
        assertStillWaiting(build);
        patch.commit();

        var built = build.get(20, SECONDS).checkpoint();
        assertThat(built.inputHash()).isNotEqualTo(first.inputHash()).isEqualTo(currentAboutHash())
                .isEqualTo(built.currentInputHash());
        assertThat(built.status()).isEqualTo("READY");
        assertThat(checkpoints.accept(1L, acceptAbout(built)).checkpoint().status()).isEqualTo("ACCEPTED");
    }

    @Test void buildBeforeAProfilePatchCannotBeAcceptedWithItsOldHash() throws Exception {
        readyAndBuiltAbout();
        patchProfile(1, "\"region\":\"경기도 안성시\""); // inputs differ from the stored summary: the next build rebuilds

        var build = new Holder<>(() -> checkpoints.build(1L, CheckpointStage.ABOUT));
        var patch = start(() -> patchProfile(2, "\"creatorName\":\"유기 명장\""));
        assertStillWaiting(patch);
        var built = build.commit().checkpoint();
        assertThat(built.status()).isEqualTo("READY");
        assertThat(patch.get(20, SECONDS).version()).isEqualTo("3");

        assertThat(aboutStatus()).isEqualTo(CheckpointStatus.STALE);
        var error = catchThrowable(() -> checkpoints.accept(1L, acceptAbout(built)));
        assertThat(error).isInstanceOf(ApiException.class);
        assertThat(((ApiException) error).code()).isEqualTo(ErrorCode.CHECKPOINT_INPUT_CHANGED);
        assertThat(jdbc.queryForObject("SELECT accepted_at FROM onboarding_checkpoint WHERE stage_key = 'ABOUT'",
                Object.class)).isNull();
        assertThat(aboutResultDocuments()).isZero();
    }

    // --- ③ D-PF-02 × D-ST-01 ---------------------------------------------------------------------------------

    @Test void storyAnswerAndProfilePatchSerializeOnTheRootInBothOrders() throws Exception {
        // D-PF-02 first: D-ST-01 waits at the root, then both changes are kept.
        var patch = new Holder<>(() -> patchProfile(0, "\"creatorName\":\"유기\""));
        var story = start(() -> patchStory(StoryQuestionKey.ORIGIN,
                "{\"expectedVersion\":\"0\",\"answerText\":\"처음 배운 날이에요\"}"));
        assertStillWaiting(story);
        patch.commit();
        assertThat(story.get(20, SECONDS).storyAnswer().version()).isEqualTo("1");

        // D-ST-01 first (root → story_answer → DIRECTION item): D-PF-02 waits at the root.
        var answer = new Holder<>(() -> patchStory(StoryQuestionKey.PRINCIPLE,
                "{\"expectedVersion\":\"0\",\"answerText\":\"오래 쓰는 물건이요\"}"));
        var second = start(() -> patchProfile(1, "\"workField\":\"칠보\""));
        assertStillWaiting(second);
        answer.commit();
        assertThat(second.get(20, SECONDS).version()).isEqualTo("2");

        assertThat(profileRow()).containsEntry("creator_name", "유기").containsEntry("work_field", "칠보")
                .containsEntry("version", 2L);
        assertThat(storyRow(StoryQuestionKey.ORIGIN)).containsEntry("answer_text", "처음 배운 날이에요");
        assertThat(storyRow(StoryQuestionKey.PRINCIPLE)).containsEntry("answer_text", "오래 쓰는 물건이요");

        // D-ST-01 never locks creator_profile, so with both taking the root first no reversed pair exists.
        LockAssertions.assertDoesNotBlock(tx, jdbc, () -> jdbc.queryForList("SELECT * FROM " + PROFILE + " FOR UPDATE"),
                () -> patchStory(StoryQuestionKey.CUSTOMER, "{\"expectedVersion\":\"0\",\"skipped\":true}"));
    }

    // --- ④ D-PF-02 × D-PF-02 ---------------------------------------------------------------------------------

    @Test void secondPatchWithTheSameVersionWaitsThenGets409() throws Exception {
        var first = new Holder<>(() -> patchProfile(0, "\"creatorName\":\"첫째 탭\""));
        var second = start(() -> patchProfile(0, "\"creatorName\":\"둘째 탭\""));
        assertStillWaiting(second);
        var saved = first.commit();

        var error = apiFailure(second);
        assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(error.details()).containsEntry("currentVersion", "1");
        assertThat(profiles.get(1L)).isEqualTo(saved);
    }
}
