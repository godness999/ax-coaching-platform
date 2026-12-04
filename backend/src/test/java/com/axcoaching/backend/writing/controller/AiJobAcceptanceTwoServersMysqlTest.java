package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiJobWorker;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.ChildStartDiagnostics;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedMysqlServerConfiguration;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.InetSocketAddress;
import java.net.URI;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W1-3-6A: two server processes on one database. Server A is this test's embedded Tomcat; server B is a second JVM
 * started from the application's main classes and dependencies only (test classes are left off its classpath) with
 * {@code BackendApplication}, pointed at the same isolated {@code ax_coaching_isolated_test} schema and account through
 * environment variables and the isolated properties only. 자식 JVM도 mock·워커 비활성으로 실행하고
 * V9 Flyway 대상을 공유 격리 스키마로 고정한다. No JVM-local lock can serialize the two processes:
 * only the database gate can. Observations of these runs, not a proof for every schedule.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class AiJobAcceptanceTwoServersMysqlTest {
    private static final String TS = "2026-11-26 00:00:00.000000";
    private static final long WAIT = 30;
    private static ChildServer second;

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;
    @Autowired AiJobExecution execution;
    @Autowired AiJobRepository jobs;
    @Autowired AiProperties ai;
    @Autowired ProductDescriptionService descriptions;

    /*
     * AUTH-1-2B: 프로필 1에 붙인 시험 계정 하나로, 서버(JVM)마다 실제 로그인한 세션을 따로 쓴다. 세션은 서버 메모리에 있어
     * JVM 사이에 공유되지 않으므로 요청 포트로 그 서버의 세션을 고른다(처음 쓰는 서버에서 로그인).
     */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private String loginId;
    private final Map<Integer, AuthHttpSession> sessions = new java.util.concurrent.ConcurrentHashMap<>();
    private ExecutorService pool;
    private int keys;

    /** 두 번째 JVM에도 격리 URL 검사를 적용하고 테스트 설정만 전달한다. */
    @BeforeAll static void startSecondServer() throws Exception {
        second = startChild("--ai.worker-enabled=false");
    }

    /** W1에서 사용하는 자식 JVM 시작 경로에서 워커 옵션만 테스트별로 전달한다. */
    private static ChildServer startChild(String... workerSettings) throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        String schema = IsolatedMysqlInitializer.validateTarget(url, user, password);

        // Gradle hands the worker its entries with doubled backslashes on Windows: normalize to single slashes
        List<String> classpath = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .map(entry -> entry.replace('\\', '/').replaceAll("/+", "/"))
                .filter(entry -> !isTestOutput(entry)).toList();
        assertThat(classpath).as("the application's main classes must be on the test classpath")
                .anyMatch(entry -> entry.endsWith("classes/java/main"));

        Path home = Files.createTempDirectory(Path.of("build", "tmp").toAbsolutePath(), "second-server-");
        Path work = Files.createDirectory(home.resolve("work"));
        String isolatedConfig = IsolatedMysqlServerConfiguration.copyTo(home);
        Path argfile = home.resolve("classpath.args");
        Files.writeString(argfile, "-cp \"" + String.join(File.pathSeparator, classpath) + "\"\n", StandardCharsets.UTF_8);
        int childPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            childPort = socket.getLocalPort();
        }
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "@" + argfile, "com.axcoaching.backend.BackendApplication",
                "--server.address=127.0.0.1", "--server.port=" + childPort,
                "--ai.provider=mock", "--ai.max-running=2", "--ai.max-unfinished=10",
                "--ai.rate-limit=5", "--ai.rate-window=60s",
                isolatedConfig, "--spring.main.banner-mode=off"));
        command.addAll(List.of(workerSettings));
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(work.toFile())
                .redirectErrorStream(true)
                .redirectOutput(home.resolve("server-b.log").toFile());
        IsolatedMysqlServerConfiguration.configureEnvironment(builder, schema, url, user, password);
        Path log = home.resolve("server-b.log");
        Duration limit = Duration.ofSeconds(120);   // R3: 35 s → 120 s; a ceiling only (returns on the first 200, fails at once on exit)
        long begin = System.nanoTime();
        ChildServer child = new ChildServer(builder.start(), childPort, home);
        String lastProbe = "no probe finished yet";
        try (HttpClient client = HttpClient.newHttpClient()) {
            long deadline = begin + limit.toNanos();
            while (System.nanoTime() < deadline) {
                if (!child.process().isAlive()) {
                    throw ChildStartDiagnostics.capture("second-server", child.process(), childPort, log, limit,
                            (System.nanoTime() - begin) / 1_000_000, "child exited with code " + child.process().exitValue(), lastProbe);
                }
                try {
                    HttpResponse<String> health = client.send(HttpRequest.newBuilder(
                            // 인증 체인이 /actuator/health를 401로 막으므로 공개 CSRF 조회로 준비를 본다(인증 세션으로 쓰지 않음).
                            URI.create("http://127.0.0.1:" + childPort + "/api/auth/csrf")).timeout(Duration.ofSeconds(2)).build(),
                            HttpResponse.BodyHandlers.ofString());
                    lastProbe = "HTTP " + health.statusCode();
                    if (health.statusCode() == 200) {
                        ChildStartDiagnostics.started("second-server", child.process(), childPort, log,
                                (System.nanoTime() - begin) / 1_000_000, limit);
                        return child;
                    }
                } catch (IOException notYet) {
                    lastProbe = notYet.getClass().getSimpleName() + ": " + notYet.getMessage();   // 아직 리스너가 열리지 않았다.
                }
                TimeUnit.MILLISECONDS.sleep(100);
            }
            throw ChildStartDiagnostics.capture("second-server", child.process(), childPort, log, limit,
                    (System.nanoTime() - begin) / 1_000_000, "readiness timeout, process still alive", lastProbe);
        } catch (Exception | AssertionError failure) {
            child.stop();
            throw failure;
        }
    }

    /** 이 테스트가 시작한 자식 프로세스와 전용 임시 디렉터리만 정리한다. */
    @AfterAll static void stopSecondServer() throws Exception {
        if (second != null) second.stop();
    }

    /** 부모 테스트가 직접 시작한 JVM의 PID·포트와 작업 디렉터리다. */
    private record ChildServer(Process process, int port, Path home) {
        /** 정상 종료를 먼저 요청하고 시간 안에 끝나지 않은 이 프로세스만 강제 종료한다. */
        void stop() throws Exception {
            process.destroy();
            if (!process.waitFor(20, TimeUnit.SECONDS)) process.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            assertThat(process.isAlive()).isFalse();
            System.out.printf("W2-3-7A child JVM stopped pid=%d%n", process.pid());
            Path expected = Path.of("build", "tmp").toRealPath();
            Path target = home.toRealPath();
            assertThat(target.getParent()).isEqualTo(expected);
            for (int attempt = 0; attempt < 20 && Files.exists(target); attempt++) {
                try (var files = Files.walk(target)) {
                    files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(path -> path.toFile().delete());
                }
                if (Files.exists(target)) TimeUnit.MILLISECONDS.sleep(250);
            }
            assertThat(Files.exists(target)).isFalse();
        }
    }

    /** 기존 W1 접수 회귀가 사용하는 워커 비활성 서버 포트다. */
    private static int secondPort() {
        return second.port();
    }

    private static boolean isTestOutput(String entry) {
        String e = entry;   // already normalized to single forward slashes
        return e.endsWith("classes/java/test") || e.endsWith("resources/test") || e.contains("/build/classes/java/test/")
                || e.contains("gradle-worker");
    }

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

    @Test void serverBIsASeparateProcessOnTheIsolatedSchemaWithTheMockProvider() throws Exception {
        assertThat(second.process().pid()).isNotEqualTo(ProcessHandle.current().pid());
        assertThat(secondPort()).isNotEqualTo(port);
        assertThat(ai.getProvider()).isEqualTo("mock");
        assertThat(ai.isWorkerEnabled()).isFalse();
        assertThat(ai.getMaxRunning()).isEqualTo(2);
        assertThat(ai.getMaxUnfinished()).isEqualTo(10);
        assertThat(ai.getRateLimit()).isEqualTo(5);
        assertThat(ai.getRateWindow()).isEqualTo(Duration.ofSeconds(60));
        System.out.printf("W2-3-7A JVM A pid=%d port=%d, JVM B pid=%d port=%d; schema=%s; mock, workers off, 2/10/5 per 60s%n",
                ProcessHandle.current().pid(), port, second.process().pid(), secondPort(), IsolatedMysqlInitializer.schema());
        // B sees what A writes: same database
        jdbc.update("UPDATE creator_profile SET workshop_name = '두 서버 공방' WHERE creator_profile_id = 1");
        HttpResponse<String> profile = send(request(secondPort(), "GET", "/api/creator-profile", null));
        assertThat(mapper.readTree(profile.body()).get("data").get("workshopName").asString()).isEqualTo("두 서버 공방");
    }

    /** Both servers' acceptances wait at the same database gate held by a test transaction; one wins, one is 429. */
    @Test void bothServersWaitAtTheDatabaseGate() throws Exception {
        long a = document("two-gate-a");
        long b = document("two-gate-b");
        for (int i = 0; i < 4; i++) finishedJob();
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> holder = pool.submit(() -> tx.executeWithoutResult(status -> {
            jdbc.queryForList("SELECT gate_id FROM ai_job_acceptance_gate WHERE gate_id = 1 FOR UPDATE");
            held.countDown();
            await(release);
        }));
        assertThat(held.await(WAIT, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<HttpResponse<String>> fromA = async(generate(port, a, key()));
        CompletableFuture<HttpResponse<String>> fromB = async(generate(secondPort(), b, key()));
        awaitWaiting("from ai_job_acceptance_gate", "for update", 2);
        release.countDown();
        holder.get(WAIT, TimeUnit.SECONDS);
        List<Integer> statuses = new ArrayList<>(List.of(fromA.get(WAIT, TimeUnit.SECONDS).statusCode(),
                fromB.get(WAIT, TimeUnit.SECONDS).statusCode()));
        statuses.sort(null);
        assertThat(statuses).containsExactly(202, 429);
        assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND")).isEqualTo(5);
    }

    /** Requests started together on both servers (W1 on A and B, D-CH-02 on B): the window never exceeds 5. */
    @Test void concurrentAcceptancesOnTwoServersNeverExceedTheLimits() throws Exception {
        long[] docs = {document("two-rate-1"), document("two-rate-2"), document("two-rate-3"), document("two-rate-4")};
        for (int round = 0; round < 5; round++) {
            for (int i = 0; i < 3; i++) finishedJob();
            String version = jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'",
                    String.class);
            List<HttpRequest> requests = List.of(generate(port, docs[0], key()), generate(secondPort(), docs[1], key()),
                    generate(port, docs[2], key()), generate(secondPort(), docs[3], key()), direction(secondPort(), key(), version));
            List<Integer> statuses = together(requests);
            assertThat(statuses).as("round " + round).containsExactly(202, 202, 429, 429, 429);
            assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND")).isEqualTo(5);
            retire();
        }
    }

    /** One key sent to D-CH-02 on server B and to EP-WR-05 on server A at once: one job, one 409, never 500. */
    @Test void sameKeyOnTwoServersAndTwoEndpointsMakesOneJob() throws Exception {
        long doc = document("two-key-1");
        for (int round = 0; round < 5; round++) {
            String key = key();
            String version = jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'",
                    String.class);
            List<Integer> statuses = together(List.of(generate(port, doc, key), direction(secondPort(), key, version)));
            assertThat(statuses).as("round " + round).containsExactly(202, 409);
            assertThat(count("ai_job WHERE idempotency_key = '" + key + "'")).isOne();
            retire();
        }
    }

    /**
     * W1-3-6B: the unfinished limit (PENDING/RUNNING ≤ 10) across processes. Seven old PENDING jobs leave three places;
     * five acceptances started together on both servers (W1 on A and B, D-CH-02 on B) get exactly three 202 and two
     * 503 AI_QUEUE_FULL, and the profile row (version, {@code updated_at}) is left as it was (AUTH-1-2A: the gate is the
     * dedicated {@code ai_job_acceptance_gate} row, not the profile row).
     */
    @Test void unfinishedLimitHoldsAcrossTwoServers() throws Exception {
        long[] docs = {document("two-queue-1"), document("two-queue-2"), document("two-queue-3"), document("two-queue-4")};
        Map<String, Object> profile = jdbc.queryForMap("SELECT version, updated_at FROM creator_profile WHERE creator_profile_id = 1");
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < 7; i++) {
                jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, "
                        + "prompt_version, provider, model_name, status, created_at, updated_at) VALUES (1, 'BRAND_LAYER', ?, "
                        + "REPEAT('e', 64), '{}', "
                        + "'depth-template-v1', 'mock', 'depth-template-v1', 'PENDING', UTC_TIMESTAMP(6) - INTERVAL 1 HOUR, "
                        + "UTC_TIMESTAMP(6))", key());
            }
            String version = jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'",
                    String.class);
            List<HttpRequest> requests = List.of(generate(port, docs[0], key()), generate(secondPort(), docs[1], key()),
                    generate(port, docs[2], key()), generate(secondPort(), docs[3], key()), direction(secondPort(), key(), version));
            List<Integer> statuses = together(requests);
            assertThat(statuses).as("round " + round).containsExactly(202, 202, 202, 503, 503);
            assertThat(count("ai_job WHERE status IN ('PENDING', 'RUNNING')")).isEqualTo(10);
            retire();
        }
        assertThat(jdbc.queryForMap("SELECT version, updated_at FROM creator_profile WHERE creator_profile_id = 1"))
                .as("acceptances never write the profile row").isEqualTo(profile);
    }

    /**
     * W1-3-6B measurement, not a performance guarantee: client-side latency of acceptances spread over both server
     * processes (W1 on A and B, D-CH-02 on B), five per round so every one is accepted, plus an overloaded round
     * (eight at once: five 202, three 429). Printed as one {@code LATENCY} line per scenario.
     */
    @Test void acceptanceLatencyAcrossTwoServersIsRecorded() throws Exception {
        long[] docs = {document("two-lat-1"), document("two-lat-2"), document("two-lat-3"), document("two-lat-4"),
                document("two-lat-5"), document("two-lat-6"), document("two-lat-7")};
        List<Long> accepted = new ArrayList<>();
        Map<Integer, Integer> outcomes = new java.util.TreeMap<>();
        for (int round = 0; round < 6; round++) {
            String version = jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'",
                    String.class);
            List<HttpRequest> requests = List.of(generate(port, docs[0], key()), generate(secondPort(), docs[1], key()),
                    generate(port, docs[2], key()), generate(secondPort(), docs[3], key()), direction(secondPort(), key(), version));
            for (long[] timed : timedTogether(requests)) {
                outcomes.merge((int) timed[0], 1, Integer::sum);
                if (round > 0) accepted.add(timed[1]);   // round 0 warms both servers up
            }
            retire();
        }
        assertThat(outcomes).containsEntry(202, 30).hasSize(1);
        List<Long> overloaded = new ArrayList<>();
        Map<Integer, Integer> overloadOutcomes = new java.util.TreeMap<>();
        for (int round = 0; round < 3; round++) {
            List<HttpRequest> requests = new ArrayList<>();
            for (int i = 0; i < 7; i++) requests.add(generate(i % 2 == 0 ? port : secondPort(), docs[i], key()));
            requests.add(generate(secondPort(), docs[0], key()));
            for (long[] timed : timedTogether(requests)) {
                overloadOutcomes.merge((int) timed[0], 1, Integer::sum);
                overloaded.add(timed[1]);
            }
            assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND")).isEqualTo(5);
            retire();
        }
        assertThat(overloadOutcomes).containsEntry(202, 15).containsEntry(429, 9).hasSize(2);
        System.out.println("LATENCY two-servers-cross " + summary(accepted) + " outcomes=" + outcomes);
        System.out.println("LATENCY two-servers-overload " + summary(overloaded) + " outcomes=" + overloadOutcomes);
    }

    /** 요청 두 개가 문서 X 잠금을 기다린 뒤 동일 작업으로 수렴한다. */
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void reviewSameRequestReplaysAcrossWaitingConnections(boolean crossJvm) throws Exception {
        ReviewText source = reviewText();
        var before = reviewBusinessRows();
        String key = key();
        var responses = contend(List.of(review(port, source, key), review(peer(crossJvm), source, key)),
                source, false);
        long job = assertAccepted(responses.getFirst(), replayed(responses.getFirst()));
        assertThat(assertAccepted(responses.getLast(), !replayed(responses.getFirst()))).isEqualTo(job);
        assertThat(count("ai_job")).isOne();
        assertThat(count("content_review")).isZero();
        assertThat(execution.run(job)).isTrue();
        assertThat(execution.run(job)).isFalse();
        assertThat(count("content_review")).isOne();
        assertThat(reviewBusinessRows()).isEqualTo(before);
    }

    /** 정상 접수 뒤 version·원문·문서 ID가 다른 동시 요청을 키 충돌로 처리한다. */
    @ParameterizedTest @ValueSource(strings = {"version", "revision", "document"})
    void reviewChangedRequestConflictsAfterFirstValidAcceptance(String changed) throws Exception {
        ReviewText source = reviewText();
        ReviewText other = switch (changed) {
            case "version" -> new ReviewText(source.doc(), source.version() - 1, source.revision());
            case "revision" -> new ReviewText(source.doc(), source.version(), new ReviewMysqlFixtures(jdbc)
                    .revision(source.doc(), 2, "MANUAL_EDIT"));
            case "document" -> reviewText();
            default -> throw new AssertionError(changed);
        };
        var before = reviewBusinessRows();
        String key = key();
        var responses = contend(List.of(review(port, source, key), review(secondPort(), other, key)),
                changed.equals("document") ? null : source, true);
        assertAccepted(responses.getFirst(), false);
        assertError(responses.getLast(), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(count("ai_job")).isOne();
        assertThat(count("content_review")).isZero();
        assertThat(count("content_review_suggestion")).isZero();
        assertThat(reviewBusinessRows()).isEqualTo(before);
    }

    /** 같은 원문에 서로 다른 키를 사용하면 작업 두 개를 접수한다. */
    @Test void reviewDifferentKeysDoNotDeduplicateTheSource() throws Exception {
        ReviewText source = reviewText();
        var before = reviewBusinessRows();
        var responses = contend(List.of(review(port, source, key()), review(port, source, key())), source, false);
        assertThat(assertAccepted(responses.getFirst(), false)).isNotEqualTo(assertAccepted(responses.getLast(), false));
        assertThat(count("ai_job")).isEqualTo(2);
        assertThat(reviewBusinessRows()).isEqualTo(before);
    }

    /** 두 문서 및 세 목적의 경로가 게이트와 영구 키 공간을 공유한다. */
    @ParameterizedTest @ValueSource(strings = {"review", "writing", "onboarding"})
    void reviewSharesKeysAcrossPurposesAndDocuments(String purpose) throws Exception {
        ReviewText source = reviewText();
        String key = key();
        long writing = "writing".equals(purpose) ? document("cross-review-w1") : 0;
        ReviewText other = "review".equals(purpose) ? reviewText() : null;
        HttpRequest challenger = switch (purpose) {
            case "review" -> review(port, other, key);
            case "writing" -> generate(secondPort(), writing, key);
            case "onboarding" -> direction(secondPort(), key, directionVersion());
            default -> throw new AssertionError(purpose);
        };
        var before = reviewBusinessRows();
        var responses = contend(List.of(review(port, source, key), challenger), null, true);
        long job = assertAccepted(responses.getFirst(), false);
        assertError(responses.getLast(), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(count("ai_job")).isOne();
        assertThat(reviewBusinessRows()).isEqualTo(before);
        assertThat(send(request(port, "POST", "/api/ai-jobs/" + job + "/cancellation", null)).statusCode()).isEqualTo(200);
        assertError(send(challenger), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(count("ai_job WHERE status = 'CANCELLED'")).isOne();
        assertThat(count("content_review")).isZero();
    }

    /** 서로 다른 목적에서 새 키를 쓰면 실제 게이트 대기 뒤 세 작업을 모두 접수한다. */
    @Test void reviewAllowsNewKeysAcrossAllPurposes() throws Exception {
        ReviewText source = reviewText();
        long writing = document("fresh-review-w1");
        var responses = contend(List.of(review(port, source, key()), generate(secondPort(), writing, key()),
                direction(port, key(), directionVersion())), null, false);
        for (var response : responses) assertAccepted(response, false);
        assertThat(jdbc.queryForList("SELECT purpose FROM ai_job", String.class))
                .containsExactlyInAnyOrder("CONTENT_REVIEW", "PRODUCT_DESCRIPTION", "ONBOARDING_DIRECTION");
        assertThat(count("content_review")).isZero();
    }

    /** 미완료 또는 빈도 한 자리와 재생을 단일 JVM 및 두 JVM에서 같은 조건으로 확인한다. */
    @ParameterizedTest @ValueSource(strings = {"local-queue", "local-rate", "cross-queue", "cross-rate"})
    void reviewSharesLastSlotsAcrossAllPurposes(String scenario) throws Exception {
        boolean queue = scenario.endsWith("queue");
        int peer = peer(scenario.startsWith("cross"));
        ReviewText source = reviewText();
        long writing = document("limit-review-w1");
        var replay = review(port, source, key());
        long replayId = assertAccepted(send(replay), false);
        // 9개의 오래된 행 또는 4개의 최근 종료 행으로 경쟁하지 않는 쪽 한도에 여유를 둔다.
        if (queue) {
            jdbc.update("UPDATE ai_job SET created_at = UTC_TIMESTAMP(6) - INTERVAL 1 HOUR WHERE ai_job_id = ?", replayId);
            for (int i = 0; i < 8; i++) {
                jdbc.update("""
                        INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot,
                            prompt_version, provider, model_name, status, created_at, updated_at)
                        VALUES (1, 'BRAND_LAYER', ?, REPEAT('e', 64), '{}', 'v1', 'mock', 'test', 'PENDING',
                            UTC_TIMESTAMP(6) - INTERVAL 1 HOUR, UTC_TIMESTAMP(6))
                        """, key());
            }
        } else {
            assertThat(send(request(port, "POST", "/api/ai-jobs/" + replayId + "/cancellation", null)).statusCode())
                    .isEqualTo(200);
            for (int i = 0; i < 3; i++) finishedJob();
        }
        String countQuery = queue ? "ai_job WHERE status IN ('PENDING', 'RUNNING')"
                : "ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND";
        var requests = List.of(review(port, source, key()), generate(peer, writing, key()),
                direction(peer, key(), directionVersion()));
        var responses = contend(requests, null, false);
        int winner = -1;
        long winningJob = 0;
        for (int i = 0; i < responses.size(); i++) {
            var response = responses.get(i);
            if (response.statusCode() == 202) {
                assertThat(winner).isEqualTo(-1);
                winner = i;
                winningJob = assertAccepted(response, false);
            } else if (queue) {
                assertError(response, 503, "AI_QUEUE_FULL");
            } else {
                assertError(response, 429, "AI_RATE_LIMITED");
                String retry = body(response).at("/error/details/retryAfterSeconds").asString();
                assertThat(Long.parseLong(retry)).isBetween(1L, 60L);
                assertThat(response.headers().firstValue("Retry-After")).contains(retry);
            }
        }
        assertThat(winner).isNotNegative();
        assertThat(count(countQuery)).isEqualTo(queue ? 10 : 5);
        var before = jdbc.queryForList("SELECT * FROM ai_job ORDER BY ai_job_id");
        assertThat(assertAccepted(send(requests.get(winner)), true)).isEqualTo(winningJob);
        var reviewReplay = send(replay);
        assertThat(reviewReplay.statusCode()).isEqualTo(202);
        assertThat(body(reviewReplay).at("/data/aiJobId").asString()).isEqualTo("" + replayId);
        assertThat(body(reviewReplay).at("/data/status").asString()).isEqualTo(queue ? "PENDING" : "CANCELLED");
        assertThat(body(reviewReplay).at("/data/replayed").asBoolean()).isTrue();
        assertThat(body(reviewReplay).at("/meta/replayed").asBoolean()).isTrue();
        assertThat(jdbc.queryForList("SELECT * FROM ai_job ORDER BY ai_job_id")).isEqualTo(before);
        assertThat(count(countQuery)).isEqualTo(queue ? 10 : 5);
    }

    /** 공통 스케줄러가 실행 중 두 작업을 유지하는 동안 세 번째 목적의 작업을 대기시킨다. */
    @Test void sharedDispatcherRunsAtMostTwoPerWorker() throws Exception {
        exerciseWorkerLimit(false);
    }

    /**
     * W2-3-7A-R1-2 회귀: 두 JVM의 워커가 같은 스키마를 써도 전역 RUNNING은 2개를 넘지 않는다(W2-3-7A에서는 3개였다).
     * A가 W2·W1을 실행하는 동안 자식 JVM의 워커가 문답 작업을 실제로 예약하려고 게이트까지 오는 것을 확인하고,
     * 슬롯이 없어 PENDING으로 남는 것을 본 뒤, A의 디스패처를 멈추고 응답을 풀어 자식 JVM이 그 작업을 실행하게 한다.
     */
    @Test void twoWorkerProcessesNeverExceedTwoRunningJobsOnOneSchema() throws Exception {
        exerciseWorkerLimit(true);
    }

    /** W2·W1·문답의 실제 접수와 작업 선택을 사용하며 제공자 응답은 루프백 게이트로 제어한다. */
    private void exerciseWorkerLimit(boolean crossJvm) throws Exception {
        var received = new AtomicInteger();
        var inProgress = new AtomicInteger();
        var maxInProgress = new AtomicInteger();
        var maxRunning = new AtomicLong();
        var authorizations = new java.util.concurrent.ConcurrentLinkedQueue<String>();
        var respond = new CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var baze = ai.getBaze();
        String oldProvider = ai.getProvider();
        String oldUrl = baze.getBaseUrl();
        String oldKey = baze.getApiKey();
        String oldModel = baze.getModel();
        boolean oldStructured = baze.isStructuredOutput();
        Duration oldTimeout = baze.getRequestTimeout();
        var scheduler = Executors.newScheduledThreadPool(2);
        var gatewayThreads = Executors.newFixedThreadPool(3);
        var worker = new AiJobWorker(jobs, execution, ai);
        ChildServer activeChild = null;
        String address = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/gateway";
        String syntheticKey = "loopback-worker-limit-test-key";
        // 자식 JVM은 다른 합성 키를 써서 게이트웨이가 요청을 보낸 JVM을 구분한다(키는 작업에 저장되지 않는다).
        String childKey = "loopback-worker-limit-child-key";
        server.setExecutor(gatewayThreads);
        server.createContext("/v1/gateway/chat/completions/", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                authorizations.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
                received.incrementAndGet();
                maxInProgress.accumulateAndGet(inProgress.incrementAndGet(), Math::max);
                try {
                    if (respond.await(55, TimeUnit.SECONDS)) exchange.sendResponseHeaders(500, -1);
                } finally {
                    inProgress.decrementAndGet();
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        });
        // 보조 관측: 10ms마다 같은 스키마의 RUNNING 수 최대값을 기록한다(결정적 판정은 아래 게이트 확인이 한다).
        var sampling = scheduler.scheduleWithFixedDelay(() -> {
            Long running = jdbc.queryForObject("SELECT COUNT(*) FROM ai_job WHERE status = 'RUNNING'", Long.class);
            if (running != null) maxRunning.accumulateAndGet(running, Math::max);
        }, 0, 10, TimeUnit.MILLISECONDS);
        try {
            server.start();
            ai.setProvider("baze");
            baze.setBaseUrl(address);
            baze.setApiKey(syntheticKey);
            baze.setModel("isolated-loopback-model");
            baze.setStructuredOutput(true);
            baze.setRequestTimeout(Duration.ofSeconds(55));
            long review = assertAccepted(send(review(port, reviewText(), key())), false);
            long writing = assertAccepted(send(generate(port, document("worker-limit-w1"), key())), false);
            long onboarding = assertAccepted(send(direction(port, key(), directionVersion())), false);
            assertThat(count("ai_job WHERE status = 'PENDING'")).isEqualTo(3);

            var registrar = new ScheduledTaskRegistrar();
            worker.configureTasks(registrar);
            Runnable dispatch = registrar.getFixedDelayTaskList().getFirst().getRunnable();
            var ticks = new AtomicInteger();
            var polling = scheduler.scheduleWithFixedDelay(() -> {
                dispatch.run();
                ticks.incrementAndGet();
            }, 0, 50, TimeUnit.MILLISECONDS);

            awaitWorkerState(() -> received.get() == 2);
            int ticksWhenFull = ticks.get();
            awaitWorkerState(() -> ticks.get() >= ticksWhenFull + 2);
            assertThat(jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status = 'RUNNING'", Long.class))
                    .containsExactlyInAnyOrder(review, writing);
            assertThat(jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status = 'PENDING'", Long.class))
                    .containsExactly(onboarding);
            assertThat(received.get()).isEqualTo(2);
            if (crossJvm) {
                // A의 디스패처는 계속 돈다(로컬 풀이 차 있어 예약을 시도하지 않는다). 자식 JVM의 워커를 함께 켠다.
                activeChild = startChild("--ai.worker-enabled=true", "--ai.poll-interval=50ms",
                        "--ai.baze.base-url=" + address, "--ai.baze.api-key=" + childKey,
                        "--ai.baze.model=isolated-loopback-model", "--ai.baze.request-timeout=55s",
                        "--ai.baze.structured-output=true");
                System.out.printf("W2-3-7A-R1-2 worker JVM A pid=%d port=%d (dispatch 50ms, max-running %d), "
                                + "worker JVM child pid=%d port=%d (poll 50ms, max-running 2)%n",
                        ProcessHandle.current().pid(), port, ai.getMaxRunning(), activeChild.process().pid(),
                        activeChild.port());
                int ticksAtStart = ticks.get();
                awaitWorkerState(() -> ticks.get() >= ticksAtStart + 6);  // 약 300ms: 자식 JVM의 여러 폴링 주기
                assertThat(jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status = 'RUNNING'", Long.class))
                        .as("global RUNNING with two active workers (W2-3-7A: 3)").containsExactlyInAnyOrder(review, writing);
                for (int round = 1; round <= 2; round++) {
                    // 게이트를 잡고 있으면 자식 JVM의 예약이 문답 작업 행을 잠근 채 게이트에서 기다린다: 실제로 예약을 시도한다.
                    assertChildClaimWaitsAtTheGate();
                    // 게이트를 놓은 뒤 그 예약은 RUNNING 2개를 보고 아무것도 바꾸지 않는다.
                    int ticksAfter = ticks.get();
                    awaitWorkerState(() -> ticks.get() >= ticksAfter + 4);
                    assertThat(jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status = 'RUNNING'", Long.class))
                            .as("round " + round).containsExactlyInAnyOrder(review, writing);
                    assertThat(jdbc.queryForMap("SELECT status, version, started_at FROM ai_job WHERE ai_job_id = ?",
                            onboarding)).as("round " + round).containsEntry("status", "PENDING")
                            .containsEntry("started_at", null);
                    assertThat(received.get()).as("round " + round).isEqualTo(2);
                }
                // A의 디스패처를 멈추면 슬롯이 돌아온 뒤 대기 작업을 실행할 수 있는 워커는 자식 JVM뿐이다.
                polling.cancel(false);
            }
            respond.countDown();
            awaitWorkerState(() -> count("ai_job WHERE status = 'FAILED' AND error_code = 'PROVIDER_UNAVAILABLE'") == 3);
            assertThat(received.get()).isEqualTo(3);
            assertThat(count("ai_job WHERE status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'CANCELLED')")).isZero();
            assertThat(count("ai_job WHERE input_tokens IS NOT NULL OR output_tokens IS NOT NULL")).isZero();
            assertThat(count("content_review")).isZero();
            assertThat(count("content_revision WHERE ai_job_id IS NOT NULL")).isZero();
            assertThat(count("choice_candidate")).isZero();
            sampling.cancel(false);
            assertThat(maxRunning.get()).as("sampled global RUNNING").isEqualTo(2L);
            assertThat(maxInProgress.get()).as("loopback requests in progress at once").isEqualTo(2);
            List<String> callers = List.copyOf(authorizations);
            if (crossJvm) {
                assertThat(callers).as("A ran W2 and W1, the child JVM ran the waiting onboarding job")
                        .containsExactlyInAnyOrder("Bearer " + syntheticKey, "Bearer " + syntheticKey, "Bearer " + childKey);
                System.out.printf("W2-3-7A-R1-2 max RUNNING sampled=%d, max loopback in progress=%d, callers=%s%n",
                        maxRunning.get(), maxInProgress.get(), callers.stream().map(c -> c.endsWith(childKey) ? "child" : "A").toList());
            } else {
                assertThat(callers).containsOnly("Bearer " + syntheticKey).hasSize(3);
            }
        } finally {
            respond.countDown();
            scheduler.shutdownNow();
            try {
                assertThat(scheduler.awaitTermination(8, TimeUnit.SECONDS)).isTrue();
                worker.destroy();
            } finally {
                try {
                    if (activeChild != null) activeChild.stop();
                } finally {
                    server.stop(0);
                    gatewayThreads.shutdownNow();
                    ai.setProvider(oldProvider);
                    baze.setBaseUrl(oldUrl);
                    baze.setApiKey(oldKey);
                    baze.setModel(oldModel);
                    baze.setStructuredOutput(oldStructured);
                    baze.setRequestTimeout(oldTimeout);
                    assertThat(gatewayThreads.awaitTermination(8, TimeUnit.SECONDS)).isTrue();
                }
            }
        }
    }

    /** 게이트웨이 수신과 DB 상태를 기다리며 측정값이 나타나지 않으면 실패한다. */
    private static void awaitWorkerState(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) TimeUnit.MILLISECONDS.sleep(20);
        assertThat(condition.getAsBoolean()).as("common worker did not reach the expected state").isTrue();
    }

    /** 접수에 필요한 저장 원문을 실제 W1 쓰기 경로에서 만든다. */
    private ReviewText reviewText() {
        long doc = new ReviewMysqlFixtures(jdbc).document().documentId();
        descriptions.saveRevision(1L, doc, new RevisionCreateCommand(0L, "유기 그릇", "작가가  직접 만든 그릇입니다."));
        return new ReviewText(doc, 1, jdbc.queryForObject("SELECT current_revision_id FROM content_document "
                + "WHERE content_document_id = ?", Long.class, doc));
    }

    /** EP-RV-01에서 사용하는 문서·version·원문 식별자다. */
    private record ReviewText(long doc, long version, long revision) {}

    /** 포트에 따라 같은 Tomcat 또는 실제 자식 JVM으로 요청을 보낸다. */
    private int peer(boolean crossJvm) {
        return crossJvm ? secondPort() : port;
    }

    /** 문답 접수의 현재 version을 원본 자료에서 읽는다. */
    private String directionVersion() {
        return jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'", String.class);
    }

    /** W2가 받는 두 10진 문자열과 멱등 키를 실제 HTTP 요청으로 만든다. */
    private HttpRequest review(int serverPort, ReviewText source, String key) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + "/api/documents/" + source.doc() + "/reviews"))
                .timeout(Duration.ofSeconds(WAIT)).header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString("{\"expectedVersion\":\"" + source.version()
                        + "\",\"contentRevisionId\":\"" + source.revision() + "\"}")).build();
    }

    /** 실제 쿼리 대기 연결이 모두 보일 때만 잠금을 풀고 HTTP 응답 순서를 보존한다. */
    private List<HttpResponse<String>> contend(List<HttpRequest> requests, ReviewText lockedDocument,
            boolean orderFirst) throws Exception {
        String table = lockedDocument == null ? "ai_job_acceptance_gate" : "content_document";
        String lock = lockedDocument == null ? "SELECT gate_id FROM ai_job_acceptance_gate WHERE gate_id = 1 FOR UPDATE"
                : "SELECT content_document_id FROM content_document WHERE content_document_id = " + lockedDocument.doc() + " FOR UPDATE";
        var pending = new ArrayList<CompletableFuture<HttpResponse<String>>>();
        try {
            tx.executeWithoutResult(status -> {
                jdbc.queryForList(lock);
                pending.add(async(requests.getFirst()));
                if (orderFirst) awaitWaiting("from " + table, "for update", 1);
                for (var request : requests.subList(1, requests.size())) pending.add(async(request));
                awaitWaiting("from " + table, "for update", requests.size());
            });
            var completed = new ArrayList<HttpResponse<String>>();
            for (var response : pending) completed.add(response.get(WAIT, TimeUnit.SECONDS));
            return completed;
        } finally {
            pending.forEach(response -> response.cancel(true));
        }
    }

    /** 목록과 포인터를 포함한 업무 행 전체를 비교한다. */
    private List<List<Map<String, Object>>> reviewBusinessRows() {
        return List.of("content_document", "content_revision", "work_project", "product", "creator_profile").stream()
                .map(table -> jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1")).toList();
    }

    /** data와 meta의 재생 표시, PENDING 상태와 같은 작업 URL을 확인한다. */
    private long assertAccepted(HttpResponse<String> response, boolean replayed) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        JsonNode body = body(response);
        long job = Long.parseLong(body.at("/data/aiJobId").asString());
        assertThat(body.at("/data/replayed").booleanValue()).isEqualTo(replayed);
        assertThat(body.at("/meta/replayed").booleanValue()).isEqualTo(replayed);
        assertThat(body.at("/data/status").asString()).isEqualTo("PENDING");
        assertThat(response.headers().firstValue("Location")).contains("/api/ai-jobs/" + job);
        return job;
    }

    /** 어느 동시 요청이 재생 응답을 받았는지 읽는다. */
    private boolean replayed(HttpResponse<String> response) {
        return body(response).at("/data/replayed").asBoolean();
    }

    /** HTTP 상태와 공통 오류 코드가 일치해야 해당 실패로 집계한다. */
    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(body(response).at("/error/code").asString()).isEqualTo(code);
    }

    /** 재생·오류 구조를 실제 응답 JSON의 필드로 확인한다. */
    private JsonNode body(HttpResponse<String> response) {
        return mapper.readTree(response.body());
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    /** Sends the requests together; per request {status, client latency in microseconds}. No 500. */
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

    /** n, min/median/p95/max in milliseconds (from microseconds). */
    static String summary(List<Long> micros) {
        List<Long> sorted = new ArrayList<>(micros);
        sorted.sort(null);
        if (sorted.isEmpty()) return "n=0";
        java.util.function.IntFunction<String> ms = i -> String.format(java.util.Locale.ROOT, "%.1f", sorted.get(i) / 1000.0);
        int n = sorted.size();
        return "n=" + n + " min=" + ms.apply(0) + "ms median=" + ms.apply(n / 2) + "ms p95="
                + ms.apply(Math.min(n - 1, (int) Math.ceil(n * 0.95) - 1)) + "ms max=" + ms.apply(n - 1) + "ms";
    }

    private void retire() throws Exception {
        jdbc.update("UPDATE ai_job SET status = 'FAILED', error_code = 'QUEUE_EXPIRED', finished_at = updated_at "
                + "WHERE purpose = 'BRAND_LAYER' AND status IN ('PENDING', 'RUNNING')");
        for (Long id : jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status IN ('PENDING', 'RUNNING')", Long.class)) {
            assertThat(send(request(port, "POST", "/api/ai-jobs/" + id + "/cancellation", null)).statusCode()).isEqualTo(200);
        }
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR");
    }

    private void finishedJob() {
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, "
                + "prompt_version, provider, model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, "
                + "'BRAND_LAYER', ?, REPEAT('e', 64), '{}', 'depth-template-v1', 'mock', 'depth-template-v1', 'SUCCEEDED', "
                + "UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), "
                + "UTC_TIMESTAMP(6) - INTERVAL 10 SECOND, UTC_TIMESTAMP(6))", key());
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
        HttpResponse<String> prepared = send(request(port, "POST", "/api/work-projects/" + work + "/document", null));
        assertThat(prepared.statusCode()).isEqualTo(201);
        return Long.parseLong(mapper.readTree(prepared.body()).get("data").get("document").get("contentDocumentId").asString());
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    private String key() {
        return "two-key-" + System.nanoTime() + "-" + (++keys);
    }

    private HttpRequest generate(int serverPort, long doc, String key) {
        return post(serverPort, "/api/documents/" + doc + "/generations", key, "0");
    }

    private HttpRequest direction(int serverPort, String key, String version) {
        return post(serverPort, "/api/onboarding/choice-items/DIRECTION/generations", key, version);
    }

    private HttpRequest post(int serverPort, String path, String key, String version) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path)).timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString("{\"expectedVersion\":\"" + version + "\"}")).build();
    }

    private HttpRequest request(int serverPort, String method, String path, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .timeout(Duration.ofSeconds(60))
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) builder.header("Content-Type", "application/json");
        return builder.build();
    }

    private List<Integer> together(List<HttpRequest> requests) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<HttpResponse<String>>> responses = new ArrayList<>();
        for (HttpRequest request : requests) {
            responses.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                try {
                    return send(request);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }, pool));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        List<String> bodies = new ArrayList<>();
        for (var response : responses) {
            HttpResponse<String> done = response.get(WAIT, TimeUnit.SECONDS);
            statuses.add(done.statusCode());
            bodies.add(done.statusCode() + " " + done.body());
        }
        assertThat(statuses).as(bodies.toString()).doesNotContain(500);
        statuses.sort(null);
        return statuses;
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return sessionFor(request).send(request);
    }

    private CompletableFuture<HttpResponse<String>> async(HttpRequest request) {
        return sessionFor(request).sendAsync(request);
    }

    /** 요청 대상 서버의 세션(없으면 그 서버에 실제 로그인). */
    private AuthHttpSession sessionFor(HttpRequest request) {
        return sessions.computeIfAbsent(request.uri().getPort(), on -> {
            try {
                AuthHttpSession session = AuthHttpSession.login(on, loginId, TestAccounts.PASSWORD);
                assertThat(session.profileId()).as("같은 계정은 어느 서버에서도 같은 프로필").isEqualTo(1L);
                return session;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /**
     * 이 테스트의 트랜잭션이 공통 게이트를 잡은 동안 다른 연결의 실행 예약이 게이트 잠금 조회에서 기다리는 것을 확인하고 놓는다.
     * A의 로컬 풀이 차 있어 A는 예약을 시도하지 않으므로 기다리는 문장은 자식 JVM의 것이다. 놓은 뒤 그 예약이 끝날 때까지 기다린다.
     */
    private void assertChildClaimWaitsAtTheGate() throws Exception {
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var holder = Executors.newSingleThreadExecutor();
        try {
            Future<?> hold = holder.submit(() -> tx.executeWithoutResult(status -> {
                assertThat(jdbc.queryForObject("SELECT gate_id FROM ai_job_acceptance_gate WHERE gate_id = 1 FOR UPDATE",
                        Long.class)).isEqualTo(1L);
                held.countDown();
                await(release);
            }));
            await(held);
            awaitWaiting("from ai_job_acceptance_gate", "for update", 1);
            release.countDown();
            hold.get(WAIT, TimeUnit.SECONDS);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
            while (waiting("from ai_job_acceptance_gate", "for update") > 0) {
                assertThat(System.nanoTime()).as("gate waiters after release").isLessThan(deadline);
                Thread.onSpinWait();
            }
        } finally {
            release.countDown();
            holder.shutdown();
            assertThat(holder.awaitTermination(WAIT, TimeUnit.SECONDS)).isTrue();
        }
    }

    private int waiting(String fragment, String other) {
        Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID <> "
                + "CONNECTION_ID() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ? AND LOWER(INFO) LIKE ?",
                Integer.class, "%" + fragment + "%", "%" + other + "%");
        return waiting == null ? 0 : waiting;
    }

    private void awaitWaiting(String fragment, String other, int count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID <> "
                    + "CONNECTION_ID() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ? AND LOWER(INFO) LIKE ?",
                    Integer.class, "%" + fragment + "%", "%" + other + "%");
            if (waiting != null && waiting >= count) return;
            Thread.onSpinWait();
        }
        throw new AssertionError("no " + count + " statement(s) waiting on " + fragment + " " + other);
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
