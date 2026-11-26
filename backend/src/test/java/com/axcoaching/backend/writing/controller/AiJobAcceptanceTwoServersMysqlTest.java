package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * W1-3-6A: two server processes on one database. Server A is this test's embedded Tomcat; server B is a second JVM
 * started from the application's main classes and dependencies only (test classes are left off its classpath) with
 * {@code BackendApplication}, pointed at the same isolated {@code ax_coaching_isolated_test} schema and account through
 * environment variables, {@code AI_PROVIDER=mock}, the BAZE key and model blanked, worker off, 127.0.0.1 and a free
 * port. Its working directory is a fresh temporary directory whose parent holds an empty {@code .env}, so the real
 * {@code .env} (development database, keys) is never read. No JVM-local lock can serialize the two processes: only the
 * database gate can. Observations of these runs, not a proof for every schedule.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class AiJobAcceptanceTwoServersMysqlTest {
    private static final String TS = "2026-11-26 00:00:00.000000";
    private static final long WAIT = 30;
    private static Process second;
    private static int secondPort;
    private static Path secondHome;

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private ExecutorService pool;
    private int keys;

    @BeforeAll static void startSecondServer() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        assertThat(url).as("isolated schema only").startsWith("jdbc:mysql://127.0.0.1:").contains("/" + IsolatedMysqlInitializer.SCHEMA);
        assertThat(user).matches("[a-zA-Z0-9_]+_test");

        // Gradle hands the worker its entries with doubled backslashes on Windows: normalize to single slashes
        List<String> classpath = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .map(entry -> entry.replace('\\', '/').replaceAll("/+", "/"))
                .filter(entry -> !isTestOutput(entry)).toList();
        assertThat(classpath).as("the application's main classes must be on the test classpath")
                .anyMatch(entry -> entry.endsWith("classes/java/main"));

        secondHome = Files.createTempDirectory(Path.of("build", "tmp").toAbsolutePath(), "second-server-");
        Path work = Files.createDirectory(secondHome.resolve("work"));
        Files.writeString(secondHome.resolve(".env"), "");   // what ../.env resolves to for server B: empty
        Path argfile = secondHome.resolve("classpath.args");
        Files.writeString(argfile, "-cp \"" + String.join(File.pathSeparator, classpath) + "\"\n", StandardCharsets.UTF_8);
        try (ServerSocket socket = new ServerSocket(0)) {
            secondPort = socket.getLocalPort();
        }
        ProcessBuilder builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "@" + argfile, "com.axcoaching.backend.BackendApplication",
                "--server.address=127.0.0.1", "--server.port=" + secondPort, "--ai.worker-enabled=false",
                "--spring.main.banner-mode=off")
                .directory(work.toFile())
                .redirectErrorStream(true)
                .redirectOutput(secondHome.resolve("server-b.log").toFile());
        Map<String, String> env = builder.environment();
        env.keySet().removeIf(name -> name.startsWith("BAZE_") || name.startsWith("AI_") || name.startsWith("DB_")
                || name.startsWith("SPRING_") || name.equals("PRODUCT_IMAGE_STORAGE_ROOT"));
        env.put("DB_URL", url);
        env.put("DB_USERNAME", user);
        env.put("DB_PASSWORD", System.getenv("TEST_DB_PASSWORD"));
        env.put("AI_PROVIDER", "mock");
        env.put("BAZE_API_KEY", "");
        env.put("BAZE_MODEL", "");
        second = builder.start();

        HttpClient client = HttpClient.newHttpClient();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
        while (System.nanoTime() < deadline) {
            assertThat(second.isAlive()).as("server B exited; see " + secondHome.resolve("server-b.log")).isTrue();
            try {
                HttpResponse<String> health = client.send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + secondPort + "/actuator/health")).timeout(Duration.ofSeconds(2)).build(),
                        HttpResponse.BodyHandlers.ofString());
                if (health.statusCode() == 200) return;
            } catch (IOException notYet) {
                // still starting
            }
            TimeUnit.MILLISECONDS.sleep(250);
        }
        throw new AssertionError("server B did not start within 120 s");
    }

    @AfterAll static void stopSecondServer() throws Exception {
        if (second != null) {
            second.destroy();
            if (!second.waitFor(20, TimeUnit.SECONDS)) second.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        }
        if (secondHome != null) {
            // Windows may keep the log file handle for a moment after the process ended: retry briefly
            for (int attempt = 0; attempt < 20 && Files.exists(secondHome); attempt++) {
                try (var files = Files.walk(secondHome)) {
                    files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(path -> path.toFile().delete());
                }
                if (Files.exists(secondHome)) TimeUnit.MILLISECONDS.sleep(250);
            }
        }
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
        assertThat(second.pid()).isNotEqualTo(ProcessHandle.current().pid());
        assertThat(secondPort).isNotEqualTo(port);
        // B sees what A writes: same database
        jdbc.update("UPDATE creator_profile SET workshop_name = '두 서버 공방' WHERE creator_profile_id = 1");
        HttpResponse<String> profile = send(request(secondPort, "GET", "/api/creator-profile", null));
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
            jdbc.queryForList("SELECT creator_profile_id FROM creator_profile WHERE creator_profile_id = 1 FOR UPDATE");
            held.countDown();
            await(release);
        }));
        assertThat(held.await(WAIT, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<HttpResponse<String>> fromA = async(generate(port, a, key()));
        CompletableFuture<HttpResponse<String>> fromB = async(generate(secondPort, b, key()));
        awaitWaiting("from creator_profile", "for update", 2);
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
            List<HttpRequest> requests = List.of(generate(port, docs[0], key()), generate(secondPort, docs[1], key()),
                    generate(port, docs[2], key()), generate(secondPort, docs[3], key()), direction(secondPort, key(), version));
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
            List<Integer> statuses = together(List.of(generate(port, doc, key), direction(secondPort, key, version)));
            assertThat(statuses).as("round " + round).containsExactly(202, 409);
            assertThat(count("ai_job WHERE idempotency_key = '" + key + "'")).isOne();
            retire();
        }
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    private void retire() throws Exception {
        jdbc.update("UPDATE ai_job SET status = 'FAILED', error_code = 'QUEUE_EXPIRED', finished_at = updated_at "
                + "WHERE purpose = 'BRAND_LAYER' AND status IN ('PENDING', 'RUNNING')");
        for (Long id : jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status IN ('PENDING', 'RUNNING')", Long.class)) {
            assertThat(send(request(port, "POST", "/api/ai-jobs/" + id + "/cancellation", null)).statusCode()).isEqualTo(200);
        }
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR");
    }

    private void finishedJob() {
        jdbc.update("INSERT INTO ai_job (purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider, "
                + "model_name, status, started_at, finished_at, created_at, updated_at) VALUES ('BRAND_LAYER', ?, REPEAT('e', 64), "
                + "'{}', 'depth-template-v1', 'mock', 'depth-template-v1', 'SUCCEEDED', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), "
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
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private CompletableFuture<HttpResponse<String>> async(HttpRequest request) {
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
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
