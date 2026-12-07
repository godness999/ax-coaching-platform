package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * W1-3-6B: the whole W1 product description flow in one test, over real HTTP (embedded Tomcat, 127.0.0.1) and the
 * isolated MySQL with the mock provider; jobs are run by the real {@link AiJobExecution} on the test thread (worker
 * off). Every request is an API call (A part D-PD-02/04, D-WK-02/04, D-AI-01, D-RS-01, D-ON-01 and W1 EP-WR-03, 05,
 * 06, 07, 08, 09, 10, 12, 13); the database is read only to compare stored rows.
 *
 * <p>Sequence and expected document version: prepare (0) → draft 1 applied (1) → draft 2 accepted, manual edit (2)
 * → draft 2 arrives late, history only (2) → input change and revert (sourceChanged true, then false again) → select
 * draft 2 (3) → confirm it (4) → draft 3 accepted on the confirmed text, applied as current, confirmed kept (5) →
 * draft 4 accepted, confirm draft 3 first (6) → draft 4 history only (6). Along the way: no duplicate or missing
 * revision number, every result link names the stored version, earlier versions never change, the version moves only
 * with a pointer, a succeeded job is not run twice and its key replays it, and the onboarding results are untouched.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionFinalFlowServerMysqlTest {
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
    @Autowired AiJobExecution execution;
    @Autowired OnboardingInitializer initializer;

    private final Map<Long, Map<String, Object>> frozen = new LinkedHashMap<>();
    private int keys;

    @BeforeEach void resetToStartupRows() throws Exception {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        jdbc.update("UPDATE creator_profile SET workshop_name = '놋 공방', creator_name = '김유기', work_field = '유기' "
                + "WHERE creator_profile_id = 1");
        loginAsProfileOne();
    }

    @AfterEach void cleanRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void wholeFlowFromPreparationToConfirmationKeepsHistoryPointersAndVersions() throws Exception {
        JsonNode results = data(call("GET", "/api/results", null, null, 200));
        JsonNode heads = data(call("GET", "/api/onboarding", null, null, 200)).get("resultHeads");

        // 1. product and work draft (A part APIs)
        JsonNode product = data(call("POST", "/api/products", key(),
                "{\"name\":\"유기 그릇\",\"material\":\"놋쇠\",\"price\":\"38000\",\"productionMethod\":\"방짜\"}", 201));
        String productId = product.get("productId").asString();
        JsonNode work = data(call("POST", "/api/work-projects", key(),
                "{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + productId + "\",\"title\":\"유기 그릇 상세페이지\"}", 201));
        String workId = work.get("workProjectId").asString();
        work = data(call("PATCH", "/api/work-projects/" + workId, null, "{\"expectedVersion\":\""
                + work.get("version").asString() + "\",\"context\":\"선물용\",\"concept\":\"단정함\",\"step\":3}", 200));
        long workVersion = work.get("version").asLong();

        // 2. EP-WR-12, EP-WR-13
        HttpResponse<String> created = call("POST", "/api/work-projects/" + workId + "/document", null, null, 201);
        long doc = Long.parseLong(data(created).get("document").get("contentDocumentId").asString());
        assertThat(created.headers().firstValue("Location")).hasValue("/api/documents/" + doc);
        assertThat(data(call("GET", "/api/work-projects/" + workId + "/document", null, null, 200))
                .get("document").get("document").get("state").asString()).isEqualTo("EMPTY");
        assertDocument(doc, 0, null, null);

        // 3~10. EP-WR-05 → D-AI-01 PENDING → run → SUCCEEDED → link → EP-WR-03/06/07
        String key1 = key();
        long job1 = accept(doc, 0, key1);
        JsonNode pending = job(job1);
        assertThat(pending.get("status").asString()).isEqualTo("PENDING");
        assertThat(pending.get("result").isNull()).isTrue();
        assertDocument(doc, 0, null, null);
        assertThat(execution.run(job1)).isTrue();
        long draft1 = succeeded(job1, doc);
        assertDocument(doc, 1, draft1, null);
        JsonNode detail = data(call("GET", "/api/documents/" + doc, null, null, 200));
        assertThat(detail.get("currentRevision").get("sourceType").asString()).isEqualTo("AI_GENERATED");
        assertThat(detail.get("currentRevision").get("aiJobId").asString()).isEqualTo(Long.toString(job1));
        assertThat(detail.get("currentRevision").get("sourceChanged").asBoolean()).isFalse();
        assertThat(data(call("GET", "/api/documents/" + doc + "/revisions", null, null, 200)).get("items").get(0))
                .isEqualTo(detail.get("currentRevision"));
        freeze(doc);

        // a succeeded job is never run twice; its key replays the job as it is now
        assertThat(execution.run(job1)).isFalse();
        JsonNode replay = data(call("POST", "/api/documents/" + doc + "/generations", key1, "{\"expectedVersion\":\"0\"}", 202));
        assertThat(replay.get("aiJobId").asString()).isEqualTo(Long.toString(job1));
        assertThat(replay.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(replay.get("replayed").asBoolean()).isTrue();

        // 11~12. draft 2 accepted on v1, manual edit wins, draft 2 arrives late → history only
        long job2 = accept(doc, 1, key());
        long manual = save(doc, 1, "직접 고친 제목", "작가가 직접 고친 본문");
        assertDocument(doc, 2, manual, null);
        assertThat(execution.run(job2)).isTrue();
        long draft2 = succeeded(job2, doc);
        assertDocument(doc, 2, manual, null);
        JsonNode late = revision(doc, draft2);
        assertThat(late.get("isCurrent").asBoolean()).isFalse();
        assertThat(late.get("sourceChanged").asBoolean()).isFalse();
        assertFrozen(doc);
        freeze(doc);

        // sourceChanged follows the hashed input values: a product change marks every draft, reverting clears it
        JsonNode changed = data(call("PATCH", "/api/products/" + productId, null, "{\"expectedVersion\":\""
                + product.get("version").asString() + "\",\"material\":\"청동\"}", 200));
        assertThat(revision(doc, draft1).get("sourceChanged").asBoolean()).isTrue();
        assertThat(revision(doc, draft2).get("sourceChanged").asBoolean()).isTrue();
        assertThat(job(job2).get("sourceChanged").asBoolean()).isTrue();
        assertThat(revision(doc, manual).get("sourceChanged").isNull()).isTrue();
        call("PATCH", "/api/products/" + productId, null, "{\"expectedVersion\":\"" + changed.get("version").asString()
                + "\",\"material\":\"놋쇠\"}", 200);
        assertThat(revision(doc, draft2).get("sourceChanged").asBoolean()).isFalse();
        assertDocument(doc, 2, manual, null);

        // 13. EP-WR-09 the late draft, then 14. EP-WR-10
        JsonNode selected = data(call("PUT", "/api/documents/" + doc + "/current-revision", null,
                "{\"expectedVersion\":\"2\",\"contentRevisionId\":\"" + draft2 + "\"}", 200));
        assertThat(selected.get("document").get("currentRevisionId").asString()).isEqualTo(Long.toString(draft2));
        assertDocument(doc, 3, draft2, null);
        assertFrozen(doc);
        JsonNode confirmed = data(call("PUT", "/api/documents/" + doc + "/confirmation", null,
                "{\"expectedVersion\":\"3\",\"contentRevisionId\":\"" + draft2 + "\"}", 200));
        assertThat(confirmed.get("document").get("state").asString()).isEqualTo("CONFIRMED");
        String confirmedAt = confirmed.get("confirmedRevision").get("confirmedAt").asString();
        assertDocument(doc, 4, draft2, draft2);
        freeze(doc);

        // a draft accepted on the confirmed text becomes current, the confirmed pointer and confirmedAt stay
        long job3 = accept(doc, 4, key());
        assertThat(execution.run(job3)).isTrue();
        long draft3 = succeeded(job3, doc);
        assertDocument(doc, 5, draft3, draft2);
        assertThat(revision(doc, draft2).get("confirmedAt").asString()).isEqualTo(confirmedAt);
        assertFrozen(doc);

        // a draft that lands after the author confirmed something else stays in the history
        long job4 = accept(doc, 5, key());
        call("PUT", "/api/documents/" + doc + "/confirmation", null,
                "{\"expectedVersion\":\"5\",\"contentRevisionId\":\"" + draft3 + "\"}", 200);
        freeze(doc);
        assertThat(execution.run(job4)).isTrue();
        long draft4 = succeeded(job4, doc);
        assertDocument(doc, 6, draft3, draft3);
        assertFrozen(doc);

        // 15. final re-read: numbers 1..5 once each, pointers, confirmed history, the onboarding results untouched
        JsonNode page = data(call("GET", "/api/documents/" + doc + "/revisions", null, null, 200));
        List<Integer> numbers = new ArrayList<>();
        page.get("items").forEach(item -> numbers.add(item.get("revisionNo").asInt()));
        assertThat(numbers).containsExactly(5, 4, 3, 2, 1);
        assertThat(page.get("totalElements").asString()).isEqualTo("5");
        assertThat(jdbc.queryForList("SELECT content_revision_id FROM content_revision WHERE content_document_id = ? "
                + "ORDER BY revision_no", Long.class, doc)).containsExactly(draft1, manual, draft2, draft3, draft4);
        JsonNode history = data(call("GET", "/api/documents/" + doc + "/revisions?confirmedOnly=true", null, null, 200));
        List<String> confirmedIds = new ArrayList<>();
        history.get("items").forEach(item -> confirmedIds.add(item.get("contentRevisionId").asString()
                + ":" + item.get("isLatestConfirmed").asBoolean()));
        assertThat(confirmedIds).containsExactly(draft3 + ":true", draft2 + ":false");
        JsonNode finalDetail = data(call("GET", "/api/documents/" + doc, null, null, 200));
        assertThat(finalDetail.get("document").get("state").asString()).isEqualTo("CONFIRMED");
        assertThat(data(call("GET", "/api/work-projects/" + workId + "/document", null, null, 200)).get("document"))
                .isEqualTo(finalDetail);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_job", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_job WHERE status <> 'SUCCEEDED'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT version FROM work_project WHERE work_project_id = ?", Long.class,
                Long.parseLong(workId))).as("W1 never writes the work draft").isEqualTo(workVersion);
        // W2-7 (WU-03 변경): the two confirmations (draft2 then draft3) are results now; nothing before them changed
        // and the pending/unconfirmed versions and the work draft never appear.
        JsonNode resultsAfter = data(call("GET", "/api/results", null, null, 200));
        assertThat(resultsAfter.get("items")).hasSize(results.get("items").size() + 2);
        assertThat(resultsAfter.get("totalElements").asString()).isEqualTo(Integer.toString(results.get("items").size() + 2));
        for (int i = 0; i < results.get("items").size(); i++) {
            assertThat(resultsAfter.get("items").get(i)).isEqualTo(results.get("items").get(i));
        }
        assertThat(resultsAfter.get("items").get(results.get("items").size()).get("resultId").asString()).isEqualTo(Long.toString(draft2));
        assertThat(resultsAfter.get("items").get(results.get("items").size() + 1).get("resultId").asString()).isEqualTo(Long.toString(draft3));
        assertThat(data(call("GET", "/api/onboarding", null, null, 200)).get("resultHeads")).isEqualTo(heads);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    private long accept(long doc, long version, String key) throws Exception {
        HttpResponse<String> response = call("POST", "/api/documents/" + doc + "/generations", key,
                "{\"expectedVersion\":\"" + version + "\"}", 202);
        JsonNode accepted = data(response);
        assertThat(accepted.get("replayed").asBoolean()).isFalse();
        assertThat(response.headers().firstValue("Location")).hasValue(accepted.get("statusUrl").asString());
        return Long.parseLong(accepted.get("aiJobId").asString());
    }

    /** D-AI-01 SUCCEEDED; the link names the job's stored AI version of {@code doc}, which EP-WR-07 returns. */
    private long succeeded(long job, long doc) throws Exception {
        JsonNode status = job(job);
        assertThat(status.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(status.get("errorCode").isNull()).isTrue();
        JsonNode result = status.get("result");
        assertThat(result.get("type").asString()).isEqualTo("CONTENT_REVISION");
        assertThat(result.get("resourceIds").get("contentDocumentId").asString()).isEqualTo(Long.toString(doc));
        long revision = Long.parseLong(result.get("resourceIds").get("contentRevisionId").asString());
        assertThat(jdbc.queryForObject("SELECT content_revision_id FROM content_revision WHERE ai_job_id = ?", Long.class, job))
                .isEqualTo(revision);
        assertThat(result.get("url").asString()).isEqualTo("/api/documents/" + doc + "/revisions/" + revision);
        JsonNode stored = data(call("GET", result.get("url").asString(), null, null, 200));
        assertThat(stored.get("sourceType").asString()).isEqualTo("AI_GENERATED");
        assertThat(stored.get("aiJobId").asString()).isEqualTo(Long.toString(job));
        return revision;
    }

    private long save(long doc, long version, String title, String body) throws Exception {
        JsonNode saved = data(call("POST", "/api/documents/" + doc + "/revisions", null, "{\"expectedVersion\":\"" + version
                + "\",\"title\":\"" + title + "\",\"body\":\"" + body + "\"}", 201));
        assertThat(saved.get("revision").get("sourceType").asString()).isEqualTo("MANUAL_EDIT");
        return Long.parseLong(saved.get("revision").get("contentRevisionId").asString());
    }

    private JsonNode revision(long doc, long revision) throws Exception {
        return data(call("GET", "/api/documents/" + doc + "/revisions/" + revision, null, null, 200));
    }

    private JsonNode job(long job) throws Exception {
        return data(call("GET", "/api/ai-jobs/" + job, null, null, 200));
    }

    /** EP-WR-03 and the row agree on version and pointers. */
    private void assertDocument(long doc, long version, Long current, Long confirmed) throws Exception {
        JsonNode document = data(call("GET", "/api/documents/" + doc, null, null, 200)).get("document");
        assertThat(document.get("version").asString()).isEqualTo(Long.toString(version));
        assertThat(document.get("currentRevisionId").isNull() ? null : Long.parseLong(document.get("currentRevisionId").asString()))
                .isEqualTo(current);
        assertThat(document.get("confirmedRevisionId").isNull() ? null
                : Long.parseLong(document.get("confirmedRevisionId").asString())).isEqualTo(confirmed);
        Map<String, Object> row = jdbc.queryForMap("SELECT version, current_revision_id, confirmed_revision_id "
                + "FROM content_document WHERE content_document_id = ?", doc);
        assertThat(row.get("version")).isEqualTo(version);
        assertThat(row.get("current_revision_id")).isEqualTo(current);
        assertThat(row.get("confirmed_revision_id")).isEqualTo(confirmed);
    }

    /** Remembers every stored version row of {@code doc} as it is now. */
    private void freeze(long doc) {
        for (Map<String, Object> row : jdbc.queryForList("SELECT * FROM content_revision WHERE content_document_id = ?", doc)) {
            frozen.put(((Number) row.get("content_revision_id")).longValue(), row);
        }
    }

    /** Every remembered version row is byte for byte what it was (no UPDATE of title, body, source, confirmedAt). */
    private void assertFrozen(long doc) {
        for (var entry : frozen.entrySet()) {
            assertThat(jdbc.queryForMap("SELECT * FROM content_revision WHERE content_revision_id = ?", entry.getKey()))
                    .as("version " + entry.getKey()).isEqualTo(entry.getValue());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT revision_no) = COUNT(*) FROM content_revision "
                + "WHERE content_document_id = ?", Boolean.class, doc)).isTrue();
    }

    private HttpResponse<String> call(String method, String path, String idempotencyKey, String json, int expected)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) builder.header("Content-Type", "application/json");
        if (idempotencyKey != null) builder.header("Idempotency-Key", idempotencyKey);
        HttpResponse<String> response = session.send(builder.build());
        assertThat(response.statusCode()).as(method + " " + path + " → " + response.body()).isEqualTo(expected);
        return response;
    }

    private JsonNode data(HttpResponse<String> response) {
        return mapper.readTree(response.body()).get("data");
    }

    private String key() {
        return "final-flow-" + System.nanoTime() + "-" + (++keys);
    }
}
