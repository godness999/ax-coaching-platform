package com.axcoaching.backend.ai.repository;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/**
 * Isolated MySQL only (requires Flyway V4, which requires the product migration). Uses onboarding
 * purposes only, so {@link IsolatedRows#deleteChoices} removes every row these tests create.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class AiJobRepositoryMysqlTest {
    private static final Instant T0 = Instant.parse("2026-11-23T04:00:00.123456789Z");
    private static final String KEY = "AbCdEfGh-0123456789";

    @Autowired AiJobRepository jobs;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @Autowired OnboardingInitializer initializer;

    /**
     * AUTH-FINAL: 앞 클래스가 남긴 다른 목적의 작업(검토·소개글 등)이 있어도 이 클래스가 독립적으로 시작하도록, 목적과
     * 관계없이 모든 작업을 FK 순서로 지운 뒤 "작업 없음"을 확인한다(실행 순서를 강제하지 않는다).
     */
    @BeforeEach void clearJobs() {
        IsolatedRows.deleteAiJobs(jdbc);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_job", Integer.class))
                .as("tests assume no other jobs in the isolated schema").isZero();
    }

    @AfterEach void restoreStartupRows() {
        IsolatedRows.deleteAiJobs(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    private static AiJob newJob(String key) {
        return AiJob.accept(1L, AiJobPurpose.BRAND_LAYER, null, key, "a".repeat(64),
                "{\"schemaVersion\":1,\"target\":{\"choiceItemId\":\"5\"}}", 1,
                "depth-template-v1", "mock", "depth-template-v1", T0);
    }

    private long insertJob(String key, String status, String createdAt, String startedAt, String finishedAt,
                           String cancelRequestedAt) {
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, "
                + "provider, model_name, status, started_at, finished_at, cancel_requested_at, created_at, updated_at) "
                + "VALUES (1, 'BRAND_LAYER', ?, REPEAT('a', 64), '{}', 'depth-template-v1', 'mock', 'depth-template-v1', "
                + "?, ?, ?, ?, ?, ?)", key, status, startedAt, finishedAt, cancelRequestedAt, createdAt, createdAt);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private void rejects(String sql, Object... args) {
        assertThatThrownBy(() -> jdbc.update(sql, args)).as(sql).isInstanceOf(DataAccessException.class);
    }

    @Test void entityRoundTripAndTransitionsSatisfyTheChecks() {
        tx.executeWithoutResult(status -> {
            AiJob job = jobs.save(newJob(KEY));
            jobs.flush();
            long id = job.getAiJobId();
            assertThat(job.getVersion()).isZero();
            var row = jdbc.queryForMap("SELECT status, version, snapshot_schema_version, product_id, finished_at, "
                    + "JSON_UNQUOTE(JSON_EXTRACT(input_snapshot, '$.target.choiceItemId')) AS target, "
                    + "created_at FROM ai_job WHERE ai_job_id = ?", id);
            assertThat(row.get("status")).isEqualTo("PENDING");
            assertThat(row.get("target")).as("snapshot stored as JSON").isEqualTo("5");
            assertThat(row.get("product_id")).isNull();
            assertThat(row.get("finished_at")).isNull();

            em.clear();
            AiJob read = jobs.findById(id).orElseThrow();
            assertThat(read.getStatus()).isEqualTo(AiJobStatus.PENDING);
            assertThat(read.getPurpose()).isEqualTo(AiJobPurpose.BRAND_LAYER);
            assertThat(read.getCreatedAt()).isEqualTo(Instant.parse("2026-11-23T04:00:00.123456Z"));
            assertThat(read.getInputSnapshot()).contains("choiceItemId");

            AiJob locked = jobs.findByIdForUpdate(id).orElseThrow();
            locked.start(T0.plusSeconds(1));
            jobs.flush();
            assertThat(locked.getVersion()).isEqualTo(1L);
            assertThat(locked.requestCancellation(T0.plusSeconds(2))).isEqualTo(AiJob.CancelOutcome.CANCEL_REQUESTED);
            jobs.flush();
            assertThat(locked.finishWithoutResult(AiJobErrorCode.SOURCE_CHANGED, null, T0.plusSeconds(3)))
                    .isEqualTo(AiJobStatus.CANCELLED);
            jobs.flush();
            var done = jdbc.queryForMap("SELECT status, error_code, finished_at, cancel_requested_at, version "
                    + "FROM ai_job WHERE ai_job_id = ?", id);
            assertThat(done.get("status")).isEqualTo("CANCELLED");
            assertThat(done.get("error_code")).isNull();
            assertThat(done.get("finished_at")).isNotNull();
            assertThat(done.get("cancel_requested_at")).isNotNull();
            assertThat(((Number) done.get("version")).longValue()).isEqualTo(3L);
            status.setRollbackOnly();
        });
    }

    @Test void pendingCancellationPersistsCancelledWithRequestTime() {
        tx.executeWithoutResult(status -> {
            AiJob job = jobs.save(newJob(KEY));
            jobs.flush();
            assertThat(job.requestCancellation(T0.plusSeconds(1))).isEqualTo(AiJob.CancelOutcome.CANCELLED);
            jobs.flush();
            assertThat(jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class,
                    job.getAiJobId())).isEqualTo("CANCELLED");
            status.setRollbackOnly();
        });
    }

    @Test void idempotencyKeyLookupIsExactAndTheKeyIsUnique() {
        tx.executeWithoutResult(status -> {
            AiJob job = jobs.save(newJob(KEY));
            jobs.flush();
            assertThat(jobs.findByProfileAndIdempotencyKey(1L, KEY)).get().extracting(AiJob::getAiJobId).isEqualTo(job.getAiJobId());
            assertThat(jobs.findByProfileAndIdempotencyKey(1L, KEY.toLowerCase())).as("ASCII binary: case-sensitive").isEmpty();
            insertJob(KEY.toLowerCase(), "PENDING", "2026-11-23 04:00:00", null, null, null);
            assertThat(jobs.findByProfileAndIdempotencyKey(1L, KEY.toLowerCase())).isPresent();
            // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
            rejects("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, "
                    + "provider, model_name, created_at, updated_at) VALUES (1, 'BRAND_LAYER', ?, REPEAT('b', 64), '{}', "
                    + "'v1', 'mock', 'm', NOW(6), NOW(6))", KEY);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_job WHERE idempotency_key = ?", Integer.class, KEY))
                    .as("ERD-30: one row per key").isOne();
            status.setRollbackOnly();
        });
    }

    @Test void databaseRejectsInvalidStatesCodesJsonAndProduct() {
        tx.executeWithoutResult(status -> {
            long id = insertJob(KEY, "PENDING", "2026-11-23 04:00:00", null, null, null);
            rejects("UPDATE ai_job SET status = 'CANCELLED', finished_at = NOW(6) WHERE ai_job_id = ?", id);
            rejects("UPDATE ai_job SET status = 'SUCCEEDED' WHERE ai_job_id = ?", id);
            rejects("UPDATE ai_job SET finished_at = NOW(6) WHERE ai_job_id = ?", id);
            rejects("UPDATE ai_job SET status = 'DONE' WHERE ai_job_id = ?", id);
            rejects("UPDATE ai_job SET purpose = 'brand_layer' WHERE ai_job_id = ?", id);
            rejects("UPDATE ai_job SET input_tokens = -1 WHERE ai_job_id = ?", id);
            rejects("UPDATE ai_job SET output_tokens = -1 WHERE ai_job_id = ?", id);
            rejects("UPDATE ai_job SET snapshot_schema_version = 0 WHERE ai_job_id = ?", id);
            rejects("UPDATE ai_job SET version = -1 WHERE ai_job_id = ?", id);
            rejects("UPDATE ai_job SET input_snapshot = 'not json' WHERE ai_job_id = ?", id);
            rejects("UPDATE ai_job SET product_id = 999999999 WHERE ai_job_id = ?", id);
            rejects("UPDATE ai_job SET request_hash = NULL WHERE ai_job_id = ?", id);
            assertThat(jdbc.update("UPDATE ai_job SET status = 'CANCELLED', cancel_requested_at = NOW(6), "
                    + "finished_at = NOW(6) WHERE ai_job_id = ?", id)).isEqualTo(1);
            status.setRollbackOnly();
        });
    }

    @Test void limitDispatchAndRecoveryQueriesUseStatusAndTimeOrder() {
        tx.executeWithoutResult(status -> {
            long p1 = insertJob("test-job-pending-01", "PENDING", "2026-11-23 04:00:01", null, null, null);
            long p2 = insertJob("test-job-pending-02", "PENDING", "2026-11-23 04:00:00", null, null, null);
            long p3 = insertJob("test-job-pending-03", "PENDING", "2026-11-23 04:00:00", null, null, null);
            long r1 = insertJob("test-job-running-01", "RUNNING", "2026-11-23 04:00:00", "2026-11-23 04:00:05", null, null);
            insertJob("test-job-running-02", "RUNNING", "2026-11-23 04:00:00", "2026-11-23 04:00:10", null, null);
            insertJob("test-job-success-01", "SUCCEEDED", "2026-11-23 04:00:00", "2026-11-23 04:00:01",
                    "2026-11-23 04:00:02", null);

            assertThat(jobs.findIdsByStatusInCreationOrder(AiJobStatus.PENDING, PageRequest.of(0, 2)))
                    .as("oldest first, ID breaks ties, bounded").containsExactly(p2, p3);
            assertThat(jobs.findIdsByStatusInCreationOrder(AiJobStatus.PENDING, PageRequest.of(0, 10)))
                    .containsExactly(p2, p3, p1);
            assertThat(jobs.findIdsByStatusCreatedBefore(AiJobStatus.PENDING, Instant.parse("2026-11-23T04:00:01Z")))
                    .containsExactly(p2, p3);
            assertThat(jobs.findIdsByStatusStartedBefore(AiJobStatus.RUNNING, Instant.parse("2026-11-23T04:00:10Z")))
                    .containsExactly(r1);
            assertThat(jobs.countByStatusIn(List.of(AiJobStatus.PENDING, AiJobStatus.RUNNING))).isEqualTo(5);
            assertThat(jobs.countByStatusIn(List.of(AiJobStatus.RUNNING))).isEqualTo(2);
            assertThat(jobs.countCreatedSince(Instant.parse("2026-11-23T04:00:01Z"))).isOne();
            assertThat(jobs.findEarliestCreatedSince(Instant.parse("2026-11-23T04:00:00Z")))
                    .isEqualTo(Instant.parse("2026-11-23T04:00:00Z"));
            assertThat(jobs.findEarliestCreatedSince(Instant.parse("2026-11-23T04:00:02Z"))).isNull();
            status.setRollbackOnly();
        });
    }

    /**
     * W1-3-6A: the 60 s rate window at microsecond precision (DATETIME(6), UTC). A job accepted exactly at
     * {@code now - 60 s} is still inside ({@code created_at >= since}); one microsecond earlier is outside. The
     * acceptance computes {@code since} from the same {@code now} it stores as the new job's {@code created_at}.
     */
    @Test void rateWindowBoundaryIsInclusiveAtMicrosecondPrecision() {
        tx.executeWithoutResult(status -> {
            insertJob("test-job-window-before", "PENDING", "2026-11-23 03:59:59.999999", null, null, null);
            insertJob("test-job-window-exact1", "PENDING", "2026-11-23 04:00:00.000000", null, null, null);
            insertJob("test-job-window-after1", "PENDING", "2026-11-23 04:00:00.000001", null, null, null);
            Instant since = Instant.parse("2026-11-23T04:00:00Z");
            assertThat(jobs.countCreatedSince(since)).isEqualTo(2);
            assertThat(jobs.countCreatedSince(since.plusNanos(1_000))).isOne();
            assertThat(jobs.countCreatedSince(since.minusNanos(1_000))).isEqualTo(3);
            assertThat(jobs.findEarliestCreatedSince(since)).isEqualTo(since);
            status.setRollbackOnly();
        });
    }

    @Test void jobLockBlocksCompetingTransaction() throws Exception {
        long id = tx.execute(status -> insertJob(KEY, "PENDING", "2026-11-23 04:00:00", null, null, null));
        LockAssertions.assertBlocksCompetingTransaction(tx, jdbc, () -> jobs.findByIdForUpdate(id).orElseThrow());
    }
}
