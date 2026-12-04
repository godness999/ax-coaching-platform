package com.axcoaching.backend.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.dto.ReviewRequest;
import com.axcoaching.backend.coaching.service.ContentReviewAcceptanceService;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationRequest;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.service.ChoiceGenerationService;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.LoopbackGateway;
import com.axcoaching.backend.support.RecordingStatementInspector;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationCommand;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationRequest;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.service.ProductDescriptionGenerationService;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W2-3-7A-R1-3-E: the claim's lock order ({@code ai_job → ai_job_acceptance_gate}; AUTH-1-2A부터 접수와 같은 전용 게이트
 * 행) against the real acceptance, cancellation,
 * result-apply and recovery paths on the isolated MySQL (REPEATABLE READ, 50 s lock wait, deadlock detection on).
 * Each combination is driven into a chosen wait order by a test transaction holding one lock and by PROCESSLIST
 * checks that the competing statements really wait, then released; every combination runs five times, plus a free
 * start behind a latch. Any MySQL 1213 or 1205, an unexpected exception or an inconsistent end state fails the test.
 * Observed schedules only: no 1213 here does not prove that no schedule can deadlock.
 *
 * <p>Same Spring context as {@code AiJobRunningLimitMysqlTest} (statement inspector), so the SQL of a thread can be
 * recorded. Providers: the mock (no HTTP) except E-4, which uses a 127.0.0.1 {@link LoopbackGateway}.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.axcoaching.backend.support.RecordingStatementInspector")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@ExtendWith(OutputCaptureExtension.class)
class AiJobClaimLockOrderMysqlTest extends ReviewMysqlTestSupport {
    private static final int WAIT = 20;
    private static final int REPEAT = 5;

    @Autowired AiJobExecution execution;
    @Autowired AiJobRepository jobs;
    @Autowired AiJobTargets targets;
    @Autowired AiJobService aiJobs;
    @Autowired AiProperties ai;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired Clock clock;
    @Autowired ChoiceGenerationService choices;
    @Autowired ProductDescriptionGenerationService drafts;
    @Autowired ContentReviewAcceptanceService reviews;
    @Autowired ProductDescriptionService descriptions;

    private final AtomicInteger keys = new AtomicInteger();
    private final Map<String, Integer> sqlErrors = new ConcurrentHashMap<>();
    private ExecutorService pool;

    @BeforeEach void prerequisites() {
        pool = Executors.newFixedThreadPool(8);
        jdbc.update("UPDATE creator_profile SET creator_name = '작가', work_field = '유기' WHERE creator_profile_id = 1");
        jdbc.update("UPDATE story_answer SET answer_text = '처음 두드린 날의 기억이에요', version = version + 1 "
                + "WHERE question_key = 'ORIGIN'");
    }

    @AfterEach void stop() throws InterruptedException {
        pool.shutdownNow();
        assertThat(pool.awaitTermination(WAIT, TimeUnit.SECONDS)).isTrue();
        RecordingStatementInspector.clearHook();
    }

    // ==== E-1: D-CH-02 acceptance, cancellation of a PENDING onboarding job, claims of it and of another job ====

