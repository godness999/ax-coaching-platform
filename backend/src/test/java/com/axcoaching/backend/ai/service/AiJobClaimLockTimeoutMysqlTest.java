package com.axcoaching.backend.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationCommand;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationRequest;
import com.axcoaching.backend.writing.service.ProductDescriptionGenerationService;
import java.lang.reflect.Field;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W2-3-7A-R1-3-F: a real MySQL lock wait timeout (1205) inside the executor's claim (execution reservation). The
 * Spring context is the one of {@code ProductDescriptionRevisionLockTimeoutServerMysqlTest}: only its pool starts its
 * connections with {@code innodb_lock_wait_timeout = 2} (the server's global value is unchanged). A test transaction
 * holds the gate ({@code creator_profile} 1) or the job's own {@code ai_job} row; the claim times out, its
 * transaction rolls back and the job stays PENDING with every column; no provider call, no result. Through the
 * production {@link AiJobWorker} the exception is logged, the worker thread and the {@code inFlight} entry are
 * released, and the next dispatch after the lock is gone runs the job to SUCCEEDED (mock provider). This is not the
 * acceptance path: acceptance turns 1205 into HTTP 503; a claim has no client, the job just waits for a later dispatch
 * (no new job, no new idempotency key).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"server.address=127.0.0.1",
        "spring.datasource.hikari.connection-init-sql=SET SESSION innodb_lock_wait_timeout = 2"})
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@ExtendWith(OutputCaptureExtension.class)
class AiJobClaimLockTimeoutMysqlTest {
    private static final int WAIT = 20;
    private static final String COLUMNS = "status, version, created_at, updated_at, started_at, finished_at, "
            + "cancel_requested_at, error_code, error_message, input_tokens, output_tokens, provider, model_name";

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired OnboardingInitializer initializer;
    @Autowired AiJobExecution execution;
    @Autowired AiJobRepository jobs;
    @Autowired AiJobTargets targets;
    @Autowired AiProperties ai;
    @Autowired Clock clock;
    @Autowired CreatorProfileRepository profiles;
    @Autowired ProductDescriptionGenerationService drafts;

    private final AtomicInteger keys = new AtomicInteger();
    private ExecutorService pool;

