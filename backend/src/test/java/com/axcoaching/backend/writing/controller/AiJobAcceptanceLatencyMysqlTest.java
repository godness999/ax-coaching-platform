package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobAcceptance;
import com.axcoaching.backend.ai.service.AiJobApplyOutcome;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiJobTarget;
import com.axcoaching.backend.ai.service.AiJobTargets;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ClassUtils;
import tools.jackson.databind.json.JsonMapper;

/**
 * W1-3-6B measurement of the shared acceptance gate (spec §7), <b>not a performance guarantee</b>: one local MySQL
 * 8.0, one developer machine, mock provider, worker off, small tables. Real HTTP on the embedded Tomcat (127.0.0.1).
 *
 * <p>Per scenario it records the client latency of every request, the time of the gate statement
 * ({@code AiJobRepository.lockAcceptanceGate}, AUTH-1-2A부터 접수·실행 예약 공통 전용 행: lock wait plus a primary-key
 * read, the closest server-side measure of
 * gate waiting available to the test account, which cannot read {@code performance_schema}) and the time of the
 * whole acceptance transaction ({@code AiJobAcceptance.accept}: begin to commit, the losing-race re-read included),
 * through test-only wrappers around the two beans. Each scenario prints one {@code LATENCY} line. Assertions are about
 * correctness (status counts, limits never exceeded, no 500) plus one generous bound: the gate is held for one short
 * transaction, so waiting for it must stay far below the 50 s lock wait timeout.
 *
 * <p>Scenarios: single request (sequential), five on one document, five on five documents, four W1 plus one D-CH-02,
 * and eight on different documents at once (rate limit: five 202, three 429). The cross-process scenario is
 * {@code AiJobAcceptanceTwoServersMysqlTest#acceptanceLatencyAcrossTwoServersIsRecorded}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@Import(AiJobAcceptanceLatencyMysqlTest.Timing.class)
class AiJobAcceptanceLatencyMysqlTest {
    private static final String TS = "2026-11-26 00:00:00.000000";
    private static final long WAIT = 30;
    static final ConcurrentLinkedQueue<Long> GATE_MICROS = new ConcurrentLinkedQueue<>();
    static final ConcurrentLinkedQueue<Long> ACCEPT_MICROS = new ConcurrentLinkedQueue<>();
    /** W2-3-7A-R1-3-G: gate statements taken by the executor's claim (kept apart from acceptance gate times). */
    static final ConcurrentLinkedQueue<Long> CLAIM_GATE_MICROS = new ConcurrentLinkedQueue<>();

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired OnboardingInitializer initializer;
    @Autowired AiJobRepository jobs;
    @Autowired AiProperties ai;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired java.time.Clock clock;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    /** AUTH-1-2B: 프로필 1에 붙인 시험 계정의 실제 로그인 세션(쿠키·세션 문맥·CSRF). */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private AuthHttpSession session;
    private ExecutorService pool;
    private int keys;

    @BeforeEach void freshRows() {
        pool = Executors.newFixedThreadPool(10);
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        TestAccounts.resetLoginLimits(limits);
        session = loginAsProfileOne();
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

    @Test void acceptanceLatencyUnderTheGateIsRecorded() throws Exception {
        long[] docs = new long[8];
        for (int i = 0; i < docs.length; i++) docs[i] = document("lat-doc-" + i);
        // warm-up (connection pool, JIT, first-statement caches): not recorded
        for (int i = 0; i < 3; i++) {
            timed(List.of(generate(docs[0], key())));
            retire();
        }

        measure("single", 20, () -> List.of(generate(docs[0], key())), Map.of(202, 20));
        measure("same-document-x5", 6, () -> {
            List<HttpRequest> requests = new ArrayList<>();
            for (int i = 0; i < 5; i++) requests.add(generate(docs[0], key()));
            return requests;
        }, Map.of(202, 30));
        measure("different-documents-x5", 6, () -> {
            List<HttpRequest> requests = new ArrayList<>();
            for (int i = 0; i < 5; i++) requests.add(generate(docs[i], key()));
            return requests;
        }, Map.of(202, 30));
        measure("w1-x4-plus-onboarding", 6, () -> {
            String version = jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'",
                    String.class);
            List<HttpRequest> requests = new ArrayList<>();
            for (int i = 0; i < 4; i++) requests.add(generate(docs[i], key()));
            requests.add(post("/api/onboarding/choice-items/DIRECTION/generations", key(), version));
            return requests;
        }, Map.of(202, 30));
        measure("overload-x8", 4, () -> {
            List<HttpRequest> requests = new ArrayList<>();
            for (int i = 0; i < 8; i++) requests.add(generate(docs[i], key()));
            return requests;
        }, Map.of(202, 20, 429, 12));
    }

    /**
     * W2-3-7A-R1-3-G (one JVM; the two-JVM scenarios are in {@code AiJobMultiJvmExecutionMysqlTest}). Since R1-2 the
     * executor's claim also takes the gate. Scenarios, each 6 rounds of 5 EP-WR-05 acceptances on five documents sent
     * together: (1) no claim at all (baseline of this run); (2) two claims of other PENDING jobs started with the
     * acceptances while slots are free; (3) both slots held by RUNNING jobs and two dispatch loops (50 ms) claiming a
     * PENDING job, always refused; (4) the claim and one acceptance next to an uncommitted product INSERT (FK shared
     * lock on the creator_profile row; AUTH-1-2A: not the gate, so neither waits). The claimed jobs are BRAND_LAYER rows
     * run by a test
     * target (no provider; blocking where slots must stay held). Measurement only, no new pass/fail bound: outcomes,
     * limits, no 500 and no 1205/1213 are asserted.
     */
    @Test @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void acceptanceLatencyWithExecutionClaimsIsRecorded(
            org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        long[] docs = new long[5];
        for (int i = 0; i < docs.length; i++) docs[i] = document("r13g-doc-" + i);
        for (int i = 0; i < 3; i++) {   // warm-up, not recorded
            timed(List.of(generate(docs[0], key())));
            retire();
        }
        var claims = new ClaimTiming();
        var target = new HeldTarget();
        AiJobExecution executor = new AiJobExecution(jobs, new AiJobTargets(List.of(target)),
                claims.template(transactionManager), ai, clock);
        java.util.function.Supplier<List<HttpRequest>> five = () -> {
            List<HttpRequest> requests = new ArrayList<>();
            for (long doc : docs) requests.add(generate(doc, key()));
            return requests;
        };
        List<String> lines = new ArrayList<>();

        // (1) no claims
        lines.add(scenario("r13-no-claims", claims, List::of, five, true));
        // (2) two claims with free slots, started with the acceptances
        lines.add(scenario("r13-accept-and-claim-free-slots", claims, () -> {
            long first = brandJob();
            long second = brandJob();
            return List.of(() -> claims.timedRun(executor, first), () -> claims.timedRun(executor, second));
        }, five, true));
        // (3) slots full: two RUNNING held, two dispatch loops claiming one PENDING job (refused each time)
        long held1 = brandJob();
        long held2 = brandJob();
        target.hold(held1);
        target.hold(held2);
        var holders = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            holders.submit(() -> executor.run(held1));
            holders.submit(() -> executor.run(held2));
            target.awaitStarted(held1);
            target.awaitStarted(held2);
            long waiting = brandJob();
            var looping = new java.util.concurrent.atomic.AtomicBoolean(true);
            claims.reset();
            for (int loop = 0; loop < 2; loop++) {
                holders.submit(() -> {
                    while (looping.get()) {
                        claims.timedRun(executor, waiting);
                        try {
                            TimeUnit.MILLISECONDS.sleep(50);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                });
            }
            lines.add(scenario("r13-accept-slots-full-two-dispatch-loops", claims, List::of, five, false));
            looping.set(false);
            TimeUnit.MILLISECONDS.sleep(150);
            assertThat(jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, waiting))
                    .isEqualTo("PENDING");
            assertThat(claims.started.get()).isZero();
            target.free(held1);
            target.free(held2);
            awaitStatus(held1, "SUCCEEDED");
            awaitStatus(held2, "SUCCEEDED");
            assertThat(executor.run(waiting)).isTrue();
        } finally {
            target.releaseAll();
            holders.shutdownNow();
            assertThat(holders.awaitTermination(WAIT, TimeUnit.SECONDS)).isTrue();
        }
        // (4) the claim and one acceptance next to an uncommitted product INSERT (FK shared lock on the profile row only)
        claims.reset();
        GATE_MICROS.clear();
        ACCEPT_MICROS.clear();
        CLAIM_GATE_MICROS.clear();
        List<Long> fkClaim = new ArrayList<>();
        List<Long> fkAccept = new ArrayList<>();
        var tx = new TransactionTemplate(transactionManager);
        for (int round = 0; round < 6; round++) {
            long job = brandJob();
            var inserted = new CountDownLatch(1);
            var commit = new CountDownLatch(1);
            String mark = ("r13g-fk-" + round + "-" + System.nanoTime()).substring(0, 20);
            CompletableFuture<Void> writer = CompletableFuture.runAsync(() -> tx.executeWithoutResult(status -> {
                jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                        + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 1000, ?, REPEAT('a', 64), "
                        + "?, ?)", mark, TS, TS);
                inserted.countDown();
                try {
                    commit.await(WAIT, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }), pool);
            assertThat(inserted.await(WAIT, TimeUnit.SECONDS)).isTrue();
            long began = System.nanoTime();
            CompletableFuture<Long> claim = CompletableFuture.supplyAsync(() -> {
                assertThat(claims.timedRun(executor, job)).isTrue();
                return (System.nanoTime() - began) / 1_000;
            }, pool);
            long doc = docs[round % docs.length];
            CompletableFuture<long[]> accept = CompletableFuture.supplyAsync(() -> {
                try {
                    return timed(List.of(generate(doc, key()))).getFirst();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }, pool);
            fkClaim.add(claim.get(WAIT, TimeUnit.SECONDS));
            long[] accepted = accept.get(WAIT, TimeUnit.SECONDS);
            assertThat(writer.isDone()).as("neither waited for the uncommitted product INSERT").isFalse();
            commit.countDown();
            writer.get(WAIT, TimeUnit.SECONDS);
            assertThat(accepted[0]).isEqualTo(202);
            fkAccept.add(accepted[1]);
            retire();
        }
        lines.add("LATENCY auth12a-claim-and-accept-beside-uncommitted-fk-share-lock claimRun{"
                + summary(fkClaim) + "} client{" + summary(fkAccept) + "} acceptGate{" + summary(new ArrayList<>(GATE_MICROS))
                + "} claimGate{" + summary(new ArrayList<>(CLAIM_GATE_MICROS)) + "} claim{" + claims.summary() + "}");
        lines.forEach(System.out::println);
        assertThat(output.getAll()).doesNotContain("ErrorCode: 1205").doesNotContain("ErrorCode: 1213")
                .doesNotContain("Deadlock found");
    }

    @FunctionalInterface interface Claims {
        List<Runnable> claims() throws Exception;
    }

    /** 6 rounds: the round's claims and acceptances start together; prints client, gate and claim statistics. */
    private String scenario(String name, ClaimTiming claims, Claims setup,
                            java.util.function.Supplier<List<HttpRequest>> requests, boolean resetClaims) throws Exception {
        GATE_MICROS.clear();
        ACCEPT_MICROS.clear();
        CLAIM_GATE_MICROS.clear();
        if (resetClaims) claims.reset();
        List<Long> client = new ArrayList<>();
        Map<Integer, Integer> outcomes = new TreeMap<>();
        for (int round = 0; round < 6; round++) {
            List<Runnable> roundClaims = setup.claims();
            CountDownLatch start = new CountDownLatch(1);
            List<CompletableFuture<?>> started = new ArrayList<>();
            for (Runnable claim : roundClaims) {
                started.add(CompletableFuture.runAsync(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    claim.run();
                }, pool));
            }
            List<HttpRequest> round5 = requests.get();
            CompletableFuture<List<long[]>> accepted = CompletableFuture.supplyAsync(() -> {
                try {
                    start.await();
                    return timed(round5);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }, pool);
            start.countDown();
            for (var claim : started) claim.get(WAIT, TimeUnit.SECONDS);
            for (long[] t : accepted.get(WAIT, TimeUnit.SECONDS)) {
                outcomes.merge((int) t[0], 1, Integer::sum);
                client.add(t[1]);
            }
            assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND")).isLessThanOrEqualTo(5);
            assertThat(count("ai_job WHERE status IN ('PENDING', 'RUNNING')")).isLessThanOrEqualTo(10);
            assertThat(count("ai_job WHERE status = 'RUNNING'")).isLessThanOrEqualTo(2);
            retireAccepted();
        }
        assertThat(outcomes).as(name).isEqualTo(new TreeMap<>(Map.of(202, 30)));
        return "LATENCY " + name + " client{" + summary(client) + "} acceptGate{" + summary(new ArrayList<>(GATE_MICROS))
                + "} acceptTx{" + summary(new ArrayList<>(ACCEPT_MICROS)) + "} claimGate{"
                + summary(new ArrayList<>(CLAIM_GATE_MICROS)) + "} claim{" + claims.summary() + "} outcomes=" + outcomes;
    }

    /** {@link #retire} for the W1 jobs only: the BRAND_LAYER test rows (held or waiting) are left to the scenario. */
    private void retireAccepted() throws Exception {
        for (Long id : jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE purpose = 'PRODUCT_DESCRIPTION' "
                + "AND status IN ('PENDING', 'RUNNING')", Long.class)) {
            HttpResponse<String> cancelled = session.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port
                    + "/api/ai-jobs/" + id + "/cancellation")).timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.noBody()).build());
            assertThat(cancelled.statusCode()).isEqualTo(200);
        }
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR WHERE purpose = 'PRODUCT_DESCRIPTION'");
    }

    /** A BRAND_LAYER PENDING job without product, created 2 minutes ago (outside the 60 s acceptance window). */
    private long brandJob() {
        return new TransactionTemplate(transactionManager).execute(status -> jobs.save(AiJob.accept(1L, AiJobPurpose.BRAND_LAYER,
                null, key(), "a".repeat(64), "{}", 1, "latency-test-v1", "mock", "mock-model",
                clock.instant().minusSeconds(120))).getAiJobId());
    }

    private void awaitStatus(long id, String status) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (!status.equals(jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, id))
                && System.nanoTime() < deadline) TimeUnit.MILLISECONDS.sleep(10);
        assertThat(jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, id)).isEqualTo(status);
    }

    /** Claim statistics: the first transaction of a run (the claim) and how the run ended. */
    static final class ClaimTiming {
        final ConcurrentLinkedQueue<Long> claimMicros = new ConcurrentLinkedQueue<>();
        final java.util.concurrent.atomic.AtomicInteger started = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger refused = new java.util.concurrent.atomic.AtomicInteger();
        final ThreadLocal<boolean[]> first = new ThreadLocal<>();

        void reset() {
            claimMicros.clear();
            started.set(0);
            refused.set(0);
        }

        TransactionTemplate template(PlatformTransactionManager manager) {
            return new TransactionTemplate(manager) {
                @Override public <T> T execute(TransactionCallback<T> action) {
                    boolean[] state = first.get();
                    if (state == null || state[0]) return super.execute(action);
                    state[0] = true;
                    long began = System.nanoTime();
                    try {
                        return super.execute(action);
                    } finally {
                        claimMicros.add((System.nanoTime() - began) / 1_000);
                    }
                }
            };
        }

        boolean timedRun(AiJobExecution executor, long id) {
            first.set(new boolean[] {false});
            try {
                boolean ran = executor.run(id);
                (ran ? started : refused).incrementAndGet();
                return ran;
            } finally {
                first.remove();
            }
        }

        String summary() {
            return "started=" + started + " notStarted=" + refused + " claimTx{"
                    + AiJobAcceptanceLatencyMysqlTest.summary(new ArrayList<>(claimMicros)) + "}";
        }
    }

    /** BRAND_LAYER test target: returns at once unless held; no provider, no business rows. */
    static final class HeldTarget implements AiJobTarget<String> {
        final Map<Long, CountDownLatch> holds = new java.util.concurrent.ConcurrentHashMap<>();
        final Map<Long, CountDownLatch> started = new java.util.concurrent.ConcurrentHashMap<>();

        void hold(long id) { holds.put(id, new CountDownLatch(1)); }
        void free(long id) { holds.get(id).countDown(); }
        void releaseAll() { holds.values().forEach(CountDownLatch::countDown); }
        void awaitStarted(long id) throws InterruptedException {
            assertThat(started.computeIfAbsent(id, k -> new CountDownLatch(1)).await(WAIT, TimeUnit.SECONDS)).isTrue();
        }

        @Override public boolean supports(AiJobPurpose purpose) { return purpose == AiJobPurpose.BRAND_LAYER; }
        @Override public String execute(AiJob job) {
            started.computeIfAbsent(job.getAiJobId(), k -> new CountDownLatch(1)).countDown();
            CountDownLatch hold = holds.get(job.getAiJobId());
            try {
                if (hold != null && !hold.await(WAIT, TimeUnit.SECONDS)) throw new IllegalStateException("not released");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            return "ok";
        }
        @Override public AiJobApplyOutcome apply(AiJob job, String result, java.time.Instant now) {
            return AiJobApplyOutcome.applied(AiJobResultResponse.choiceCandidates(job.getAiJobId(), 1));
        }
        @Override public void release(AiJob job, java.time.Instant now) {}
        @Override public AiJobResultResponse resultOf(AiJob job) { return null; }
        @Override public boolean sourceChanged(AiJob job) { return false; }
    }


    // ---- measurement -------------------------------------------------------------------------------------------

    @FunctionalInterface interface Round {
        List<HttpRequest> requests() throws Exception;
    }

    private void measure(String name, int rounds, Round round, Map<Integer, Integer> expected) throws Exception {
        GATE_MICROS.clear();
        ACCEPT_MICROS.clear();
        List<Long> client = new ArrayList<>();
        Map<Integer, Integer> outcomes = new TreeMap<>();
        for (int r = 0; r < rounds; r++) {
            for (long[] t : timed(round.requests())) {
                outcomes.merge((int) t[0], 1, Integer::sum);
                client.add(t[1]);
            }
            assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND")).as(name).isLessThanOrEqualTo(5);
            assertThat(count("ai_job WHERE status IN ('PENDING', 'RUNNING')")).as(name).isLessThanOrEqualTo(10);
            retire();
        }
        assertThat(outcomes).as(name).isEqualTo(new TreeMap<>(expected));
        List<Long> gate = new ArrayList<>(GATE_MICROS);
        List<Long> accept = new ArrayList<>(ACCEPT_MICROS);
        assertThat(gate).as(name + ": every request took the gate once").hasSize(client.size());
        assertThat(gate).as(name + ": gate waits stay far below the lock wait timeout").allMatch(us -> us < 10_000_000L);
        System.out.println("LATENCY " + name + " client{" + summary(client) + "} gate{" + summary(gate) + "} transaction{"
                + summary(accept) + "} outcomes=" + outcomes);
    }

    /** Sends the requests together; per request {status, client latency µs}. No 500. */
    private List<long[]> timed(List<HttpRequest> requests) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<long[]>> responses = new ArrayList<>();
        for (HttpRequest request : requests) {
            responses.add(CompletableFuture.supplyAsync(() -> {
                try {
                    if (!start.await(WAIT, TimeUnit.SECONDS)) throw new IllegalStateException("start timed out");
                    long began = System.nanoTime();
                    HttpResponse<String> response = session.send(request);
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

    static String summary(List<Long> micros) {
        List<Long> sorted = new ArrayList<>(micros);
        sorted.sort(null);
        if (sorted.isEmpty()) return "n=0";
        IntFunction<String> ms = i -> String.format(java.util.Locale.ROOT, "%.1f", sorted.get(i) / 1000.0);
        int n = sorted.size();
        return "n=" + n + " min=" + ms.apply(0) + "ms median=" + ms.apply(n / 2) + "ms p95="
                + ms.apply(Math.min(n - 1, (int) Math.ceil(n * 0.95) - 1)) + "ms max=" + ms.apply(n - 1) + "ms";
    }

    // ---- rows and requests -------------------------------------------------------------------------------------

    /** Ends every unfinished job (D-AI-02 for real ones, so the DIRECTION pointer is released) and empties the window. */
    private void retire() throws Exception {
        for (Long id : jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status IN ('PENDING', 'RUNNING')", Long.class)) {
            HttpResponse<String> cancelled = session.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port
                    + "/api/ai-jobs/" + id + "/cancellation")).timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.noBody()).build());
            assertThat(cancelled.statusCode()).isEqualTo(200);
        }
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR");
    }

    private long document(String key) throws Exception {
        String productKey = (key + "-product-0000000000").substring(0, 24);
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 1000, ?, REPEAT('a', 64), ?, ?)",
                productKey, TS, TS);
        long product = jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, productKey);
        String workKey = (key + "-work-00000000000000").substring(0, 24);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, context, concept, step, "
                + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (1, 'DETAIL_PAGE', "
                + "'유기 그릇 상세페이지', ?, '손으로 두드린 결', '사용 장면 중심', 3, ?, REPEAT('b', 64), ?, ?)",
                product, workKey, TS, TS);
        long work = jdbc.queryForObject("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = ?",
                Long.class, workKey);
        HttpResponse<String> prepared = session.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port
                + "/api/work-projects/" + work + "/document")).timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.noBody()).build());
        assertThat(prepared.statusCode()).isEqualTo(201);
        return Long.parseLong(mapper.readTree(prepared.body()).get("data").get("document").get("contentDocumentId").asString());
    }

    private HttpRequest generate(long doc, String key) {
        return post("/api/documents/" + doc + "/generations", key, "0");
    }

    private HttpRequest post(String path, String key, String version) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString("{\"expectedVersion\":\"" + version + "\"}")).build();
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    private String key() {
        return "lat-key-" + System.nanoTime() + "-" + (++keys);
    }

    /** True when the gate statement runs inside {@code AiJobExecution} (the claim), not inside an acceptance. */
    static boolean calledByClaim() {
        return StackWalker.getInstance().walk(frames -> frames.anyMatch(frame ->
                frame.getClassName().startsWith(AiJobExecution.class.getName())));
    }

    /** Test-only timing wrappers: the gate statement and the acceptance transaction. Behaviour is delegated unchanged. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Timing {
        @Bean static BeanPostProcessor acceptanceTiming() {
            return new BeanPostProcessor() {
                @Override public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof AiJobRepository) {
                        return Proxy.newProxyInstance(bean.getClass().getClassLoader(),
                                ClassUtils.getAllInterfacesForClass(bean.getClass()), (proxy, method, args) -> {
                                    long began = System.nanoTime();
                                    try {
                                        return method.invoke(bean, args);
                                    } catch (InvocationTargetException e) {
                                        throw e.getCause();
                                    } finally {
                                        if (method.getName().equals("lockAcceptanceGate")) {
                                            (calledByClaim() ? CLAIM_GATE_MICROS : GATE_MICROS)
                                                    .add((System.nanoTime() - began) / 1_000);
                                        }
                                    }
                                });
                    }
                    if (bean instanceof AiJobAcceptance) {
                        ProxyFactory factory = new ProxyFactory(bean);
                        factory.setProxyTargetClass(true);
                        factory.addAdvice((MethodInterceptor) invocation -> {
                            long began = System.nanoTime();
                            try {
                                return invocation.proceed();
                            } finally {
                                if (invocation.getMethod().getName().equals("accept")) {
                                    ACCEPT_MICROS.add((System.nanoTime() - began) / 1_000);
                                }
                            }
                        });
                        return factory.getProxy();
                    }
                    return bean;
                }
            };
        }
    }

    /** 시작 초기화의 프로필 1에 계정을 붙이고 실제 인증 API로 로그인한다(AUTH-1-2B). */
    private AuthHttpSession loginAsProfileOne() {
        try {
            return AuthHttpSession.login(port, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("p1")),
                    TestAccounts.PASSWORD);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