    @ParameterizedTest @ValueSource(strings = {"gate", "root", "job", "together"})
    void onboardingAcceptanceCancellationAndClaimsDoNotDeadlock(String held, CapturedOutput output) throws Exception {
        Map<String, Integer> outcomes = new TreeMap<>();
        for (int rep = 1; rep <= REPEAT; rep++) {
            long a = acceptDirection();
            long b = acceptDraft(draftDocument());
            long version = directionVersion();
            String key = key();
            List<Callable<Object>> tasks = List.of(
                    () -> choices.accept(1L, new ChoiceGenerationCommand(ChoiceItemKey.DIRECTION, version, key,
                            ChoiceGenerationRequest.requestHash(ChoiceItemKey.DIRECTION, version))),
                    () -> aiJobs.cancel(1L, a),
                    () -> execution.run(a),
                    () -> execution.run(b));
            @SuppressWarnings("unchecked") Future<Object>[] f = new Future[4];
            switch (held) {
                case "gate" -> holding(gateLock(), () -> {
                    f[0] = submit(tasks.get(0));
                    awaitWaiting(GATE, 1);                          // D-CH-02 holds the root, waits for the gate
                    f[1] = submit(tasks.get(1));
                    awaitWaiting("from onboarding_progress", 1);    // the cancellation holds A, waits for the root
                    f[2] = submit(tasks.get(2));
                    awaitWaiting(JOB_ROW, 1);                       // the claim of A waits for A's row
                    f[3] = submit(tasks.get(3));
                    awaitWaiting(GATE, 2);                          // the claim of B holds B, waits for the gate
                });
                case "root" -> holding("SELECT onboarding_progress_id FROM onboarding_progress FOR UPDATE", () -> {
                    f[2] = submit(tasks.get(2));                    // claims A; the mock result's apply waits for the root
                    awaitWaiting("from onboarding_progress", 1);
                    f[0] = submit(tasks.get(0));
                    awaitWaiting("from onboarding_progress", 2);
                    f[1] = submit(tasks.get(1));
                    awaitWaiting(JOB_ROW, 1);                       // the cancellation waits for A (held by the apply)
                    f[3] = submit(tasks.get(3));
                    assertThat(get(f[3])).as("W1 claim and apply need no onboarding root").isEqualTo(true);
                });
                case "job" -> holding("SELECT ai_job_id FROM ai_job WHERE ai_job_id = " + a + " FOR UPDATE", () -> {
                    f[1] = submit(tasks.get(1));
                    awaitWaiting(JOB_ROW, 1);
                    f[2] = submit(tasks.get(2));
                    awaitWaiting(JOB_ROW, 2);
                    f[0] = submit(tasks.get(0));
                    f[3] = submit(tasks.get(3));
                    assertThat(outcome(f[0])).as("D-CH-02 needs no job row").isEqualTo("API AI_JOB_IN_PROGRESS");
                    assertThat(get(f[3])).isEqualTo(true);
                });
                case "together" -> together(tasks, f);
                default -> throw new AssertionError(held);
            }
            List<String> results = new ArrayList<>();
            for (Future<Object> future : f) results.add(outcome(future));
            // VERSION_CONFLICT: the claimed job's result was applied first and moved the item's version
            assertThat(results.get(0)).as("rep " + rep + " " + results).isIn("202 ONBOARDING_DIRECTION",
                    "API AI_JOB_IN_PROGRESS", "API VERSION_CONFLICT");
            assertThat(results.subList(1, 4)).as("rep " + rep + " " + results).noneMatch(r -> r.startsWith("ERROR")
                    || r.startsWith("API"));
            String endA = status(a);
            assertThat(endA).as("rep " + rep + " " + results).isIn("CANCELLED", "SUCCEEDED");
            assertThat(status(b)).isEqualTo("SUCCEEDED");
            Long pending = jdbc.queryForObject("SELECT pending_ai_job_id FROM choice_item WHERE item_key = 'DIRECTION'",
                    Long.class);
            long accepted = jdbc.queryForObject("SELECT COUNT(*) FROM ai_job WHERE idempotency_key = ?", Long.class, key);
            assertThat(accepted).isEqualTo(results.get(0).startsWith("202") ? 1 : 0);
            if (accepted == 1) {
                long created = jdbc.queryForObject("SELECT ai_job_id FROM ai_job WHERE idempotency_key = ?", Long.class, key);
                assertThat(pending).isEqualTo(created);
                assertThat(status(created)).isEqualTo("PENDING");
            } else {
                assertThat(pending).isNull();
            }
            outcomes.merge("A=" + endA + " D-CH-02=" + (accepted == 1 ? "202" : "409"), 1, Integer::sum);
            retireAll();
        }
        assertNoLockErrors(output);
        System.out.println("R1-3-E-1 held=" + held + " reps=" + REPEAT + " outcomes=" + outcomes + " sqlErrors=" + sqlErrors);
    }

    // ==== E-2: EP-WR-05 and EP-RV-01 acceptances with the claim of another PENDING job ====

