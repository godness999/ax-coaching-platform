package com.axcoaching.backend.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.RecordingStatementInspector;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W2-3-7A-R1-2: the executor claim's global RUNNING limit on the isolated MySQL (REPEATABLE READ). The executor and
 * its claim are the production {@link AiJobExecution}; only the purpose target is a test double whose provider call
 * blocks on a latch, counts calls and records the highest number of calls in progress at once. No provider is
 * contacted (no mock or BAZE HTTP at all). Rows are BRAND_LAYER jobs without a product, removed by
 * {@code IsolatedRows} before and after each test. The Spring context is the one {@code ContentReviewJobsMysqlTest}
 * uses (same properties), so no extra connection pool is created.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.axcoaching.backend.support.RecordingStatementInspector")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class AiJobRunningLimitMysqlTest extends ReviewMysqlTestSupport {
    private static final int WAIT = 20;
    private static final String JOB_COLUMNS = "status, version, created_at, updated_at, started_at, finished_at, "
            + "cancel_requested_at, error_code, error_message, input_tokens, output_tokens";

    @Autowired AiJobRepository jobs;
    @Autowired CreatorProfileRepository profiles;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired Clock clock;

    private final BlockingTarget target = new BlockingTarget();
    private final AtomicInteger keys = new AtomicInteger();
    private ExecutorService pool;
    private AiJobExecution execution;

    /** Provider double: blocks each call until its job is released, then returns or throws the configured result. */
    static final class BlockingTarget implements AiJobTarget<String> {
        final Map<Long, CountDownLatch> releases = new ConcurrentHashMap<>();
        final Map<Long, RuntimeException> failures = new ConcurrentHashMap<>();
        final List<Long> executed = java.util.Collections.synchronizedList(new ArrayList<>());
        final List<Long> applied = java.util.Collections.synchronizedList(new ArrayList<>());
        final Map<Long, CountDownLatch> started = new ConcurrentHashMap<>();
        final AtomicInteger inProgress = new AtomicInteger();
        final AtomicInteger maxInProgress = new AtomicInteger();
        final AtomicBoolean transactionDuringCall = new AtomicBoolean();

        @Override public boolean supports(AiJobPurpose purpose) { return purpose == AiJobPurpose.BRAND_LAYER; }

        @Override public String execute(AiJob job) {
            long id = job.getAiJobId();
            if (TransactionSynchronizationManager.isActualTransactionActive()) transactionDuringCall.set(true);
            executed.add(id);
            maxInProgress.accumulateAndGet(inProgress.incrementAndGet(), Math::max);
            try {
                started.computeIfAbsent(id, key -> new CountDownLatch(1)).countDown();
                CountDownLatch release = releases.get(id);
                if (release != null && !release.await(WAIT, TimeUnit.SECONDS)) throw new IllegalStateException("not released");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            } finally {
                inProgress.decrementAndGet();
            }
            RuntimeException failure = failures.get(id);
            if (failure != null) throw failure;
            return "result-" + id;
        }

        @Override public AiJobApplyOutcome apply(AiJob job, String result, Instant now) {
            applied.add(job.getAiJobId());
            return AiJobApplyOutcome.applied(AiJobResultResponse.choiceCandidates(job.getAiJobId(), 1));
        }

        @Override public void release(AiJob job, Instant now) {}
        @Override public AiJobResultResponse resultOf(AiJob job) { return null; }
        @Override public boolean sourceChanged(AiJob job) { return false; }

        void hold(long id) { releases.put(id, new CountDownLatch(1)); }
        void free(long id) { releases.get(id).countDown(); }
        void awaitStarted(long id) throws InterruptedException {
            assertThat(started.computeIfAbsent(id, key -> new CountDownLatch(1)).await(WAIT, TimeUnit.SECONDS))
                    .as("provider call of job " + id).isTrue();
        }
    }

    @BeforeEach void setUpExecution() {
        pool = Executors.newFixedThreadPool(4);
        execution = execution(new TransactionTemplate(transactionManager));
    }

    @AfterEach void stopThreads() throws InterruptedException {
        target.releases.values().forEach(CountDownLatch::countDown);
        pool.shutdown();
        assertThat(pool.awaitTermination(WAIT, TimeUnit.SECONDS)).isTrue();
        RecordingStatementInspector.clearHook();
        assertThat(target.transactionDuringCall).as("provider called inside a transaction").isFalse();
    }

    /** The production executor with the default limit 2 and this test's target. */
    private AiJobExecution execution(TransactionTemplate template) {
        var properties = new AiProperties();
        properties.setProvider("mock");
        properties.setMaxRunning(2);
        return new AiJobExecution(jobs, new AiJobTargets(List.of(target)), template, properties, clock, profiles);
    }

    // ---- R1-2-A: no free slot keeps the job PENDING with every field ----

    @Test void fullSlotsKeepTheThirdJobPendingAndUnchanged() throws Exception {
        long first = pending();
        long second = pending();
        long third = pending();
        Future<Boolean> one = runHeld(first);
        Future<Boolean> two = runHeld(second);
        assertThat(runningIds()).containsExactlyInAnyOrder(first, second);
        Map<String, Object> before = row(third);

        assertThat(execution.run(third)).as("no global slot").isFalse();

        assertThat(row(third)).isEqualTo(before).containsEntry("status", "PENDING").containsEntry("started_at", null);
        assertThat(runningIds()).containsExactlyInAnyOrder(first, second);
        assertThat(target.executed).containsExactlyInAnyOrder(first, second);
        assertThat(target.applied).isEmpty();
        assertThat(count("ai_job WHERE input_tokens IS NOT NULL OR output_tokens IS NOT NULL")).isZero();

        target.free(first);
        assertThat(one.get(WAIT, TimeUnit.SECONDS)).isTrue();
        assertThat(status(first)).isEqualTo("SUCCEEDED");
        assertThat(execution.run(third)).as("the returned slot is used").isTrue();
        assertThat(status(third)).isEqualTo("SUCCEEDED");
        target.free(second);
        assertThat(two.get(WAIT, TimeUnit.SECONDS)).isTrue();
        assertThat(target.executed).containsExactlyInAnyOrder(first, second, third);
        assertThat(target.applied).containsExactlyInAnyOrder(first, second, third);
        assertThat(target.maxInProgress).hasValue(2);
    }

    /**
     * The claim's SQL (REPEATABLE READ): job row FOR UPDATE, gate FOR UPDATE, then the RUNNING count as the first
     * plain read, then the UPDATE. No plain read precedes the gate, so the read view starts after it.
     */
    @Test void claimSqlTakesTheJobRowThenTheGateBeforeItsFirstPlainRead() {
        long job = pending();
        target.failures.put(job, new AiJobFailure(AiJobErrorCode.INVALID_AI_OUTPUT, "x"));
        RecordingStatementInspector.start();
        RecordingStatementInspector.beforeFirst(sql -> sql.startsWith("update ai_job"), () -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isFalse();
        });
        assertThat(execution.run(job)).isTrue();
        List<String> sql = RecordingStatementInspector.stop();
        int update = indexOf(sql, statement -> statement.startsWith("update ai_job"));
        List<String> claim = sql.subList(0, update + 1);
        assertThat(claim).satisfiesExactly(
                s -> assertThat(s).contains("from ai_job ", "for update"),
                s -> assertThat(s).contains("from creator_profile ", "for update"),
                s -> assertThat(s).startsWith("select count(").contains("from ai_job ").doesNotContain("for update"),
                s -> assertThat(s).startsWith("update ai_job"));
        assertThat(status(job)).isEqualTo("FAILED");
    }

    // ---- R1-2-B: the last slot is taken once even when both claims wait at the gate ----

    @Test void lastSlotRaceStartsExactlyOneJob() throws Exception {
        long running = pending();
        long left = pending();
        long right = pending();
        Future<Boolean> occupied = runHeld(running);
        target.hold(left);
        target.hold(right);
        var gateHeld = new CountDownLatch(1);
        var releaseGate = new CountDownLatch(1);
        Future<?> holder = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertThat(profiles.lockRowById(CreatorProfile.SINGLETON_ID)).isPresent();
            gateHeld.countDown();
            await(releaseGate);
        }));
        await(gateHeld);
        Future<Boolean> a = pool.submit(() -> execution.run(left));
        Future<Boolean> b = pool.submit(() -> execution.run(right));
        // Both claims hold their own job row and wait for the gate: their transactions started before either commits.
        awaitWaiting("from creator_profile", "for update", 2);
        releaseGate.countDown();
        holder.get(WAIT, TimeUnit.SECONDS);

        // Both reservations are decided once one claim returned (no slot) or both provider calls began (limit broken).
        awaitCondition(() -> a.isDone() || b.isDone()
                || (target.executed.contains(left) && target.executed.contains(right)));
        assertThat(runningIds()).as("global RUNNING after the last-slot race (a stale read view starts both)")
                .hasSize(2).contains(running);
        long winner = awaitAnyStarted(left, right);
        long loser = winner == left ? right : left;
        Future<Boolean> loserRun = winner == left ? b : a;
        assertThat(loserRun.get(WAIT, TimeUnit.SECONDS)).as("the loser saw the winner's committed start").isFalse();
        assertThat(runningIds()).containsExactlyInAnyOrder(running, winner);
        assertThat(status(loser)).isEqualTo("PENDING");
        assertThat(row(loser)).containsEntry("started_at", null).containsEntry("version", 0L);
        assertThat(target.executed).containsExactlyInAnyOrder(running, winner);
        assertThat(target.maxInProgress).hasValue(2);

        target.free(running);
        target.free(winner);
        assertThat(occupied.get(WAIT, TimeUnit.SECONDS)).isTrue();
        assertThat((winner == left ? a : b).get(WAIT, TimeUnit.SECONDS)).isTrue();
        target.releases.remove(loser);
        assertThat(execution.run(loser)).isTrue();
        assertThat(target.executed).containsExactlyInAnyOrder(running, winner, loser);
        assertThat(target.applied).containsExactlyInAnyOrder(running, winner, loser);
    }

    /**
     * An open transaction holding a shared lock on the gate row (what an uncommitted INSERT of a creator_profile child
     * — product, work draft, document, story answer — takes for its FK check) delays the claim until it commits; the
     * job then starts. The claim holds its own job row meanwhile and changes nothing before the gate.
     */
    @Test void claimWaitsForASharedLockOnTheGateRowThenStarts() throws Exception {
        long job = pending();
        Map<String, Object> before = row(job);
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Future<?> holder = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT creator_profile_id FROM creator_profile WHERE creator_profile_id = 1 FOR SHARE",
                    Long.class);
            held.countDown();
            await(release);
        }));
        await(held);
        Future<Boolean> claim = pool.submit(() -> execution.run(job));
        awaitWaiting("from creator_profile", "for update", 1);
        assertThat(claim.isDone()).isFalse();
        assertThat(row(job)).isEqualTo(before);
        assertThat(target.executed).isEmpty();
        release.countDown();
        holder.get(WAIT, TimeUnit.SECONDS);
        assertThat(claim.get(WAIT, TimeUnit.SECONDS)).isTrue();
        assertThat(status(job)).isEqualTo("SUCCEEDED");
    }

    // ---- R1-2-C: one job claimed twice, slots returned by success / failure / cancellation, rollback ----

    @Test void sameJobClaimedTwiceRunsOnce() throws Exception {
        long job = pending();
        target.hold(job);
        var gateHeld = new CountDownLatch(1);
        var releaseGate = new CountDownLatch(1);
        Future<?> holder = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertThat(profiles.lockRowById(CreatorProfile.SINGLETON_ID)).isPresent();
            gateHeld.countDown();
            await(releaseGate);
        }));
        await(gateHeld);
        Future<Boolean> first = pool.submit(() -> execution.run(job));
        awaitWaiting("from creator_profile", "for update", 1);
        Future<Boolean> second = pool.submit(() -> execution.run(job));
        awaitWaiting("from ai_job", "for update", 1);
        releaseGate.countDown();
        holder.get(WAIT, TimeUnit.SECONDS);
        target.awaitStarted(job);
        target.free(job);
        assertThat(List.of(first.get(WAIT, TimeUnit.SECONDS), second.get(WAIT, TimeUnit.SECONDS)))
                .containsExactly(true, false);
        assertThat(target.executed).containsExactly(job);
        assertThat(target.applied).containsExactly(job);
        assertThat(status(job)).isEqualTo("SUCCEEDED");
    }

    /** Whichever way a RUNNING job ends, its slot goes to the waiting job; a cancelled call holds it until it returns. */
    @ParameterizedTest @ValueSource(strings = {"SUCCEEDED", "FAILED", "CANCELLED"})
    void endingJobReturnsItsSlot(String end) throws Exception {
        long ending = pending();
        long other = pending();
        long waiting = pending();
        if (end.equals("FAILED")) target.failures.put(ending, new AiJobFailure(AiJobErrorCode.PROVIDER_TIMEOUT, "시간 초과"));
        Future<Boolean> endingRun = runHeld(ending);
        Future<Boolean> otherRun = runHeld(other);
        if (end.equals("CANCELLED")) {
            // D-AI-02 on a RUNNING job only records the request; the job stays RUNNING while its call is in progress
            tx.executeWithoutResult(status -> {
                AiJob job = jobs.findByIdForUpdate(ending).orElseThrow();
                assertThat(job.requestCancellation(clock.instant())).isEqualTo(AiJob.CancelOutcome.CANCEL_REQUESTED);
                jobs.flush();
            });
            assertThat(status(ending)).isEqualTo("RUNNING");
            assertThat(execution.run(waiting)).as("a cancelled call still in progress keeps its slot").isFalse();
        }
        assertThat(execution.run(waiting)).isFalse();
        assertThat(status(waiting)).isEqualTo("PENDING");

        target.free(ending);
        assertThat(endingRun.get(WAIT, TimeUnit.SECONDS)).isTrue();
        assertThat(status(ending)).isEqualTo(end);
        assertThat(execution.run(waiting)).isTrue();
        assertThat(status(waiting)).isEqualTo("SUCCEEDED");
        target.free(other);
        assertThat(otherRun.get(WAIT, TimeUnit.SECONDS)).isTrue();
        List<Long> applied = end.equals("SUCCEEDED") ? List.of(ending, other, waiting) : List.of(other, waiting);
        assertThat(target.applied).containsExactlyInAnyOrderElementsOf(applied);
        assertThat(target.executed).containsExactlyInAnyOrder(ending, other, waiting);
        assertThat(target.maxInProgress).hasValue(2);
    }

    /** An error after the reservation's UPDATE rolls it back: PENDING with every field, no provider call. */
    @Test void failedReservationRollsBackAndKeepsThePendingJob() throws Exception {
        long job = pending();
        Map<String, Object> before = row(job);
        var failOnce = new AtomicBoolean(true);
        var updated = new AtomicBoolean();
        var failing = new TransactionTemplate(transactionManager) {
            @Override public <T> T execute(TransactionCallback<T> action) {
                return super.execute(status -> {
                    T result = action.doInTransaction(status);
                    if (failOnce.getAndSet(false)) {
                        // the UPDATE ran in this transaction; another connection still sees the committed PENDING row
                        String inside = status(job);
                        String outside;
                        try {
                            outside = pool.submit(() -> status(job)).get(WAIT, TimeUnit.SECONDS);
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                        updated.set(inside.equals("RUNNING") && outside.equals("PENDING"));
                        throw new IllegalStateException("reservation commit refused");
                    }
                    return result;
                });
            }
        };
        AiJobExecution withFailure = execution(failing);
        assertThatThrownBy(() -> withFailure.run(job)).hasMessage("reservation commit refused");
        assertThat(updated).isTrue();
        assertThat(row(job)).isEqualTo(before);
        assertThat(target.executed).isEmpty();
        assertThat(withFailure.run(job)).as("the next dispatch runs it").isTrue();
        assertThat(status(job)).isEqualTo("SUCCEEDED");
        assertThat(target.executed).containsExactly(job);
    }

    // ---- helpers ----

    /** Starts the job on a pool thread and waits until its (held) provider call is in progress. */
    private Future<Boolean> runHeld(long id) throws InterruptedException {
        target.hold(id);
        Future<Boolean> run = pool.submit(() -> execution.run(id));
        target.awaitStarted(id);
        return run;
    }

    private long pending() {
        int n = keys.incrementAndGet();
        return tx.execute(status -> jobs.save(AiJob.accept(AiJobPurpose.BRAND_LAYER, null,
                String.format("r1-2-limit-%012d", n), "a".repeat(64), "{}", 1, "limit-test-v1", "mock", "mock-model",
                clock.instant().minusSeconds(60).plusMillis(n))).getAiJobId());
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("SELECT " + JOB_COLUMNS + " FROM ai_job WHERE ai_job_id = ?", id);
    }

    private String status(long id) {
        return jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, id);
    }

    private List<Long> runningIds() {
        return jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status = 'RUNNING'", Long.class);
    }

    private long count(String from) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + from, Long.class);
    }

    private static void awaitCondition(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) TimeUnit.MILLISECONDS.sleep(5);
        assertThat(condition.getAsBoolean()).as("race outcome").isTrue();
    }

    private long awaitAnyStarted(long left, long right) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (System.nanoTime() < deadline) {
            List<Long> running = runningIds();
            if (running.contains(left) && target.executed.contains(left)) return left;
            if (running.contains(right) && target.executed.contains(right)) return right;
            TimeUnit.MILLISECONDS.sleep(5);
        }
        throw new AssertionError("neither job started");
    }

    private void awaitWaiting(String fragment, String other, int expected) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID <> "
                    + "CONNECTION_ID() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ? AND LOWER(INFO) LIKE ?",
                    Integer.class, "%" + fragment + "%", "%" + other + "%");
            if (waiting != null && waiting >= expected) return;
            Thread.onSpinWait();
        }
        throw new AssertionError("no " + expected + " statement(s) waiting on " + fragment + " " + other);
    }

    private static int indexOf(List<String> sql, java.util.function.Predicate<String> match) {
        for (int i = 0; i < sql.size(); i++) if (match.test(sql.get(i))) return i;
        throw new AssertionError("statement not found in " + sql);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT, TimeUnit.SECONDS)) throw new IllegalStateException("timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
