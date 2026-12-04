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
import com.axcoaching.backend.support.LockAssertions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
import tools.jackson.databind.json.JsonMapper;
import static com.axcoaching.backend.onboarding.entity.StoryQuestionKey.*;
import static org.assertj.core.api.Assertions.*;

/**
 * D-ON-02 / D-ST-01~03 services and unit-4 startup rows against the isolated
 * {@code ax_coaching_isolated_test} schema (run with {@code integrationTest}).
 *
 * <p>D-ST-01 runs with the production {@link DirectionApprovalReleaser}: an approved DIRECTION item is set
 * up with SQL (one generated bundle, a selection and {@code approved_at}) and the real {@code choice_item}
 * row is checked after every save — released once per real change, inside the same transaction (a failure
 * at the DIRECTION lock rolls the answer back), never for a no-op, summary or followup. HTTP-level
 * scenarios: StoryAnswerApiMysqlTest.
 *
 * <p>Each test resets rows of the dedicated schema with {@link IsolatedRows} and the real startup
 * initializer.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class OnboardingServiceMysqlTest {
    private static final String TS = "2026-11-24 13:00:00.000000";

    @Autowired OnboardingProgressService progressService;
    @Autowired StoryAnswerService storyService;
    @Autowired OnboardingInitializer initializer;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired TransactionTemplate tx;

    @BeforeEach void reset() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    /** One generated DIRECTION bundle (SQL), candidate 1 selected and approved; version stays 0. */
    private void approvedDirection() {
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider, "
                + "model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, 'ONBOARDING_DIRECTION', "
                + "'service-direction-0001', REPEAT('a', 64), '{}', 'depth-template-v1', 'mock', 'depth-template-v1', "
                + "'SUCCEEDED', ?, ?, ?, ?)", TS, TS, TS, TS);
        long job = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        long item = jdbc.queryForObject("SELECT choice_item_id FROM choice_item WHERE item_key = 'DIRECTION'", Long.class);
        for (int no = 0; no < 3; no++) {
            jdbc.update("INSERT INTO choice_candidate (choice_item_id, generation_no, candidate_no, title, original_text, "
                    + "ai_job_id, created_at) VALUES (?, 1, ?, ?, ?, ?, ?)", item, no, "방향 " + no, "첫 방향 문장 " + no, job, TS);
        }
        long selected = jdbc.queryForObject("SELECT choice_candidate_id FROM choice_candidate WHERE choice_item_id = ? "
                + "AND candidate_no = 1", Long.class, item);
        jdbc.update("UPDATE choice_item SET current_generation_no = 1, basis_hash = REPEAT('e', 64), "
                + "selected_candidate_id = ?, approved_at = ? WHERE choice_item_id = ?", selected, TS, item);
    }

    private Map<String, Object> direction() {
        return jdbc.queryForMap("SELECT * FROM choice_item WHERE item_key = 'DIRECTION'");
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

        progressService.update(1L, mapper.readValue("""
                {"lastQuestionPath":"/questions/start?q=1","positions":{"START":"?q=1"},"brandIntroSeen":true}""",
                ProgressUpdateRequest.class).toCommand());
        storyService.patch(1L, patch(ORIGIN, "{\"expectedVersion\":\"0\",\"answerText\":\"처음 배운 날\",\"skipped\":true}"));
        storyService.summarize(1L, ORIGIN, 1);
        storyService.recordFollowup(1L, ORIGIN, 2);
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
        storyService.patch(1L, patch(PRINCIPLE, "{\"expectedVersion\":\"0\",\"answerText\":\"지키는 생각이에요\"}"));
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
        assertThat(apiError(() -> progressService.update(1L, progress)).code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(apiError(() -> storyService.patch(1L, patch(ORIGIN, "{\"expectedVersion\":\"0\",\"skipped\":true}")))
                .code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(apiError(() -> storyService.summarize(1L, ORIGIN, 0)).code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(apiError(() -> storyService.recordFollowup(1L, ORIGIN, 0)).code())
                .isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(count("onboarding_progress")).isZero();
        assertThat(count("story_answer")).isZero();

        // Root present but an answer row missing: still 503, nothing created.
        initializer.afterSingletonsInstantiated();
        jdbc.update("DELETE FROM story_answer WHERE question_key = 'CUSTOMER'");
        assertThat(apiError(() -> storyService.patch(1L, patch(CUSTOMER, "{\"expectedVersion\":\"0\",\"skipped\":true}")))
                .code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(count("story_answer")).isEqualTo(4);
        assertThat(direction()).as("DIRECTION never touched").containsEntry("version", 0L);
    }

    // ---- D-ON-02 ----

    @Test void progressSavesPartiallyIsNoOpOnSameValuesAndLastWriteWinsWithoutVersion() {
        var saved = progressService.update(1L, mapper.readValue("""
                {"lastQuestionPath":"/questions/brand?item=2&view=choose","positions":{"BRAND":"?item=2&view=choose","ABOUT":"?step=6"}}""",
                ProgressUpdateRequest.class).toCommand());
        var stored = jdbc.queryForMap("SELECT * FROM onboarding_progress");
        assertThat(stored.get("last_question_path")).isEqualTo("/questions/brand?item=2&view=choose");
        assertThat(stored.get("brand_position")).isEqualTo("?item=2&view=choose");
        assertThat(stored.get("about_position")).isEqualTo("?step=6");
        assertThat(stored.get("start_position")).isNull();
        assertThat(saved.positionUpdatedAt()).isNotNull();

        var same = progressService.update(1L, mapper.readValue("{\"positions\":{\"ABOUT\":\"?step=6\"}}",
                ProgressUpdateRequest.class).toCommand());
        assertThat(same).isEqualTo(saved);
        assertThat(jdbc.queryForMap("SELECT * FROM onboarding_progress")).as("no-op writes nothing").isEqualTo(stored);

        progressService.update(1L, mapper.readValue("{\"brandIntroSeen\":true}", ProgressUpdateRequest.class).toCommand());
        var other = progressService.update(1L, mapper.readValue("{\"lastQuestionPath\":\"/questions/design?item=0\"}",
                ProgressUpdateRequest.class).toCommand());
        assertThat(other.lastQuestionPath()).as("later write wins, no version").isEqualTo("/questions/design?item=0");
        assertThat(other.positions().brand()).isEqualTo("?item=2&view=choose");
        assertThat(other.brandIntroSeen()).isTrue();
        assertThat(jdbc.queryForObject("SELECT brand_intro_seen FROM onboarding_progress", Boolean.class)).isTrue();
    }

    // ---- D-ST-01 ----

    @Test void patchSavesDraftsSkipsWithoutLosingTextAndReleasesInTheSameTransaction() {
        approvedDirection();
        var first = storyService.patch(1L, patch(ORIGIN,
                "{\"expectedVersion\":\"0\",\"answerText\":\"짧음\",\"detailText\":\"보충\"}"));
        assertThat(first.storyAnswer().version()).isEqualTo("1");
        assertThat(first.storyAnswer().valid()).as("4-char draft is saved but invalid").isFalse();
        assertThat(first.directionReleased()).isTrue();
        assertThat(first.directionItem().approved()).isFalse();
        assertThat(first.directionItem().version()).isEqualTo("1");
        assertThat(direction()).containsEntry("approved_at", null).containsEntry("version", 1L);
        var released = direction();

        var skipped = storyService.patch(1L, patch(ORIGIN, "{\"expectedVersion\":\"1\",\"skipped\":true}"));
        assertThat(skipped.storyAnswer().version()).isEqualTo("2");
        assertThat(skipped.directionReleased()).as("nothing approved any more").isFalse();
        assertThat(skipped.directionItem()).isNull();
        assertThat(row(ORIGIN)).containsEntry("answer_text", "짧음").containsEntry("detail_text", "보충")
                .containsEntry("skipped", true);

        var cleared = storyService.patch(1L, patch(ORIGIN,
                "{\"expectedVersion\":\"2\",\"detailText\":null,\"answerText\":\"  처음 배운 날  \"}"));
        assertThat(cleared.storyAnswer().detailText()).isNull();
        assertThat(cleared.storyAnswer().answerText()).as("non-blank kept verbatim").isEqualTo("  처음 배운 날  ");
        assertThat(cleared.storyAnswer().skipped()).as("omitted kept").isTrue();
        assertThat(direction()).as("already released: item not written again").isEqualTo(released);

        var before = row(ORIGIN);
        var noOp = storyService.patch(1L, patch(ORIGIN,
                "{\"expectedVersion\":\"3\",\"answerText\":\"  처음 배운 날  \",\"detailText\":\"   \",\"skipped\":true}"));
        assertThat(noOp.storyAnswer()).isEqualTo(cleared.storyAnswer());
        assertThat(noOp.directionReleased()).isFalse();
        assertThat(row(ORIGIN)).as("no-op: version and updated_at unchanged").isEqualTo(before);
        assertThat(direction()).as("no release for a no-op").isEqualTo(released);
    }

    @Test void noOpLeavesAnApprovedDirectionApproved() {
        storyService.patch(1L, patch(ORIGIN, "{\"expectedVersion\":\"0\",\"answerText\":\"처음 배운 날이에요\"}"));
        approvedDirection();
        var approved = direction();
        var noOp = storyService.patch(1L, patch(ORIGIN, "{\"expectedVersion\":\"1\",\"answerText\":\"처음 배운 날이에요\","
                + "\"detailText\":\"  \",\"skipped\":false}"));
        assertThat(noOp.directionItem()).isNull();
        assertThat(noOp.storyAnswer().version()).isEqualTo("1");
        assertThat(direction()).as("same values: approval and version kept").isEqualTo(approved);
    }

    @Test void resentPatchAfterSuccessIs409AndIsNotAppliedTwice() {
        approvedDirection();
        String request = "{\"expectedVersion\":\"0\",\"answerText\":\"선물하는 분들이에요\"}";
        var saved = storyService.patch(1L, patch(CUSTOMER, request));
        assertThat(saved.directionReleased()).isTrue();
        var released = direction();
        var error = apiError(() -> storyService.patch(1L, patch(CUSTOMER, request)));
        assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(error.details()).containsEntry("resourceType", "STORY_ANSWER")
                .containsEntry("resourceId", saved.storyAnswer().storyAnswerId()).containsEntry("currentVersion", "1");
        assertThat(row(CUSTOMER).get("version")).isEqualTo(1L);
        assertThat(direction()).as("released exactly once").isEqualTo(released).containsEntry("version", 1L);
    }

    @Test void releaseFailureRollsBackTheAnswerChange() throws Exception {
        storyService.patch(1L, patch(IMPRESSION, "{\"expectedVersion\":\"0\",\"answerText\":\"따뜻한 인상이에요\"}"));
        approvedDirection();
        var answerBefore = row(IMPRESSION);
        var directionBefore = direction();
        var change = patch(IMPRESSION, "{\"expectedVersion\":\"1\",\"answerText\":\"바뀌면 안 돼요\",\"skipped\":true}");

        // Another transaction holds the DIRECTION row: D-ST-01 has already locked root + answer and flushed the
        // change, then times out at the DIRECTION lock. The whole transaction rolls back.
        LockAssertions.whileHeld(tx,
                () -> jdbc.queryForList("SELECT * FROM choice_item WHERE item_key = 'DIRECTION' FOR UPDATE"),
                () -> assertThatThrownBy(() -> LockAssertions.withShortLockWait(tx, jdbc, () -> storyService.patch(1L, change)))
                        .isInstanceOf(PessimisticLockingFailureException.class));
        assertThat(row(IMPRESSION)).as("answer, skipped, version, updated_at rolled back").isEqualTo(answerBefore);
        assertThat(direction()).as("approval kept").isEqualTo(directionBefore);

        // A missing DIRECTION row (503) also rolls the answer back.
        jdbc.update("UPDATE choice_item SET approved_at = NULL, selected_candidate_id = NULL WHERE item_key = 'DIRECTION'");
        jdbc.update("DELETE FROM choice_candidate");
        jdbc.update("DELETE FROM choice_item WHERE item_key = 'DIRECTION'");
        assertThat(apiError(() -> storyService.patch(1L, change)).code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(row(IMPRESSION)).isEqualTo(answerBefore);
        assertThat(count("choice_item")).as("never re-created by a write").isEqualTo(12);

        // Once the cause is gone the same request succeeds.
        initializer.afterSingletonsInstantiated();
        assertThat(storyService.patch(1L, change).storyAnswer().version()).isEqualTo("2");
    }

    @Test void lockOrderIsRootThenAnswerThenDirection() throws Exception {
        approvedDirection();
        // Root held elsewhere: D-ST-01 waits at its first lock (nothing locked or written yet).
        LockAssertions.assertBlocks(tx, jdbc,
                () -> jdbc.queryForList("SELECT * FROM onboarding_progress FOR UPDATE"),
                () -> storyService.patch(1L, patch(ORIGIN, "{\"expectedVersion\":\"0\",\"skipped\":true}")));
        assertThat(direction()).as("the competitor's final run released").containsEntry("approved_at", null);

        // A DIRECTION-only holder (e.g. a choice write that has not reached the answers) does not stop
        // D-ST-01 from taking root and the answer: it only waits at the last lock, so no cycle is possible
        // (no writer locks choice_item before story_answer).
        approvedDirection2();
        var before = row(PRINCIPLE);
        LockAssertions.whileHeld(tx,
                () -> jdbc.queryForList("SELECT * FROM choice_item WHERE item_key = 'DIRECTION' FOR UPDATE"),
                () -> {
                    assertThatThrownBy(() -> LockAssertions.withShortLockWait(tx, jdbc,
                            () -> storyService.patch(1L, patch(PRINCIPLE, "{\"expectedVersion\":\"0\",\"skipped\":true}"))))
                            .isInstanceOf(PessimisticLockingFailureException.class);
                    // While the DIRECTION holder still runs, the root and the answer row are free again.
                    LockAssertions.withShortLockWait(tx, jdbc, () -> {
                        jdbc.queryForList("SELECT * FROM onboarding_progress FOR UPDATE");
                        jdbc.queryForList("SELECT * FROM story_answer WHERE question_key = 'PRINCIPLE' FOR UPDATE");
                    });
                });
        assertThat(row(PRINCIPLE)).isEqualTo(before);
    }

    /** Re-approves the existing DIRECTION selection (SQL) after an earlier release. */
    private void approvedDirection2() {
        jdbc.update("UPDATE choice_item SET approved_at = ? WHERE item_key = 'DIRECTION'", TS);
    }

    @Test void databaseRejectionAtFlushRollsBackWithoutRelease() {
        storyService.patch(1L, patch(ORIGIN, "{\"expectedVersion\":\"0\",\"answerText\":\"처음 배운 날이에요\"}"));
        approvedDirection();
        var before = row(ORIGIN);
        var directionBefore = direction();
        // Bypasses the DTO on purpose (it allows 60,000 UTF-8 bytes): 70,000 bytes exceed MySQL TEXT,
        // which strict mode rejects at flush, before the DIRECTION release would run.
        var tooLong = new StoryAnswerPatchCommand(ORIGIN, 1, PatchValue.supplied("가".repeat(23_334)),
                PatchValue.absent(), PatchValue.supplied(true));
        assertThatThrownBy(() -> storyService.patch(1L, tooLong)).isInstanceOf(DataAccessException.class);
        assertThat(direction()).isEqualTo(directionBefore);
        assertThat(row(ORIGIN)).isEqualTo(before);
    }

    @Test void concurrentSameVersionPatchesOneWinsOneGets409() throws Exception {
        approvedDirection();
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<StoryAnswerPatchResult>> results = new ArrayList<>();
            for (String text : new String[]{"첫째 탭 답변", "둘째 탭 답변"}) {
                results.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return storyService.patch(1L, patch(PRINCIPLE,
                            "{\"expectedVersion\":\"0\",\"answerText\":\"" + text + "\"}"));
                }));
            }
            start.countDown();
            int ok = 0;
            int conflicts = 0;
            StoryAnswerResponse winner = null;
            for (var result : results) {
                try {
                    var saved = result.get(30, TimeUnit.SECONDS);
                    winner = saved.storyAnswer();
                    assertThat(saved.directionReleased()).as("the winner released the approval").isTrue();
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
            assertThat(direction()).as("only the winner released").containsEntry("approved_at", null)
                    .containsEntry("version", 1L);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---- D-ST-02 / D-ST-03 ----

    @Test void summaryRequiresAValidAnswerIsIdempotentAndBecomesStaleAfterAnAnswerChange() {
        storyService.patch(1L, patch(ORIGIN, "{\"expectedVersion\":\"0\",\"answerText\":\"짧음\"}"));
        var invalid = apiError(() -> storyService.summarize(1L, ORIGIN, 1));
        assertThat(invalid.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(row(ORIGIN).get("summary_text")).isNull();
        assertThat(apiError(() -> storyService.summarize(1L, ORIGIN, 0)).code()).isEqualTo(ErrorCode.VERSION_CONFLICT);

        storyService.patch(1L, patch(ORIGIN,
                "{\"expectedVersion\":\"1\",\"answerText\":\"처음 배운 날이에요\",\"detailText\":\"할머니 공방\"}"));
        approvedDirection();
        var directionBefore = direction();
        var summary = storyService.summarize(1L, ORIGIN, 2);
        assertThat(summary.summaryText()).isEqualTo("처음 배운 날이에요\n할머니 공방");
        assertThat(summary.summaryCurrent()).isTrue();
        assertThat(summary.version()).isEqualTo("3");
        var stored = row(ORIGIN);
        assertThat(stored.get("summarized_at")).isNotNull();

        var again = storyService.summarize(1L, ORIGIN, 3);
        assertThat(again).isEqualTo(summary);
        assertThat(row(ORIGIN)).as("same summary is a no-op").isEqualTo(stored);
        assertThat(direction()).as("summary never touches DIRECTION").isEqualTo(directionBefore);

        var changed = storyService.patch(1L, patch(ORIGIN, "{\"expectedVersion\":\"3\",\"detailText\":\"첫 작품\"}"));
        assertThat(changed.storyAnswer().summaryText()).as("kept").isEqualTo("처음 배운 날이에요\n할머니 공방");
        assertThat(changed.storyAnswer().summaryCurrent()).isFalse();
        assertThat(changed.directionReleased()).as("the answer change releases it").isTrue();
    }

    @Test void followupStoresFixedTextOnceForSupportedQuestionsOnly() {
        approvedDirection();
        var directionBefore = direction();
        var saved = storyService.recordFollowup(1L, PRINCIPLE, 0);
        assertThat(saved.followupText()).isEqualTo("재료를 고르거나 마무리할 때 특히 신경 쓰는 부분이 있나요?");
        assertThat(saved.version()).isEqualTo("1");
        assertThat(saved.answerText()).isNull();
        var stored = row(PRINCIPLE);
        assertThat(storyService.recordFollowup(1L, PRINCIPLE, 1)).isEqualTo(saved);
        assertThat(row(PRINCIPLE)).isEqualTo(stored);

        assertThat(apiError(() -> storyService.recordFollowup(1L, MONTHLY_GOAL, 0)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(row(MONTHLY_GOAL).get("followup_text")).isNull();
        assertThat(direction()).as("followup never touches DIRECTION").isEqualTo(directionBefore);
    }
}