    @ParameterizedTest @ValueSource(strings = {"gate", "document", "job", "together", "same-document"})
    void writingAndReviewAcceptancesWithAClaimDoNotDeadlock(String held, CapturedOutput output) throws Exception {
        Map<String, Integer> outcomes = new TreeMap<>();
        for (int rep = 1; rep <= REPEAT; rep++) {
            long w1Doc = draftDocument();
            long[] review = reviewSource();
            long other = acceptDraft(held.equals("same-document") ? w1Doc : draftDocument());
            String w1Key = key();
            String reviewKey = key();
            long w1Version = documentVersion(w1Doc);
            List<Callable<Object>> tasks = List.of(
                    () -> drafts.accept(1L, new ProductDescriptionGenerationCommand(w1Doc, w1Version, w1Key,
                            ProductDescriptionGenerationRequest.requestHash(w1Doc, w1Version))),
                    () -> reviews.accept(1L, new ReviewRequest("2", "" + review[1]).toCommand(review[0], reviewKey)),
                    () -> execution.run(other));
            @SuppressWarnings("unchecked") Future<Object>[] f = new Future[3];
            switch (held) {
                case "gate" -> holding(gateLock(), () -> {
                    f[0] = submit(tasks.get(0));
                    f[1] = submit(tasks.get(1));
                    f[2] = submit(tasks.get(2));
                    awaitWaiting(GATE, 3);                          // all three hold their rows and wait for the gate
                });
                case "document" -> holding("SELECT content_document_id FROM content_document WHERE content_document_id = "
                        + w1Doc + " FOR UPDATE", () -> {
                    f[0] = submit(tasks.get(0));
                    awaitWaiting("from content_document", 1);
                    f[1] = submit(tasks.get(1));
                    f[2] = submit(tasks.get(2));
                    assertThat(outcome(f[1])).isEqualTo("202 CONTENT_REVIEW");
                    assertThat(get(f[2])).isEqualTo(true);
                });
                case "job" -> holding("SELECT ai_job_id FROM ai_job WHERE ai_job_id = " + other + " FOR UPDATE", () -> {
                    f[2] = submit(tasks.get(2));
                    awaitWaiting(JOB_ROW, 1);
                    f[0] = submit(tasks.get(0));
                    f[1] = submit(tasks.get(1));
                    assertThat(outcome(f[0])).isEqualTo("202 PRODUCT_DESCRIPTION");
                    assertThat(outcome(f[1])).isEqualTo("202 CONTENT_REVIEW");
                });
                case "together", "same-document" -> together(tasks, f);
                default -> throw new AssertionError(held);
            }
            List<String> results = new ArrayList<>();
            for (Future<Object> future : f) results.add(outcome(future));
            Set<String> w1Allowed = held.equals("same-document")
                    ? Set.of("202 PRODUCT_DESCRIPTION", "API VERSION_CONFLICT", "API AI_JOB_IN_PROGRESS")
                    : Set.of("202 PRODUCT_DESCRIPTION");
            assertThat(results.get(0)).as("rep " + rep + " " + results).isIn(w1Allowed);
            assertThat(results.get(1)).as("rep " + rep + " " + results).isEqualTo("202 CONTENT_REVIEW");
            assertThat(results.get(2)).as("rep " + rep + " " + results).isEqualTo("true");
            assertThat(status(other)).isEqualTo("SUCCEEDED");
            assertThat(count("ai_job WHERE idempotency_key = '" + reviewKey + "'")).isOne();
            assertThat(count("ai_job WHERE idempotency_key = '" + w1Key + "'"))
                    .isEqualTo(results.get(0).startsWith("202") ? 1 : 0);
            outcomes.merge("W1=" + results.get(0) + " W2=" + results.get(1), 1, Integer::sum);
            retireAll();
        }
        assertNoLockErrors(output);
        System.out.println("R1-3-E-2 held=" + held + " reps=" + REPEAT + " outcomes=" + outcomes + " sqlErrors=" + sqlErrors);
    }

    // ==== E-3: the claim and an uncommitted creator_profile child INSERT (FK shared lock) do not wait for each other ====

