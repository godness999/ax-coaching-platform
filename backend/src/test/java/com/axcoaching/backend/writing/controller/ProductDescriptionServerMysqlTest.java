package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.product.repository.ProductRepository;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * W1-1-6 on the real embedded Tomcat (random port bound to 127.0.0.1 only, mock AI provider, isolated
 * {@code ax_coaching_isolated_test} schema): EP-WR-12/13/03 over real HTTP connections, the body rules and the
 * 1 MiB {@link RequestBodyLimitFilter} as the container applies them, and concurrent EP-WR-12 requests of one
 * work draft. The server is started and stopped by the Spring test context.
 *
 * <p>Gated rounds prove the requests really entered the INSERT race instead of just running in parallel: a
 * test transaction holds the product row, every request reads "no document" and then waits at the product
 * share lock (each logged that statement), and only then is the product released, so all requests reach the
 * INSERT; the losers' MySQL 1062 on {@code uq_content_document_work_project} is counted in Hibernate's log.
 * The lock monitoring views are not granted to the test account, so the log is the evidence.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "logging.level.org.hibernate.SQL=DEBUG"})
@Tag("mysql")
@ExtendWith(OutputCaptureExtension.class)
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionServerMysqlTest {
    private static final String TS = "2026-11-26 00:00:00.000000";
    private static final String PRODUCT_SHARE_SQL =
            "from product p1_0 where p1_0.product_id=? and p1_0.creator_profile_id=? for share";

    @LocalServerPort int port;

    /** AUTH-FINAL: 프로필 1에 붙인 시험 계정의 실제 로그인 세션(서버가 준 쿠키·세션 문맥·변경 요청의 CSRF). */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private AuthHttpSession session;

    /** 행 초기화 뒤 프로필 1에 새 시험 계정을 붙이고 실제 인증 API(CSRF → 로그인·세션 ID 교체 → CSRF 재조회)로 로그인한다. */
    private void loginAsProfileOne() throws Exception {
        TestAccounts.resetLoginLimits(limits);
        session = AuthHttpSession.login(port, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("p1")),
                TestAccounts.PASSWORD);
    }
    @Autowired Environment environment;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired TransactionTemplate tx;
    @Autowired ProductRepository products;
    @Autowired OnboardingInitializer initializer;


    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        loginAsProfileOne();
    }

    @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void serverIsLocalOnlyWithTheMockProvider() {
        assertThat(environment.getProperty("server.address")).isEqualTo("127.0.0.1");
        assertThat(environment.getProperty("ai.provider")).isEqualTo("mock");
        assertThat(port).isPositive().isNotEqualTo(8080);
    }

    // ---- HTTP contract on the container ---------------------------------------------------------------

    @Test void routesAnswerOverRealHttpWithTheContractedStatusHeadersAndBodies() throws Exception {
        long work = readyWork("srv-contract-001");
        Map<String, Object> workBefore = workRow(work);

        HttpResponse<String> none = send(get(workDocument(work)));
        assertThat(none.statusCode()).isEqualTo(200);
        assertThat(none.headers().firstValue("Content-Type")).get().asString().startsWith("application/json");
        assertThat(json(none).get("data").get("document").isNull()).isTrue();

        HttpResponse<String> created = send(post(workDocument(work), HttpRequest.BodyPublishers.noBody()));
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(created.headers().firstValue("Content-Type")).get().asString().startsWith("application/json");
        String documentId = json(created).get("data").get("document").get("contentDocumentId").asString();
        String location = created.headers().firstValue("Location").orElseThrow();
        assertThat(URI.create(location).getPath()).isEqualTo("/api/documents/" + documentId);
        assertThat(json(created).get("meta").get("replayed").asBoolean()).isFalse();
        assertThat(json(created).get("meta").get("requestId").asString()).startsWith("req_");

        HttpResponse<String> again = send(post(workDocument(work), HttpRequest.BodyPublishers.noBody()));
        assertThat(again.statusCode()).isEqualTo(200);
        assertThat(again.headers().firstValue("Location")).isEmpty();
        assertThat(json(again).get("data")).isEqualTo(json(created).get("data"));

        assertThat(json(send(get(URI.create(base() + location).getPath()))).get("data")).isEqualTo(json(created).get("data"));
        assertThat(json(send(get(workDocument(work)))).get("data").get("document")).isEqualTo(json(created).get("data"));
        assertThat(workRow(work)).isEqualTo(workBefore);

        // body rules: an empty JSON body is accepted, any body byte is 400, over 1 MiB is 413 (API 3.2)
        assertThat(send(post(workDocument(work), HttpRequest.BodyPublishers.ofString(""), "application/json")).statusCode())
                .isEqualTo(200);
        HttpResponse<String> withBody = send(post(workDocument(work), HttpRequest.BodyPublishers.ofString("{}"), "application/json"));
        assertError(withBody, 400, "INVALID_REQUEST");
        byte[] big = new byte[(int) RequestBodyLimitFilter.MAX_BODY_BYTES + 1];
        java.util.Arrays.fill(big, (byte) 'a');
        assertError(send(post(workDocument(work), HttpRequest.BodyPublishers.ofByteArray(big), "application/json")),
                413, "REQUEST_TOO_LARGE");
        byte[] limit = new byte[(int) RequestBodyLimitFilter.MAX_BODY_BYTES];
        java.util.Arrays.fill(limit, (byte) 'a');
        assertError(send(post(workDocument(work), HttpRequest.BodyPublishers.ofByteArray(limit), "application/json")),
                400, "INVALID_REQUEST");

        // path IDs, unknown resources, methods, Accept
        assertError(send(post("/api/work-projects/01/document", HttpRequest.BodyPublishers.noBody())), 400, "INVALID_REQUEST");
        assertError(send(get("/api/documents/9223372036854775808")), 400, "INVALID_REQUEST");
        assertError(send(get("/api/documents/999999999")), 404, "RESOURCE_NOT_FOUND");
        assertError(send(get("/api/work-projects/999999999/document")), 404, "RESOURCE_NOT_FOUND");
        // AUTH-FINAL: 등록되지 않은 메서드는 로그인한 요청도 인증 체인에서 403 OWNERSHIP_CHECK_REQUIRED다(전에는 404).
        assertError(send(HttpRequest.newBuilder(URI.create(base() + workDocument(work))).DELETE().build()), 403,
                "OWNERSHIP_CHECK_REQUIRED");
        assertError(send(HttpRequest.newBuilder(URI.create(base() + workDocument(work))).header("Accept", "text/plain").GET().build()),
                400, "INVALID_REQUEST");
        assertThat(count("content_document")).isOne();
    }

    /** The defect fixed in W1-1-6 also affected the A-part body-less routes: over 1 MiB is 413 there too. */
    @Test void aPartBodylessRoutesAlsoAnswer413ForAnOversizedBody() throws Exception {
        byte[] big = new byte[(int) RequestBodyLimitFilter.MAX_BODY_BYTES + 1];
        java.util.Arrays.fill(big, (byte) 'a');
        assertError(send(post("/api/ai-jobs/7/cancellation", HttpRequest.BodyPublishers.ofByteArray(big), "application/json")),
                413, "REQUEST_TOO_LARGE");
        assertError(send(post("/api/onboarding/checkpoints/ABOUT/build", HttpRequest.BodyPublishers.ofByteArray(big),
                "application/json")), 413, "REQUEST_TOO_LARGE");
        assertError(send(post("/api/ai-jobs/7/cancellation", HttpRequest.BodyPublishers.ofString("{}"), "application/json")),
                400, "INVALID_REQUEST");
    }

    // ---- concurrent EP-WR-12 over HTTP ------------------------------------------------------------------

    @Test void gatedConcurrentPreparationsAllReachTheInsertAndOneCreates(CapturedOutput output) throws Exception {
        for (int requests : new int[] {2, 6}) {
            for (int round = 0; round < 3; round++) {
                long work = readyWork(String.format("srv-gate-%d-%04d", requests, round));
                long product = productOf(work);
                Map<String, Object> workBefore = workRow(work);
                int logStart = output.getOut().length();
                List<CompletableFuture<HttpResponse<String>>> responses = new ArrayList<>();
                LockAssertions.whileHeld(tx, () -> products.findByIdAndCreatorProfileIdForUpdate(product, 1L).orElseThrow(), () -> {
                    for (int i = 0; i < requests; i++) {
                        responses.add(session.sendAsync(post(workDocument(work), HttpRequest.BodyPublishers.noBody())));
                    }
                    awaitLog(output, logStart, PRODUCT_SHARE_SQL, requests);
                    assertThat(responses).noneMatch(CompletableFuture::isDone);
                });
                String label = requests + " requests, round " + round;
                List<HttpResponse<String>> done = collect(responses);
                assertOneCreation(label, work, done, workBefore);
                assertThat(occurrences(output.getOut().substring(logStart), duplicateEntry(work)))
                        .as(label + ": every loser hit the V8 UNIQUE (1062)").isEqualTo(requests - 1);
            }
        }
    }

    @Test void ungatedConcurrentPreparationsMakeOneDocument(CapturedOutput output) throws Exception {
        for (int requests : new int[] {2, 6}) {
            for (int round = 0; round < 5; round++) {
                long work = readyWork(String.format("srv-race-%d-%04d", requests, round));
                Map<String, Object> workBefore = workRow(work);
                int logStart = output.getOut().length();
                var start = new CountDownLatch(1);
                List<CompletableFuture<HttpResponse<String>>> responses = new ArrayList<>();
                for (int i = 0; i < requests; i++) {
                    responses.add(CompletableFuture.supplyAsync(() -> {
                        try {
                            start.await();
                            return send(post(workDocument(work), HttpRequest.BodyPublishers.noBody()));
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    }));
                }
                start.countDown();
                String label = requests + " requests, ungated round " + round;
                assertOneCreation(label, work, collect(responses), workBefore);
                System.out.println("W1-HTTP-RACE-OBSERVATION " + label + " duplicateKeyLosers="
                        + occurrences(output.getOut().substring(logStart), duplicateEntry(work)));
            }
        }
    }

    // ---- helpers --------------------------------------------------------------------------------------

    private void assertOneCreation(String label, long work, List<HttpResponse<String>> done,
                                   Map<String, Object> workBefore) throws Exception {
        assertThat(done).as(label).extracting(HttpResponse::statusCode).containsOnly(200, 201);
        assertThat(done).as(label + ": exactly one 201").filteredOn(r -> r.statusCode() == 201).hasSize(1);
        List<String> ids = new ArrayList<>();
        for (HttpResponse<String> response : done) {
            JsonNode body = json(response);
            assertThat(body.get("meta").get("replayed").asBoolean()).as(label).isFalse();
            ids.add(body.get("data").get("document").get("contentDocumentId").asString());
        }
        assertThat(ids).as(label + ": same document").containsOnly(ids.get(0));
        HttpResponse<String> created = done.stream().filter(r -> r.statusCode() == 201).findFirst().orElseThrow();
        assertThat(URI.create(created.headers().firstValue("Location").orElseThrow()).getPath())
                .isEqualTo("/api/documents/" + ids.get(0));
        done.stream().filter(r -> r.statusCode() == 200)
                .forEach(r -> assertThat(r.headers().firstValue("Location")).as(label).isEmpty());
        assertThat(count("content_document WHERE work_project_id = " + work)).as(label).isOne();
        assertThat(workRow(work)).as(label + ": work draft unchanged").isEqualTo(workBefore);
        assertThat(send(get("/api/documents/" + ids.get(0))).statusCode()).isEqualTo(200);
        assertThat(json(send(get(workDocument(work)))).get("data").get("document").get("document")
                .get("contentDocumentId").asString()).isEqualTo(ids.get(0));
    }

    private static List<HttpResponse<String>> collect(List<CompletableFuture<HttpResponse<String>>> responses)
            throws Exception {
        List<HttpResponse<String>> done = new ArrayList<>();
        for (var response : responses) done.add(response.get(30, TimeUnit.SECONDS));
        return done;
    }

    /** Bounded wait (10 s) for {@code count} occurrences of {@code fragment} in the log since {@code start}. */
    private static void awaitLog(CapturedOutput output, int start, String fragment, int count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (occurrences(output.getOut().substring(start).toLowerCase(), fragment) < count) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("only " + occurrences(output.getOut().substring(start).toLowerCase(), fragment)
                        + " of " + count + " requests reached the product share lock");
            }
            Thread.onSpinWait();
        }
    }

    private static String duplicateEntry(long work) {
        return "Duplicate entry '" + work + "' for key 'content_document.uq_content_document_work_project'";
    }

    private static int occurrences(String text, String fragment) {
        Matcher matcher = Pattern.compile(Pattern.quote(fragment)).matcher(text);
        int found = 0;
        while (matcher.find()) found++;
        return found;
    }

    private void assertError(HttpResponse<String> response, int status, String code) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).get().asString().startsWith("application/json");
        JsonNode body = json(response);
        assertThat(body.get("error").get("code").asString()).isEqualTo(code);
        assertThat(body.get("meta").get("requestId").asString()).startsWith("req_");
        assertThat(body.has("data")).isFalse();
    }

    private String base() {
        return "http://127.0.0.1:" + port;
    }

    private HttpRequest get(String path) {
        return HttpRequest.newBuilder(URI.create(base() + path)).timeout(Duration.ofSeconds(30)).GET().build();
    }

    private HttpRequest post(String path, HttpRequest.BodyPublisher body) {
        return HttpRequest.newBuilder(URI.create(base() + path)).timeout(Duration.ofSeconds(30)).POST(body).build();
    }

    private HttpRequest post(String path, HttpRequest.BodyPublisher body, String contentType) {
        return HttpRequest.newBuilder(URI.create(base() + path)).timeout(Duration.ofSeconds(30))
                .header("Content-Type", contentType).POST(body).build();
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return session.send(request);
    }

    private JsonNode json(HttpResponse<String> response) {
        return mapper.readTree(response.body());
    }

    private long readyWork(String key) {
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
        return jdbc.queryForObject("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = ?", Long.class, workKey);
    }

    private long productOf(long work) {
        return jdbc.queryForObject("SELECT product_id FROM work_project WHERE work_project_id = ?", Long.class, work);
    }

    private Map<String, Object> workRow(long work) {
        return jdbc.queryForMap("SELECT version, step, title, context, concept, product_id, "
                + "DATE_FORMAT(updated_at, '%Y-%m-%d %H:%i:%s.%f') AS updated FROM work_project WHERE work_project_id = ?", work);
    }

    private static String workDocument(long work) {
        return "/api/work-projects/" + work + "/document";
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }
}
