package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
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
import org.springframework.boot.test.web.server.LocalServerPort;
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
 * W1-2-6 / W1-3-5: a real MySQL lock wait timeout (1205) inside EP-WR-05/08/09/10 reaches the client as HTTP 503 over the real
 * embedded Tomcat (127.0.0.1, random port), writes nothing, leaks nothing, and the request succeeds once the lock is
 * released. Only this context's pool starts its connections with a 2 s {@code innodb_lock_wait_timeout} (Hikari init
 * SQL, as in {@code ProductDescriptionLockTimeoutMysqlTest}); the server's global value is not changed. A test
 * transaction holds the row the request needs: the work draft ({@code FOR UPDATE}, like D-WK-04) or the document; for
 * EP-WR-05 also the gap after the last {@code ai_job} row (its INSERT waits) or an uncommitted job with the same key (its
 * duplicate-key check waits). A timed-out acceptance stored no key, so the same key is then judged anew.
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
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired TransactionTemplate tx;
    @Autowired WorkProjectRepository works;
    @Autowired ContentDocumentRepository documents;
    @Autowired AiJobExecution execution;
    @Autowired OnboardingInitializer initializer;
    @Autowired ProductDescriptionService descriptions;


    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        loginAsProfileOne();
    }

    @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void onlyThisPoolUsesTheShortLockWait() {
        assertThat(jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT @@GLOBAL.innodb_lock_wait_timeout", Integer.class))
                .as("server global unchanged").isEqualTo(50);
    }

    /**
     * 세 잠금에서 실제 SQL 1205와 EP-RV-01의 503, 같은 키의 정상 재시도를 확인한다. 세 번째는 공통 AI 접수 게이트다:
     * AUTH-1-1부터 게이트가 {@code creator_profile} 1행에서 V12 {@code ai_job_acceptance_gate} 행으로 바뀌었으므로(AUTH-FINAL)
     * 같은 목적(게이트에서의 시간 초과)을 현재 게이트 행으로 검증한다.
     */
    @ParameterizedTest @ValueSource(strings = {"work_project", "content_document", "ai_job_acceptance_gate"})
    @ExtendWith(OutputCaptureExtension.class)
    void reviewRollsBackOnActualMysql1205(String table, CapturedOutput output) throws Exception {
        var fixture = new ReviewMysqlFixtures(jdbc).document();
        long doc = fixture.documentId();
        descriptions.saveRevision(1L, doc, new RevisionCreateCommand(0L, "유기 그릇", "확정할 본문입니다."));
        long revision = jdbc.queryForObject("SELECT current_revision_id FROM content_document WHERE content_document_id = ?",
                Long.class, doc);
        descriptions.confirm(1L, doc, new ConfirmRevisionCommand(1L, revision));
        var before = reviewRows();
        String path = "/api/documents/" + doc + "/reviews";
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString("{\"expectedVersion\":\"2\",\"contentRevisionId\":\""
                        + revision + "\"}")).build();
        String lock = switch (table) {
            case "work_project" -> "SELECT work_project_id FROM work_project WHERE work_project_id = " + fixture.workId();
            case "content_document" -> "SELECT content_document_id FROM content_document WHERE content_document_id = " + doc;
            case "ai_job_acceptance_gate" -> "SELECT gate_id FROM ai_job_acceptance_gate WHERE gate_id = 1";
            default -> throw new AssertionError(table);
        };
        LockAssertions.whileHeld(tx, () -> jdbc.queryForList(lock + " FOR UPDATE"), () -> {
            var response = session.sendAsync(request);
            try {
                awaitReviewLock(table);
                assertUnavailable(response.get(10, TimeUnit.SECONDS));
            } catch (Exception error) {
                throw new AssertionError("failed to observe lock timeout at " + table, error);
            } finally {
                response.cancel(true);
            }
        });
        assertThat(output.getAll()).contains("ErrorCode: 1205", "Lock wait timeout exceeded").doesNotContain("ErrorCode: 1213");
        assertThat(reviewRows()).isEqualTo(before);
        assertThat(count("ai_job")).isZero();
        assertThat(send(request).statusCode()).isEqualTo(202);
        assertThat(count("ai_job")).isOne();
        assertThat(reviewRows()).isEqualTo(before);
    }

    /** PROCESSLIST의 현재 쿼리로 테스트 트랜잭션과 HTTP 잠금 대기 연결을 구분한다. */
    private void awaitReviewLock(String table) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < end) {
            var ids = jdbc.queryForList("""
                    SELECT ID FROM information_schema.PROCESSLIST
                    WHERE DB = DATABASE() AND ID <> CONNECTION_ID() AND COMMAND = 'Query'
                      AND LOWER(INFO) LIKE ? AND (LOWER(INFO) LIKE '% for %' OR LOWER(INFO) LIKE '% lock in share mode%')
                    """, Long.class, "%from " + table + "%");
            if (!ids.isEmpty()) return;
            TimeUnit.MILLISECONDS.sleep(15);
        }
        throw new AssertionError("review never waited at " + table);
    }

    /** 작업·원문·확정 포인터와 검토 데이터 전체를 확인한다. */
    private List<List<Map<String, Object>>> reviewRows() {
        return List.of("work_project", "content_document", "content_revision", "content_review", "content_review_suggestion")
                .stream().map(table -> jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1")).toList();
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

    // ---- W1-3-5: EP-WR-05 / EP-WR-09 ------------------------------------------------------------------------

    /** Work row or document row held: acceptance and selection time out at that lock, nothing is written. */
    @Test void generationAndSelectionTimeOutAtTheWorkAndDocumentLocks() throws Exception {
        long[] doc = document("lto-gens-0001");
        String[] drafts = drafts(doc[0]);
        Map<String, Object> before = documentRow(doc[0]);
        int jobs = count("ai_job");
        String key = "lto-gen-key-000000000001";

        LockAssertions.whileHeld(tx, () -> works.findByIdAndCreatorProfileIdForUpdate(doc[1], 1L).orElseThrow(), () -> {
            assertUnavailable(timed(generate(doc[0], key, "1")));
            assertUnavailable(timed(select(doc[0], "1", drafts[1])));
        });
        LockAssertions.whileHeld(tx, () -> documents.findProductDescriptionByIdForUpdate(1L, doc[0]).orElseThrow(), () -> {
            assertUnavailable(timed(generate(doc[0], key, "1")));
            assertUnavailable(timed(select(doc[0], "1", drafts[1])));
            assertThat(sendUnchecked(get("/api/documents/" + doc[0])).statusCode()).as("reads do not wait").isEqualTo(200);
        });
        assertThat(documentRow(doc[0])).isEqualTo(before);
        assertThat(count("ai_job")).as("no job from the timed-out acceptances").isEqualTo(jobs);

        HttpResponse<String> accepted = send(generate(doc[0], key, "1"));
        assertThat(accepted.statusCode()).isEqualTo(202);
        assertThat(json(accepted).get("data").get("replayed").asBoolean()).as("the key was never stored").isFalse();
        assertThat(send(select(doc[0], "1", drafts[1])).statusCode()).isEqualTo(200);
    }

    /** The acceptance's own INSERT waits (gap after the last job held) and times out: rolled back, key not stored. */
    @Test void acceptanceInsertTimeoutRollsBackAndTheSameKeyIsAcceptedLater() throws Exception {
        long[] doc = document("lto-gins-0001");
        Map<String, Object> before = documentRow(doc[0]);
        insertJob("lto-seed-key-0000000001", "PRODUCT_DESCRIPTION", "SUCCEEDED");
        long last = jdbc.queryForObject("SELECT MAX(ai_job_id) FROM ai_job", Long.class);
        String key = "lto-gen-key-000000000002";

        LockAssertions.whileHeld(tx, () -> jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE ai_job_id > ? FOR UPDATE", last),
                () -> assertUnavailable(timed(generate(doc[0], key, "0"))));
        assertThat(count("ai_job WHERE idempotency_key = '" + key + "'")).isZero();
        assertThat(documentRow(doc[0])).isEqualTo(before);

        HttpResponse<String> accepted = send(generate(doc[0], key, "0"));
        assertThat(accepted.statusCode()).isEqualTo(202);
        assertThat(json(accepted).get("data").get("replayed").asBoolean()).isFalse();
    }

    /** API 3.6: a same-key request waiting on an uncommitted key times out with 503; sent again it is judged anew. */
    @Test void sameKeyStillBeingProcessedTimesOutAndTheResendIsJudgedAgain() throws Exception {
        long[] doc = document("lto-gkey-0001");
        String key = "lto-gen-key-000000000003";
        LockAssertions.whileHeld(tx, () -> insertJob(key, "ONBOARDING_DIRECTION", "PENDING"),
                () -> assertUnavailable(timed(generate(doc[0], key, "0"))));
        // the holder committed an onboarding job with that key: the resend is another request → 409
        HttpResponse<String> reused = send(generate(doc[0], key, "0"));
        assertThat(reused.statusCode()).isEqualTo(409);
        assertThat(json(reused).get("error").get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(count("ai_job WHERE idempotency_key = '" + key + "'")).isOne();
    }

    /** W1-3-6A: the shared acceptance gate held elsewhere: EP-WR-05 and D-CH-02 time out there (503), nothing stored. */
    @Test void acceptancesTimeOutAtTheSharedGateAndSucceedAfterIt() throws Exception {
        long[] doc = document("lto-gate-0001");
        jdbc.update("UPDATE creator_profile SET creator_name = '작가', work_field = '유기' WHERE creator_profile_id = 1");
        jdbc.update("UPDATE story_answer SET answer_text = '처음 두드린 날의 기억이에요', version = version + 1 "
                + "WHERE question_key = 'ORIGIN'");
        String item = jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'", String.class);
        long profile = jdbc.queryForObject("SELECT version FROM creator_profile WHERE creator_profile_id = 1", Long.class);
        String w1Key = "lto-gate-key-0000000001";
        String aKey = "lto-gate-key-0000000002";

        LockAssertions.whileHeld(tx, () -> jdbc.queryForList(
                "SELECT creator_profile_id FROM creator_profile WHERE creator_profile_id = 1 FOR UPDATE"), () -> {
            assertUnavailable(timed(generate(doc[0], w1Key, "0")));
            assertUnavailable(timed(direction(aKey, item)));
        });
        assertThat(count("ai_job")).isZero();
        assertThat(jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'", String.class))
                .isEqualTo(item);
        assertThat(jdbc.queryForObject("SELECT version FROM creator_profile WHERE creator_profile_id = 1", Long.class))
                .isEqualTo(profile);

        HttpResponse<String> w1 = send(generate(doc[0], w1Key, "0"));
        assertThat(w1.statusCode()).isEqualTo(202);
        assertThat(json(w1).get("data").get("replayed").asBoolean()).isFalse();
        HttpResponse<String> onboarding = send(direction(aKey, item));
        assertThat(onboarding.statusCode()).isEqualTo(202);
        assertThat(json(onboarding).get("data").get("replayed").asBoolean()).isFalse();
    }

    private HttpRequest direction(String key, String version) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/onboarding/choice-items/DIRECTION/generations"))
                .timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString("{\"expectedVersion\":\"" + version + "\"}")).build();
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
        return session.send(request);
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

    /** Two AI drafts accepted at version 0 and run: [0] is current (version 1), [1] stays in the history. */
    private String[] drafts(long doc) throws Exception {
        String[] ids = new String[2];
        String[] jobs = new String[2];
        for (int i = 0; i < 2; i++) {
            HttpResponse<String> accepted = send(generate(doc, "lto-draft-key-00000000" + i + "-" + doc, "0"));
            assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(202);
            jobs[i] = json(accepted).get("data").get("aiJobId").asString();
        }
        for (int i = 0; i < 2; i++) {
            assertThat(execution.run(Long.parseLong(jobs[i]))).isTrue();
            ids[i] = jdbc.queryForObject("SELECT CAST(content_revision_id AS CHAR) FROM content_revision WHERE ai_job_id = ?",
                    String.class, Long.parseLong(jobs[i]));
        }
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR");
        return ids;
    }

    private void insertJob(String key, String purpose, String status) {
        boolean finished = !status.equals("PENDING");
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, product_id, idempotency_key, request_hash, input_snapshot, prompt_version, "
                + "provider, model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, ?, "
                + (purpose.equals("PRODUCT_DESCRIPTION") ? "(SELECT MIN(product_id) FROM product)" : "NULL")
                + ", ?, REPEAT('c', 64), '{}', 'depth-template-v1', 'mock', 'depth-template-v1', ?, ?, ?, ?, ?)",
                purpose, key, status, finished ? TS : null, finished ? TS : null, TS, TS);
    }

    private HttpRequest generate(long doc, String key, String version) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/documents/" + doc + "/generations"))
                .timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString("{\"expectedVersion\":\"" + version + "\"}")).build();
    }

    private HttpRequest select(long doc, String version, String revisionId) {
        return request("PUT", "/api/documents/" + doc + "/current-revision",
                "{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\"" + revisionId + "\"}");
    }
}
