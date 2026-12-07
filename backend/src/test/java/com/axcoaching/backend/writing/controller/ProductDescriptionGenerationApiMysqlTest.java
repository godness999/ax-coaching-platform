package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationRequest;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.RequestBuilder;

/**
 * W1-3-5: EP-WR-05 (AI draft acceptance) and EP-WR-09 (select an AI draft) full stack (servlet filter → controller →
 * service → MySQL) against the isolated {@code ax_coaching_isolated_test} schema only. {@code ai.provider=mock}, the
 * worker is off and accepted jobs are run on the test thread through the real {@link AiJobExecution}: no network, no
 * BAZE call. Work drafts are made ready through D-WK-02/04, documents through EP-WR-12; every write is checked by later
 * GETs and the tables. Concurrency over real connections is in {@code ProductDescriptionGenerationServerMysqlTest}
 * and {@code ProductDescriptionAcceptanceConcurrencyMysqlTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionGenerationApiMysqlTest {
    private static final String STAMP = "2026-11-27 00:00:00.000000";

    @Autowired MockMvc mvc;

    /** AUTH-FINAL: 시작 초기화가 만든 프로필 1에 붙인 시험 계정의 실제 로그인 세션. 모든 업무 요청에 세션·문맥·CSRF를 붙인다. */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private AuthMockMvc auth;

    /** 행 초기화 뒤 프로필 1에 새 시험 계정을 붙이고 실제 인증 API(CSRF → 로그인 → CSRF 재조회)로 로그인한다. */
    private void loginAsProfileOne() throws Exception {
        TestAccounts.resetLoginLimits(limits);
        auth = AuthMockMvc.login(mvc, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("m1")),
                TestAccounts.PASSWORD);
    }

    /** 이 시험의 로그인 세션으로 요청한다(인증·CSRF 검사를 그대로 거친다). */
    private ResultActions authed(RequestBuilder request) throws Exception {
        return mvc.perform(auth.on(request));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired TransactionTemplate tx;
    @Autowired ResultRecorder recorder;
    @Autowired AiJobExecution execution;
    @Autowired AiProperties properties;
    @Autowired OnboardingInitializer initializer;

    private int keys;

    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        loginAsProfileOne();
    }

    @AfterEach void resetToStartupRows() {
        properties.setProvider("mock");
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void contextUsesTheMockProviderOnly() {
        assertThat(properties.getProvider()).isEqualTo("mock");
        assertThat(properties.isWorkerEnabled()).isFalse();
    }

    // ---- 11. accept → status → run → read → select → confirm ------------------------------------------------

    @Test void acceptRunReadSelectAndConfirm() throws Exception {
        String doc = prepare(readyWork(product("gen-api-p-0001"), "gen-api-w-000000001"));
        Map<String, Object> emptyRow = documentRow(doc);

        // 1~3. acceptance: 202 + Location, PENDING job, document untouched
        String key = key();
        MvcResult accepted = generate(doc, key, "0").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.purpose").value("PRODUCT_DESCRIPTION"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.pollAfterMs").value(2000))
                .andExpect(jsonPath("$.data.replayed").value(false))
                .andExpect(jsonPath("$.meta.replayed").value(false)).andReturn();
        String jobId = data(accepted).get("aiJobId").asString();
        assertThat(accepted.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo("/api/ai-jobs/" + jobId)
                .isEqualTo(data(accepted).get("statusUrl").asString());
        Map<String, Object> job = jobRow(jobId);
        assertThat(job).containsEntry("purpose", "PRODUCT_DESCRIPTION").containsEntry("status", "PENDING")
                .containsEntry("provider", "mock").containsEntry("model_name", "depth-template-v1")
                .containsEntry("prompt_version", "product-description-template-v1")
                .containsEntry("idempotency_key", key).containsEntry("snapshot_schema_version", 1)
                .containsEntry("request_hash", ProductDescriptionGenerationRequest.requestHash(Long.parseLong(doc), 0));
        assertThat(((Number) job.get("product_id")).longValue()).isEqualTo(productOf(doc));
        JsonNode snapshot = mapper.readTree((String) job.get("input_snapshot"));
        assertThat(snapshot.get("target").get("contentDocumentId").asString()).isEqualTo(doc);
        assertThat(snapshot.get("target").get("expectedDocumentVersion").asString()).isEqualTo("0");
        assertThat(snapshot.get("target").get("currentRevisionId").isNull()).isTrue();
        assertThat(snapshot.get("sources").get("product").get("values").get("name").asString()).isEqualTo("유기 그릇");
        assertThat(snapshot.get("inputHash").asString()).matches("[0-9a-f]{64}");
        assertThat(documentRow(doc)).as("acceptance writes no document state").isEqualTo(emptyRow);
        assertThat(rows("content_revision WHERE content_document_id = " + doc)).isZero();

        // 4. D-AI-01 before the run
        authed(get("/api/ai-jobs/" + jobId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.purpose").value("PRODUCT_DESCRIPTION"))
                .andExpect(jsonPath("$.data.productId").value(Long.toString(productOf(doc))))
                .andExpect(jsonPath("$.data.simulated").value(true))
                .andExpect(jsonPath("$.data.result").doesNotExist());

        // 5~6. the mock worker step on this thread, then the result
        assertThat(execution.run(Long.parseLong(jobId))).isTrue();
        JsonNode status = data(authed(get("/api/ai-jobs/" + jobId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.result.type").value("CONTENT_REVISION")).andReturn());
        String draft = status.get("result").get("resourceIds").get("contentRevisionId").asString();
        assertThat(status.get("result").get("url").asString()).isEqualTo("/api/documents/" + doc + "/revisions/" + draft);

        // 7. EP-WR-03 / 06 / 07 agree
        JsonNode detail = data(authed(get("/api/documents/" + doc)).andExpect(status().isOk()).andReturn());
        assertThat(detail.get("document").get("currentRevisionId").asString()).isEqualTo(draft);
        assertThat(detail.get("document").get("version").asString()).isEqualTo("1");
        assertThat(detail.get("document").get("state").asString()).isEqualTo("DRAFT");
        JsonNode current = detail.get("currentRevision");
        assertThat(current.get("sourceType").asString()).isEqualTo("AI_GENERATED");
        assertThat(current.get("aiJobId").asString()).isEqualTo(jobId);
        assertThat(current.get("sourceChanged").asBoolean()).isFalse();
        JsonNode version = data(authed(get(status.get("result").get("url").asString())).andExpect(status().isOk()).andReturn());
        assertThat(version).isEqualTo(current);
        JsonNode list = data(authed(get("/api/documents/" + doc + "/revisions")).andExpect(status().isOk()).andReturn());
        assertThat(list.get("items").get(0)).isEqualTo(current);

        // the same key again: the same job, now SUCCEEDED, without a second job or a document change
        Map<String, Object> afterRun = documentRow(doc);
        generate(doc, key, "0").andExpect(status().isAccepted())
                .andExpect(header().string(HttpHeaders.LOCATION, "/api/ai-jobs/" + jobId))
                .andExpect(jsonPath("$.data.aiJobId").value(jobId))
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.pollAfterMs").value(0))
                .andExpect(jsonPath("$.data.replayed").value(true))
                .andExpect(jsonPath("$.meta.replayed").value(true));
        assertThat(rows("ai_job")).isOne();
        assertThat(documentRow(doc)).isEqualTo(afterRun);

        // 8. an edit makes the draft history; EP-WR-09 brings it back without copying it
        String edit = save(doc, "1", "직접 쓴 제목", "직접 쓴 본문");
        List<Map<String, Object>> versionsBefore = revisionRows(doc);
        JsonNode selected = data(select(doc, "2", draft).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.meta.replayed").value(false)).andReturn());
        assertThat(selected.get("document").get("currentRevisionId").asString()).isEqualTo(draft);
        assertThat(selected.get("document").get("version").asString()).isEqualTo("3");
        assertThat(selected.get("currentRevision").get("contentRevisionId").asString()).isEqualTo(draft);
        assertThat(revisionRows(doc)).as("no version created or changed").isEqualTo(versionsBefore);

        // 9. EP-WR-10 confirms the selected draft
        JsonNode confirmed = data(authed(put("/api/documents/" + doc + "/confirmation").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"3\",\"contentRevisionId\":\"" + draft + "\"}")).andExpect(status().isOk()).andReturn());
        assertThat(confirmed.get("document").get("state").asString()).isEqualTo("CONFIRMED");

        // 10. re-read: AI draft current and confirmed, the edit in the history, D-AI-01 unchanged
        JsonNode reread = data(authed(get("/api/documents/" + doc)).andExpect(status().isOk()).andReturn());
        assertThat(reread).isEqualTo(confirmed);
        assertThat(reread.get("confirmedRevision").get("contentRevisionId").asString()).isEqualTo(draft);
        assertThat(reread.get("confirmedRevision").get("confirmedAt").isString()).isTrue();
        assertThat(reread.get("document").get("version").asString()).isEqualTo("4");
        JsonNode editVersion = data(authed(get("/api/documents/" + doc + "/revisions/" + edit)).andReturn());
        assertThat(editVersion.get("isCurrent").asBoolean()).isFalse();
        assertThat(editVersion.get("sourceType").asString()).isEqualTo("MANUAL_EDIT");
        assertThat(rows("content_revision WHERE content_document_id = " + doc)).isEqualTo(2);
        assertThat(rows("ai_job")).isOne();
    }

    // ---- EP-WR-05 idempotency over the real tables ---------------------------------------------------------

    @Test void sameKeyOtherRequestIs409AndDifferentKeysMakeSeveralJobs() throws Exception {
        String doc = prepare(readyWork(product("gen-api-p-0002"), "gen-api-w-000000002"));
        String other = prepare(readyWork(product("gen-api-p-0003"), "gen-api-w-000000003"));
        String key = key();
        String jobId = data(generate(doc, key, "0").andExpect(status().isAccepted()).andReturn()).get("aiJobId").asString();

        error(generate(doc, key, "1"), 409, "IDEMPOTENCY_KEY_REUSED");
        error(generate(other, key, "0"), 409, "IDEMPOTENCY_KEY_REUSED");
        // keys are case-sensitive: the upper-cased key is another key
        String upper = data(generate(doc, key.toUpperCase(), "0").andExpect(status().isAccepted()).andReturn())
                .get("aiJobId").asString();
        String third = data(generate(doc, key(), "0").andExpect(status().isAccepted()).andReturn()).get("aiJobId").asString();
        assertThat(List.of(jobId, upper, third)).doesNotHaveDuplicates();
        assertThat(rows("ai_job")).isEqualTo(3);
        assertThat(rows("ai_job WHERE status = 'PENDING' AND purpose = 'PRODUCT_DESCRIPTION'")).isEqualTo(3);
        assertThat(documentRow(doc)).containsEntry("version", 0L).containsEntry("current_revision_id", null);
        assertThat(rows("content_revision")).isZero();
    }

    @Test void failedAndCancelledJobsAreReplayedAsTheyEnded() throws Exception {
        String doc = prepare(readyWork(product("gen-api-p-0004"), "gen-api-w-000000004"));
        String cancelKey = key();
        String cancelled = data(generate(doc, cancelKey, "0").andReturn()).get("aiJobId").asString();
        authed(post("/api/ai-jobs/" + cancelled + "/cancellation")).andExpect(status().isOk());
        generate(doc, cancelKey, "0").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.aiJobId").value(cancelled))
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.replayed").value(true));

        String failKey = key();
        String failing = data(generate(doc, failKey, "0").andReturn()).get("aiJobId").asString();
        // the provider recorded in the job is gone at execution time: FAILED / PROVIDER_UNAVAILABLE, no version
        jdbc.update("UPDATE ai_job SET prompt_version = 'product-description-template-v0' WHERE ai_job_id = ?", Long.parseLong(failing));
        execution.run(Long.parseLong(failing));
        authed(get("/api/ai-jobs/" + failing)).andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errorCode").value("PROVIDER_UNAVAILABLE"));
        generate(doc, failKey, "0").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.pollAfterMs").value(0))
                .andExpect(jsonPath("$.data.replayed").value(true));
        assertThat(rows("ai_job")).isEqualTo(2);
        assertThat(rows("content_revision")).as("failed and cancelled jobs make no version").isZero();
        // a 'retry' is a new key and a new job
        generate(doc, key(), "0").andExpect(status().isAccepted()).andExpect(jsonPath("$.data.replayed").value(false));
    }

    @Test void replayIgnoresLaterChangesOfVersionProductAndProvider() throws Exception {
        String doc = prepare(readyWork(product("gen-api-p-0005"), "gen-api-w-000000005"));
        String key = key();
        String jobId = data(generate(doc, key, "0").andReturn()).get("aiJobId").asString();
        save(doc, "0", "제목", "본문");                                     // document version 1 now
        patchWork(workOf(doc), "{\"expectedVersion\":\"1\",\"productId\":null}").andExpect(status().isOk());
        properties.setProvider(null);

        generate(doc, key, "0").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.aiJobId").value(jobId))
                .andExpect(jsonPath("$.data.replayed").value(true));
        // a new key gets the current checks, in contract order
        error(generate(doc, key(), "0"), 409, "VERSION_CONFLICT")
                .andExpect(jsonPath("$.error.details.resourceType").value("CONTENT_DOCUMENT"))
                .andExpect(jsonPath("$.error.details.currentVersion").value("1"));
        error(generate(doc, key(), "1"), 409, "WORK_PRODUCT_CHANGED")
                .andExpect(jsonPath("$.error.details.workProductId").isEmpty());
        assertThat(rows("ai_job")).isOne();
    }

    // ---- EP-WR-05 errors --------------------------------------------------------------------------------

    @Test void unknownAndNonW1DocumentsAre404() throws Exception {
        long result = resultDocument();
        error(generate(Long.toString(result), key(), "0"), 404, "RESOURCE_NOT_FOUND");
        error(generate("999999999", key(), "0"), 404, "RESOURCE_NOT_FOUND");
        error(select(Long.toString(result), "0", "1"), 404, "RESOURCE_NOT_FOUND");
        error(select("999999999", "0", "1"), 404, "RESOURCE_NOT_FOUND");
        assertThat(rows("ai_job")).isZero();
    }

    @Test void insufficientInputIsJudgedFromTheStoredProduct() throws Exception {
        long product = product("gen-api-p-0006");
        String doc = prepare(readyWork(product, "gen-api-w-000000006"));
        jdbc.update("UPDATE product SET name = NULL WHERE product_id = ?", product);
        error(generate(doc, key(), "0"), 422, "INSUFFICIENT_INPUT")
                .andExpect(jsonPath("$.error.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("productName"))
                .andExpect(jsonPath("$.error.fieldErrors[0].code").value("INSUFFICIENT_INPUT"));
        jdbc.update("UPDATE product SET material = NULL, production_method = NULL, description = '   ' WHERE product_id = ?", product);
        error(generate(doc, key(), "0"), 422, "INSUFFICIENT_INPUT")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("productName"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("productDetail"));
        jdbc.update("UPDATE product SET name = '유기 그릇', description = '매일 쓰는 그릇' WHERE product_id = ?", product);
        generate(doc, key(), "0").andExpect(status().isAccepted());
        assertThat(rows("ai_job")).isOne();
    }

    @Test void providerQueueRateAndSnapshotLimits() throws Exception {
        long product = product("gen-api-p-0007");
        String doc = prepare(readyWork(product, "gen-api-w-000000007"));

        properties.setProvider(null);
        error(generate(doc, key(), "0"), 503, "AI_NOT_CONFIGURED");
        properties.setProvider("baze");   // no key/model in this context: never replaced by the mock
        error(generate(doc, key(), "0"), 503, "AI_NOT_CONFIGURED");
        properties.setProvider("mock");
        assertThat(rows("ai_job")).isZero();

        // 10 unfinished jobs (any purpose) → queue full; the onboarding and W1 limits are one
        for (int i = 0; i < 10; i++) otherJob("PENDING", "UTC_TIMESTAMP(6) - INTERVAL 1 HOUR");
        error(generate(doc, key(), "0"), 503, "AI_QUEUE_FULL");

        // 5 jobs in the last 60 s → 429 with Retry-After
        jdbc.update("DELETE FROM ai_job");
        for (int i = 0; i < 5; i++) otherJob("PENDING", "UTC_TIMESTAMP(6) - INTERVAL 30 SECOND");
        MvcResult limited = error(generate(doc, key(), "0"), 429, "AI_RATE_LIMITED").andReturn();
        int retryAfter = Integer.parseInt(limited.getResponse().getHeader(HttpHeaders.RETRY_AFTER));
        assertThat(retryAfter).isBetween(1, 31);
        assertThat(data(limited)).isNull();
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR, updated_at = updated_at - INTERVAL 1 HOUR");
        generate(doc, key(), "0").andExpect(status().isAccepted());

        // over 256 KiB of stored inputs → 422, no job
        String text = "가".repeat(21_000);   // 63,000 UTF-8 bytes per TEXT column
        jdbc.update("UPDATE product SET production_method = ?, description = ? WHERE product_id = ?", text, text, product);
        jdbc.update("UPDATE creator_profile SET representative_works = ?, production_method = ? WHERE creator_profile_id = 1",
                text, text);
        jdbc.update("UPDATE work_project SET context = ? WHERE work_project_id = ?", text, Long.parseLong(workOf(doc)));
        long before = rows("ai_job");
        error(generate(doc, key(), "0"), 422, "INPUT_TOO_LARGE");
        assertThat(rows("ai_job")).isEqualTo(before);
    }

    // ---- EP-WR-09 ---------------------------------------------------------------------------------------

    @Test void selectionRulesOverTheRealTables() throws Exception {
        long product = product("gen-api-p-0008");
        String doc = prepare(readyWork(product, "gen-api-w-000000008"));
        String other = prepare(readyWork(product("gen-api-p-0009"), "gen-api-w-000000009"));
        String manual = save(doc, "0", "직접 쓴 제목", "직접 쓴 본문");
        authed(put("/api/documents/" + doc + "/confirmation").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"1\",\"contentRevisionId\":\"" + manual + "\"}")).andExpect(status().isOk());
        String confirmedAt = confirmedAt(manual);
        // an AI draft accepted at version 2, then the inputs change and the author edits again: it lands in history
        String jobId = data(generate(doc, key(), "2").andReturn()).get("aiJobId").asString();
        jdbc.update("UPDATE product SET material = '구리와 주석' WHERE product_id = ?", product);
        String later = save(doc, "2", "나중 제목", "나중 본문");
        assertThat(execution.run(Long.parseLong(jobId))).isTrue();
        String draft = data(authed(get("/api/ai-jobs/" + jobId)).andReturn()).get("result").get("resourceIds")
                .get("contentRevisionId").asString();
        Map<String, Object> row = documentRow(doc);
        assertThat(row).containsEntry("version", 3L);
        assertThat(row.get("current_revision_id").toString()).isEqualTo(later);
        String otherDraft = otherDocumentDraft(other);

        error(select(doc, "3", otherDraft), 404, "RESOURCE_NOT_FOUND");
        error(select(doc, "3", "999999999"), 404, "RESOURCE_NOT_FOUND");
        error(select(doc, "2", draft), 409, "VERSION_CONFLICT").andExpect(jsonPath("$.error.details.currentVersion").value("3"));
        error(select(doc, "3", manual), 422, "REVISION_NOT_AI_GENERATED");
        error(select(doc, "3", later), 422, "REVISION_NOT_AI_GENERATED");
        assertThat(documentRow(doc)).isEqualTo(row);

        // the stale draft (sourceChanged=true) can still be chosen explicitly
        List<Map<String, Object>> versions = revisionRows(doc);
        JsonNode selected = data(select(doc, "3", draft).andExpect(status().isOk()).andReturn());
        assertThat(selected.get("currentRevision").get("contentRevisionId").asString()).isEqualTo(draft);
        assertThat(selected.get("currentRevision").get("sourceChanged").asBoolean()).isTrue();
        assertThat(selected.get("confirmedRevision").get("contentRevisionId").asString()).isEqualTo(manual);
        assertThat(selected.get("document").get("state").asString()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(selected.get("document").get("version").asString()).isEqualTo("4");
        assertThat(revisionRows(doc)).as("no version created, title/body/confirmedAt unchanged").isEqualTo(versions);
        assertThat(confirmedAt(manual)).isEqualTo(confirmedAt);

        // already current with the same version: no-op 200, version and updated_at kept
        Map<String, Object> selectedRow = documentRow(doc);
        assertThat(data(select(doc, "4", draft).andExpect(status().isOk()).andReturn())).isEqualTo(selected);
        assertThat(documentRow(doc)).isEqualTo(selectedRow);
        error(select(doc, "3", draft), 409, "VERSION_CONFLICT");

        // work product changed → 409, then restored → allowed again
        patchWork(workOf(doc), "{\"expectedVersion\":\"1\",\"productId\":null}").andExpect(status().isOk());
        error(select(doc, "4", later), 409, "WORK_PRODUCT_CHANGED");   // product before the source type
        error(select(doc, "4", draft), 409, "WORK_PRODUCT_CHANGED");
        error(generate(doc, key(), "4"), 409, "WORK_PRODUCT_CHANGED");
        assertThat(documentRow(doc)).isEqualTo(selectedRow);
        patchWork(workOf(doc), "{\"expectedVersion\":\"2\",\"productId\":\"" + product + "\"}").andExpect(status().isOk());
        select(doc, "4", draft).andExpect(status().isOk());
        assertThat(rows("ai_job")).isEqualTo(2);
    }

    @Test void aiDraftIsNotAResultUntilConfirmedAndHeadsStayOnboardingOnly() throws Exception {
        resultDocument();
        String results = authed(get("/api/results")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode heads = mapper.readTree(authed(get("/api/onboarding")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString()).get("data").get("resultHeads");

        String doc = prepare(readyWork(product("gen-api-p-0010"), "gen-api-w-000000010"));
        String jobId = data(generate(doc, key(), "0").andReturn()).get("aiJobId").asString();
        execution.run(Long.parseLong(jobId));
        String draft = data(authed(get("/api/ai-jobs/" + jobId)).andReturn()).get("result").get("resourceIds")
                .get("contentRevisionId").asString();
        assertThat(withoutRequestId(authed(get("/api/results")).andReturn().getResponse().getContentAsString()))
                .as("an unconfirmed AI draft is not a result").isEqualTo(withoutRequestId(results));
        authed(put("/api/documents/" + doc + "/confirmation").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"1\",\"contentRevisionId\":\"" + draft + "\"}")).andExpect(status().isOk());

        JsonNode before = mapper.readTree(results).get("data").get("items");
        JsonNode after = mapper.readTree(authed(get("/api/results")).andReturn().getResponse().getContentAsString())
                .get("data").get("items");
        assertThat(after).hasSize(before.size() + 1);
        for (int i = 0; i < before.size(); i++) assertThat(after.get(i)).as("onboarding result " + i).isEqualTo(before.get(i));
        JsonNode added = after.get(after.size() - 1);
        assertThat(added.get("resultId").asString()).isEqualTo(draft);
        assertThat(added.get("documentType").asString()).isEqualTo("PRODUCT_DESCRIPTION");
        assertThat(added.get("resultSource").isNull()).isTrue();
        assertThat(added.get("sourceType").asString()).isEqualTo("AI_GENERATED");
        assertThat(added.get("latestConfirmed").asBoolean()).isTrue();
        assertThat(mapper.readTree(authed(get("/api/onboarding")).andReturn().getResponse().getContentAsString())
                .get("data").get("resultHeads")).isEqualTo(heads);
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private String key() {
        return "gen-api-key-" + System.nanoTime() + "-" + (++keys);
    }

    private ResultActions generate(String doc, String key, String version) throws Exception {
        return authed(post("/api/documents/" + doc + "/generations").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":\"" + version + "\"}"));
    }

    private ResultActions select(String doc, String version, String revision) throws Exception {
        return authed(put("/api/documents/" + doc + "/current-revision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\"" + revision + "\"}"));
    }

    private String save(String doc, String version, String title, String body) throws Exception {
        MvcResult saved = authed(post("/api/documents/" + doc + "/revisions").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("expectedVersion", version, "title", title, "body", body))))
                .andExpect(status().isCreated()).andReturn();
        return data(saved).get("revision").get("contentRevisionId").asString();
    }

    /** An AI draft of another document, made through EP-WR-05 and the mock run. */
    private String otherDocumentDraft(String other) throws Exception {
        String jobId = data(generate(other, key(), "0").andReturn()).get("aiJobId").asString();
        execution.run(Long.parseLong(jobId));
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR, updated_at = updated_at - INTERVAL 1 HOUR");
        return data(authed(get("/api/ai-jobs/" + jobId)).andReturn()).get("result").get("resourceIds")
                .get("contentRevisionId").asString();
    }

    private String prepare(String work) throws Exception {
        return data(authed(post("/api/work-projects/" + work + "/document")).andExpect(status().isCreated())
                .andReturn()).get("document").get("contentDocumentId").asString();
    }

    /** A DETAIL_PAGE draft created and advanced to step 3 through D-WK-02/04 (version 1). */
    private String readyWork(long product, String key) throws Exception {
        MvcResult created = authed(post("/api/work-projects").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\",\"title\":\"유기 그릇 상세페이지\"}"))
                .andExpect(status().isCreated()).andReturn();
        String id = data(created).get("workProjectId").asString();
        patchWork(id, "{\"expectedVersion\":\"0\",\"context\":\"손으로 두드린 결\",\"concept\":\"사용 장면 중심\",\"step\":3}")
                .andExpect(status().isOk());
        return id;
    }

    private ResultActions patchWork(String id, String body) throws Exception {
        return authed(patch("/api/work-projects/" + id).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long resultDocument() {
        tx.executeWithoutResult(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서",
                "차분한 말투", "result-v1", Instant.parse("2026-11-27T00:00:00Z")));
        return jdbc.queryForObject("SELECT content_document_id FROM content_document WHERE result_source = 'BRAND_DOCUMENT'",
                Long.class);
    }

    /** An onboarding-purpose job row (no product), for the shared queue and rate counts. */
    private void otherJob(String status, String createdAt) {
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider, "
                + "model_name, status, created_at, updated_at) VALUES (1, 'ONBOARDING_DIRECTION', ?, REPEAT('d', 64), '{}', "
                + "'depth-template-v1', 'mock', 'depth-template-v1', ?, " + createdAt + ", " + createdAt + ")", key(), status);
    }

    private String workOf(String doc) {
        return jdbc.queryForObject("SELECT work_project_id FROM content_document WHERE content_document_id = ?",
                Long.class, Long.parseLong(doc)).toString();
    }

    private long productOf(String doc) {
        return jdbc.queryForObject("SELECT product_id FROM content_document WHERE content_document_id = ?",
                Long.class, Long.parseLong(doc));
    }

    private Map<String, Object> jobRow(String id) {
        return jdbc.queryForMap("SELECT * FROM ai_job WHERE ai_job_id = ?", Long.parseLong(id));
    }

    private Map<String, Object> documentRow(String id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, updated_at "
                + "FROM content_document WHERE content_document_id = ?", Long.parseLong(id));
    }

    private List<Map<String, Object>> revisionRows(String doc) {
        return jdbc.queryForList("SELECT * FROM content_revision WHERE content_document_id = ? ORDER BY content_revision_id",
                Long.parseLong(doc));
    }

    private String confirmedAt(String revision) {
        return jdbc.queryForObject("SELECT DATE_FORMAT(confirmed_at, '%Y-%m-%d %H:%i:%s.%f') FROM content_revision "
                + "WHERE content_revision_id = ?", String.class, Long.parseLong(revision));
    }

    private int rows(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private static String withoutRequestId(String body) {
        return body.replaceAll("\"requestId\":\"[^\"]*\"", "");
    }

    private static ResultActions error(ResultActions actions, int status, String code) throws Exception {
        return actions.andExpect(status().is(status)).andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    private long product(String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 120000, ?, REPEAT('a', 64), ?, ?)",
                key, STAMP, STAMP);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }
}
