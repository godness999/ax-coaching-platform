package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiJobService;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.CandidateEditCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationRequest;
import com.axcoaching.backend.onboarding.dto.SelectionCommand;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import static org.assertj.core.api.Assertions.*;

/**
 * Isolated MySQL only (requires Flyway V4, which requires the product migration). Real services and
 * transactions; the background worker is off ({@code ai.worker-enabled=false}), so each test runs jobs
 * explicitly with {@link AiJobExecution#run}. Every test starts from freshly initialized rows and leaves the
 * schema re-initialized. Covers ERD-25, 27~30, 43, 44 and the D-CH-02~04 / D-AI-01·02 contracts.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ChoiceFlowMysqlTest {
    @Autowired ChoiceGenerationService generation;
    @Autowired ChoiceItemService choices;
    @Autowired AiJobService aiJobs;
    @Autowired AiJobExecution execution;
    @Autowired OnboardingInitializer initializer;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach void freshRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        jdbc.update("UPDATE creator_profile SET creator_name = '작가', work_field = '도자', workshop_name = '새벽공방' "
                + "WHERE creator_profile_id = 1");
        answer("ORIGIN", "처음 배운 날의 기억이에요");
        answer("PRINCIPLE", "좋은 재료만 고릅니다");
        answer("CUSTOMER", "선물할 사람을 떠올려요");
    }

    @AfterEach void restore() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    private void answer(String key, String text) {
        jdbc.update("UPDATE story_answer SET answer_text = ?, version = version + 1 WHERE question_key = ?", text, key);
    }

    private long version(ChoiceItemKey key) {
        return jdbc.queryForObject("SELECT version FROM choice_item WHERE item_key = ?", Long.class, key.name());
    }

    private Long column(ChoiceItemKey key, String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM choice_item WHERE item_key = ?", Long.class, key.name());
    }

    private AiJobAcceptedResponse accept(ChoiceItemKey key, String idempotencyKey) {
        long v = version(key);
        return generation.accept(1L, new ChoiceGenerationCommand(key, v, idempotencyKey,
                ChoiceGenerationRequest.requestHash(key, v)));
    }

    private long generate(ChoiceItemKey key, String idempotencyKey) {
        long id = Long.parseLong(accept(key, idempotencyKey).aiJobId());
        assertThat(execution.run(id)).isTrue();
        return id;
    }

    private List<Long> currentCandidates(ChoiceItemKey key) {
        return jdbc.queryForList("SELECT c.choice_candidate_id FROM choice_candidate c JOIN choice_item i "
                + "ON i.choice_item_id = c.choice_item_id AND c.generation_no = i.current_generation_no "
                + "WHERE i.item_key = ? ORDER BY c.candidate_no", Long.class, key.name());
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private static ErrorCode code(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return ((ApiException) thrown).code();
    }

    @Test void initializationAddsThirteenItemsOnceAndKeepsState() {
        assertThat(count("SELECT COUNT(*) FROM choice_item")).isEqualTo(13);
        generate(ChoiceItemKey.DIRECTION, "flow-init-key-000001");
        var before = jdbc.queryForList("SELECT * FROM choice_item ORDER BY choice_item_id");
        initializer.afterSingletonsInstantiated();
        assertThat(jdbc.queryForList("SELECT * FROM choice_item ORDER BY choice_item_id")).isEqualTo(before);
    }

    @Test void directionGenerationEndToEnd() {
        long before = version(ChoiceItemKey.DIRECTION);
        var accepted = accept(ChoiceItemKey.DIRECTION, "flow-direction-00001");
        long id = Long.parseLong(accepted.aiJobId());
        assertThat(accepted.status()).isEqualTo("PENDING");
        assertThat(accepted.statusUrl()).isEqualTo("/api/ai-jobs/" + id);
        assertThat(version(ChoiceItemKey.DIRECTION)).as("acceptance bumps the item once").isEqualTo(before + 1);
        assertThat(column(ChoiceItemKey.DIRECTION, "pending_ai_job_id")).isEqualTo(id);
        assertThat(count("SELECT COUNT(*) FROM choice_candidate")).as("nothing generated at acceptance").isZero();

        assertThat(execution.run(id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, id)).isEqualTo("SUCCEEDED");
        assertThat(currentCandidates(ChoiceItemKey.DIRECTION)).hasSize(3);
        assertThat(count("SELECT COUNT(*) FROM choice_candidate WHERE ai_job_id = ? AND generation_no = 1", id)).isEqualTo(3);
        assertThat(column(ChoiceItemKey.DIRECTION, "pending_ai_job_id")).isNull();
        assertThat(column(ChoiceItemKey.DIRECTION, "current_generation_no")).isEqualTo(1L);
        assertThat(version(ChoiceItemKey.DIRECTION)).isEqualTo(before + 2);
        assertThat(jdbc.queryForObject("SELECT original_text FROM choice_candidate WHERE ai_job_id = ? AND candidate_no = 0",
                String.class, id)).isEqualTo("새벽공방의 시작: 처음 배운 날의 기억이에요");

        var status = aiJobs.get(1L, id);
        assertThat(status.status()).isEqualTo("SUCCEEDED");
        assertThat(status.simulated()).isTrue();
        assertThat(status.sourceChanged()).isFalse();
        assertThat(status.result().resourceIds()).isEqualTo(new AiJobResultResponse.ChoiceCandidateIds(
                Long.toString(column(ChoiceItemKey.DIRECTION, "choice_item_id")), 1));
        assertThat(execution.run(id)).as("a finished job is never run again").isFalse();
    }

    @Test void sameKeyReplaysAndOtherRequestsWithTheKeyAre409() {
        var first = accept(ChoiceItemKey.DIRECTION, "flow-replay-key-0001");
        long v = version(ChoiceItemKey.DIRECTION) - 1;  // the version the first request carried
        var again = generation.accept(1L, new ChoiceGenerationCommand(ChoiceItemKey.DIRECTION, v, "flow-replay-key-0001",
                ChoiceGenerationRequest.requestHash(ChoiceItemKey.DIRECTION, v)));
        assertThat(again.aiJobId()).isEqualTo(first.aiJobId());
        assertThat(again.replayed()).isTrue();
        assertThat(count("SELECT COUNT(*) FROM ai_job")).as("ERD-30").isOne();
        assertThat(code(() -> generation.accept(1L, new ChoiceGenerationCommand(ChoiceItemKey.BRAND_STORY, 0,
                "flow-replay-key-0001", ChoiceGenerationRequest.requestHash(ChoiceItemKey.BRAND_STORY, 0)))))
                .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        execution.run(Long.parseLong(first.aiJobId()));
        var afterRun = generation.accept(1L, new ChoiceGenerationCommand(ChoiceItemKey.DIRECTION, v, "flow-replay-key-0001",
                ChoiceGenerationRequest.requestHash(ChoiceItemKey.DIRECTION, v)));
        assertThat(afterRun.status()).as("replay shows the current state").isEqualTo("SUCCEEDED");
        assertThat(count("SELECT COUNT(*) FROM ai_job")).isOne();
    }

    @Test void concurrentSameKeyRequestsCreateOneJob() throws Exception {
        long v = version(ChoiceItemKey.DIRECTION);
        var command = new ChoiceGenerationCommand(ChoiceItemKey.DIRECTION, v, "flow-concurrent-0001",
                ChoiceGenerationRequest.requestHash(ChoiceItemKey.DIRECTION, v));
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<AiJobAcceptedResponse>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                Callable<AiJobAcceptedResponse> call = () -> { start.await(); return generation.accept(1L, command); };
                results.add(pool.submit(call));
            }
            start.countDown();
            var a = results.get(0).get(20, TimeUnit.SECONDS);
            var b = results.get(1).get(20, TimeUnit.SECONDS);
            assertThat(a.aiJobId()).isEqualTo(b.aiJobId());
            assertThat(List.of(a.replayed(), b.replayed())).containsExactlyInAnyOrder(true, false);
            assertThat(count("SELECT COUNT(*) FROM ai_job")).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void inProgressCancelAndRetryWithoutLosingAGenerationNumber() {
        long first = Long.parseLong(accept(ChoiceItemKey.DIRECTION, "flow-cancel-key-0001").aiJobId());
        assertThat(code(() -> accept(ChoiceItemKey.DIRECTION, "flow-cancel-key-0002"))).isEqualTo(ErrorCode.AI_JOB_IN_PROGRESS);
        long before = version(ChoiceItemKey.DIRECTION);

        var cancelled = aiJobs.cancel(1L, first);
        assertThat(cancelled.status()).isEqualTo("CANCELLED");
        assertThat(cancelled.errorCode()).isNull();
        assertThat(column(ChoiceItemKey.DIRECTION, "pending_ai_job_id")).isNull();
        assertThat(version(ChoiceItemKey.DIRECTION)).isEqualTo(before + 1);
        assertThat(aiJobs.cancel(1L, first).status()).as("repeat is a no-op").isEqualTo("CANCELLED");
        assertThat(version(ChoiceItemKey.DIRECTION)).isEqualTo(before + 1);
        assertThat(execution.run(first)).as("a cancelled job is never executed").isFalse();

        long retry = generate(ChoiceItemKey.DIRECTION, "flow-cancel-key-0003");  // ERD-44
        assertThat(count("SELECT COUNT(*) FROM choice_candidate WHERE ai_job_id = ? AND generation_no = 1", retry)).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM choice_candidate WHERE ai_job_id = ?", first)).isZero();
    }

    @Test void providerFailureReleasesAndKeepsTheCurrentBundle() {
        generate(ChoiceItemKey.DIRECTION, "flow-fail-key-000001");
        List<Long> bundle = currentCandidates(ChoiceItemKey.DIRECTION);
        long failing = Long.parseLong(accept(ChoiceItemKey.DIRECTION, "flow-fail-key-000002").aiJobId());
        jdbc.update("UPDATE ai_job SET provider = 'external' WHERE ai_job_id = ?", failing);  // provider unavailable
        execution.run(failing);
        assertThat(jdbc.queryForMap("SELECT status, error_code FROM ai_job WHERE ai_job_id = ?", failing))
                .containsEntry("status", "FAILED").containsEntry("error_code", "PROVIDER_UNAVAILABLE");
        assertThat(currentCandidates(ChoiceItemKey.DIRECTION)).isEqualTo(bundle);
        assertThat(column(ChoiceItemKey.DIRECTION, "pending_ai_job_id")).isNull();
        generate(ChoiceItemKey.DIRECTION, "flow-fail-key-000003");
        assertThat(column(ChoiceItemKey.DIRECTION, "current_generation_no")).as("no number used by the failure").isEqualTo(2L);
    }

    @Test void resultIsNotAppliedWhenInputsOrTheItemChanged() {
        long changedAnswer = Long.parseLong(accept(ChoiceItemKey.DIRECTION, "flow-stale-key-00001").aiJobId());
        answer("ORIGIN", "다른 계기를 새로 적었어요");                              // ERD-43
        assertThat(aiJobs.get(1L, changedAnswer).sourceChanged()).isTrue();
        execution.run(changedAnswer);
        assertThat(jdbc.queryForObject("SELECT error_code FROM ai_job WHERE ai_job_id = ?", String.class, changedAnswer))
                .isEqualTo("SOURCE_CHANGED");
        assertThat(count("SELECT COUNT(*) FROM choice_candidate")).isZero();
        assertThat(column(ChoiceItemKey.DIRECTION, "pending_ai_job_id")).isNull();

        generate(ChoiceItemKey.DIRECTION, "flow-stale-key-00002");
        List<Long> bundle = currentCandidates(ChoiceItemKey.DIRECTION);
        long regenerate = Long.parseLong(accept(ChoiceItemKey.DIRECTION, "flow-stale-key-00003").aiJobId());
        choices.select(1L, new SelectionCommand(ChoiceItemKey.DIRECTION, version(ChoiceItemKey.DIRECTION), bundle.get(1)));
        execution.run(regenerate);                                                  // ERD-29
        assertThat(jdbc.queryForObject("SELECT error_code FROM ai_job WHERE ai_job_id = ?", String.class, regenerate))
                .isEqualTo("SOURCE_CHANGED");
        assertThat(currentCandidates(ChoiceItemKey.DIRECTION)).isEqualTo(bundle);
        assertThat(column(ChoiceItemKey.DIRECTION, "selected_candidate_id")).as("selection kept").isEqualTo(bundle.get(1));
    }

    @Test void selectionEditsAndBundlesKeepPerCandidateEdits() {
        generate(ChoiceItemKey.DIRECTION, "flow-edit-key-000001");
        List<Long> first = currentCandidates(ChoiceItemKey.DIRECTION);
        long a = first.get(0);
        long b = first.get(1);
        var key = ChoiceItemKey.DIRECTION;

        choices.select(1L, new SelectionCommand(key, version(key), a));
        assertThat(code(() -> choices.edit(1L, new CandidateEditCommand(key, b, version(key), "x"))))
                .isEqualTo(ErrorCode.CANDIDATE_NOT_SELECTED);
        long beforeEdit = version(key);
        assertThat(choices.edit(1L, new CandidateEditCommand(key, a, beforeEdit, "고친 첫 방향")).choiceItem().text())
                .isEqualTo("고친 첫 방향");
        assertThat(version(key)).isEqualTo(beforeEdit + 1);
        assertThat(code(() -> choices.edit(1L, new CandidateEditCommand(key, a, beforeEdit, "늦은 편집"))))
                .as("resent/late edit").isEqualTo(ErrorCode.VERSION_CONFLICT);
        choices.select(1L, new SelectionCommand(key, version(key), b));
        var back = choices.select(1L, new SelectionCommand(key, version(key), a));       // ERD-27
        assertThat(back.choiceItem().text()).isEqualTo("고친 첫 방향");
        long noOp = version(key);
        choices.edit(1L, new CandidateEditCommand(key, a, noOp, "고친 첫 방향"));
        assertThat(version(key)).as("same text is a no-op").isEqualTo(noOp);

        assertThat(code(() -> choices.select(1L, new SelectionCommand(ChoiceItemKey.BRAND_STORY,
                version(ChoiceItemKey.BRAND_STORY), a)))).as("another item's candidate").isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        generate(key, "flow-edit-key-000002");                                       // ERD-28
        assertThat(column(key, "current_generation_no")).isEqualTo(2L);
        assertThat(column(key, "selected_candidate_id")).isNull();
        assertThat(code(() -> choices.select(1L, new SelectionCommand(key, version(key), a))))
                .isEqualTo(ErrorCode.CANDIDATE_NOT_CURRENT);
        assertThat(jdbc.queryForObject("SELECT edited_text FROM choice_candidate WHERE choice_candidate_id = ?",
                String.class, a)).as("earlier bundle's edit preserved").isEqualTo("고친 첫 방향");
        assertThat(count("SELECT COUNT(*) FROM choice_candidate")).isEqualTo(6);
    }

    @Test void recoveryExpiresOldPendingJobsAndReleasesTheItem() {
        long id = Long.parseLong(accept(ChoiceItemKey.DIRECTION, "flow-recover-key-001").aiJobId());
        // created_at holds UTC (hibernate.jdbc.time_zone=UTC); NOW(6) would follow the MySQL session time zone.
        jdbc.update("UPDATE ai_job SET created_at = UTC_TIMESTAMP(6) - INTERVAL 10 MINUTE WHERE ai_job_id = ?", id);
        execution.recover();
        assertThat(jdbc.queryForMap("SELECT status, error_code FROM ai_job WHERE ai_job_id = ?", id))
                .containsEntry("status", "FAILED").containsEntry("error_code", "QUEUE_EXPIRED");
        assertThat(column(ChoiceItemKey.DIRECTION, "pending_ai_job_id")).isNull();
        assertThat(execution.run(id)).isFalse();
    }

    @Test void prerequisitesAreCheckedAgainstStoredState() {
        jdbc.update("UPDATE creator_profile SET work_field = '  ' WHERE creator_profile_id = 1");
        assertThat(code(() -> accept(ChoiceItemKey.DIRECTION, "flow-prereq-key-0001"))).isEqualTo(ErrorCode.PREREQUISITE_NOT_READY);
        assertThat(code(() -> accept(ChoiceItemKey.BRAND_MISSION, "flow-prereq-key-0002")))
                .as("DIRECTION not approved").isEqualTo(ErrorCode.PREREQUISITE_NOT_READY);
        assertThat(count("SELECT COUNT(*) FROM ai_job")).as("rejections write nothing").isZero();
    }
}