    /**
     * AUTH-1-2A: 게이트가 {@code creator_profile} 행이 아니므로, 미커밋 자식 INSERT가 FK 검사로 프로필 행 공유 잠금을 쥐고
     * 있어도 실행 예약은 기다리지 않고 끝난다(이전 계약: 프로필 행을 게이트로 써서 기다렸다). 반대로 게이트를 쥔 실행
     * 예약(UPDATE 직전)도 자식 INSERT를 막지 않는다.
     */
    @ParameterizedTest @ValueSource(strings = {"product", "work_project", "content_document", "product-rollback",
            "content_document-rollback"})
    void claimAndAnUncommittedChildInsertDoNotWaitForEachOther(String insert, CapturedOutput output) throws Exception {
        String table = insert.replace("-rollback", "");
        boolean rollback = insert.endsWith("-rollback");
        List<Long> waits = new ArrayList<>();
        for (int rep = 1; rep <= REPEAT; rep++) {
            long job = acceptDraft(draftDocument());
            String mark = ("fk-" + rep + "-" + keys.incrementAndGet() + "-000000000000000000").substring(0, 24);
            long[] parent = table.equals("content_document") ? productAndWork(mark) : null;
            var inserted = new CountDownLatch(1);
            var finish = new CountDownLatch(1);
            Future<?> writer = pool.submit(() -> tx.executeWithoutResult(status -> {
                insertChild(table, mark, parent);
                inserted.countDown();
                await(finish);
                if (rollback) status.setRollbackOnly();
            }));
            try {
                await(inserted);
                long began = System.nanoTime();
                assertThat(get(submit(() -> execution.run(job)))).as("the claim does not wait for the FK lock").isEqualTo(true);
                waits.add((System.nanoTime() - began) / 1_000_000);
                assertThat(writer.isDone()).as("the child INSERT was still uncommitted").isFalse();
                assertThat(status(job)).isEqualTo("SUCCEEDED");
            } finally {
                finish.countDown();
                writer.get(WAIT, TimeUnit.SECONDS);
            }
            assertThat(childRows(table, mark, parent)).isEqualTo(rollback ? 0 : 1);
            retireAll();
        }
        // the reverse: a claim holding the gate (just before its UPDATE) does not make the child INSERT wait
        long job = acceptDraft(draftDocument());
        String mark = ("fk-rev-" + keys.incrementAndGet() + "-000000000000000000").substring(0, 24);
        long[] parent = table.equals("content_document") ? productAndWork(mark) : null;
        var atUpdate = new CountDownLatch(1);
        var proceed = new CountDownLatch(1);
        Future<Object> claim = submit(() -> {
            RecordingStatementInspector.start();
            RecordingStatementInspector.beforeFirst(sql -> sql.startsWith("update ai_job"), () -> {
                atUpdate.countDown();
                await(proceed);
            });
            try {
                return execution.run(job);
            } finally {
                RecordingStatementInspector.stop();
                RecordingStatementInspector.clearHook();
            }
        });
        try {
            await(atUpdate);
            Future<?> writer = pool.submit(() -> tx.executeWithoutResult(status -> insertChild(table, mark, parent)));
            writer.get(WAIT, TimeUnit.SECONDS);
            assertThat(claim.isDone()).as("the claim still holds the gate").isFalse();
        } finally {
            proceed.countDown();
        }
        assertThat(get(claim)).isEqualTo(true);
        assertThat(childRows(table, mark, parent)).isOne();
        assertNoLockErrors(output);
        System.out.println("AUTH-1-2A-E-3 insert=" + insert + " reps=" + REPEAT + " claimMs=" + waits
                + " reverse(claim holds gate, INSERT commits)=ok sqlErrors=" + sqlErrors);
    }

    /**
     * AUTH-1-2A: 프로필 행 잠금의 간접 영향. 프로필 수정(D-PF-02)처럼 {@code creator_profile} 행을 {@code FOR UPDATE}로
     * 쥔 트랜잭션이 있으면 그 프로필의 접수는 게이트를 쥔 채 {@code ai_job} INSERT의 FK 공유 잠금을 기다리고, 그동안
     * 다른 작업의 실행 예약은 게이트에서 기다린다. 실행 예약이 프로필 행을 직접 기다리는 것이 아니며(앞 시험), 프로필
     * 잠금 쪽은 게이트를 기다리지 않으므로 순환이 없다: 잠금이 풀리면 접수 202, 실행 예약 성공으로 끝난다.
     */
    @Test void profileRowLockDelaysTheClaimOnlyThroughAnAcceptanceHoldingTheGate(CapturedOutput output) throws Exception {
        for (int rep = 1; rep <= REPEAT; rep++) {
            long other = acceptDraft(draftDocument());
            long doc = draftDocument();
            long version = documentVersion(doc);
            String key = key();
            @SuppressWarnings("unchecked") Future<Object>[] f = new Future[2];
            holding("SELECT creator_profile_id FROM creator_profile WHERE creator_profile_id = 1 FOR UPDATE", () -> {
                f[0] = submit(() -> drafts.accept(1L, new ProductDescriptionGenerationCommand(doc, version, key,
                        ProductDescriptionGenerationRequest.requestHash(doc, version))));
                awaitWaiting("insert into ai_job", 1);      // the acceptance holds the gate, waits for the FK lock
                f[1] = submit(() -> execution.run(other));
                awaitWaiting(GATE, 1);                       // the claim holds its job row, waits for the gate
                assertThat(f[1].isDone()).isFalse();
            });
            assertThat(outcome(f[0])).as("rep " + rep).isEqualTo("202 PRODUCT_DESCRIPTION");
            assertThat(outcome(f[1])).as("rep " + rep).isEqualTo("true");
            assertThat(status(other)).isEqualTo("SUCCEEDED");
            assertThat(count("ai_job WHERE idempotency_key = '" + key + "'")).isOne();
            retireAll();
        }
        assertNoLockErrors(output);
        System.out.println("AUTH-1-2A-E-3b reps=" + REPEAT + ": profile FOR UPDATE -> acceptance waits at INSERT holding "
                + "the gate -> claim waits at the gate; both finish after release, sqlErrors=" + sqlErrors);
    }

