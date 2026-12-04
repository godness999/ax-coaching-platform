package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.time.Instant;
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
 * EP-WR-12/13/03 full stack (servlet filter → controller → service → MySQL) against the isolated
 * {@code ax_coaching_isolated_test} schema only. Work drafts are prepared through the real D-WK-02/04
 * routes; every write is checked by later GETs and the table itself. Concurrency stress and the
 * onboarding-root confirmation APIs are W1-1-6.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionApiMysqlTest {
    private static final String STAMP = "2026-11-26 00:00:00.000000";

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
    @Autowired OnboardingInitializer initializer;

    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        loginAsProfileOne();
    }

    @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void documentIsPreparedOnceAndServedByBothReadRoutes() throws Exception {
        long product = product("doc-api-product-00001", "놋쇠", "120000");
        String work = readyWork(product, "doc-api-work-000000001");
        JsonNode workBefore = data(authed(get("/api/work-projects/" + work)).andReturn());

        authed(get(workDocument(work))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.workProjectId").value(work))
                .andExpect(jsonPath("$.data.document").value((Object) null));
        assertThat(rows("content_document")).as("reading creates nothing").isZero();

        MvcResult created = authed(post(workDocument(work))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.meta.replayed").value(false)).andReturn();
        JsonNode first = data(created);
        String documentId = first.get("document").get("contentDocumentId").asString();
        assertThat(created.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo("/api/documents/" + documentId);
        assertThat(first.get("document").get("state").asString()).isEqualTo("EMPTY");
        assertThat(first.get("document").get("version").asString()).isEqualTo("0");
        assertThat(first.get("document").get("productId").asString()).isEqualTo(Long.toString(product));
        assertThat(first.get("document").get("createdAt").asString()).matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{6}Z");
        assertThat(first.get("currentRevision").isNull()).isTrue();
        assertThat(first.get("confirmedRevision").isNull()).isTrue();

        MvcResult again = authed(post(workDocument(work)).contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.meta.replayed").value(false)).andReturn();
        assertThat(data(again)).isEqualTo(first);

        assertThat(data(authed(get(workDocument(work))).andExpect(status().isOk()).andReturn()).get("document"))
                .as("EP-WR-13").isEqualTo(first);
        assertThat(data(authed(get(created.getResponse().getHeader(HttpHeaders.LOCATION))).andExpect(status().isOk())
                .andReturn())).as("EP-WR-03 at the Location").isEqualTo(first);
        assertThat(rows("content_document WHERE work_project_id = " + work)).isOne();
        assertThat(data(authed(get("/api/work-projects/" + work)).andReturn()))
                .as("the work draft is not written").isEqualTo(workBefore);
    }

    @Test void anotherWorkDraftOfTheSameProductGetsItsOwnDocument() throws Exception {
        long product = product("doc-api-product-00002", "놋쇠", "1000");
        String a = readyWork(product, "doc-api-work-000000002");
        String b = readyWork(product, "doc-api-work-000000003");
        String docA = documentIdOf(authed(post(workDocument(a))).andExpect(status().isCreated()).andReturn());
        String docB = documentIdOf(authed(post(workDocument(b))).andExpect(status().isCreated()).andReturn());

        assertThat(docA).isNotEqualTo(docB);
        authed(get(workDocument(b))).andExpect(jsonPath("$.data.document.document.contentDocumentId").value(docB));
        authed(get("/api/documents/" + docA)).andExpect(jsonPath("$.data.document.workProjectId").value(a));
        assertThat(rows("content_document WHERE product_id = " + product)).isEqualTo(2);
    }

    @Test void changedAndClearedWorkProductIs409OnPreparationButStillReadable() throws Exception {
        long product = product("doc-api-product-00003", "놋쇠", "1000");
        long other = product("doc-api-product-00004", "은", "2000");
        String work = readyWork(product, "doc-api-work-000000004");
        String documentId = documentIdOf(authed(post(workDocument(work))).andExpect(status().isCreated()).andReturn());

        patchWork(work, "{\"expectedVersion\":\"1\",\"productId\":\"" + other + "\"}").andExpect(status().isOk());
        error(authed(post(workDocument(work))), 409, "WORK_PRODUCT_CHANGED")
                .andExpect(jsonPath("$.error.details.documentProductId").value(Long.toString(product)))
                .andExpect(jsonPath("$.error.details.workProductId").value(Long.toString(other)));
        authed(get(workDocument(work))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.document.document.productMatchesWork").value(false))
                .andExpect(jsonPath("$.data.document.document.productId").value(Long.toString(product)));

        patchWork(work, "{\"expectedVersion\":\"2\",\"productId\":null}").andExpect(status().isOk());
        String cleared = error(authed(post(workDocument(work))), 409, "WORK_PRODUCT_CHANGED")
                .andExpect(jsonPath("$.error.details.documentProductId").value(Long.toString(product)))
                .andExpect(jsonPath("$.error.details.workProductId").value((Object) null))
                .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(cleared).get("error").get("details").has("workProductId")).as("key kept").isTrue();
        authed(get("/api/documents/" + documentId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.document.productMatchesWork").value(false));

        patchWork(work, "{\"expectedVersion\":\"3\",\"productId\":\"" + product + "\"}").andExpect(status().isOk());
        authed(post(workDocument(work))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.document.contentDocumentId").value(documentId))
                .andExpect(jsonPath("$.data.document.productMatchesWork").value(true));
        assertThat(rows("content_document")).isOne();
    }

    @Test void unmetConditionsAre422AndStoreNothing() throws Exception {
        long product = product("doc-api-product-00005", "놋쇠", "1000");
        String print = created("{\"workType\":\"PRINT\",\"productId\":\"" + product + "\",\"title\":\"작업\"}", "doc-api-work-000000005");
        String early = created("{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\",\"title\":\"작업\"}", "doc-api-work-000000006");
        String unready = readyWork(product, "doc-api-work-000000007");
        jdbc.update("UPDATE product SET material = NULL WHERE product_id = ?", product);

        error(authed(post(workDocument(print))), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("workType"));
        error(authed(post(workDocument(unready))), 422, "PRODUCT_NOT_READY");
        jdbc.update("UPDATE product SET material = '놋쇠' WHERE product_id = ?", product);
        error(authed(post(workDocument(early))), 422, "WORK_STEP_INCOMPLETE")
                .andExpect(jsonPath("$.error.fieldErrors[*].field").value(org.hamcrest.Matchers.contains("step", "context", "concept")));
        error(authed(post(workDocument("999999999"))), 404, "RESOURCE_NOT_FOUND");
        error(authed(get(workDocument("999999999"))), 404, "RESOURCE_NOT_FOUND");
        error(authed(post(workDocument("01"))), 400, "INVALID_REQUEST");
        error(authed(post(workDocument(unready)).contentType(MediaType.APPLICATION_JSON).content("{}")), 400, "INVALID_REQUEST");
        assertThat(rows("content_document")).isZero();
    }

    @Test void onboardingResultDocumentsStayOutOfW1AndW1StaysOutOfResults() throws Exception {
        tx.executeWithoutResult(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "본문",
                "result-v1", Instant.parse("2026-11-26T01:00:00Z")));
        long resultDocument = jdbc.queryForObject(
                "SELECT content_document_id FROM content_document WHERE result_source = 'BRAND_DOCUMENT'", Long.class);
        long product = product("doc-api-product-00006", "놋쇠", "1000");
        jdbc.update("INSERT INTO content_document (creator_profile_id, product_id, document_type, created_at, updated_at) "
                + "VALUES (1, ?, 'PRODUCT_DESCRIPTION', ?, ?)", product, STAMP, STAMP);
        long withoutWork = jdbc.queryForObject("SELECT content_document_id FROM content_document "
                + "WHERE result_source IS NULL AND work_project_id IS NULL", Long.class);
        String work = readyWork(product, "doc-api-work-000000008");
        authed(post(workDocument(work))).andExpect(status().isCreated());

        error(authed(get("/api/documents/" + resultDocument)), 404, "RESOURCE_NOT_FOUND");
        error(authed(get("/api/documents/" + withoutWork)), 404, "RESOURCE_NOT_FOUND");
        error(authed(get("/api/documents/999999999")), 404, "RESOURCE_NOT_FOUND");
        error(authed(get("/api/documents/abc")), 400, "INVALID_REQUEST");

        JsonNode results = data(authed(get("/api/results")).andExpect(status().isOk()).andReturn());
        assertThat(results.get("items")).hasSize(1);
        assertThat(results.get("items").get(0).get("resultSource").asString()).isEqualTo("BRAND_DOCUMENT");
        assertThat(results.get("totalElements").asString()).isEqualTo("1");
        JsonNode heads = data(authed(get("/api/onboarding")).andExpect(status().isOk()).andReturn()).get("resultHeads");
        assertThat(heads).hasSize(1);
        assertThat(heads.get(0).get("resultSource").asString()).isEqualTo("BRAND_DOCUMENT");
    }

    // ---- helpers --------------------------------------------------------------------------------------

    private static String workDocument(String workId) {
        return "/api/work-projects/" + workId + "/document";
    }

    /** A DETAIL_PAGE draft created and advanced to step 3 through D-WK-02/04 (version 1). */
    private String readyWork(long product, String key) throws Exception {
        String id = created("{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\",\"title\":\"유기 그릇 상세페이지\"}", key);
        patchWork(id, "{\"expectedVersion\":\"0\",\"context\":\"손으로 두드린 결\",\"concept\":\"사용 장면 중심\",\"step\":3}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.step").value(3));
        return id;
    }

    private String created(String body, String key) throws Exception {
        MvcResult result = authed(post("/api/work-projects").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn();
        return data(result).get("workProjectId").asString();
    }

    private ResultActions patchWork(String id, String body) throws Exception {
        return authed(patch("/api/work-projects/" + id).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String documentIdOf(MvcResult result) throws Exception {
        return data(result).get("document").get("contentDocumentId").asString();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private static ResultActions error(ResultActions actions, int status, String code) throws Exception {
        return actions.andExpect(status().is(status)).andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }

    private long product(String key, String material, String price) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', ?, ?, ?, REPEAT('a', 64), ?, ?)",
                material, price, key, STAMP, STAMP);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private int rows(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }
}
