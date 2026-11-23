package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.onboarding.dto.ProgressUpdateRequest;
import com.axcoaching.backend.onboarding.dto.StoryAnswerPatchCommand;
import com.axcoaching.backend.onboarding.dto.StoryAnswerPatchRequest;
import com.axcoaching.backend.onboarding.dto.StoryAnswerResponse;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;
import static com.axcoaching.backend.onboarding.entity.StoryQuestionKey.*;
import static org.assertj.core.api.Assertions.*;

/**
 * D-ON-02 / D-ST-01~03 services and unit-4 startup rows against the isolated
 * {@code ax_coaching_isolated_test} schema (run with {@code integrationTest}).
 *
 * <p>{@code choice_item} does not exist yet, so D-ST-01 runs with {@link RecordingRelease}, a test-only
 * {@link DirectionApprovalRelease}. It proves the seam's transactional contract (called once per real
 * change, inside the same transaction after the answer flush, failure rolls the answer back); the real
 * DIRECTION row update is verified only when unit 4's candidate structure is integrated.
 *
 * <p>Each test resets rows of the dedicated schema with {@link IsolatedRows} and the real startup
 * initializer.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class OnboardingServiceMysqlTest {
    @Autowired OnboardingProgressService progressService;
    @Autowired StoryAnswerService storyService;
    @Autowired OnboardingInitializer initializer;
    @Autowired RecordingRelease release;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;

    /** Test-only stand-in for the unit-4 DIRECTION implementation; simulates one approved item. */
    static class RecordingRelease implements DirectionApprovalRelease {
        final JdbcTemplate jdbc;
        final AtomicBoolean approved = new AtomicBoolean();
        final AtomicReference<RuntimeException> failure = new AtomicReference<>();
        final List<String> observedInTransaction = new CopyOnWriteArrayList<>();

        RecordingRelease(JdbcTemplate jdbc) { this.jdbc = jdbc; }

        @Override public boolean releaseApproval(Instant changedAt) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isFalse();
            // Same connection as the JPA transaction: sees the flushed, uncommitted answer row.
            observedInTransaction.add(jdbc.queryForObject("SELECT CONCAT_WS('|', question_key, version, "
                    + "COALESCE(answer_text,'-'), COALESCE(detail_text,'-'), skipped) FROM story_answer "
                    + "WHERE updated_at = (SELECT MAX(updated_at) FROM story_answer) LIMIT 1", String.class));
            RuntimeException fail = failure.getAndSet(null);
            if (fail != null) throw fail;
            return approved.getAndSet(false);
        }

        void reset() {
            approved.set(false);
            failure.set(null);
            observedInTransaction.clear();
        }
    }

    @TestConfiguration
    static class ReleaseConfig {
        @Bean RecordingRelease recordingRelease(JdbcTemplate jdbc) { return new RecordingRelease(jdbc); }
    }

    @BeforeEach void reset() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        release.reset();
    }

    private StoryAnswerPatchCommand patch(StoryQuestionKey key, String json) {
        return mapper.readValue(json, StoryAnswerPatchRequest.class).toCommand(key.name());
    }

    private ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    private Map<String, Object> row(StoryQuestionKey key) {
        return jdbc.queryForMap("SELECT * FROM story_answer WHERE question_key = ?", key.name());
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    // ---- initialization ----

    @Test void startupRowsAreEmptyDefaultsAndRerunPreservesAllInput() {
        assertThat(count("onboarding_progress")).isEqualTo(1);
        var keys = jdbc.queryForList("SELECT CONCAT(question_key, ':', sort_order, ':', version, ':', skipped, ':', "
                + "answer_text IS NULL, ':', summary_text IS NULL) FROM story_answer ORDER BY sort_order", String.class);
        assertThat(keys).containsExactly("ORIGIN:0:0:0:1:1", "PRINCIPLE:1:0:0:1:1", "CUSTOMER:2:0:0:1:1",
                "IMPRESSION:3:0:0:1:1", "MONTHLY_GOAL:4:0:0:1:1");
        var root = jdbc.queryForMap("SELECT * FROM onboarding_progress");
        assertThat(root.get("last_question_path")).isNull();
        assertThat(root.get("brand_intro_seen")).isEqualTo(false);
        assertThat(root.get("position_updated_at")).isNull();

        progressService.update(mapper.readValue("""
                {"lastQuestionPath":"/questions/start?q=1","positions":{"START":"?q=1"},"brandIntroSeen":true}""",
                ProgressUpdateRequest.class).toCommand());
        storyService.patch(patch(ORIGIN, "{\"expectedVersion\":\"0\",\"answerText\":\"처음 배운 날\",\"skipped\":true}"));
        storyService.summarize(ORIGIN, 1);
        storyService.recordFollowup(ORIGIN, 2);
        var answersBefore = jdbc.queryForList("SELECT * FROM story_answer ORDER BY sort_order");
        var rootBefore = jdbc.queryForMap("SELECT * FROM onboarding_progress");

        initializer.afterSingletonsInstantiated();
        initializer.afterSingletonsInstantiated();
        assertThat(count("onboarding_progress")).isEqualTo(1);
        assertThat(count("story_answer")).isEqualTo(5);
        assertThat(jdbc.queryForList("SELECT * FROM story_answer ORDER BY sort_order")).isEqualTo(answersBefore);
        assertThat(jdbc.queryForMap("SELECT * FROM onboarding_progress")).isEqualTo(rootBefore);
    }

    @Test void initializerAddsOnlyMissingAnswerRows() {
        storyService.patch(patch(PRINCIPLE, "{\"expectedVersion\":\"0\",\"answerText\":\"지키는 생각이에요\"}"));
        var kept = row(PRINCIPLE);
        jdbc.update("DELETE FROM story_answer WHERE question_key IN ('ORIGIN', 'MONTHLY_GOAL')");
        initializer.afterSingletonsInstantiated();
        assertThat(count("story_answer")).isEqualTo(5);
        assertThat(row(PRINCIPLE)).isEqualTo(kept);
        assertThat(row(MONTHLY_GOAL).get("sort_order")).isEqualTo(4);
    }

    @Test void missingRowsAre503AndNoApiCreatesThem() {
        IsolatedRows.deleteOnboarding(jdbc);
        var progress = mapper.readValue("{\"lastQuestionPath\":\"/questions/start\"}", ProgressUpdateRequest.class)
                .toCommand();
        assertThat(apiError(() -> progressService.update(progress)).code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(apiError(() -> storyService.patch(patch(ORIGIN, "{\"expectedVersion\":\"0\",\"skipped\":true}")))
                .code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(apiError(() -> storyService.summarize(ORIGIN, 0)).code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(apiError(() -> storyService.recordFollowup(ORIGIN, 0)).code())
                .isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(count("onboarding_progress")).isZero();
        assertThat(count("story_answer")).isZero();

        // Root present but an answer row missing: still 503, nothing created.
        initializer.afterSingletonsInstantiated();
        jdbc.update("DELETE FROM story_answer WHERE question_key = 'CUSTOMER'");
        assertThat(apiError(() -> storyService.patch(patch(CUSTOMER, "{\"expectedVersion\":\"0\",\"skipped\":true}")))
                .code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(count("story_answer")).isEqualTo(4);
        assertThat(release.observedInTransaction).isEmpty();
    }

    // ---- D-ON-02 ----

    @Test void progressSavesPartiallyIsNoOpOnSameValuesAndLastWriteWinsWithoutVersion() {
        var saved = progressService.update(mapper.readValue("""
                {"lastQuestionPath":"/questions/brand?item=2&view=choose","positions":{"BRAND":"?item=2&view=choose","ABOUT":"?step=6"}}""",
                ProgressUpdateRequest.class).toCommand());
        var stored = jdbc.queryForMap("SELECT * FROM onboarding_progress");
        assertThat(stored.get("last_question_path")).isEqualTo("/questions/brand?item=2&view=choose");
        assertThat(stored.get("brand_position")).isEqualTo("?item=2&view=choose");
        assertThat(stored.get("about_position")).isEqualTo("?step=6");
        assertThat(stored.get("start_position")).isNull();
        assertThat(saved.positionUpdatedAt()).isNotNull();

        var same = progressService.update(mapper.readValue("{\"positions\":{\"ABOUT\":\"?step=6\"}}",
                ProgressUpdateRequest.class).toCommand());
        assertThat(same).isEqualTo(saved);
        assertThat(jdbc.queryForMap("SELECT * FROM onboarding_progress")).as("no-op writes nothing").isEqualTo(stored);

        progressService.update(mapper.readValue("{\"brandIntroSeen\":true}", ProgressUpdateRequest.class).toCommand());
        var other = progressService.update(mapper.readValue("{\"lastQuestionPath\":\"/questions/design?item=0\"}",
                ProgressUpdateRequest.class).toCommand());
        assertThat(other.lastQuestionPath()).as("later write wins, no version").isEqualTo("/questions/design?item=0");
        assertThat(other.positions().brand()).isEqualTo("?item=2&view=choose");
        assertThat(other.brandIntroSeen()).isTrue();
        assertThat(jdbc.queryForObject("SELECT brand_intro_seen FROM onboarding_progress", Boolean.class)).isTrue();
    }

    // ---- D-ST-01 ----

    @Test void patchSavesDraftsSkipsWithoutLosingTextAndReleasesInTheSameTransaction() {
        release.approved.set(true);
        var first = storyService.patch(patch(ORIGIN,
                "{\"expectedVersion\":\"0\",\"answerText\":\"짧음\",\"detailText\":\"보충\"}"));
        assertThat(first.storyAnswer().version()).isEqualTo("1");
        assertThat(first.storyAnswer().valid()).as("4-char draft is saved but invalid").isFalse();
        assertThat(first.directionReleased()).isTrue();
        assertThat(release.observedInTransaction).containsExactly("ORIGIN|1|짧음|보충|0");

        var skipped = storyService.patch(patch(ORIGIN, "{\"expectedVersion\":\"1\",\"skipped\":true}"));
        assertThat(skipped.storyAnswer().version()).isEqualTo("2");
        assertThat(skipped.directionReleased()).as("nothing approved any more").isFalse();
        assertThat(row(ORIGIN)).containsEntry("answer_text", "짧음").containsEntry("detail_text", "보충")
                .containsEntry("skipped", true);

        var cleared = storyService.patch(patch(ORIGIN,
                "{\"expectedVersion\":\"2\",\"detailText\":null,\"answerText\":\"  처음 배운 날  \"}"));
        assertThat(cleared.storyAnswer().detailText()).isNull();
        assertThat(cleared.storyAnswer().answerText()).as("non-blank kept verbatim").isEqualTo("  처음 배운 날  ");
        assertThat(cleared.storyAnswer().skipped()).as("omitted kept").isTrue();
        assertThat(release.observedInTransaction).hasSize(3);

        var before = row(ORIGIN);
        var noOp = storyService.patch(patch(ORIGIN,
                "{\"expectedVersion\":\"3\",\"answerText\":\"  처음 배운 날  \",\"detailText\":\"   \",\"skipped\":true}"));
        assertThat(noOp.storyAnswer()).isEqualTo(cleared.storyAnswer());
        assertThat(noOp.directionReleased()).isFalse();
        assertThat(row(ORIGIN)).as("no-op: version and updated_at unchanged").isEqualTo(before);
        assertThat(release.observedInTransaction).as("no release for a no-op").hasSize(3);
    }

    @Test void resentPatchAfterSuccessIs409AndIsNotAppliedTwice() {
        String request = "{\"expectedVersion\":\"0\",\"answerText\":\"선물하는 분들이에요\"}";
        var saved = storyService.patch(patch(CUSTOMER, request));
        var error = apiError(() -> storyService.patch(patch(CUSTOMER, request)));
        assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(error.details()).containsEntry("resourceType", "STORY_ANSWER")
                .containsEntry("resourceId", saved.storyAnswer().storyAnswerId()).containsEntry("currentVersion", "1");
        assertThat(row(CUSTOMER).get("version")).isEqualTo(1L);
        assertThat(release.observedInTransaction).hasSize(1);
    }

    @Test void releaseFailureRollsBackTheAnswerChange() {
        storyService.patch(patch(IMPRESSION, "{\"expectedVersion\":\"0\",\"answerText\":\"따뜻한 인상이에요\"}"));
        var before = row(IMPRESSION);
        release.failure.set(new IllegalStateException("DIRECTION lock failed"));
        assertThatThrownBy(() -> storyService.patch(patch(IMPRESSION,
                "{\"expectedVersion\":\"1\",\"answerText\":\"바뀌면 안 돼요\",\"skipped\":true}")))
                .hasMessage("DIRECTION lock failed");
        assertThat(release.observedInTransaction).as("release saw the flushed change").last().asString()
                .startsWith("IMPRESSION|2|바뀌면 안 돼요");
        assertThat(row(IMPRESSION)).as("answer, skipped, version, updated_at rolled back").isEqualTo(before);
    }

    @Test void databaseRejectionAtFlushRollsBackWithoutRelease() {
        storyService.patch(patch(ORIGIN, "{\"expectedVersion\":\"0\",\"answerText\":\"처음 배운 날이에요\"}"));
        var before = row(ORIGIN);
        int releases = release.observedInTransaction.size();
        // Bypasses the DTO on purpose (it allows 60,000 UTF-8 bytes): 70,000 bytes exceed MySQL TEXT,
        // which strict mode rejects at flush, before the DIRECTION release would run.
        var tooLong = new StoryAnswerPatchCommand(ORIGIN, 1, PatchValue.supplied("가".repeat(23_334)),
                PatchValue.absent(), PatchValue.supplied(true));
        assertThatThrownBy(() -> storyService.patch(tooLong)).isInstanceOf(DataAccessException.class);
        assertThat(release.observedInTransaction).hasSize(releases);
        assertThat(row(ORIGIN)).isEqualTo(before);
    }

    @Test void concurrentSameVersionPatchesOneWinsOneGets409() throws Exception {
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<StoryAnswerPatchResult>> results = new ArrayList<>();
            for (String text : new String[]{"첫째 탭 답변", "둘째 탭 답변"}) {
                results.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return storyService.patch(patch(PRINCIPLE,
                            "{\"expectedVersion\":\"0\",\"answerText\":\"" + text + "\"}"));
                }));
            }
            start.countDown();
            int ok = 0;
            int conflicts = 0;
            StoryAnswerResponse winner = null;
            for (var result : results) {
                try {
                    winner = result.get(30, TimeUnit.SECONDS).storyAnswer();
                    ok++;
                } catch (ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(ApiException.class);
                    assertThat(((ApiException) e.getCause()).code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
                    conflicts++;
                }
            }
            assertThat(ok).isEqualTo(1);
            assertThat(conflicts).isEqualTo(1);
            assertThat(row(PRINCIPLE)).containsEntry("answer_text", winner.answerText()).containsEntry("version", 1L);
            assertThat(release.observedInTransaction).as("only the winner released").hasSize(1);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---- D-ST-02 / D-ST-03 ----

    @Test void summaryRequiresAValidAnswerIsIdempotentAndBecomesStaleAfterAnAnswerChange() {
        storyService.patch(patch(ORIGIN, "{\"expectedVersion\":\"0\",\"answerText\":\"짧음\"}"));
        var invalid = apiError(() -> storyService.summarize(ORIGIN, 1));
        assertThat(invalid.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(row(ORIGIN).get("summary_text")).isNull();
        assertThat(apiError(() -> storyService.summarize(ORIGIN, 0)).code()).isEqualTo(ErrorCode.VERSION_CONFLICT);

        storyService.patch(patch(ORIGIN,
                "{\"expectedVersion\":\"1\",\"answerText\":\"처음 배운 날이에요\",\"detailText\":\"할머니 공방\"}"));
        int releases = release.observedInTransaction.size();
        var summary = storyService.summarize(ORIGIN, 2);
        assertThat(summary.summaryText()).isEqualTo("처음 배운 날이에요\n할머니 공방");
        assertThat(summary.summaryCurrent()).isTrue();
        assertThat(summary.version()).isEqualTo("3");
        var stored = row(ORIGIN);
        assertThat(stored.get("summarized_at")).isNotNull();

        var again = storyService.summarize(ORIGIN, 3);
        assertThat(again).isEqualTo(summary);
        assertThat(row(ORIGIN)).as("same summary is a no-op").isEqualTo(stored);
        assertThat(release.observedInTransaction).as("summary never touches DIRECTION").hasSize(releases);

        var changed = storyService.patch(patch(ORIGIN, "{\"expectedVersion\":\"3\",\"detailText\":\"첫 작품\"}"));
        assertThat(changed.storyAnswer().summaryText()).as("kept").isEqualTo("처음 배운 날이에요\n할머니 공방");
        assertThat(changed.storyAnswer().summaryCurrent()).isFalse();
    }

    @Test void followupStoresFixedTextOnceForSupportedQuestionsOnly() {
        var saved = storyService.recordFollowup(PRINCIPLE, 0);
        assertThat(saved.followupText()).isEqualTo("재료를 고르거나 마무리할 때 특히 신경 쓰는 부분이 있나요?");
        assertThat(saved.version()).isEqualTo("1");
        assertThat(saved.answerText()).isNull();
        var stored = row(PRINCIPLE);
        assertThat(storyService.recordFollowup(PRINCIPLE, 1)).isEqualTo(saved);
        assertThat(row(PRINCIPLE)).isEqualTo(stored);

        assertThat(apiError(() -> storyService.recordFollowup(MONTHLY_GOAL, 0)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(row(MONTHLY_GOAL).get("followup_text")).isNull();
        assertThat(release.observedInTransaction).isEmpty();
    }
}