    // ==== E-4: result apply, failure, cancellation and recovery never wait for the gate ====

    @Test void completionFailureCancellationAndRecoveryProceedWhileTheGateIsHeld(CapturedOutput output) throws Exception {
        String oldProvider = ai.getProvider();
        var baze = ai.getBaze();
        String oldUrl = baze.getBaseUrl();
        String oldKey = baze.getApiKey();
        String oldModel = baze.getModel();
        boolean oldStructured = baze.isStructuredOutput();
        Duration oldTimeout = baze.getRequestTimeout();
        try (var gateway = new LoopbackGateway()) {
            ai.setProvider("baze");
            baze.setBaseUrl(gateway.url());
            baze.setApiKey("loopback-r13-e4-key");
            baze.setModel("isolated-loopback-model");
            baze.setStructuredOutput(true);
            baze.setRequestTimeout(Duration.ofSeconds(25));
            var shortRecovery = new AiProperties();
            shortRecovery.setProvider("mock");
            shortRecovery.setRunningTimeout(Duration.ofMillis(1500));
            shortRecovery.setPendingTimeout(Duration.ofMillis(1500));
            var recovering = new AiJobExecution(jobs, targets, new TransactionTemplate(transactionManager), shortRecovery,
                    clock);
            for (int rep = 1; rep <= REPEAT; rep++) {
                int callsAtStart = gateway.count();
                // W1 and W2 results applied while the gate is held
                long w1 = acceptDraft(draftDocument());
                long w2 = acceptReview();
                var first = List.of(recordedRun(w1), recordedRun(w2));
                gateway.awaitCount(callsAtStart + 2, WAIT);
                awaitRunning(w1, w2);
                holding(gateLock(), () -> {
                    gateway.open().forEach(LoopbackGateway.Call::release);
                    for (var run : first) assertNoGate(sql(run));
                    assertThat(status(w1)).isEqualTo("SUCCEEDED");
                    assertThat(status(w2)).isEqualTo("SUCCEEDED");
                });
                ageFinished();
                // onboarding result applied and a W1 provider failure while the gate is held
                long direction = acceptDirection();
                long failing = acceptDraft(draftDocument());
                var second = List.of(recordedRun(direction), recordedRun(failing));
                gateway.awaitCount(callsAtStart + 4, WAIT);
                awaitRunning(direction, failing);
                holding(gateLock(), () -> {
                    for (var call : gateway.open()) {
                        if (call.purpose.equals("product_description")) call.fail(500);
                        else call.release();
                    }
                    for (var run : second) assertNoGate(sql(run));
                    assertThat(status(direction)).isEqualTo("SUCCEEDED");
                    assertThat(jobRow(failing)).containsEntry("status", "FAILED")
                            .containsEntry("error_code", "PROVIDER_UNAVAILABLE");
                });
                ageFinished();
                // cancellation of a RUNNING W2 job and of a PENDING onboarding job while the gate is held
                long running = acceptReview();
                long pending = acceptDirection();
                var cancelled = recordedRun(running);
                gateway.awaitCount(callsAtStart + 5, WAIT);
                awaitRunning(running);
                holding(gateLock(), () -> {
                    assertThat(recorded(() -> aiJobs.cancel(1L, running))).noneMatch(AiJobClaimLockOrderMysqlTest::locksGate);
                    assertThat(recorded(() -> aiJobs.cancel(1L, pending))).noneMatch(AiJobClaimLockOrderMysqlTest::locksGate);
                    assertThat(status(pending)).isEqualTo("CANCELLED");
                    gateway.open().forEach(LoopbackGateway.Call::release);
                    assertNoGate(sql(cancelled));
                    assertThat(jobRow(running)).containsEntry("status", "CANCELLED").containsEntry("input_tokens", null);
                });
                assertThat(count("content_review WHERE ai_job_id = " + running)).isZero();
                ageFinished();
                // recovery of a RUNNING job (its call still held) and of an expired PENDING job while the gate is held
                long stuck = acceptDraft(draftDocument());
                long queued = acceptDirection();
                var stuckRun = recordedRun(stuck);
                gateway.awaitCount(callsAtStart + 6, WAIT);
                awaitRunning(stuck);
                TimeUnit.MILLISECONDS.sleep(1700);
                holding(gateLock(), () -> {
                    assertThat(recorded(recovering::recover)).noneMatch(AiJobClaimLockOrderMysqlTest::locksGate);
                    assertThat(jobRow(stuck)).containsEntry("status", "FAILED").containsEntry("error_code", "WORKER_INTERRUPTED");
                    assertThat(jobRow(queued)).containsEntry("status", "FAILED").containsEntry("error_code", "QUEUE_EXPIRED");
                    gateway.open().forEach(LoopbackGateway.Call::release);
                    assertNoGate(sql(stuckRun));
                    assertThat(status(stuck)).as("a late result never revives a recovered job").isEqualTo("FAILED");
                });
                assertThat(count("content_revision WHERE ai_job_id = " + stuck)).isZero();
                assertThat(gateway.count() - callsAtStart).as("one provider call per started job").isEqualTo(6);
                retireAll();
            }
        } finally {
            ai.setProvider(oldProvider);
            baze.setBaseUrl(oldUrl);
            baze.setApiKey(oldKey);
            baze.setModel(oldModel);
            baze.setStructuredOutput(oldStructured);
            baze.setRequestTimeout(oldTimeout);
        }
        assertNoLockErrors(output);
        System.out.println("R1-3-E-4 reps=" + REPEAT + ": W1/W2/onboarding apply, PROVIDER_UNAVAILABLE, RUNNING+PENDING "
                + "cancellation, WORKER_INTERRUPTED+QUEUE_EXPIRED recovery committed while a test transaction held the gate; "
                + "their SQL took no locking read of the gate or creator_profile (the W1 apply reads it without a lock); "
                + "sqlErrors=" + sqlErrors);
    }