    @BeforeEach void freshRows() {
        pool = Executors.newFixedThreadPool(4);
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @AfterEach void cleanRows() throws InterruptedException {
        pool.shutdownNow();
        assertThat(pool.awaitTermination(WAIT, TimeUnit.SECONDS)).isTrue();
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    /** Counts provider calls of the real W1 target (mock generator) without changing what it does. */
    static final class CountingTarget implements AiJobTarget<Object> {
        final AiJobTarget<Object> delegate;
        final AtomicInteger executed = new AtomicInteger();
        final AtomicInteger applied = new AtomicInteger();

        CountingTarget(AiJobTarget<Object> delegate) { this.delegate = delegate; }

        @Override public boolean supports(AiJobPurpose purpose) { return purpose == AiJobPurpose.PRODUCT_DESCRIPTION; }
        @Override public Object execute(AiJob job) {
            executed.incrementAndGet();
            return delegate.execute(job);
        }
        @Override public AiJobApplyOutcome apply(AiJob job, Object result, Instant now) {
            applied.incrementAndGet();
            return delegate.apply(job, result, now);
        }
        @Override public void release(AiJob job, Instant now) { delegate.release(job, now); }
        @Override public AiJobUsage usage(Object result) { return delegate.usage(result); }
        @Override public AiJobResultResponse resultOf(AiJob job) { return delegate.resultOf(job); }
        @Override public boolean sourceChanged(AiJob job) { return delegate.sourceChanged(job); }
    }

    @ParameterizedTest @ValueSource(strings = {"gate", "job-row"})
    void claimTimesOutRollsBackAndTheNextDispatchRunsTheJob(String held, CapturedOutput output) throws Exception {
        assertThat(jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class)).isEqualTo(2);
        var counting = new CountingTarget(targets.forPurpose(AiJobPurpose.PRODUCT_DESCRIPTION));
        var counted = new AiJobExecution(jobs, new AiJobTargets(List.of(counting)), new TransactionTemplate(transactionManager),
                ai, clock, profiles);
        List<Long> timeouts = new ArrayList<>();
        for (int rep = 1; rep <= 5; rep++) {
            // 1) the claim itself: a direct run times out with a real 1205 and changes nothing
            long job = acceptDraft();
            Map<String, Object> before = row(job);
            int executedBefore = counting.executed.get();
            String lock = lockSql(held, job);
            long began = System.nanoTime();
            Throwable thrown = holding(lock, () -> {
                Future<Boolean> run = pool.submit(() -> counted.run(job));
                awaitWaiting(held.equals("gate") ? "from creator_profile" : "from ai_job");
                try {
                    run.get(WAIT, TimeUnit.SECONDS);
                    return null;
                } catch (ExecutionException e) {
                    return e.getCause();
                }
            });
            timeouts.add((System.nanoTime() - began) / 1_000_000);
            assertThat(thrown).as("rep " + rep).isInstanceOf(PessimisticLockingFailureException.class);
            assertThat(sqlCode(thrown)).isEqualTo(1205);
            assertThat(row(job)).as("the claim's transaction rolled back").isEqualTo(before);
            assertThat(counting.executed.get()).as("no provider call").isEqualTo(executedBefore);
            assertThat(count("content_revision WHERE ai_job_id = " + job)).isZero();
            assertThat(count("ai_job")).as("no new job").isEqualTo(count("ai_job WHERE ai_job_id <= " + job));
            // the same job later runs normally (no new job, no new idempotency key)
            assertThat(counted.run(job)).isTrue();
            assertThat(row(job)).containsEntry("status", "SUCCEEDED").containsEntry("version", 2L);
            assertThat(counting.executed.get()).isEqualTo(executedBefore + 1);
            assertThat(count("content_revision WHERE ai_job_id = " + job)).isOne();
            retire();
        }
        assertThat(output.getAll()).contains("ErrorCode: 1205").doesNotContain("ErrorCode: 1213");
        System.out.println("R1-3-F direct held=" + held + " reps=5 claim 1205 after ms=" + timeouts);
    }

    /** Through the production worker: logged, thread and inFlight released, retried by the next dispatch. */
    @ParameterizedTest @ValueSource(strings = {"gate", "job-row"})
    void workerSurvivesAClaimTimeoutAndRunsTheJobOnALaterDispatch(String held, CapturedOutput output) throws Exception {
        var worker = new AiJobWorker(jobs, execution, ai);
        try {
            for (int rep = 1; rep <= 5; rep++) {
                long job = acceptDraft();
                Map<String, Object> before = row(job);
                int logged = occurrences(output.getAll(), "AI job " + job + " could not be run");
                holding(lockSql(held, job), () -> {
                    worker.dispatch();
                    awaitWaiting(held.equals("gate") ? "from creator_profile" : "from ai_job");
                    assertThat(inFlight(worker)).containsExactly(job);
                    // the claim's own timeout (2 s) ends the worker thread while the lock is still held
                    awaitTrue(() -> inFlight(worker).isEmpty() && pool(worker).getActiveCount() == 0);
                    assertThat(row(job)).isEqualTo(before);
                    // a dispatch during the lock hits the same timeout again; nothing accumulates
                    return null;
                });
                assertThat(occurrences(output.getAll(), "AI job " + job + " could not be run")).isEqualTo(logged + 1);
                assertThat(row(job)).isEqualTo(before);
                assertThat(count("content_revision WHERE ai_job_id = " + job)).isZero();
                worker.dispatch();
                awaitTrue(() -> "SUCCEEDED".equals(status(job)) && inFlight(worker).isEmpty());
                assertThat(count("content_revision WHERE ai_job_id = " + job)).isOne();
                assertThat(pool(worker).getActiveCount()).isZero();
                retire();
            }
        } finally {
            worker.destroy();
        }
        assertThat(output.getAll()).contains("ErrorCode: 1205").doesNotContain("ErrorCode: 1213");
        System.out.println("R1-3-F worker held=" + held + " reps=5: 1205 logged, inFlight/thread released, next dispatch "
                + "SUCCEEDED");
    }

    // ---- helpers ----

    private String lockSql(String held, long job) {
        return held.equals("gate") ? "SELECT creator_profile_id FROM creator_profile WHERE creator_profile_id = 1 FOR UPDATE"
                : "SELECT ai_job_id FROM ai_job WHERE ai_job_id = " + job + " FOR UPDATE";
    }

    private long acceptDraft() {
        long doc = new ReviewMysqlFixtures(jdbc).document().documentId();
        return Long.parseLong(drafts.accept(new ProductDescriptionGenerationCommand(doc, 0, "r13-f-" + System.nanoTime() + "-"
                + keys.incrementAndGet(), ProductDescriptionGenerationRequest.requestHash(doc, 0))).aiJobId());
    }

    /** Ends unfinished jobs and empties the 60 s window between repetitions (fixture aging, limits unchanged). */
    private void retire() {
        assertThat(count("ai_job WHERE status IN ('PENDING', 'RUNNING')")).isZero();
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR");
    }

    @FunctionalInterface interface Held<T> {
        T run() throws Exception;
    }

    /** A test transaction (normal 50 s wait, its own connection from the same pool) holds {@code lockSql}. */
    private <T> T holding(String lockSql, Held<T> during) throws Exception {
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        ExecutorService holderThread = Executors.newSingleThreadExecutor();
        try {
            Future<?> holder = holderThread.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
                jdbc.queryForList(lockSql);
                held.countDown();
                await(release);
            }));
            try {
                await(held);
                return during.run();
            } finally {
                release.countDown();
                holder.get(WAIT, TimeUnit.SECONDS);
            }
        } finally {
            holderThread.shutdown();
            assertThat(holderThread.awaitTermination(WAIT, TimeUnit.SECONDS)).isTrue();
        }
    }

    @SuppressWarnings("unchecked")
    private static Set<Long> inFlight(AiJobWorker worker) {
        return (Set<Long>) field(worker, "inFlight");
    }

    private static ThreadPoolExecutor pool(AiJobWorker worker) {
        return (ThreadPoolExecutor) field(worker, "pool");
    }

    private static Object field(Object target, String name) {
        try {
            Field field = AiJobWorker.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Integer sqlCode(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql) return sql.getErrorCode();
        }
        return null;
    }

    private static int occurrences(String text, String fragment) {
        int n = 0;
        for (int i = text.indexOf(fragment); i >= 0; i = text.indexOf(fragment, i + 1)) n++;
        return n;
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("SELECT " + COLUMNS + " FROM ai_job WHERE ai_job_id = ?", id);
    }

    private String status(long id) {
        return jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, id);
    }

    private int count(String from) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + from, Integer.class);
    }

    private void awaitWaiting(String fragment) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID <> "
                    + "CONNECTION_ID() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ? AND LOWER(INFO) LIKE '%for update%'",
                    Integer.class, "%" + fragment + "%");
            if (waiting != null && waiting >= 1) return;
            Thread.onSpinWait();
        }
        throw new AssertionError("no claim waiting on " + fragment);
    }

    private static void awaitTrue(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) TimeUnit.MILLISECONDS.sleep(10);
        assertThat(condition.getAsBoolean()).isTrue();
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
