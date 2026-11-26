package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W1-2-6: a real MySQL lock wait timeout (1205) inside EP-WR-08/10 reaches the client as HTTP 503 over the real
 * embedded Tomcat (127.0.0.1, random port), writes nothing, leaks nothing, and the request succeeds once the lock is
 * released. Only this context's pool starts its connections with a 2 s {@code innodb_lock_wait_timeout} (Hikari init
 * SQL, as in {@code ProductDescriptionLockTimeoutMysqlTest}); the server's global value is not changed. A test
 * transaction holds the row the request needs: the work draft ({@code FOR UPDATE}, like D-WK-04) or the document.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"server.address=127.0.0.1",
        "spring.datasource.hikari.connection-init-sql=SET SESSION innodb_lock_wait_timeout = 2"})
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionRevisionLockTimeoutServerMysqlTest {
    private static final String TS = "2026-11-26 00:00:00.000000";
    private static final List<String> SECRETS = List.of("select ", "for update", "for share", "content_document",
            "work_project", "ax_coaching", "ax_isolated", "jdbc", "mysql", "hikari", "exception", "lock wait", "1205",
            "sqlstate", "hibernate");

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired TransactionTemplate tx;
    @Autowired WorkProjectRepository works;
    @Autowired ContentDocumentRepository documents;
    @Autowired OnboardingInitializer initializer;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void onlyThisPoolUsesTheShortLockWait() {
        assertThat(jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT @@GLOBAL.innodb_lock_wait_timeout", Integer.class))
                .as("server global unchanged").isEqualTo(50);
    }

    /** D-WK-04-like holder of the work row: the write waits on its work share lock and times out. */
    @Test void workLockTimeoutIs503AndTheRetrySucceeds() throws Exception {
        long[] doc = document("lto-work-0001");
        String v1 = id(send(save(doc[0], "0", "본문")));
        Map<String, Object> before = documentRow(doc[0]);

        LockAssertions.whileHeld(tx, () -> works.findByIdAndCreatorProfileIdForUpdate(doc[1], 1L).orElseThrow(), () -> {
            assertUnavailable(timed(save(doc[0], "1", "작업 잠금 중")));
            assertUnavailable(timed(confirm(doc[0], "1", v1)));
        });
        assertThat(documentRow(doc[0])).isEqualTo(before);
        assertThat(count("content_revision WHERE content_document_id = " + doc[0])).isOne();
        assertThat(confirmedAt(v1)).isNull();

        assertThat(send(save(doc[0], "1", "작업 잠금 뒤")).statusCode()).isEqualTo(201);
    }

    /** Another transaction holds the document row: saving and confirming time out at the document lock. */
    @Test void documentLockTimeoutIs503AndTheRetrySucceeds() throws Exception {
        long[] doc = document("lto-docu-0001");
        String v1 = id(send(save(doc[0], "0", "본문")));
        Map<String, Object> before = documentRow(doc[0]);

        LockAssertions.whileHeld(tx, () -> documents.findProductDescriptionByIdForUpdate(1L, doc[0]).orElseThrow(), () -> {
            assertUnavailable(timed(save(doc[0], "1", "문서 잠금 중")));
            assertUnavailable(timed(confirm(doc[0], "1", v1)));
            assertThat(sendUnchecked(get("/api/documents/" + doc[0] + "/revisions")).statusCode())
                    .as("reads do not wait for the write lock").isEqualTo(200);
        });
        assertThat(documentRow(doc[0])).isEqualTo(before);
        assertThat(confirmedAt(v1)).as("no partial confirmation").isNull();
        assertThat(count("content_revision WHERE content_document_id = " + doc[0])).isOne();

        HttpResponse<String> confirmed = send(confirm(doc[0], "1", v1));
        assertThat(confirmed.statusCode()).isEqualTo(200);
        assertThat(json(confirmed).get("data").get("document").get("state").asString()).isEqualTo("CONFIRMED");
        assertThat(confirmedAt(v1)).isNotNull();
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private void assertUnavailable(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(503);
        assertThat(response.headers().firstValue("Content-Type")).get().asString().startsWith("application/json");
        JsonNode body = json(response);
        assertThat(body.get("error").get("code").asString()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(body.get("error").get("details").isEmpty()).isTrue();
        assertThat(body.get("meta").get("requestId").asString()).startsWith("req_");
        assertThat(body.has("data")).isFalse();
        String text = response.body().toLowerCase(Locale.ROOT);
        for (String secret : SECRETS) assertThat(text).as("no internal detail: " + secret).doesNotContain(secret);
    }

    /** {id, work}: a ready work draft (SQL) and its EMPTY document prepared through EP-WR-12. */
    private long[] document(String key) throws Exception {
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
        HttpResponse<String> prepared = send(request("POST", "/api/work-projects/" + work + "/document", null));
        assertThat(prepared.statusCode()).isEqualTo(201);
        return new long[] {Long.parseLong(json(prepared).get("data").get("document").get("contentDocumentId").asString()), work};
    }

    private Map<String, Object> documentRow(long id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, "
                + "DATE_FORMAT(updated_at, '%Y-%m-%d %H:%i:%s.%f') AS updated FROM content_document WHERE content_document_id = ?", id);
    }

    private Object confirmedAt(String revision) {
        return jdbc.queryForObject("SELECT confirmed_at FROM content_revision WHERE content_revision_id = ?", Object.class,
                Long.parseLong(revision));
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    private HttpRequest save(long doc, String version, String body) {
        return request("POST", "/api/documents/" + doc + "/revisions",
                mapper.writeValueAsString(Map.of("expectedVersion", version, "title", "제목", "body", body)));
    }

    private HttpRequest confirm(long doc, String version, String revisionId) {
        return request("PUT", "/api/documents/" + doc + "/confirmation",
                "{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\"" + revisionId + "\"}");
    }

    private HttpRequest get(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(30)).GET().build();
    }

    private HttpRequest request(String method, String path, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) builder.header("Content-Type", "application/json");
        return builder.build();
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /** Sends and checks the answer took the 2 s lock wait (a real 1205 timeout, not an immediate failure). */
    private HttpResponse<String> timed(HttpRequest request) {
        long start = System.nanoTime();
        HttpResponse<String> response = sendUnchecked(request);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).as("waited for the lock").isGreaterThanOrEqualTo(Duration.ofMillis(1900));
        return response;
    }

    private HttpResponse<String> sendUnchecked(HttpRequest request) {
        try {
            return send(request);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String id(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return json(response).get("data").get("revision").get("contentRevisionId").asString();
    }

    private JsonNode json(HttpResponse<String> response) {
        return mapper.readTree(response.body());
    }
}