    // ==== helpers ====

    /** Runs the job on a pool thread recording its SQL; returns the statements after the claim's UPDATE. */
    private Future<List<String>> recordedRun(long job) {
        return pool.submit(() -> {
            RecordingStatementInspector.start();
            boolean ran;
            List<String> statements;
            try {
                ran = execution.run(job);
            } finally {
                statements = RecordingStatementInspector.stop();
            }
            assertThat(ran).isTrue();
            int claimed = -1;
            for (int i = 0; i < statements.size(); i++) {
                if (statements.get(i).startsWith("update ai_job")) {
                    claimed = i;
                    break;
                }
            }
            assertThat(claimed).isNotNegative();
            assertThat(statements.subList(0, claimed)).anyMatch(s -> s.contains("from ai_job_acceptance_gate"));
            return List.copyOf(statements.subList(claimed + 1, statements.size()));
        });
    }

    /**
     * No locking read of the gate row (or of a creator_profile row) after the claim. The W1 apply's source check reads
     * {@code creator_profile} with a plain (non-locking) SELECT, which never waits for a row lock under REPEATABLE READ.
     */
    private static void assertNoGate(List<String> afterClaim) {
        assertThat(afterClaim).as("SQL after the claim (apply/finish)").isNotEmpty()
                .noneMatch(AiJobClaimLockOrderMysqlTest::locksGate);
    }

    private static boolean locksGate(String sql) {
        return (sql.contains("from ai_job_acceptance_gate") || sql.contains("from creator_profile "))
                && (sql.contains(" for update") || sql.contains(" for share") || sql.contains(" lock in share mode"));
    }

    private static List<String> sql(Future<List<String>> run) throws Exception {
        return run.get(WAIT, TimeUnit.SECONDS);
    }

    private List<String> recorded(Runnable action) {
        RecordingStatementInspector.start();
        try {
            action.run();
        } catch (RuntimeException e) {
            RecordingStatementInspector.stop();
            throw e;
        }
        return RecordingStatementInspector.stop();
    }

