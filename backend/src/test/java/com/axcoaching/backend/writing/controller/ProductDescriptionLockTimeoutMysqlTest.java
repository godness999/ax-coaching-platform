package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;

/**
 * W1-1-6: a real MySQL lock wait timeout (error 1205) during EP-WR-12 is 503 SERVICE_UNAVAILABLE through the
 * global handler, stores nothing, and a later request succeeds. This context has its <b>own</b> connection
 * pool whose connections start with a 2 s {@code innodb_lock_wait_timeout} (Hikari init SQL, test property
 * only); production settings, the global error contract and the other test contexts' pools (default 50 s)
 * are unchanged. Isolated {@code ax_coaching_isolated_test} schema only.
 */
@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=SET SESSION innodb_lock_wait_timeout = 2")
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionLockTimeoutMysqlTest {
    private static final String TS = "2026-11-26 00:00:00.000000";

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
    @Autowired WorkProjectRepository works;
    @Autowired ProductRepository products;
    @Autowired ContentDocumentRepository documents;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        loginAsProfileOne();
    }

    @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void thisContextsPoolUsesTheShortLockWait() {
        assertThat(jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT @@GLOBAL.innodb_lock_wait_timeout", Integer.class))
                .as("server default untouched").isEqualTo(50);
    }

    /** A D-WK-04-like writer holds the work row: the work share lock times out; after release the retry creates. */
    @Test void timeoutOnTheWorkLockIs503AndTheRetryCreates() throws Exception {
        long work = readyWork("tmo-work-0001");
        Map<String, Object> before = rows(work);
        MockHttpServletResponse[] timedOut = new MockHttpServletResponse[1];
        LockAssertions.whileHeld(tx, () -> works.findByIdAndCreatorProfileIdForUpdate(work, 1L).orElseThrow(),
                () -> timedOut[0] = prepare(work));
        assertServiceUnavailable(timedOut[0]);
        assertThat(count("content_document")).as("nothing stored").isZero();

        MockHttpServletResponse retry = prepare(work);
        assertThat(retry.getStatus()).isEqualTo(201);
        assertThat(count("content_document WHERE work_project_id = " + work)).isOne();
        assertThat(rows(work)).as("work draft and product unchanged").isEqualTo(before);
    }

    /** A product writer holds the product: the product share lock times out after the work share lock. */
    @Test void timeoutOnTheProductLockIs503AndTheRetryCreates() throws Exception {
        long work = readyWork("tmo-prod-0001");
        long product = productOf(work);
        Map<String, Object> before = rows(work);
        MockHttpServletResponse[] timedOut = new MockHttpServletResponse[1];
        LockAssertions.whileHeld(tx, () -> products.findByIdAndCreatorProfileIdForUpdate(product, 1L).orElseThrow(),
                () -> timedOut[0] = prepare(work));
        assertServiceUnavailable(timedOut[0]);
        assertThat(count("content_document")).isZero();
        assertThat(prepare(work).getStatus()).isEqualTo(201);
        assertThat(rows(work)).isEqualTo(before);
    }

    /**
     * Another transaction's uncommitted document INSERT of the same work draft: the request's INSERT waits on the
     * UNIQUE key and times out (1205, not the 1062 duplicate), so it is 503 and not mistaken for "already
     * prepared". After the holder commits, the retry returns that document with 200.
     */
    @Test void timeoutOnTheUniqueKeyIs503NotADuplicateAndTheRetryReturnsTheCommittedDocument() throws Exception {
        long work = readyWork("tmo-uniq-0001");
        long product = productOf(work);
        long[] holderDocument = new long[1];
        MockHttpServletResponse[] timedOut = new MockHttpServletResponse[1];
        LockAssertions.whileHeld(tx, () -> holderDocument[0] = documents.saveAndFlush(ContentDocument.forProductDescription(
                works.findByIdAndCreatorProfileIdForShare(work, 1L).orElseThrow(),
                products.findByIdAndCreatorProfileIdForShare(product, 1L).orElseThrow(), Instant.now())).getContentDocumentId(),
                () -> timedOut[0] = prepare(work));
        assertServiceUnavailable(timedOut[0]);

        MockHttpServletResponse retry = prepare(work);
        assertThat(retry.getStatus()).isEqualTo(200);
        assertThat(mapper.readTree(retry.getContentAsString()).get("data").get("document").get("contentDocumentId").asString())
                .isEqualTo(Long.toString(holderDocument[0]));
        assertThat(count("content_document WHERE work_project_id = " + work)).isOne();
    }

    private void assertServiceUnavailable(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(503);
        String body = response.getContentAsString();
        JsonNode json = mapper.readTree(body);
        assertThat(json.get("error").get("code").asString()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(json.get("error").get("details").isEmpty()).isTrue();
        assertThat(json.has("data")).isFalse();
        assertThat(body.toLowerCase()).as("no SQL, driver or connection details")
                .doesNotContain("lock wait", "select", "insert", "sql", "jdbc", "mysql", "ax_coaching", "1205", "exception");
    }

    private MockHttpServletResponse prepare(long work) {
        try {
            return authed(post("/api/work-projects/" + work + "/document")).andReturn().getResponse();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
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

    private Map<String, Object> rows(long work) {
        return jdbc.queryForMap("SELECT w.version AS work_version, w.step, w.title, w.context, w.concept, w.product_id, "
                + "DATE_FORMAT(w.updated_at, '%Y-%m-%d %H:%i:%s.%f') AS work_updated, p.version AS product_version, "
                + "p.material, p.price, DATE_FORMAT(p.updated_at, '%Y-%m-%d %H:%i:%s.%f') AS product_updated "
                + "FROM work_project w JOIN product p ON p.product_id = w.product_id WHERE w.work_project_id = ?", work);
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }
}
