package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.zaxxer.hikari.HikariDataSource;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.MediaType;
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
 * W1-1-6 (API B13.8, 8.9): EP-WR-12 against the real onboarding confirmations that take the onboarding root
 * lock: D-CH-05 (DIRECTION approval → BRAND_FIRST_DOCUMENT) and D-CP-02 (ABOUT acceptance → CHECKPOINT_ABOUT),
 * all through HTTP on the isolated {@code ax_coaching_isolated_test} schema. Fixtures follow
 * {@code OnboardingResultsApiMysqlTest} (profile names and the DIRECTION candidate bundle inserted with SQL;
 * selection, summary build, approval, acceptance and preparation go through the API).
 *
 * <p>To start one request "first" and keep it inside its transaction, a test transaction holds a row the
 * request needs next (no data is changed): the confirmation's own item/summary row (it then waits holding the
 * root), the creator profile row (both INSERTs check it as their FK parent, so the confirmation waits holding
 * the root and the result key's gap lock, and the preparation holding its work/product share locks), or the
 * product row (the preparation waits holding its work share lock). Waits are bounded; "no deadlock" means
 * none was observed in these runs.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionOnboardingConcurrencyMysqlTest {
    private static final String TS = "2026-11-24 13:00:00.000000";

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
    @Autowired OnboardingInitializer initializer;
    @Autowired OnboardingProgressRepository progress;
    @Autowired WorkProjectRepository works;
    @Autowired ProductRepository products;
    @Autowired ContentDocumentRepository documents;

    /** Upper bound of the lock observation; inside the 15 s the lock holder of {@link LockAssertions#whileHeld} keeps its row. */
    private static final long OBSERVATION_LIMIT_MS = 10_000;

    @Autowired DataSource dataSource;

    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private String lastObservation = "";

    @BeforeEach void freshRows() throws Exception {
        resetOnboarding();
    }

    @AfterEach void restore() {
        pool.shutdownNow();
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    /** The two confirmations under test, prepared to the point where one HTTP call records the first result. */
    private enum Confirmation { DIRECTION_APPROVAL, ABOUT_ACCEPTANCE }

    @Test void connectionPoolOfThisContextUsesTheDefaultLockWait() {
        assertThat(jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class))
                .as("the short timeout of the timeout test's own pool does not leak here").isEqualTo(50);
    }

    // ---- 5.1 confirmation first ------------------------------------------------------------------------

    /** The confirmation waits for its own item/summary row while holding the root: the preparation does not wait. */
    @Test void preparationIsNotBlockedByAConfirmationHoldingTheOnboardingRoot() throws Exception {
        for (Confirmation confirmation : Confirmation.values()) {
            resetOnboarding();
            Callable<MockHttpServletResponse> confirm = ready(confirmation);
            long work = readyWork("conc-root-" + confirmation.ordinal());
            Future<MockHttpServletResponse>[] confirming = new Future[1];
            MockHttpServletResponse[] prepared = new MockHttpServletResponse[1];
            LockAssertions.whileHeld(tx, () -> lockOwnRow(confirmation), () -> {
                confirming[0] = pool.submit(confirm);
                assertThat(awaitRootHeld(confirming[0])).as(() -> confirmation + " holds the root: " + lastObservation).isTrue();
                prepared[0] = call(() -> prepare(work));
                assertThat(confirming[0].isDone()).as("still waiting for the held row").isFalse();
            });
            assertThat(prepared[0].getStatus()).as(confirmation + ": preparation during the confirmation").isEqualTo(201);
            assertThat(confirming[0].get(20, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
            assertSeparated(confirmation, work);
        }
    }

    /**
     * The confirmation holds the root and the result key's gap lock and waits at its result-document INSERT;
     * the preparation is started then and reaches its own INSERT. Once the profile row is released both finish.
     */
    @Test void confirmationAtItsResultInsertAndPreparationBothFinish() throws Exception {
        for (Confirmation confirmation : Confirmation.values()) {
            resetOnboarding();
            Callable<MockHttpServletResponse> confirm = ready(confirmation);
            long work = readyWork("conc-cins-" + confirmation.ordinal());
            Future<MockHttpServletResponse>[] running = new Future[2];
            LockAssertions.whileHeld(tx, this::lockProfileRow, () -> {
                running[0] = pool.submit(confirm);
                assertThat(awaitRootHeld(running[0])).as(() -> confirmation + " holds the root: " + lastObservation).isTrue();
                running[1] = pool.submit(() -> prepare(work));
                assertThat(stillRunningAfterOneSecond(running[1])).as("preparation waits at its INSERT (FK parent)").isTrue();
            });
            assertThat(running[0].get(20, TimeUnit.SECONDS).getStatus()).as(confirmation + " confirmation").isEqualTo(200);
            assertThat(running[1].get(20, TimeUnit.SECONDS).getStatus()).as(confirmation + " preparation").isEqualTo(201);
            assertSeparated(confirmation, work);
        }
    }

    // ---- 5.2 preparation first -------------------------------------------------------------------------

    /** The preparation holds its work share lock and waits for the product: the confirmation does not wait. */
    @Test void confirmationIsNotBlockedByAPreparationHoldingTheWorkShareLock() throws Exception {
        for (Confirmation confirmation : Confirmation.values()) {
            resetOnboarding();
            Callable<MockHttpServletResponse> confirm = ready(confirmation);
            long work = readyWork("conc-wshr-" + confirmation.ordinal());
            long product = productOf(work);
            Future<MockHttpServletResponse>[] preparing = new Future[1];
            MockHttpServletResponse[] confirmed = new MockHttpServletResponse[1];
            LockAssertions.whileHeld(tx, () -> products.findByIdAndCreatorProfileIdForUpdate(product, 1L).orElseThrow(), () -> {
                preparing[0] = pool.submit(() -> prepare(work));
                assertThat(awaitBlocked(preparing[0], () -> works.findByIdAndCreatorProfileIdForUpdate(work, 1L).orElseThrow()))
                        .as(() -> "the preparation holds the work share lock: " + lastObservation).isTrue();
                confirmed[0] = call(confirm);
                assertThat(preparing[0].isDone()).isFalse();
            });
            assertThat(confirmed[0].getStatus()).as(confirmation + " during the preparation").isEqualTo(200);
            assertThat(preparing[0].get(20, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
            assertSeparated(confirmation, work);
        }
    }

    /** The preparation holds its work and product share locks and waits at its INSERT; then the confirmation starts. */
    @Test void preparationAtItsInsertAndConfirmationBothFinish() throws Exception {
        for (Confirmation confirmation : Confirmation.values()) {
            resetOnboarding();
            Callable<MockHttpServletResponse> confirm = ready(confirmation);
            long work = readyWork("conc-pins-" + confirmation.ordinal());
            long product = productOf(work);
            Future<MockHttpServletResponse>[] running = new Future[2];
            LockAssertions.whileHeld(tx, this::lockProfileRow, () -> {
                running[0] = pool.submit(() -> prepare(work));
                assertThat(awaitBlocked(running[0], () -> products.findByIdAndCreatorProfileIdForUpdate(product, 1L).orElseThrow()))
                        .as(() -> "the preparation holds the product share lock (it is at its INSERT): " + lastObservation).isTrue();
                running[1] = pool.submit(confirm);
                assertThat(stillRunningAfterOneSecond(running[1])).as("confirmation waits at its INSERT (FK parent)").isTrue();
            });
            assertThat(running[0].get(20, TimeUnit.SECONDS).getStatus()).as(confirmation + " preparation").isEqualTo(201);
            assertThat(running[1].get(20, TimeUnit.SECONDS).getStatus()).as(confirmation + " confirmation").isEqualTo(200);
            assertSeparated(confirmation, work);
        }
    }

    /**
     * EP-WR-12's repository sequence (work share → product share → INSERT) held uncommitted while the real
     * confirmation runs: it either finishes meanwhile or right after the commit, with no deadlock or timeout.
     */
    @Test void confirmationNextToAnUncommittedProductDescriptionInsert() throws Exception {
        for (Confirmation confirmation : Confirmation.values()) {
            resetOnboarding();
            Callable<MockHttpServletResponse> confirm = ready(confirmation);
            long work = readyWork("conc-hins-" + confirmation.ordinal());
            long product = productOf(work);
            Future<MockHttpServletResponse>[] confirming = new Future[1];
            boolean[] waited = new boolean[1];
            LockAssertions.whileHeld(tx, () -> documents.saveAndFlush(ContentDocument.forProductDescription(
                    works.findByIdAndCreatorProfileIdForShare(work, 1L).orElseThrow(),
                    products.findByIdAndCreatorProfileIdForShare(product, 1L).orElseThrow(), java.time.Instant.now())), () -> {
                confirming[0] = pool.submit(confirm);
                waited[0] = stillRunningAfterOneSecond(confirming[0]);
            });
            assertThat(confirming[0].get(20, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
            System.out.println("W1-OB-OBSERVATION " + confirmation + " confirmationWaitedForUncommittedW1Insert=" + waited[0]);
            authed(post(workDocument(work))).andReturn();
            assertSeparated(confirmation, work);
        }
    }

    // ---- 5.3 simultaneous start -----------------------------------------------------------------------

    @Test void simultaneousConfirmationAndPreparationRepeatedWithoutDeadlock() throws Exception {
        for (Confirmation confirmation : Confirmation.values()) {
            for (int round = 0; round < 10; round++) {
                resetOnboarding();
                Callable<MockHttpServletResponse> confirm = ready(confirmation);
                long work = readyWork("conc-race-" + confirmation.ordinal() + "-" + round);
                var start = new CountDownLatch(1);
                Future<MockHttpServletResponse> confirmed = pool.submit(() -> { start.await(); return confirm.call(); });
                Future<MockHttpServletResponse> prepared = pool.submit(() -> { start.await(); return prepare(work); });
                start.countDown();
                String label = confirmation + " round " + round;
                assertThat(confirmed.get(30, TimeUnit.SECONDS).getStatus()).as(label).isEqualTo(200);
                assertThat(prepared.get(30, TimeUnit.SECONDS).getStatus()).as(label).isEqualTo(201);
                assertSeparated(confirmation, work);
            }
        }
    }

    // ---- fixtures and checks --------------------------------------------------------------------------

    /** 행 초기화는 계정도 지우므로(AUTH-FINAL) 초기화마다 새 시험 계정으로 다시 로그인한다. */
    private void resetOnboarding() throws Exception {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        jdbc.update("UPDATE creator_profile SET creator_name = '예시 작가', work_field = '도자', workshop_name = '새벽공방' "
                + "WHERE creator_profile_id = 1");
        loginAsProfileOne();
    }

    /** Brings the confirmation to "one HTTP call records the first result" and returns that call. */
    private Callable<MockHttpServletResponse> ready(Confirmation confirmation) throws Exception {
        if (confirmation == Confirmation.DIRECTION_APPROVAL) {
            String candidate = directionBundle().get(0);
            assertThat(authed(put("/api/onboarding/choice-items/DIRECTION/selection").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"expectedVersion\":\"" + itemVersion() + "\",\"candidateId\":\"" + candidate + "\"}"))
                    .andReturn().getResponse().getStatus()).isEqualTo(200);
            String version = itemVersion();
            return () -> authed(post("/api/onboarding/choice-items/DIRECTION/approval").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"expectedVersion\":\"" + version + "\"}")).andReturn().getResponse();
        }
        MockHttpServletResponse built = authed(post("/api/onboarding/checkpoints/ABOUT/build")).andReturn().getResponse();
        assertThat(built.getStatus()).isEqualTo(200);
        JsonNode checkpoint = mapper.readTree(built.getContentAsString()).get("data").get("checkpoint");
        String body = "{\"expectedVersion\":\"" + checkpoint.get("version").asString() + "\",\"inputHash\":\""
                + checkpoint.get("inputHash").asString() + "\"}";
        return () -> authed(post("/api/onboarding/checkpoints/ABOUT/acceptance").contentType(MediaType.APPLICATION_JSON)
                .content(body)).andReturn().getResponse();
    }

    /** The row the confirmation locks right after the root (its item group / its stage summary). */
    private void lockOwnRow(Confirmation confirmation) {
        if (confirmation == Confirmation.DIRECTION_APPROVAL) {
            jdbc.queryForList("SELECT choice_item_id FROM choice_item WHERE item_group = 'DIRECTION' FOR UPDATE");
        } else {
            jdbc.queryForList("SELECT onboarding_checkpoint_id FROM onboarding_checkpoint WHERE stage_key = 'ABOUT' FOR UPDATE");
        }
    }

    /** Both document INSERTs check creator_profile as FK parent (shared lock): holding it stops them at the INSERT. */
    private void lockProfileRow() {
        jdbc.queryForList("SELECT creator_profile_id FROM creator_profile WHERE creator_profile_id = 1 FOR UPDATE");
    }

    private boolean awaitRootHeld(Future<?> request) {
        return awaitBlocked(request, () -> progress.findByProfileIdForUpdate(1L).orElseThrow());
    }

    /**
     * Polls (bounded by time, not by attempt count) until {@code lock} times out (1 s lock wait), i.e. until
     * another transaction holds it. A probe that gets the lock proves the request has not reached it yet, so the
     * poll goes on; it stops with {@code false} when {@code request} finished without the lock having been seen
     * or when {@link #OBSERVATION_LIMIT_MS} has passed. The reason is kept in {@link #lastObservation}. The old
     * budget of 20 back-to-back probes lasted only some tens of milliseconds when the probes were granted at once,
     * so a request thread delayed by CPU load missed it (reproduced under load in R1-4-R1).
     */
    private boolean awaitBlocked(Future<?> request, Runnable lock) {
        long start = System.nanoTime();
        int attempts = 0;
        while (true) {
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;
            if (request.isDone()) {
                lastObservation = describeWait("request finished before the lock was seen held", request, attempts, elapsedMs, true);
                return false;
            }
            if (elapsedMs > OBSERVATION_LIMIT_MS) {
                lastObservation = describeWait("lock not seen held within the limit", request, attempts, elapsedMs, true);
                return false;
            }
            attempts++;
            try {
                LockAssertions.withShortLockWait(tx, jdbc, lock);
            } catch (PessimisticLockingFailureException held) {
                lastObservation = describeWait("lock seen held", request, attempts, (System.nanoTime() - start) / 1_000_000, false);
                System.out.println("W1-OB-WAIT " + lastObservation);
                return true;
            }
        }
    }

    /** Failure diagnostics only (no request bodies, headers or credentials): timing, request state, own-schema sessions, pool. */
    private String describeWait(String verdict, Future<?> request, int attempts, long elapsedMs, boolean detailed) {
        StringBuilder text = new StringBuilder(verdict).append(": attempts=").append(attempts)
                .append(", elapsedMs=").append(elapsedMs).append(", requestDone=").append(request.isDone());
        if (!detailed) {
            return text.toString();
        }
        if (request.isDone()) {
            try {
                Object result = request.get();
                text.append(", requestStatus=").append(result instanceof MockHttpServletResponse r ? r.getStatus() : result);
            } catch (Exception e) {
                text.append(", requestFailed=").append(e);
            }
        }
        try {
            text.append(", sessions=").append(jdbc.queryForList("SELECT id, command, time, state, LEFT(info, 100) AS info "
                    + "FROM information_schema.processlist WHERE db = DATABASE()"));
        } catch (RuntimeException e) {
            text.append(", sessions unavailable: ").append(e.getClass().getSimpleName());
        }
        try {
            var poolBean = dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean();
            text.append(", pool(active=").append(poolBean.getActiveConnections()).append(", idle=").append(poolBean.getIdleConnections())
                    .append(", waiting=").append(poolBean.getThreadsAwaitingConnection()).append(')');
        } catch (Exception e) {
            text.append(", pool unavailable: ").append(e.getClass().getSimpleName());
        }
        return text.toString();
    }

    private static boolean stillRunningAfterOneSecond(Future<?> future) {
        try {
            future.get(1, TimeUnit.SECONDS);
            return false;
        } catch (TimeoutException running) {
            return true;
        } catch (Exception finished) {
            return false;
        }
    }

    private static MockHttpServletResponse call(Callable<MockHttpServletResponse> call) {
        try {
            return call.call();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private MockHttpServletResponse prepare(long work) throws Exception {
        return authed(post(workDocument(work))).andReturn().getResponse();
    }

    /**
     * Onboarding result and product description stay apart: one result document with exactly one version for
     * the confirmed source, one W1 document for the work draft, the result list shows only the result, and the
     * result document is 404 on the W1 route.
     */
    private void assertSeparated(Confirmation confirmation, long work) throws Exception {
        String source = confirmation == Confirmation.DIRECTION_APPROVAL ? "BRAND_FIRST_DOCUMENT" : "CHECKPOINT_ABOUT";
        assertThat(count("content_document WHERE result_source = '" + source + "' AND work_project_id IS NULL")).isOne();
        assertThat(count("content_revision r JOIN content_document d ON d.content_document_id = r.content_document_id "
                + "WHERE d.result_source = '" + source + "'")).isOne();
        assertThat(count("content_document WHERE work_project_id = " + work + " AND result_source IS NULL")).isOne();
        assertThat(count("content_revision r JOIN content_document d ON d.content_document_id = r.content_document_id "
                + "WHERE d.work_project_id IS NOT NULL")).as("W1 has no versions").isZero();
        JsonNode results = mapper.readTree(authed(get("/api/results")).andReturn().getResponse().getContentAsString())
                .get("data").get("items");
        assertThat(results).hasSize(1);
        assertThat(results.get(0).get("resultSource").asString()).isEqualTo(source);
        long resultDocument = jdbc.queryForObject("SELECT content_document_id FROM content_document WHERE result_source = ?",
                Long.class, source);
        assertThat(authed(get("/api/documents/" + resultDocument)).andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    private List<String> directionBundle() {
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider, "
                + "model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, 'ONBOARDING_DIRECTION', "
                + "'w1-concurrency-job-01', REPEAT('a', 64), '{}', 'depth-template-v1', 'mock', 'depth-template-v1', "
                + "'SUCCEEDED', ?, ?, ?, ?)", TS, TS, TS, TS);
        long job = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        long item = jdbc.queryForObject("SELECT choice_item_id FROM choice_item WHERE item_key = 'DIRECTION'", Long.class);
        for (int no = 0; no < 3; no++) {
            jdbc.update("INSERT INTO choice_candidate (choice_item_id, generation_no, candidate_no, title, original_text, "
                    + "ai_job_id, created_at) VALUES (?, 1, ?, ?, ?, ?, ?)", item, no, "방향 " + no, "작은 기쁨을 전하는 공방 " + no, job, TS);
        }
        jdbc.update("UPDATE choice_item SET current_generation_no = 1, basis_hash = REPEAT('e', 64) WHERE choice_item_id = ?", item);
        return jdbc.queryForList("SELECT CAST(choice_candidate_id AS CHAR) FROM choice_candidate WHERE choice_item_id = ? "
                + "ORDER BY candidate_no", String.class, item);
    }

    private String itemVersion() {
        return jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'", String.class);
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

    private static String workDocument(long work) {
        return "/api/work-projects/" + work + "/document";
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }
}
