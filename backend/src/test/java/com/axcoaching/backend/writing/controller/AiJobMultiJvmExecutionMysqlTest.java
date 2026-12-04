package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiJobTargets;
import com.axcoaching.backend.ai.service.AiJobWorker;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.ChildServerJvm;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LoopbackGateway;
import com.axcoaching.backend.support.LoopbackGateway.Call;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationCommand;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationRequest;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.service.ProductDescriptionGenerationService;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URI;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-3-7A-R1-3: the global RUNNING limit with real worker processes. JVM P is this test's embedded Tomcat with the
 * production {@link AiJobWorker} (dispatch every 50 ms; the claim is the production {@link AiJobExecution} with
 * test-only timing wrappers around its transaction template and gate repository). Child JVMs are separate
 * {@code BackendApplication} processes (main classes only) with their own worker (poll 50 ms). Every JVM uses
 * {@code ai.max-running=2}, 10 unfinished, 5 per 60 s, the same isolated schema, provider {@code baze} pointed at a
 * 127.0.0.1 {@link LoopbackGateway} with a JVM-specific synthetic key (the gateway tells the executing JVM apart by
 * it). No external network, no real provider key. Acceptance is real HTTP (EP-RV-01, EP-WR-05, D-CH-02) on both JVMs.
 *
 * <p>The safety checks are deterministic checkpoints, not samples: provider calls are held by the gateway, claim
 * attempts are made visible by holding the gate and seeing a claim statement wait in PROCESSLIST, and a job row
 * held by the test keeps a JVM's claim threads busy. A 10 ms sampler of the RUNNING count and of result/state
 * consistency is supplementary. Observations of these runs, not a proof for every schedule.
 *
 * <p>AUTH-1-2A: the gate is the {@code ai_job_acceptance_gate} row shared by acceptance and claim (no longer the
 * {@code creator_profile} row). HTTP 접수 시나리오는 인증 세션·CSRF와 W2 검토 경로 허용(AUTH-1-2B) 없이는 401/403이므로,
 * {@link #twoWorkerJvmsKeepTheGlobalLimitForTwoProfilesAcceptedThroughServices}는 접수만 서비스 호출로 하고 실행은
 * 두 JVM의 운영 워커가 맡는다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class AiJobMultiJvmExecutionMysqlTest {
    private static final long WAIT = 30;
    private static final String TS = "2026-12-03 00:00:00.000000";
    private static final String PARENT_KEY = "loopback-r13-parent-key";
    private static final String CHILD_KEY = "loopback-r13-child-key";
    private static final String MODEL = "isolated-loopback-model";
    private static final String TERMINAL = "('SUCCEEDED', 'FAILED', 'CANCELLED')";
    /** One consistent read (a single statement): a job whose state and stored result disagree. */
    private static final String INCONSISTENT = """
            SELECT COUNT(*) FROM ai_job j WHERE
              (j.status = 'SUCCEEDED' AND (j.input_tokens IS NULL OR j.output_tokens IS NULL
                OR (j.purpose = 'PRODUCT_DESCRIPTION' AND NOT EXISTS (SELECT 1 FROM content_revision r WHERE r.ai_job_id = j.ai_job_id))
                OR (j.purpose = 'CONTENT_REVIEW' AND NOT EXISTS (SELECT 1 FROM content_review v WHERE v.ai_job_id = j.ai_job_id))
                OR (j.purpose = 'ONBOARDING_DIRECTION' AND NOT EXISTS (SELECT 1 FROM choice_candidate c WHERE c.ai_job_id = j.ai_job_id))))
              OR (j.status <> 'SUCCEEDED' AND (j.input_tokens IS NOT NULL OR j.output_tokens IS NOT NULL
                OR EXISTS (SELECT 1 FROM content_revision r WHERE r.ai_job_id = j.ai_job_id)
                OR EXISTS (SELECT 1 FROM content_review v WHERE v.ai_job_id = j.ai_job_id)
                OR EXISTS (SELECT 1 FROM choice_candidate c WHERE c.ai_job_id = j.ai_job_id)))
            """;

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired TransactionTemplate tx;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired OnboardingInitializer initializer;
    @Autowired AiJobExecution execution;
    @Autowired AiJobRepository jobs;
    @Autowired AiJobTargets targets;
    @Autowired AiProperties ai;
    @Autowired Clock clock;
    @Autowired ProductDescriptionService descriptions;
    @Autowired ProductDescriptionGenerationService drafts;

    /*
     * AUTH-1-2B: 프로필 1에 붙인 시험 계정 하나로 JVM마다 실제 로그인한 세션을 따로 쓴다(세션은 JVM 사이에 공유되지 않음).
     * 요청 포트로 그 JVM의 세션을 고르며 처음 쓰는 JVM에서 로그인한다.
     */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private String loginId;
    private final Map<Integer, AuthHttpSession> sessions = new java.util.concurrent.ConcurrentHashMap<>();
    private final AtomicInteger keys = new AtomicInteger();
    private ExecutorService pool;

    @BeforeEach void freshRows() {
        pool = Executors.newFixedThreadPool(8);
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        TestAccounts.resetLoginLimits(limits);
        loginId = TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("p1"));
        sessions.clear();
        jdbc.update("UPDATE creator_profile SET creator_name = '작가', work_field = '유기' WHERE creator_profile_id = 1");
        jdbc.update("UPDATE story_answer SET answer_text = '처음 두드린 날의 기억이에요', version = version + 1 "
                + "WHERE question_key = 'ORIGIN'");
    }

    @AfterEach void cleanRows() throws InterruptedException {
        pool.shutdownNow();
        assertThat(pool.awaitTermination(WAIT, TimeUnit.SECONDS)).isTrue();
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ==== R1-3-A / R1-3-B: mixed purposes on two worker JVMs, five repetitions, success responses ====

    @Test void twoWorkerJvmsRunMixedJobsWithinTheGlobalLimitAcrossFiveRepetitions() throws Exception {
        try (Harness h = new Harness()) {
            h.startChild("a-worker");
            h.dispatching = true;   // both workers are active before the first job exists
            h.startSampling();
            List<String> lines = new ArrayList<>();
            for (int rep = 1; rep <= 5; rep++) {
                h.gateway.resetMaxInProgress();
                h.resetSampledMax();
                int callsBefore = h.gateway.count();
                List<Job> rep5 = acceptMixed(h, rep);
                h.gateway.awaitCount(callsBefore + 2, WAIT);
                settle(300);
                // checkpoint 1: two RUNNING, three PENDING, exactly two provider calls
                assertThat(runningIds()).as("rep " + rep).hasSize(2);
                assertThat(statusCount(rep5, "PENDING")).as("rep " + rep).isEqualTo(3);
                assertThat(h.gateway.count()).as("rep " + rep).isEqualTo(callsBefore + 2);
                // a claim attempt while the slots are full waits at the gate and changes nothing
                GateProbe probe = probeGate(h);
                assertThat(probe.waiting()).as("rep " + rep + ": a claim reached the gate").isPositive();
                settle(150);
                assertThat(runningIds()).hasSize(2);
                assertThat(statusCount(rep5, "PENDING")).isEqualTo(3);
                assertThat(h.gateway.count()).isEqualTo(callsBefore + 2);
                for (Job pending : byStatus(rep5, "PENDING")) {
                    assertThat(row(pending.id())).containsEntry("started_at", null).containsEntry("version", 0L);
                }
                long parentOpen = h.openCalls(rep5).stream().filter(Harness::fromParent).count();
                String steering;
                if (parentOpen == 0) {
                    steering = "child-held-both:trap-for-parent";
                    trapForParent(h, rep5);
                } else if (parentOpen == 2) {
                    steering = "parent-held-both:pause-parent-for-child";
                    pauseParentForChild(h, rep5);
                } else {
                    steering = "split";
                }
                drain(h, rep5);
                verifySucceeded(rep5);
                Map<String, Long> perJvm = perJvm(h, rep5, callsBefore);
                assertThat(perJvm).as("rep " + rep + ": both JVMs ran jobs").containsKeys("P", "C");
                assertThat(perJvm.values().stream().mapToLong(Long::longValue).sum()).isEqualTo(5);
                assertThat(h.gateway.maxInProgress()).as("rep " + rep + ": loopback calls in progress at once")
                        .isLessThanOrEqualTo(2);
                assertThat(h.sampledMax()).as("rep " + rep + ": sampled RUNNING").isLessThanOrEqualTo(2);
                String line = String.format(Locale.ROOT, "R1-3-A rep=%d maxRunning(sampled)=%d maxLoopbackInProgress=%d "
                                + "perJvm=%s steering=%s gateProbe=%s final=%s", rep, h.sampledMax(), h.gateway.maxInProgress(),
                        perJvm, steering, probe, statuses(rep5));
                lines.add(line);
                System.out.println(line);
                retireWindow();
            }
            assertThat(h.inconsistent.get()).as("sampled state/result disagreements").isZero();
            System.out.printf("R1-3-A JVM P pid=%d port=%d (dispatch 50ms, max-running %d, key P), child pid=%d port=%d "
                            + "(poll 50ms, max-running 2, key C); samples=%d inconsistent=%d; parent claims %s%n",
                    ProcessHandle.current().pid(), port, ai.getMaxRunning(), h.child.pid(), h.child.port(),
                    h.samples.get(), h.inconsistent.get(), h.metrics.summary());
        }
    }

    // ==== AUTH-1-2A: two profiles' jobs accepted through services, run by two worker JVMs ====

    /**
     * AUTH-1-2A: 두 프로필(1, 2)의 W1 작업 5개를 서비스로 접수하고(HTTP 없음) 부모·자식 워커 JVM이 실행한다. 두 JVM의
     * 실행 예약은 같은 전용 게이트를 잡으므로 전역 RUNNING은 소유 프로필과 무관하게 2개를 넘지 않는다. 각 반복의 결정적
     * 확인점: 슬롯 2개가 찬 동안 PENDING 3개는 필드가 그대로이고, 게이트를 쥐면 실행 예약이 게이트에서 기다린다.
     */
    @Test void twoWorkerJvmsKeepTheGlobalLimitForTwoProfilesAcceptedThroughServices() throws Exception {
        jdbc.update("INSERT INTO creator_profile (creator_profile_id, creator_name, work_field, version, created_at, "
                + "updated_at) VALUES (2, '다른 작가', '유기', 0, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))");
        try (Harness h = new Harness()) {
            h.startChild("auth-worker");
            h.dispatching = true;
            h.startSampling();
            Map<String, Long> allJvm = new TreeMap<>();
            for (int rep = 1; rep <= 3; rep++) {
                h.gateway.resetMaxInProgress();
                h.resetSampledMax();
                int callsBefore = h.gateway.count();
                List<Job> rep5 = new ArrayList<>();
                for (int i = 0; i < 5; i++) rep5.add(acceptDraftByService(i % 2 == 0 ? 1L : 2L, "a" + rep + "j" + i));
                h.gateway.awaitCount(callsBefore + 2, WAIT);
                settle(300);
                assertThat(runningIds()).as("rep " + rep).hasSize(2);
                assertThat(statusCount(rep5, "PENDING")).as("rep " + rep).isEqualTo(3);
                assertThat(h.gateway.count()).as("rep " + rep).isEqualTo(callsBefore + 2);
                GateProbe probe = probeGate(h);
                assertThat(probe.waiting()).as("rep " + rep + ": a claim reached the shared gate").isPositive();
                settle(150);
                assertThat(runningIds()).hasSize(2);
                for (Job pending : byStatus(rep5, "PENDING")) {
                    assertThat(row(pending.id())).containsEntry("started_at", null).containsEntry("version", 0L);
                }
                long parentOpen = h.openCalls(rep5).stream().filter(Harness::fromParent).count();
                if (parentOpen == 0) trapForParent(h, rep5);
                else if (parentOpen == 2) pauseParentForChild(h, rep5);
                drain(h, rep5);
                assertThat(statusCount(rep5, "SUCCEEDED")).as("rep " + rep + " " + statuses(rep5)).isEqualTo(5);
                for (Job job : rep5) {
                    assertThat(count("content_revision WHERE ai_job_id = " + job.id())).isOne();
                }
                assertThat(jdbc.queryForList("SELECT DISTINCT creator_profile_id FROM ai_job WHERE ai_job_id IN ("
                        + String.join(",", rep5.stream().map(job -> Long.toString(job.id())).toList()) + ")", Long.class))
                        .containsExactlyInAnyOrder(1L, 2L);
                Map<String, Long> perJvm = perJvm(h, rep5, callsBefore);
                perJvm.forEach((jvm, n) -> allJvm.merge(jvm, n, Long::sum));
                assertThat(perJvm.values().stream().mapToLong(Long::longValue).sum()).isEqualTo(5);
                assertThat(h.gateway.maxInProgress()).as("rep " + rep).isLessThanOrEqualTo(2);
                assertThat(h.sampledMax()).as("rep " + rep + ": sampled RUNNING").isLessThanOrEqualTo(2);
                System.out.printf(Locale.ROOT, "AUTH-1-2A-MJ rep=%d maxRunning(sampled)=%d maxLoopbackInProgress=%d "
                        + "perJvm=%s gateProbe=%s final=%s%n", rep, h.sampledMax(), h.gateway.maxInProgress(), perJvm, probe,
                        statuses(rep5));
                retireWindow();
            }
            assertThat(allJvm).as("both JVMs ran jobs").containsKeys("P", "C");
            assertThat(h.inconsistent.get()).as("sampled state/result disagreements").isZero();
            System.out.printf("AUTH-1-2A-MJ samples=%d inconsistent=%d perJvm=%s parent claims %s%n", h.samples.get(),
                    h.inconsistent.get(), allJvm, h.metrics.summary());
        }
    }

    // ==== R1-3-C: cancelling RUNNING jobs from the other JVM ====

    @Test void cancellationFromTheOtherJvmKeepsTheSlotUntilTheCallReturns() throws Exception {
        try (Harness h = new Harness()) {
            h.startChild("c-worker");
            h.startSampling();
            // the parent's dispatcher is paused while the child takes the first two jobs
            Job j1 = acceptReview(port, "c1");
            Job j2 = acceptDraft(h.child.port(), "c2");
            h.gateway.awaitCount(2, WAIT);
            assertThat(h.gateway.calls()).allMatch(Harness::fromChild);
            Job j3 = acceptDirection(port);
            Job j4 = acceptReview(h.child.port(), "c4");
            Job j5 = acceptDraft(port, "c5");
            List<Job> all = List.of(j1, j2, j3, j4, j5);
            settle(300);
            assertThat(h.gateway.count()).isEqualTo(2);
            h.dispatching = true;
            // the child holds both slots; the trap gives the parent the next slot (j1's), j3 stays PENDING
            trapForParent(h, all, h.openCalls(List.of(j1)).getFirst());
            assertThat(status(j1)).isEqualTo("SUCCEEDED");
            Call parentCall = h.openCalls(all).stream().filter(Harness::fromParent).findFirst().orElseThrow();
            Call childCall = h.openCalls(all).stream().filter(Harness::fromChild).findFirst().orElseThrow();
            Job byParent = jobOf(parentCall, all);
            Job byChild = jobOf(childCall, all);
            assertThat(byChild).isEqualTo(j2);
            assertThat(byParent).isEqualTo(j4);
            assertThat(runningIds()).containsExactlyInAnyOrder(j2.id(), j4.id());
            assertThat(statuses(List.of(j3, j5))).containsOnly(Map.entry(j3.id(), "PENDING"), Map.entry(j5.id(), "PENDING"));
            int calls = h.gateway.count();

            // 3) cancel the child's RUNNING j2 through the parent's HTTP
            var docBefore = documentRow(j2.doc());
            JsonNode cancel = data(send(post(port, "/api/ai-jobs/" + j2.id() + "/cancellation")));
            assertThat(cancel.get("status").asString()).isEqualTo("RUNNING");
            assertThat(cancel.get("cancelRequestedAt").isNull()).isFalse();
            // 4) 5) the cancelled call still holds its slot: claims are attempted, refused, nothing starts
            settle(300);
            GateProbe probe = probeGate(h);
            assertThat(probe.waiting()).isPositive();
            settle(150);
            assertThat(runningIds()).containsExactlyInAnyOrder(j2.id(), j4.id());
            assertThat(status(j3)).isEqualTo("PENDING");
            assertThat(status(j5)).isEqualTo("PENDING");
            assertThat(h.gateway.count()).isEqualTo(calls);
            assertThat(childCall.finished()).isFalse();
            // 6) 7) the call returns a valid result; the job ends CANCELLED and stores nothing
            childCall.release();
            awaitTrue("j2 cancelled", () -> "CANCELLED".equals(status(j2)));
            assertThat(row(j2.id())).containsEntry("error_code", null).containsEntry("input_tokens", null)
                    .containsEntry("output_tokens", null);
            assertThat(count("content_revision WHERE ai_job_id = " + j2.id())).isZero();
            assertThat(documentRow(j2.doc())).as("no draft and no pointer change").isEqualTo(docBefore);
            // 9) the slot is returned: one of the PENDING jobs starts (a JVM with two free threads hands off both and
            // their claims race at the gate, so the start order is not FIFO; the limit is what is checked)
            h.gateway.awaitCount(calls + 1, WAIT);
            settle(150);
            assertThat(h.gateway.count()).isEqualTo(calls + 1);
            Call third = h.gateway.calls().getLast();
            Job startedThird = jobOf(third, all);
            assertThat(startedThird).isIn(j3, j5);
            Job stillPending = startedThird.equals(j3) ? j5 : j3;
            assertThat(runningIds()).containsExactlyInAnyOrder(startedThird.id(), j4.id());
            assertThat(status(stillPending)).isEqualTo("PENDING");

            // the reverse: cancel the parent's RUNNING j4 through the child's HTTP
            JsonNode cancel4 = data(send(post(h.child.port(), "/api/ai-jobs/" + j4.id() + "/cancellation")));
            assertThat(cancel4.get("status").asString()).isEqualTo("RUNNING");
            settle(300);
            assertThat(status(stillPending)).isEqualTo("PENDING");
            assertThat(h.gateway.count()).isEqualTo(calls + 1);
            parentCall.release();
            awaitTrue("j4 cancelled", () -> "CANCELLED".equals(status(j4)));
            assertThat(row(j4.id())).containsEntry("error_code", null).containsEntry("input_tokens", null);
            assertThat(count("content_review WHERE ai_job_id = " + j4.id())).isZero();
            h.gateway.awaitCount(calls + 2, WAIT);
            Call fifth = h.gateway.calls().getLast();
            assertThat(jobOf(fifth, all)).isEqualTo(stillPending);

            // success first: the result is stored before the cancellation arrives on the other JVM
            fifth.release();
            awaitTrue("last job succeeded", () -> "SUCCEEDED".equals(status(stillPending)));
            Map<String, Object> succeeded = row(stillPending.id());
            JsonNode late = data(send(post(Harness.fromChild(fifth) ? port : h.child.port(),
                    "/api/ai-jobs/" + stillPending.id() + "/cancellation")));
            assertThat(late.get("status").asString()).isEqualTo("SUCCEEDED");
            assertThat(late.get("cancelRequestedAt").isNull()).isTrue();
            assertThat(row(stillPending.id())).isEqualTo(succeeded);
            third.release();
            awaitTrue("third succeeded", () -> "SUCCEEDED".equals(status(startedThird)));
            verifySucceeded(List.of(j1, j3, j5));
            assertThat(h.gateway.count()).as("one call per started job").isEqualTo(5);
            assertThat(h.gateway.maxInProgress()).isLessThanOrEqualTo(2);
            assertThat(h.sampledMax()).isLessThanOrEqualTo(2);
            assertThat(h.inconsistent.get()).isZero();
            System.out.printf("R1-3-C child-run W1 %d cancelled via P, P-run W2 %d cancelled via child, slots returned to "
                            + "%d then %d; success-first %d stays SUCCEEDED; calls=%d maxInProgress=%d sampledMax=%d%n",
                    j2.id(), j4.id(), startedThird.id(), stillPending.id(), stillPending.id(), h.gateway.count(),
                    h.gateway.maxInProgress(), h.sampledMax());
        }
    }

    // ==== R1-3-D: a worker JVM killed during its provider call; the living JVM recovers the orphan ====

    @Test void killedWorkerJvmLeavesAnOrphanThatTheLivingJvmRecovers() throws Exception {
        Duration oldRunning = ai.getRunningTimeout();
        Duration oldRequest = ai.getBaze().getRequestTimeout();
        try (Harness h = new Harness()) {
            // test-only shorter RUNNING expiry on the living JVM; its request timeout stays below it (AiProperties)
            h.requestTimeout = Duration.ofSeconds(13);
            ai.getBaze().setRequestTimeout(h.requestTimeout);
            ai.setRunningTimeout(Duration.ofSeconds(15));
            assertThat(ai.bazeProblems()).isEmpty();
            h.startChild("d-victim");
            h.startSampling();
            int connectionsBefore = sessions();
            Job orphan = acceptReview(port, "d1");
            h.gateway.awaitCount(1, WAIT);
            Call orphanCall = h.gateway.calls().getFirst();
            assertThat(Harness.fromChild(orphanCall)).isTrue();
            assertThat(runningIds()).containsExactly(orphan.id());
            long victimPid = h.child.pid();

            h.child.kill();
            long killedAt = System.currentTimeMillis();
            long startedToKill = runningMillis(orphan);
            assertThat(ProcessHandle.of(victimPid).isPresent() && ProcessHandle.of(victimPid).get().isAlive()).isFalse();
            awaitTrue("victim's MySQL sessions closed", () -> sessions() < connectionsBefore);
            settle(300);
            assertThat(status(orphan)).as("orphan until recovery").isEqualTo("RUNNING");
            assertThat(orphanCall.finished()).as("the loopback handler of the killed client is still open").isFalse();

            Job draft = acceptDraft(port, "d2");
            Job direction = acceptDirection(port);
            // keep the living JVM's next start well after the orphan's start: its call must outlive the recovery
            awaitTrue("gap", () -> runningMillis(orphan) >= 5_000);
            h.dispatching = true;
            h.gateway.awaitCount(2, WAIT);
            // the living JVM has two free threads: it hands off both PENDING jobs and their claims race at the gate,
            // so either may take the one slot the orphan leaves; the other must stay PENDING until the recovery
            Call draftCall = h.gateway.calls().get(1);
            assertThat(Harness.fromParent(draftCall)).isTrue();
            Job living = jobOf(draftCall, List.of(orphan, draft, direction));
            assertThat(living).isIn(draft, direction);
            Job waiting = living.equals(draft) ? direction : draft;
            settle(300);
            assertThat(runningIds()).as("the orphan holds a slot").containsExactlyInAnyOrder(orphan.id(), living.id());
            assertThat(status(waiting)).isEqualTo("PENDING");
            GateProbe probe = probeGate(h);
            assertThat(probe.parent()).as("the living JVM tried the PENDING job").isPositive();
            settle(150);
            assertThat(status(waiting)).isEqualTo("PENDING");
            assertThat(h.gateway.count()).isEqualTo(2);
            assertThat(h.gateway.inProgress()).as("orphan handler + living call").isEqualTo(2);

            h.startRecovery(200);
            awaitTrue("orphan recovered", () -> "FAILED".equals(status(orphan)), 40);
            long recoveredAt = System.currentTimeMillis();
            long startedToRecovered = jdbc.queryForObject("SELECT TIMESTAMPDIFF(MICROSECOND, started_at, finished_at) "
                    + "FROM ai_job WHERE ai_job_id = ?", Long.class, orphan.id()) / 1_000;
            assertThat(row(orphan.id())).containsEntry("error_code", "WORKER_INTERRUPTED")
                    .containsEntry("input_tokens", null).containsEntry("output_tokens", null);
            assertThat(count("content_review WHERE ai_job_id = " + orphan.id())).isZero();
            h.gateway.awaitCount(3, WAIT);
            Call directionCall = h.gateway.calls().get(2);
            assertThat(jobOf(directionCall, List.of(orphan, draft, direction))).isEqualTo(waiting);
            assertThat(Harness.fromParent(directionCall)).isTrue();
            assertThat(runningIds()).containsExactlyInAnyOrder(draft.id(), direction.id());
            int handlersAfterRecovery = h.gateway.inProgress();
            int maxHandlers = h.gateway.maxInProgress();
            // failure mode, recorded not hidden: DB RUNNING is 2, but the killed client's loopback handler is still open,
            // so three loopback requests are in progress (the normal-operation bound of 2 does not cover this case)
            assertThat(handlersAfterRecovery).isEqualTo(3);
            assertThat(orphanCall.finished()).isFalse();

            orphanCall.release();
            orphanCall.awaitFinished(WAIT);
            draftCall.release();
            directionCall.release();
            awaitTrue("living jobs done", () -> "SUCCEEDED".equals(status(draft)) && "SUCCEEDED".equals(status(direction)));
            verifySucceeded(List.of(draft, direction));
            assertThat(status(orphan)).isEqualTo("FAILED");
            assertThat(execution.run(orphan.id())).isFalse();
            assertThat(h.gateway.matching(call -> call.purpose.equals("content_review"))).as("the orphan was called once")
                    .containsExactly(orphanCall);
            assertThat(count("content_review")).isZero();
            assertThat(h.sampledMax()).isLessThanOrEqualTo(2);
            assertThat(h.inconsistent.get()).isZero();
            System.out.printf(Locale.ROOT, "R1-3-D victim pid=%d killed (destroyForcibly, process gone); orphan job %d RUNNING "
                            + "until recovery by P pid=%d: started→kill %d ms, kill→recovered %d ms, started→recovered %d ms "
                            + "(running-timeout 15s, recovery tick 200ms); loopback handlers in progress after recovery=%d "
                            + "(max %d: the killed client's handler stays open until answered), orphan answer written=%s "
                            + "clientGone=%s; DB RUNNING sampled max=%d%n",
                    victimPid, orphan.id(), ProcessHandle.current().pid(), startedToKill, recoveredAt - killedAt,
                    startedToRecovered, handlersAfterRecovery, maxHandlers, orphanCall.answered(),
                    orphanCall.clientGone(), h.sampledMax());
        } finally {
            ai.setRunningTimeout(oldRunning);
            ai.getBaze().setRequestTimeout(oldRequest);
        }
    }

    // ==== R1-3-G (cross-JVM part): acceptance latency while two worker JVMs dispatch ====

    @Test void acceptanceLatencyWhileTwoWorkerJvmsDispatchIsRecorded() throws Exception {
        try (Harness h = new Harness()) {
            h.startChild("g-worker");
            h.dispatching = true;
            // scenario 3: both slots taken by held calls, both workers keep dispatching (claims refused)
            Job held1 = acceptDraft(port, "g-held-1");
            Job held2 = acceptDraft(h.child.port(), "g-held-2");
            h.gateway.awaitCount(2, WAIT);
            ageAll();
            h.metrics.reset();
            List<Long> full = new ArrayList<>();
            Map<Integer, Integer> fullOutcomes = new TreeMap<>();
            long fullBegan = System.nanoTime();
            for (int round = 0; round < 8; round++) {
                List<HttpRequest> requests = List.of(draftRequest(port, "g3-" + round + "-a"),
                        draftRequest(h.child.port(), "g3-" + round + "-b"), directionRequest(h.child.port()));
                for (long[] t : timedTogether(requests)) {
                    fullOutcomes.merge((int) t[0], 1, Integer::sum);
                    full.add(t[1]);
                }
                settle(200);
                assertThat(runningIds()).containsExactlyInAnyOrder(held1.id(), held2.id());
                cancelPending();
                ageAll();
            }
            double fullSeconds = (System.nanoTime() - fullBegan) / 1e9;
            String fullClaims = h.metrics.summary();
            assertThat(fullOutcomes).containsEntry(202, 24).hasSize(1);
            h.gateway.releaseAll();
            awaitTrue("held done", () -> count("ai_job WHERE status IN ('PENDING', 'RUNNING')") == 0);
            ageAll();

            // scenario 5: answers at once; acceptances on both JVMs compete with both JVMs' claims of those jobs
            h.gateway.hold(false);
            h.metrics.reset();
            List<Long> racing = new ArrayList<>();
            Map<Integer, Integer> racingOutcomes = new TreeMap<>();
            for (int round = 0; round < 8; round++) {
                List<HttpRequest> requests = List.of(draftRequest(port, "g5-" + round + "-a"),
                        draftRequest(h.child.port(), "g5-" + round + "-b"), directionRequest(port));
                for (long[] t : timedTogether(requests)) {
                    racingOutcomes.merge((int) t[0], 1, Integer::sum);
                    racing.add(t[1]);
                }
                awaitTrue("round done", () -> count("ai_job WHERE status IN ('PENDING', 'RUNNING')") == 0);
                ageAll();
            }
            assertThat(racingOutcomes).containsEntry(202, 24).hasSize(1);
            assertThat(count("ai_job WHERE status = 'SUCCEEDED'")).isEqualTo(2 + 24);
            System.out.println("LATENCY r13-two-jvm-slots-full client{" + summary(full) + "} parentClaims{" + fullClaims
                    + "} window=" + String.format(Locale.ROOT, "%.1fs", fullSeconds) + " outcomes=" + fullOutcomes);
            System.out.println("LATENCY r13-two-jvm-accept-and-claim client{" + summary(racing) + "} parentClaims{"
                    + h.metrics.summary() + "} outcomes=" + racingOutcomes + " perJvm=" + perJvmAll(h));
            assertThat(h.inconsistent.get()).isZero();
        }
    }

    // ==== steering helpers ====

    /**
     * The child holds both slots (its pool is full, so it dispatches nothing); the parent has none. A test transaction
     * holds the row of the oldest PENDING job X: the parent's claim of X waits on it. Releasing one child call frees a
     * slot and one child thread; the child's next dispatch takes the oldest PENDING job — X — and waits too, so the
     * only claim that can take the free slot is the parent's claim of the next job. Then X is released: both claims of
     * X see two RUNNING jobs and leave it PENDING.
     */
    private void trapForParent(Harness h, List<Job> rep) throws Exception {
        trapForParent(h, rep, h.openCalls(rep).getFirst());
    }

    private void trapForParent(Harness h, List<Job> rep, Call childCall) throws Exception {
        assertThat(h.openCalls(rep)).hasSize(2).allMatch(Harness::fromChild);
        long x = jdbc.queryForObject("SELECT ai_job_id FROM ai_job WHERE status = 'PENDING' ORDER BY created_at, ai_job_id "
                + "LIMIT 1", Long.class);
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Future<?> holder = pool.submit(() -> tx.executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT ai_job_id FROM ai_job WHERE ai_job_id = ? FOR UPDATE", Long.class, x);
            held.countDown();
            await(release);
        }));
        try {
            await(held);
            awaitWaiting("from ai_job ", "for update", 1);  // the parent's claim of X (the child is saturated)
            int calls = h.gateway.count();
            childCall.release();
            h.gateway.awaitCount(calls + 1, WAIT);
            Call next = h.gateway.calls().getLast();
            assertThat(Harness.fromParent(next)).as("the parent took the returned slot").isTrue();
            awaitWaiting("from ai_job ", "for update", 2);  // the child's freed thread also waits on X
            assertThat(status(x)).isEqualTo("PENDING");
            assertThat(runningIds()).hasSize(2);
        } finally {
            release.countDown();
            holder.get(WAIT, TimeUnit.SECONDS);
        }
        awaitNoWaiting("from ai_job ", "for update");
        settle(150);
        assertThat(row(x)).containsEntry("status", "PENDING").containsEntry("started_at", null);
        assertThat(runningIds()).hasSize(2);
    }

    /** The parent holds both slots: its dispatcher is paused, one of its calls returns, only the child can claim. */
    private void pauseParentForChild(Harness h, List<Job> rep) throws Exception {
        assertThat(h.openCalls(rep)).hasSize(2).allMatch(Harness::fromParent);
        h.pause();
        int calls = h.gateway.count();
        h.openCalls(rep).getFirst().release();
        h.gateway.awaitCount(calls + 1, WAIT);
        assertThat(Harness.fromChild(h.gateway.calls().getLast())).as("the child took the returned slot").isTrue();
        h.dispatching = true;
    }

    /** Releases the oldest open call one at a time; after each, the next PENDING job (if any) starts. */
    private void drain(Harness h, List<Job> rep) throws Exception {
        while (rep.stream().anyMatch(job -> !terminal(job))) {
            awaitTrue("an open call", () -> !h.openCalls(rep).isEmpty() || rep.stream().allMatch(this::terminal));
            if (rep.stream().allMatch(this::terminal)) break;
            int pendingBefore = statusCount(rep, "PENDING");
            int calls = h.gateway.count();
            Call next = h.openCalls(rep).getFirst();
            Job job = jobOf(next, rep);
            next.release();
            awaitTrue("job " + job.id() + " ends", () -> terminal(job));
            if (pendingBefore > 0) h.gateway.awaitCount(calls + 1, WAIT);
            assertThat(runningIds().size()).isLessThanOrEqualTo(2);
            assertThat(h.openCalls(rep).size()).isLessThanOrEqualTo(2);
        }
    }

    /** Holds the gate until at least one claim statement waits for it, then releases it. */
    private GateProbe probeGate(Harness h) throws Exception {
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Future<?> holder = pool.submit(() -> tx.executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT gate_id FROM ai_job_acceptance_gate WHERE gate_id = 1 FOR UPDATE", Long.class);
            held.countDown();
            await(release);
        }));
        int waiting;
        int parent;
        try {
            await(held);
            awaitWaiting("from ai_job_acceptance_gate", "for update", 1);
            TimeUnit.MILLISECONDS.sleep(120);   // let the other JVM's dispatcher arrive as well
            waiting = waiting("from ai_job_acceptance_gate", "for update");
            parent = h.metrics.gateWaiting.get();
        } finally {
            release.countDown();
            holder.get(WAIT, TimeUnit.SECONDS);
        }
        awaitNoWaiting("from ai_job_acceptance_gate", "for update");
        return new GateProbe(waiting, parent, waiting - parent);
    }

    /** Statements waiting on the gate when it was released: total, the parent's (wrapper count) and the child's. */
    record GateProbe(int waiting, int parent, int child) {
        @Override public String toString() {
            return "{waiting=" + waiting + ", P=" + parent + ", C=" + child + "}";
        }
    }

    // ==== acceptance through real HTTP ====

    record Job(long id, String schema, String marker, long doc, int acceptedOn) {}

    /** Five jobs of three purposes accepted on both JVMs, the purpose order rotated per repetition. */
    private List<Job> acceptMixed(Harness h, int rep) throws Exception {
        List<String> kinds = new ArrayList<>(List.of("W2", "W1", "ONB", "W2", "W1"));
        java.util.Collections.rotate(kinds, rep - 1);
        List<Job> accepted = new ArrayList<>();
        for (int i = 0; i < kinds.size(); i++) {
            int on = i % 2 == 0 ? port : h.child.port();
            String marker = "r" + rep + "j" + i;
            accepted.add(switch (kinds.get(i)) {
                case "W2" -> acceptReview(on, marker);
                case "W1" -> acceptDraft(on, marker);
                default -> acceptDirection(on);
            });
        }
        return accepted;
    }

    /** W1 text saved and confirmed (version 2), then EP-RV-01 on {@code on}. The body has an ASCII marker. */
    private Job acceptReview(int on, String marker) throws Exception {
        String mark = "MK-" + marker + "-" + keys.incrementAndGet();
        long doc = new ReviewMysqlFixtures(jdbc).document().documentId();
        descriptions.saveRevision(1L, doc, new RevisionCreateCommand(0L, "유기 그릇", LoopbackGateway.REVIEW_SENTENCE + " " + mark));
        long revision = jdbc.queryForObject("SELECT current_revision_id FROM content_document WHERE content_document_id = ?",
                Long.class, doc);
        descriptions.confirm(1L, doc, new ConfirmRevisionCommand(1L, revision));
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + on + "/api/documents/" + doc + "/reviews"))
                .timeout(Duration.ofSeconds(WAIT)).header("Content-Type", "application/json").header("Idempotency-Key", key())
                .POST(HttpRequest.BodyPublishers.ofString("{\"expectedVersion\":\"2\",\"contentRevisionId\":\""
                        + revision + "\"}")).build();
        return new Job(accepted(send(request)), "content_review", mark, doc, on);
    }

    /** A work draft whose context carries an ASCII marker, its document (EP-WR-12 on the parent), then EP-WR-05. */
    private Job acceptDraft(int on, String marker) throws Exception {
        String mark = "MK-" + marker + "-" + keys.incrementAndGet();
        long doc = draftDocument(mark);
        return new Job(accepted(send(post(on, "/api/documents/" + doc + "/generations", "{\"expectedVersion\":\"0\"}"))),
                "product_description", mark, doc, on);
    }

    /** AUTH-1-2A: {@code profileId}의 상품·작업 행과 문서(EP-WR-12 서비스), EP-WR-05 서비스 접수. HTTP를 쓰지 않는다. */
    private Job acceptDraftByService(long profileId, String marker) {
        String mark = "MK-" + marker + "-" + keys.incrementAndGet();
        String productKey = ("p-" + mark + "-0000000000000000000000").substring(0, 24);
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (?, '유기 그릇', '놋쇠', 1000, ?, REPEAT('a', 64), ?, ?)",
                profileId, productKey, TS, TS);
        long product = jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class,
                productKey);
        String workKey = ("w-" + mark + "-0000000000000000000000").substring(0, 24);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, context, concept, step, "
                + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (?, 'DETAIL_PAGE', "
                + "'유기 그릇 상세페이지', ?, ?, '사용 장면 중심', 3, ?, REPEAT('b', 64), ?, ?)",
                profileId, product, "손으로 두드린 결 " + mark, workKey, TS, TS);
        long work = jdbc.queryForObject("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = ?",
                Long.class, workKey);
        long doc = Long.parseLong(descriptions.prepare(profileId, work).document().document().contentDocumentId());
        String accepted = drafts.accept(profileId, new ProductDescriptionGenerationCommand(doc, 0, key(),
                ProductDescriptionGenerationRequest.requestHash(doc, 0))).aiJobId();
        return new Job(Long.parseLong(accepted), "product_description", mark, doc, port);
    }

    private HttpRequest draftRequest(int on, String marker) throws Exception {
        long doc = draftDocument("MK-" + marker + "-" + keys.incrementAndGet());
        return post(on, "/api/documents/" + doc + "/generations", "{\"expectedVersion\":\"0\"}");
    }

    private HttpRequest directionRequest(int on) {
        return post(on, "/api/onboarding/choice-items/DIRECTION/generations", "{\"expectedVersion\":\"" + directionVersion()
                + "\"}");
    }

    private Job acceptDirection(int on) throws Exception {
        return new Job(accepted(send(directionRequest(on))), "choice_candidates", null, 0, on);
    }

    private long draftDocument(String mark) throws Exception {
        String productKey = ("p-" + mark + "-0000000000000000000000").substring(0, 24);
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 1000, ?, REPEAT('a', 64), ?, ?)",
                productKey, TS, TS);
        long product = jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class,
                productKey);
        String workKey = ("w-" + mark + "-0000000000000000000000").substring(0, 24);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, context, concept, step, "
                + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (1, 'DETAIL_PAGE', "
                + "'유기 그릇 상세페이지', ?, ?, '사용 장면 중심', 3, ?, REPEAT('b', 64), ?, ?)",
                product, "손으로 두드린 결 " + mark, workKey, TS, TS);
        long work = jdbc.queryForObject("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = ?",
                Long.class, workKey);
        HttpResponse<String> prepared = send(post(port, "/api/work-projects/" + work + "/document", null));
        assertThat(prepared.statusCode()).as(prepared.body()).isEqualTo(201);
        return Long.parseLong(data(prepared).get("document").get("contentDocumentId").asString());
    }

    private long accepted(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        JsonNode body = data(response);
        assertThat(body.get("status").asString()).isEqualTo("PENDING");
        return Long.parseLong(body.get("aiJobId").asString());
    }

    private Job jobOf(Call call, List<Job> rep) {
        List<Job> matches = rep.stream().filter(job -> job.schema().equals(call.purpose)
                && (job.marker() == null || call.contains(job.marker()))).toList();
        assertThat(matches).as("job of " + call).hasSize(1);
        return matches.getFirst();
    }

    // ==== R1-3-B result checks ====

    /** Each job SUCCEEDED once with its result, tokens and read APIs; running it again changes nothing. */
    private void verifySucceeded(List<Job> succeeded) throws Exception {
        for (Job job : succeeded) {
            Map<String, Object> row = row(job.id());
            assertThat(row).as("job " + job.id()).containsEntry("status", "SUCCEEDED").containsEntry("error_code", null);
            JsonNode status = data(send(get(port, "/api/ai-jobs/" + job.id())));
            assertThat(status.get("status").asString()).isEqualTo("SUCCEEDED");
            assertThat(status.get("simulated").asBoolean()).isFalse();
            switch (job.schema()) {
                case "product_description" -> {
                    assertThat(row).containsEntry("input_tokens", LoopbackGateway.DRAFT_INPUT_TOKENS)
                            .containsEntry("output_tokens", LoopbackGateway.DRAFT_OUTPUT_TOKENS);
                    Map<String, Object> draft = jdbc.queryForMap("SELECT content_revision_id, source_type, title, body "
                            + "FROM content_revision WHERE ai_job_id = ?", job.id());
                    assertThat(draft).containsEntry("source_type", "AI_GENERATED")
                            .containsEntry("title", LoopbackGateway.DRAFT_TITLE).containsEntry("body", LoopbackGateway.DRAFT_BODY);
                    long revision = ((Number) draft.get("content_revision_id")).longValue();
                    assertThat(documentRow(job.doc())).containsEntry("current_revision_id", revision)
                            .containsEntry("confirmed_revision_id", null);
                    assertThat(status.at("/result/type").asString()).isEqualTo("CONTENT_REVISION");
                    assertThat(status.at("/result/resourceIds/contentRevisionId").asString()).isEqualTo("" + revision);
                    JsonNode document = data(send(get(port, "/api/documents/" + job.doc())));
                    assertThat(document.toString()).contains("\"currentRevisionId\":\"" + revision + "\"");
                }
                case "content_review" -> {
                    assertThat(row).containsEntry("input_tokens", LoopbackGateway.REVIEW_INPUT_TOKENS)
                            .containsEntry("output_tokens", LoopbackGateway.REVIEW_OUTPUT_TOKENS);
                    Map<String, Object> doc = documentRow(job.doc());
                    long source = ((Number) doc.get("current_revision_id")).longValue();
                    assertThat(doc).as("the review keeps the current and confirmed text")
                            .containsEntry("confirmed_revision_id", source).containsEntry("version", 2L);
                    long review = jdbc.queryForObject("SELECT content_review_id FROM content_review WHERE ai_job_id = ?",
                            Long.class, job.id());
                    String body = jdbc.queryForObject("SELECT body FROM content_revision WHERE content_revision_id = ?",
                            String.class, source);
                    int start = body.indexOf(LoopbackGateway.REVIEW_SENTENCE);
                    assertThat(jdbc.queryForList("SELECT sequence_no, original_text, replacement_text, start_offset, "
                            + "end_offset, decision, applied_revision_id, decided_at, version FROM content_review_suggestion "
                            + "WHERE content_review_id = ?", review)).singleElement().satisfies(s -> assertThat(s)
                            .containsEntry("sequence_no", 1).containsEntry("original_text", LoopbackGateway.REVIEW_SENTENCE)
                            .containsEntry("replacement_text", LoopbackGateway.REVIEW_REPLACEMENT)
                            .containsEntry("start_offset", start)
                            .containsEntry("end_offset", start + LoopbackGateway.REVIEW_SENTENCE.length())
                            .containsEntry("decision", "PENDING").containsEntry("applied_revision_id", null)
                            .containsEntry("decided_at", null).containsEntry("version", 0L));
                    assertThat(status.at("/result/type").asString()).isEqualTo("CONTENT_REVIEW");
                    assertThat(status.at("/result/resourceIds/contentReviewId").asString()).isEqualTo("" + review);
                    JsonNode list = data(send(get(port, "/api/documents/" + job.doc() + "/reviews")));
                    assertThat(list.get("totalElements").asString()).isEqualTo("1");
                    JsonNode item = list.get("items").get(0);
                    assertThat(item.get("aiJobId").asString()).isEqualTo("" + job.id());
                    assertThat(item.get("suggestionCount").asInt()).isOne();
                    assertThat(item.get("isCurrentRevision").asBoolean()).isTrue();
                    assertThat(item.get("sourceChanged").asBoolean()).isFalse();
                    assertThat(item.get("simulated").asBoolean()).isFalse();
                    JsonNode detail = data(send(get(port, "/api/reviews/" + review)));
                    assertThat(detail.at("/review/contentReviewId").asString()).isEqualTo("" + review);
                    assertThat(detail.at("/sourceRevision/contentRevisionId").asString()).isEqualTo("" + source);
                    assertThat(detail.get("suggestions")).hasSize(1);
                    assertThat(detail.at("/suggestions/0/startOffset").asInt()).isEqualTo(start);
                    assertThat(detail.at("/suggestions/0/decision").asString()).isEqualTo("PENDING");
                    assertThat(detail.at("/suggestions/0/version").asString()).isEqualTo("0");
                }
                case "choice_candidates" -> {
                    assertThat(row).containsEntry("input_tokens", LoopbackGateway.CHOICE_INPUT_TOKENS)
                            .containsEntry("output_tokens", LoopbackGateway.CHOICE_OUTPUT_TOKENS);
                    assertThat(count("choice_candidate WHERE ai_job_id = " + job.id())).isEqualTo(3);
                    assertThat(status.at("/result/type").asString()).isEqualTo("CHOICE_CANDIDATES");
                    Map<String, Object> item = jdbc.queryForMap("SELECT pending_ai_job_id, current_generation_no FROM "
                            + "choice_item WHERE item_key = 'DIRECTION'");
                    int generation = status.at("/result/resourceIds/generationNo").asInt();
                    assertThat(jdbc.queryForList("SELECT DISTINCT generation_no FROM choice_candidate WHERE ai_job_id = ?",
                            Integer.class, job.id())).containsExactly(generation);
                    assertThat(item.get("pending_ai_job_id")).isNull();
                    assertThat(((Number) item.get("current_generation_no")).intValue()).isGreaterThanOrEqualTo(generation);
                }
                default -> throw new AssertionError(job.schema());
            }
            String rows = resultRows(job);
            assertThat(execution.run(job.id())).as("a finished job is not run again").isFalse();
            assertThat(row(job.id())).isEqualTo(row);
            assertThat(resultRows(job)).isEqualTo(rows);
        }
    }

    private String resultRows(Job job) {
        return jdbc.queryForList("SELECT * FROM content_revision WHERE ai_job_id = ?", job.id()).toString()
                + jdbc.queryForList("SELECT * FROM content_review WHERE ai_job_id = ?", job.id())
                + jdbc.queryForList("SELECT * FROM choice_candidate WHERE ai_job_id = ? ORDER BY 1", job.id());
    }

    // ==== harness ====

    /**
     * Parent worker (paused until {@link #dispatching}), loopback gateway, optional child worker JVM and sampler. The
     * parent's {@link AiProperties} bean is switched to the loopback BAZE settings and restored on close.
     */
    final class Harness implements AutoCloseable {
        final LoopbackGateway gateway = new LoopbackGateway();
        final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(3);
        final ClaimMetrics metrics = new ClaimMetrics();
        final AiJobWorker worker;
        final Runnable dispatch;
        final Runnable recover;
        final AtomicInteger ticks = new AtomicInteger();
        final AtomicLong sampledMax = new AtomicLong();
        final AtomicInteger samples = new AtomicInteger();
        final AtomicInteger inconsistent = new AtomicInteger();
        volatile boolean dispatching;
        Duration requestTimeout = Duration.ofSeconds(55);
        ChildServerJvm child;
        private final String oldProvider = ai.getProvider();
        private final String oldUrl = ai.getBaze().getBaseUrl();
        private final String oldKey = ai.getBaze().getApiKey();
        private final String oldModel = ai.getBaze().getModel();
        private final boolean oldStructured = ai.getBaze().isStructuredOutput();
        private final Duration oldTimeout = ai.getBaze().getRequestTimeout();

        Harness() throws Exception {
            ai.setProvider("baze");
            ai.getBaze().setBaseUrl(gateway.url());
            ai.getBaze().setApiKey(PARENT_KEY);
            ai.getBaze().setModel(MODEL);
            ai.getBaze().setStructuredOutput(true);
            ai.getBaze().setRequestTimeout(requestTimeout);
            AiJobExecution timed = new TimedExecution(metrics, jobs, targets, transactionManager, ai, clock);
            worker = new AiJobWorker(jobs, timed, ai);
            var registrar = new ScheduledTaskRegistrar();
            worker.configureTasks(registrar);
            dispatch = registrar.getFixedDelayTaskList().get(0).getRunnable();
            recover = registrar.getFixedDelayTaskList().get(1).getRunnable();
            scheduler.scheduleWithFixedDelay(() -> {
                if (dispatching) dispatch.run();
                ticks.incrementAndGet();
            }, 0, 50, TimeUnit.MILLISECONDS);
        }

        void startChild(String name) throws Exception {
            child = ChildServerJvm.start(name, "baze", "--ai.worker-enabled=true", "--ai.poll-interval=50ms",
                    "--ai.baze.base-url=" + gateway.url(), "--ai.baze.api-key=" + CHILD_KEY, "--ai.baze.model=" + MODEL,
                    "--ai.baze.request-timeout=55s", "--ai.baze.structured-output=true");
            System.out.printf("R1-3 child JVM %s pid=%d port=%d: worker on, poll 50ms, max-running 2, max-unfinished 10, "
                    + "rate 5/60s, running-timeout 180s, recovery 30s, provider baze → loopback, key C%n", name, child.pid(),
                    child.port());
        }

        void startSampling() {
            scheduler.scheduleWithFixedDelay(() -> {
                Long running = jdbc.queryForObject("SELECT COUNT(*) FROM ai_job WHERE status = 'RUNNING'", Long.class);
                if (running != null) sampledMax.accumulateAndGet(running, Math::max);
                Integer bad = jdbc.queryForObject(INCONSISTENT, Integer.class);
                if (bad != null && bad > 0) inconsistent.incrementAndGet();
                samples.incrementAndGet();
            }, 0, 10, TimeUnit.MILLISECONDS);
        }

        void startRecovery(long millis) {
            scheduler.scheduleWithFixedDelay(recover, 0, millis, TimeUnit.MILLISECONDS);
        }

        long sampledMax() { return sampledMax.get(); }
        void resetSampledMax() { sampledMax.set(0); }

        /** Stops the parent's dispatcher and waits until a scheduled tick has seen the flag. */
        void pause() throws InterruptedException {
            dispatching = false;
            int at = ticks.get();
            awaitTrue("paused", () -> ticks.get() >= at + 2);
        }

        List<Call> openCalls(List<Job> rep) {
            return gateway.open().stream().filter(call -> rep.stream().anyMatch(job -> job.schema().equals(call.purpose)
                    && (job.marker() == null || call.contains(job.marker())))).toList();
        }

        static boolean fromParent(Call call) { return ("Bearer " + PARENT_KEY).equals(call.authorization); }
        static boolean fromChild(Call call) { return ("Bearer " + CHILD_KEY).equals(call.authorization); }

        @Override public void close() throws Exception {
            dispatching = false;
            try {
                gateway.hold(false);
                gateway.releaseAll();
                scheduler.shutdownNow();
                assertThat(scheduler.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
                worker.destroy();
            } finally {
                try {
                    if (child != null) child.close();
                } finally {
                    gateway.close();
                    ai.setProvider(oldProvider);
                    ai.getBaze().setBaseUrl(oldUrl);
                    ai.getBaze().setApiKey(oldKey);
                    ai.getBaze().setModel(oldModel);
                    ai.getBaze().setStructuredOutput(oldStructured);
                    ai.getBaze().setRequestTimeout(oldTimeout);
                }
            }
        }
    }

    /** Parent claim statistics (test-only wrappers around the production claim's template and gate repository). */
    static final class ClaimMetrics {
        final ConcurrentLinkedQueue<Long> claimMicros = new ConcurrentLinkedQueue<>();
        final ConcurrentLinkedQueue<Long> gateMicros = new ConcurrentLinkedQueue<>();
        final AtomicInteger started = new AtomicInteger();
        final AtomicInteger refusedForSlot = new AtomicInteger();
        final AtomicInteger notPending = new AtomicInteger();
        final AtomicInteger errors = new AtomicInteger();
        final AtomicInteger gateWaiting = new AtomicInteger();
        final ThreadLocal<long[]> current = new ThreadLocal<>();

        void reset() {
            claimMicros.clear();
            gateMicros.clear();
            started.set(0);
            refusedForSlot.set(0);
            notPending.set(0);
            errors.set(0);
        }

        /** Times the first transaction of a {@code run} (the claim); later ones (complete, finish) are not timed. */
        TransactionTemplate template(PlatformTransactionManager manager) {
            return new TransactionTemplate(manager) {
                @Override public <T> T execute(TransactionCallback<T> action) {
                    long[] state = current.get();
                    if (state == null || state[0] == 1) return super.execute(action);
                    state[0] = 1;
                    long began = System.nanoTime();
                    try {
                        return super.execute(action);
                    } finally {
                        claimMicros.add((System.nanoTime() - began) / 1_000);
                    }
                }
            };
        }

        /** 실행 예약의 게이트 문장({@code AiJobRepository.lockAcceptanceGate})만 계측하고 나머지는 그대로 위임한다. */
        AiJobRepository jobs(AiJobRepository delegate) {
            return (AiJobRepository) Proxy.newProxyInstance(AiJobRepository.class.getClassLoader(),
                    new Class<?>[] {AiJobRepository.class}, (proxy, method, args) -> {
                        boolean gate = method.getName().equals("lockAcceptanceGate");
                        long[] state = current.get();
                        if (gate && state != null) state[1] = 1;
                        if (gate) gateWaiting.incrementAndGet();
                        long began = System.nanoTime();
                        try {
                            return method.invoke(delegate, args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        } finally {
                            if (gate) {
                                gateWaiting.decrementAndGet();
                                gateMicros.add((System.nanoTime() - began) / 1_000);
                            }
                        }
                    });
        }

        String summary() {
            return "started=" + started + " refusedNoSlot=" + refusedForSlot + " notPending=" + notPending + " errors="
                    + errors + " claimTx{" + AiJobMultiJvmExecutionMysqlTest.summary(new ArrayList<>(claimMicros))
                    + "} gate{" + AiJobMultiJvmExecutionMysqlTest.summary(new ArrayList<>(gateMicros)) + "}";
        }
    }

    /** The production executor; {@code run} only counts how each call ended (started, no slot, not PENDING). */
    static final class TimedExecution extends AiJobExecution {
        private final ClaimMetrics metrics;

        TimedExecution(ClaimMetrics metrics, AiJobRepository jobs, AiJobTargets targets, PlatformTransactionManager manager,
                       AiProperties properties, Clock clock) {
            super(metrics.jobs(jobs), targets, metrics.template(manager), properties, clock);
            this.metrics = metrics;
        }

        @Override public boolean run(long aiJobId) {
            long[] state = {0, 0};
            metrics.current.set(state);
            try {
                boolean ran = super.run(aiJobId);
                if (ran) metrics.started.incrementAndGet();
                else if (state[1] == 1) metrics.refusedForSlot.incrementAndGet();
                else metrics.notPending.incrementAndGet();
                return ran;
            } catch (RuntimeException e) {
                metrics.errors.incrementAndGet();
                throw e;
            } finally {
                metrics.current.remove();
            }
        }
    }

    // ==== rows, HTTP, waiting ====

    private Map<String, Long> perJvm(Harness h, List<Job> rep, int callsBefore) {
        Map<String, Long> result = new TreeMap<>();
        for (Call call : h.gateway.calls()) {
            if (call.index <= callsBefore) continue;
            if (rep.stream().noneMatch(job -> job.schema().equals(call.purpose)
                    && (job.marker() == null || call.contains(job.marker())))) continue;
            result.merge(Harness.fromParent(call) ? "P" : "C", 1L, Long::sum);
        }
        return result;
    }

    private Map<String, Long> perJvmAll(Harness h) {
        Map<String, Long> result = new TreeMap<>();
        for (Call call : h.gateway.calls()) result.merge(Harness.fromParent(call) ? "P" : "C", 1L, Long::sum);
        return result;
    }

    /** Moves finished jobs out of the 60 s acceptance window (fixture aging between repetitions; limits unchanged). */
    private void retireWindow() {
        assertThat(count("ai_job WHERE status IN ('PENDING', 'RUNNING')")).isZero();
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR WHERE status IN " + TERMINAL);
    }

    private void ageAll() {
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR");
    }

    private void cancelPending() throws Exception {
        for (Long id : jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status = 'PENDING'", Long.class)) {
            assertThat(send(post(port, "/api/ai-jobs/" + id + "/cancellation", null)).statusCode()).isEqualTo(200);
        }
    }

    private boolean terminal(Job job) {
        String s = status(job);
        return s.equals("SUCCEEDED") || s.equals("FAILED") || s.equals("CANCELLED");
    }

    private Map<Long, String> statuses(List<Job> rep) {
        Map<Long, String> result = new LinkedHashMap<>();
        rep.forEach(job -> result.put(job.id(), status(job)));
        return result;
    }

    private int statusCount(List<Job> rep, String status) {
        return (int) rep.stream().filter(job -> status.equals(status(job))).count();
    }

    private List<Job> byStatus(List<Job> rep, String status) {
        return rep.stream().filter(job -> status.equals(status(job))).toList();
    }

    private String status(Job job) {
        return status(job.id());
    }

    private String status(long id) {
        return jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, id);
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("SELECT status, version, started_at, finished_at, cancel_requested_at, error_code, "
                + "input_tokens, output_tokens, updated_at FROM ai_job WHERE ai_job_id = ?", id);
    }

    /** Milliseconds since the job's {@code started_at}, measured by the database clock (UTC_TIMESTAMP). */
    private long runningMillis(Job job) {
        return jdbc.queryForObject("SELECT TIMESTAMPDIFF(MICROSECOND, started_at, UTC_TIMESTAMP(6)) FROM ai_job "
                + "WHERE ai_job_id = ?", Long.class, job.id()) / 1_000;
    }

    private Map<String, Object> documentRow(long doc) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, updated_at FROM content_document "
                + "WHERE content_document_id = ?", doc);
    }

    private List<Long> runningIds() {
        return jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status = 'RUNNING'", Long.class);
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    /** MySQL sessions of the isolated account (this JVM's pool plus any child's). */
    private int sessions() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE USER = SUBSTRING_INDEX(USER(), "
                + "'@', 1)", Integer.class);
    }

    private String directionVersion() {
        return jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'", String.class);
    }

    private String key() {
        return "r13-key-" + System.nanoTime() + "-" + keys.incrementAndGet();
    }

    private HttpRequest post(int on, String path, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + on + path))
                .timeout(Duration.ofSeconds(60))
                .POST(json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) builder.header("Content-Type", "application/json").header("Idempotency-Key", key());
        return builder.build();
    }

    private HttpRequest post(int on, String path) {
        return post(on, path, null);
    }

    private HttpRequest get(int on, String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + on + path)).timeout(Duration.ofSeconds(60)).GET().build();
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return sessions.computeIfAbsent(request.uri().getPort(), on -> {
            try {
                AuthHttpSession session = AuthHttpSession.login(on, loginId, TestAccounts.PASSWORD);
                assertThat(session.profileId()).as("같은 계정은 어느 JVM에서도 같은 프로필").isEqualTo(1L);
                return session;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).send(request);
    }

    private JsonNode data(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return mapper.readTree(response.body()).get("data");
    }

    /** Sends the requests together; per request {status, client latency µs}. No 500. */
    private List<long[]> timedTogether(List<HttpRequest> requests) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<long[]>> responses = new ArrayList<>();
        for (HttpRequest request : requests) {
            responses.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                long began = System.nanoTime();
                try {
                    HttpResponse<String> response = send(request);
                    return new long[] {response.statusCode(), (System.nanoTime() - began) / 1_000};
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }, pool));
        }
        start.countDown();
        List<long[]> timed = new ArrayList<>();
        for (var response : responses) timed.add(response.get(WAIT, TimeUnit.SECONDS));
        assertThat(timed).noneMatch(t -> t[0] == 500);
        return timed;
    }

    /** n, min/median/p95/(p99 when n ≥ 100)/max in milliseconds (from microseconds). */
    static String summary(List<Long> micros) {
        List<Long> sorted = new ArrayList<>(micros);
        sorted.sort(null);
        if (sorted.isEmpty()) return "n=0";
        IntFunction<String> ms = i -> String.format(Locale.ROOT, "%.1f", sorted.get(i) / 1000.0);
        int n = sorted.size();
        String p99 = n >= 100 ? " p99=" + ms.apply(Math.min(n - 1, (int) Math.ceil(n * 0.99) - 1)) + "ms" : "";
        return "n=" + n + " min=" + ms.apply(0) + "ms median=" + ms.apply(n / 2) + "ms p95="
                + ms.apply(Math.min(n - 1, (int) Math.ceil(n * 0.95) - 1)) + "ms" + p99 + " max=" + ms.apply(n - 1) + "ms";
    }

    private int waiting(String fragment, String other) {
        Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID <> "
                + "CONNECTION_ID() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ? AND LOWER(INFO) LIKE ?",
                Integer.class, "%" + fragment + "%", "%" + other + "%");
        return waiting == null ? 0 : waiting;
    }

    private void awaitWaiting(String fragment, String other, int expected) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (System.nanoTime() < deadline) {
            if (waiting(fragment, other) >= expected) return;
            Thread.onSpinWait();
        }
        throw new AssertionError("no " + expected + " statement(s) waiting on " + fragment + " " + other);
    }

    private void awaitNoWaiting(String fragment, String other) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (waiting(fragment, other) > 0) {
            assertThat(System.nanoTime()).as("waiters after release").isLessThan(deadline);
            Thread.onSpinWait();
        }
    }

    private static void settle(long millis) throws InterruptedException {
        TimeUnit.MILLISECONDS.sleep(millis);
    }

    private static void awaitTrue(String what, BooleanSupplier condition) throws InterruptedException {
        awaitTrue(what, condition, WAIT);
    }

    private static void awaitTrue(String what, BooleanSupplier condition, long seconds) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) TimeUnit.MILLISECONDS.sleep(10);
        assertThat(condition.getAsBoolean()).as(what).isTrue();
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
