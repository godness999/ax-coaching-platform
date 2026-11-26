package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.service.AiJobAcceptance;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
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
import org.springframework.util.ClassUtils;
import tools.jackson.databind.json.JsonMapper;

/**
 * W1-3-6B measurement of the shared acceptance gate (spec §7), <b>not a performance guarantee</b>: one local MySQL
 * 8.0, one developer machine, mock provider, worker off, small tables. Real HTTP on the embedded Tomcat (127.0.0.1).
 *
 * <p>Per scenario it records the client latency of every request, the time of the gate statement
 * ({@code CreatorProfileRepository.lockRowById}: lock wait plus a primary-key read, the closest server-side measure of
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

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired OnboardingInitializer initializer;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private ExecutorService pool;
    private int keys;

    @BeforeEach void freshRows() {
        pool = Executors.newFixedThreadPool(10);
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
                    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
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
            HttpResponse<String> cancelled = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port
                    + "/api/ai-jobs/" + id + "/cancellation")).timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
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
        HttpResponse<String> prepared = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port
                + "/api/work-projects/" + work + "/document")).timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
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

    /** Test-only timing wrappers: the gate statement and the acceptance transaction. Behaviour is delegated unchanged. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Timing {
        @Bean static BeanPostProcessor acceptanceTiming() {
            return new BeanPostProcessor() {
                @Override public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof CreatorProfileRepository) {
                        return Proxy.newProxyInstance(bean.getClass().getClassLoader(),
                                ClassUtils.getAllInterfacesForClass(bean.getClass()), (proxy, method, args) -> {
                                    long began = System.nanoTime();
                                    try {
                                        return method.invoke(bean, args);
                                    } catch (InvocationTargetException e) {
                                        throw e.getCause();
                                    } finally {
                                        if (method.getName().equals("lockRowById")) {
                                            GATE_MICROS.add((System.nanoTime() - began) / 1_000);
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
}