    private void awaitRunning(long... ids) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        for (long id : ids) {
            while (!"RUNNING".equals(status(id)) && System.nanoTime() < deadline) TimeUnit.MILLISECONDS.sleep(5);
            assertThat(status(id)).isEqualTo("RUNNING");
        }
    }

    /** PROCESSLIST 조각: 게이트 행 잠금, 작업 행 잠금(공백까지 맞춰 게이트 문장과 구분). */
    private static final String GATE = "from ai_job_acceptance_gate";
    private static final String JOB_ROW = "from ai_job ";

    private static String gateLock() {
        return "SELECT gate_id FROM ai_job_acceptance_gate WHERE gate_id = 1 FOR UPDATE";
    }

    /** A test transaction holds the lock taken by {@code lockSql} while {@code during} runs, then commits. */
    private void holding(String lockSql, ThrowingRunnable during) throws Exception {
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        ExecutorService holderThread = Executors.newSingleThreadExecutor();
        try {
            Future<?> holder = holderThread.submit(() -> new TransactionTemplate(transactionManager)
                    .executeWithoutResult(status -> {
                        jdbc.queryForList(lockSql);
                        held.countDown();
                        await(release);
                    }));
            try {
                await(held);
                during.run();
            } finally {
                release.countDown();
                holder.get(WAIT, TimeUnit.SECONDS);
            }
        } finally {
            holderThread.shutdown();
            assertThat(holderThread.awaitTermination(WAIT, TimeUnit.SECONDS)).isTrue();
        }
    }

    @FunctionalInterface interface ThrowingRunnable {
        void run() throws Exception;
    }

    private void together(List<Callable<Object>> tasks, Future<Object>[] futures) {
        var start = new CountDownLatch(1);
        for (int i = 0; i < tasks.size(); i++) {
            Callable<Object> task = tasks.get(i);
            futures[i] = pool.submit(() -> {
                await(start);
                return task.call();
            });
        }
        start.countDown();
    }

    private Future<Object> submit(Callable<Object> task) {
        return pool.submit(task);
    }

    private static Object get(Future<Object> future) throws Exception {
        return future.get(WAIT, TimeUnit.SECONDS);
    }

    /** "202 PURPOSE" for an acceptance, "API CODE" for a business refusal, the value otherwise, "ERROR …" else. */
    private String outcome(Future<Object> future) throws Exception {
        try {
            Object value = future.get(WAIT, TimeUnit.SECONDS);
            if (value instanceof AiJobAcceptedResponse accepted) return "202 " + accepted.purpose();
            if (value instanceof com.axcoaching.backend.ai.dto.AiJobResponse job) return "job " + job.status();
            return String.valueOf(value);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            Integer code = sqlCode(cause);
            if (code != null) {
                sqlErrors.merge(String.valueOf(code), 1, Integer::sum);
                return "ERROR sql " + code;
            }
            if (cause instanceof ApiException api) return "API " + api.code().name();
            return "ERROR " + cause;
        }
    }

    private static Integer sqlCode(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && (sql.getErrorCode() == 1213 || sql.getErrorCode() == 1205)) {
                return sql.getErrorCode();
            }
        }
        return null;
    }

    private void assertNoLockErrors(CapturedOutput output) {
        assertThat(sqlErrors).as("MySQL 1213/1205 seen by the operations").isEmpty();
        assertThat(output.getAll()).doesNotContain("ErrorCode: 1213").doesNotContain("SQL Error: 1213")
                .doesNotContain("Deadlock found").doesNotContain("ErrorCode: 1205").doesNotContain("Lock wait timeout");
    }

    private long acceptDirection() {
        long version = directionVersion();
        return Long.parseLong(choices.accept(1L, new ChoiceGenerationCommand(ChoiceItemKey.DIRECTION, version, key(),
                ChoiceGenerationRequest.requestHash(ChoiceItemKey.DIRECTION, version))).aiJobId());
    }

    private long acceptDraft(long doc) {
        long version = documentVersion(doc);
        return Long.parseLong(drafts.accept(1L, new ProductDescriptionGenerationCommand(doc, version, key(),
                ProductDescriptionGenerationRequest.requestHash(doc, version))).aiJobId());
    }

    private long acceptReview() {
        long[] source = reviewSource();
        return Long.parseLong(reviews.accept(1L, new ReviewRequest("2", "" + source[1]).toCommand(source[0], key())).aiJobId());
    }

    /** {document, revision}: saved and confirmed (version 2), the review sentence once in the body. */
    private long[] reviewSource() {
        long doc = draftDocument();
        descriptions.saveRevision(1L, doc, new RevisionCreateCommand(0L, "유기 그릇", LoopbackGateway.REVIEW_SENTENCE + " e"
                + keys.incrementAndGet()));
        long revision = jdbc.queryForObject("SELECT current_revision_id FROM content_document WHERE content_document_id = ?",
                Long.class, doc);
        descriptions.confirm(1L, doc, new ConfirmRevisionCommand(1L, revision));
        return new long[] {doc, revision};
    }

    private long draftDocument() {
        return new ReviewMysqlFixtures(jdbc).document().documentId();
    }

    /** A committed product and work draft without a document (for the document INSERT case). */
    private long[] productAndWork(String mark) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 1000, ?, REPEAT('a', 64), ?, ?)",
                "p" + mark.substring(1), ReviewMysqlFixtures.STAMP, ReviewMysqlFixtures.STAMP);
        long product = jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class,
                "p" + mark.substring(1));
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, 'DETAIL_PAGE', '상세페이지', ?, ?, REPEAT('b', 64), "
                + "?, ?)", product, "w" + mark.substring(1), ReviewMysqlFixtures.STAMP, ReviewMysqlFixtures.STAMP);
        long work = jdbc.queryForObject("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = ?",
                Long.class, "w" + mark.substring(1));
        return new long[] {product, work};
    }

    private void insertChild(String table, String mark, long[] parent) {
        switch (table) {
            case "product" -> jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, "
                    + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', "
                    + "1000, ?, REPEAT('a', 64), ?, ?)", mark, ReviewMysqlFixtures.STAMP, ReviewMysqlFixtures.STAMP);
            case "work_project" -> jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, "
                    + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (1, 'DETAIL_PAGE', "
                    + "'상세페이지', ?, REPEAT('b', 64), ?, ?)", mark, ReviewMysqlFixtures.STAMP, ReviewMysqlFixtures.STAMP);
            case "content_document" -> new ReviewMysqlFixtures(jdbc).document(parent[0], parent[1]);
            default -> throw new AssertionError(table);
        }
    }

    private int childRows(String table, String mark, long[] parent) {
        return switch (table) {
            case "product" -> count("product WHERE creation_idempotency_key = '" + mark + "'");
            case "work_project" -> count("work_project WHERE creation_idempotency_key = '" + mark + "'");
            case "content_document" -> count("content_document WHERE work_project_id = " + parent[1]);
            default -> throw new AssertionError(table);
        };
    }

    /** Ends every unfinished job through D-AI-02 (pending pointers released) and empties the 60 s window. */
    private void retireAll() {
        for (Long id : jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status IN ('PENDING', 'RUNNING')", Long.class)) {
            aiJobs.cancel(1L, id);
        }
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR");
    }

    /** Moves only finished jobs out of the 60 s window (fixture aging; the limits are unchanged). */
    private void ageFinished() {
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR "
                + "WHERE status IN ('SUCCEEDED', 'FAILED', 'CANCELLED')");
    }

    private long directionVersion() {
        return jdbc.queryForObject("SELECT version FROM choice_item WHERE item_key = 'DIRECTION'", Long.class);
    }

    private long documentVersion(long doc) {
        return jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ?", Long.class, doc);
    }

    private String status(long id) {
        return jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, id);
    }

    private Map<String, Object> jobRow(long id) {
        return jdbc.queryForMap("SELECT status, version, updated_at, started_at, finished_at, cancel_requested_at, error_code, "
                + "input_tokens, output_tokens FROM ai_job WHERE ai_job_id = ?", id);
    }

    private int count(String from) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + from, Integer.class);
    }

    private String key() {
        return "r13-e-" + System.nanoTime() + "-" + keys.incrementAndGet();
    }

    private void awaitWaiting(String fragment, int expected) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID <> "
                    + "CONNECTION_ID() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ? AND (LOWER(INFO) LIKE '%for update%' "
                    + "OR LOWER(INFO) LIKE 'insert%')", Integer.class, "%" + fragment + "%");
            if (waiting != null && waiting >= expected) return;
            Thread.onSpinWait();
        }
        throw new AssertionError("no " + expected + " statement(s) waiting on " + fragment);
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
