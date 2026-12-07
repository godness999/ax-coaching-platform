package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.service.WorkProjectService;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.dao.PessimisticLockingFailureException;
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
 * W1-2-6 final integration of EP-WR-06/07/08/10 on the real embedded Tomcat (random port bound to 127.0.0.1, mock AI
 * provider, isolated {@code ax_coaching_isolated_test} schema): container-level HTTP contract, concurrent saves and
 * confirmations over real connections, edit vs confirmation, D-WK-04 product changes, a lost response followed by a
 * resend, and the real onboarding confirmations D-CH-05 / D-CP-02 running next to W1 writes.
 *
 * <p>Ordering without sleeping, two ways: (1) a test transaction holds the document row (or the creator profile row
 * the onboarding result INSERT needs), or (2) the context's primary {@link Clock} is a {@link GatedClock}: when armed
 * for a service method, the next {@code clock.instant()} call made from inside that method (on whichever Tomcat
 * thread) stops until released. The services call the clock after taking their locks (EP-WR-08 before the INSERT,
 * EP-WR-10 before the confirmation, D-WK-04 before changing the work), so the paused request holds its real locks.
 * That a competitor really waits is observed in {@code information_schema.PROCESSLIST} (the test account sees its own
 * connections; the lock monitoring views are not granted). "No deadlock" below means none was observed in these runs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@Import(ProductDescriptionRevisionServerMysqlTest.GatedClockConfiguration.class)
class ProductDescriptionRevisionServerMysqlTest {
    private static final String TS = "2026-11-26 00:00:00.000000";
    private static final long WAIT = 20;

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
    @Autowired ContentDocumentRepository documents;
    @Autowired OnboardingProgressRepository progress;
    @Autowired OnboardingInitializer initializer;
    @Autowired GatedClock clock;


    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        loginAsProfileOne();
    }

    @AfterEach void resetToStartupRows() {
        clock.disarm();
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void serverIsLocalOnlyWithTheMockProviderAndTheDefaultLockWait() {
        assertThat(environment.getProperty("server.address")).isEqualTo("127.0.0.1");
        assertThat(environment.getProperty("ai.provider")).isEqualTo("mock");
        assertThat(port).isPositive().isNotEqualTo(8080);
        assertThat(jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class)).isEqualTo(50);
    }

    // ---- 11. container contract ---------------------------------------------------------------------------

    @Test void routesAnswerOverRealHttpWithTheContractedStatusHeadersAndBodies() throws Exception {
        Doc doc = document("srv2-contract-01");

        HttpResponse<String> empty = send(get(revisions(doc.id)));
        assertThat(empty.statusCode()).isEqualTo(200);
        assertThat(empty.headers().firstValue("Content-Type")).get().asString().startsWith("application/json");
        assertThat(json(empty).get("data").get("totalElements").asString()).isEqualTo("0");

        HttpResponse<String> created = send(save(doc.id, "0", " 제목 ", "첫 본문\n\n  둘째 줄 "));
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(created.headers().firstValue("Content-Type")).get().asString().startsWith("application/json");
        JsonNode first = json(created);
        String v1 = first.get("data").get("revision").get("contentRevisionId").asString();
        String location = created.headers().firstValue("Location").orElseThrow();
        assertThat(URI.create(location).getPath()).isEqualTo(revisions(doc.id) + "/" + v1);
        assertThat(first.get("meta").get("replayed").asBoolean()).isFalse();
        assertThat(first.get("meta").get("requestId").asString()).startsWith("req_");
        assertThat(json(send(get(URI.create(location).getPath()))).get("data")).as("GET at the Location")
                .isEqualTo(first.get("data").get("revision"));

        HttpResponse<String> same = send(save(doc.id, "1", " 제목 ", "첫 본문\n\n  둘째 줄 "));
        assertThat(same.statusCode()).isEqualTo(200);
        assertThat(same.headers().firstValue("Location")).isEmpty();
        assertThat(json(same).get("data")).isEqualTo(first.get("data"));

        HttpResponse<String> confirmed = send(confirm(doc.id, "1", v1));
        assertThat(confirmed.statusCode()).isEqualTo(200);
        assertThat(json(confirmed).get("data").get("document").get("state").asString()).isEqualTo("CONFIRMED");
        assertThat(json(send(confirm(doc.id, "1", v1))).get("data")).as("repeat").isEqualTo(json(confirmed).get("data"));

        assertError(send(request("POST", revisions(doc.id), "{}", "text/plain")), 415, "UNSUPPORTED_MEDIA_TYPE");
        assertError(send(request("PUT", confirmation(doc.id), "{}", null)), 415, "UNSUPPORTED_MEDIA_TYPE");
        // exactly 1 MiB passes the size filter and is judged by the DTO (422); one byte more is 413 first
        assertError(send(request("POST", revisions(doc.id), jsonOfSize(RequestBodyLimitFilter.MAX_BODY_BYTES), "application/json")),
                422, "VALIDATION_FAILED");
        assertError(send(request("POST", revisions(doc.id), jsonOfSize(RequestBodyLimitFilter.MAX_BODY_BYTES + 1),
                "application/json")), 413, "REQUEST_TOO_LARGE");
        assertError(send(request("PUT", confirmation(doc.id), jsonOfSize(RequestBodyLimitFilter.MAX_BODY_BYTES + 1),
                "application/json")), 413, "REQUEST_TOO_LARGE");
        assertError(send(request("POST", revisions(doc.id), "{\"expectedVersion\":1,\"title\":\"t\",\"body\":\"b\"}",
                "application/json")), 400, "INVALID_REQUEST");
        assertError(send(get("/api/documents/01/revisions")), 400, "INVALID_REQUEST");
        assertError(send(get(revisions(doc.id) + "/9223372036854775808")), 400, "INVALID_REQUEST");
        assertError(send(get(revisions(doc.id) + "?confirmedOnly=TRUE")), 400, "INVALID_REQUEST");
        assertError(send(get(revisions(doc.id) + "?size=101")), 422, "VALIDATION_FAILED");
        // API 3.3 list offset: the largest supported start offset is an empty 200 page, one page more is 422 (was 500)
        HttpResponse<String> boundary = send(get(revisions(doc.id) + "?page=21474836&size=100"));
        assertThat(boundary.statusCode()).isEqualTo(200);
        assertThat(json(boundary).get("data").get("items")).isEmpty();
        assertThat(json(boundary).get("data").get("totalElements").asString()).isEqualTo("1");
        assertError(send(get(revisions(doc.id) + "?page=21474837&size=100")), 422, "VALIDATION_FAILED");
        assertError(send(get(revisions(doc.id) + "/999999999")), 404, "RESOURCE_NOT_FOUND");
        // AUTH-FINAL: 등록되지 않은 메서드는 로그인한 요청도 인증 체인에서 403 OWNERSHIP_CHECK_REQUIRED다(전에는 404).
        assertError(send(request("DELETE", revisions(doc.id), null, null)), 403, "OWNERSHIP_CHECK_REQUIRED");
        assertThat(count("content_revision WHERE content_document_id = " + doc.id)).isOne();
    }

    // ---- 4. concurrent saves ------------------------------------------------------------------------------

    /** Every request waits at the held document lock (PROCESSLIST) before the race is released. */
    @Test void gatedConcurrentSavesCreateExactlyOneVersion() throws Exception {
        for (int requests : new int[] {2, 5}) {
            for (int round = 0; round < 3; round++) {
                String label = requests + " requests, round " + round;
                Doc doc = confirmedDocument("srv2-save-" + requests + "-" + round);
                Map<String, Object> confirmed = revisionRow(doc.v1);
                List<CompletableFuture<HttpResponse<String>>> responses = new ArrayList<>();
                LockAssertions.whileHeld(tx, () -> documents.findProductDescriptionByIdForUpdate(1L, doc.id).orElseThrow(), () -> {
                    for (int i = 0; i < requests; i++) responses.add(async(save(doc.id, "2", "제목", label + " writer " + i)));
                    awaitWaiting("from content_document", "for update", requests);
                    assertThat(responses).noneMatch(CompletableFuture::isDone);
                });
                assertOneSave(label, doc, collect(responses), confirmed, 3);
            }
        }
    }

    @Test void ungatedConcurrentSavesCreateExactlyOneVersion() throws Exception {
        for (int round = 0; round < 5; round++) {
            String label = "ungated round " + round;
            Doc doc = confirmedDocument("srv2-race-" + round);
            Map<String, Object> confirmed = revisionRow(doc.v1);
            CountDownLatch start = new CountDownLatch(1);
            List<CompletableFuture<HttpResponse<String>>> responses = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                HttpRequest request = save(doc.id, "2", "제목", label + " writer " + i);
                responses.add(CompletableFuture.supplyAsync(() -> {
                    await(start);
                    return sendUnchecked(request);
                }));
            }
            start.countDown();
            assertOneSave(label, doc, collect(responses), confirmed, 3);
        }
    }

    // ---- 5. concurrent confirmations ----------------------------------------------------------------------

    @Test void gatedConcurrentConfirmationsConfirmOnceAndAnswerTheSameDetail() throws Exception {
        for (int requests : new int[] {2, 5}) {
            for (int round = 0; round < 2; round++) {
                String label = requests + " confirmations, round " + round;
                Doc doc = document("srv2-conf-" + requests + "-" + round);
                String v1 = id(send(save(doc.id, "0", "제목", "첫 본문")));
                String v2 = id(send(save(doc.id, "1", "제목", "둘째 본문")));
                Map<String, Object> v1Row = revisionRow(Long.parseLong(v1));
                List<CompletableFuture<HttpResponse<String>>> same = new ArrayList<>();
                CompletableFuture<HttpResponse<String>>[] other = new CompletableFuture[1];
                LockAssertions.whileHeld(tx, () -> documents.findProductDescriptionByIdForUpdate(1L, doc.id).orElseThrow(), () -> {
                    for (int i = 0; i < requests; i++) same.add(async(confirm(doc.id, "2", v2)));
                    other[0] = async(confirm(doc.id, "2", v1));       // not the current version: never a repeat
                    awaitWaiting("from content_document", "for update", requests + 1);
                });
                List<HttpResponse<String>> answers = collect(same);
                assertThat(answers).as(label).extracting(HttpResponse::statusCode).containsOnly(200);
                Set<String> bodies = new HashSet<>();
                for (HttpResponse<String> answer : answers) {
                    assertThat(json(answer).get("meta").get("replayed").asBoolean()).isFalse();
                    bodies.add(json(answer).get("data").toString());
                }
                assertThat(bodies).as(label + ": first confirmation and repeats answer the same detail").hasSize(1);
                HttpResponse<String> rejected = other[0].get(WAIT, TimeUnit.SECONDS);
                assertThat(rejected.statusCode()).isEqualTo(409);
                assertThat(json(rejected).get("error").get("code").asString()).isIn("VERSION_CONFLICT", "CURRENT_REVISION_CHANGED");

                Map<String, Object> row = documentRow(doc.id);
                assertThat(row).as(label).containsEntry("version", 3L).containsEntry("confirmed_revision_id", Long.parseLong(v2))
                        .containsEntry("current_revision_id", Long.parseLong(v2));
                assertThat(count("content_revision WHERE content_document_id = " + doc.id)).isEqualTo(2);
                assertThat(revisionRow(Long.parseLong(v1))).as("other version untouched").isEqualTo(v1Row);
                String confirmedAt = json(answers.getFirst()).get("data").get("confirmedRevision").get("confirmedAt").asString();
                for (String stale : new String[] {"2", "1", "3"}) {
                    HttpResponse<String> repeat = send(confirm(doc.id, stale, v2));
                    assertThat(repeat.statusCode()).as("repeat with expectedVersion " + stale).isEqualTo(200);
                    assertThat(json(repeat).get("data").get("confirmedRevision").get("confirmedAt").asString()).isEqualTo(confirmedAt);
                }
                assertThat(documentRow(doc.id)).as("repeats change no version or updated_at").isEqualTo(row);
            }
        }
    }

    // ---- 6. edit vs confirmation --------------------------------------------------------------------------

    @Test void confirmationHoldingTheLockMakesTheEditWaitAndConflict() throws Exception {
        Doc doc = document("srv2-cfirst-01");
        String v1 = id(send(save(doc.id, "0", "제목", "본문")));
        Gate gate = clock.arm(ProductDescriptionService.class, "lambda$confirm");
        CompletableFuture<HttpResponse<String>> confirming = async(confirm(doc.id, "1", v1));
        gate.awaitReached();
        CompletableFuture<HttpResponse<String>> editing = async(save(doc.id, "1", "제목", "확정 중 수정"));
        awaitWaiting("from content_document", "for update", 1);
        gate.release();

        assertThat(confirming.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertError(editing.get(WAIT, TimeUnit.SECONDS), 409, "VERSION_CONFLICT");
        assertThat(documentRow(doc.id)).containsEntry("version", 2L).containsEntry("confirmed_revision_id", Long.parseLong(v1));
        assertThat(count("content_revision WHERE content_document_id = " + doc.id)).isOne();
    }

    @Test void editHoldingTheLockMakesTheConfirmationWaitAndConflict() throws Exception {
        Doc doc = document("srv2-efirst-01");
        String v1 = id(send(save(doc.id, "0", "제목", "본문")));
        Gate gate = clock.arm(ProductDescriptionService.class, "lambda$saveRevision");
        CompletableFuture<HttpResponse<String>> editing = async(save(doc.id, "1", "제목", "먼저 고친 본문"));
        gate.awaitReached();
        CompletableFuture<HttpResponse<String>> confirming = async(confirm(doc.id, "1", v1));
        awaitWaiting("from content_document", "for update", 1);
        gate.release();

        String v2 = id(editing.get(WAIT, TimeUnit.SECONDS));
        assertError(confirming.get(WAIT, TimeUnit.SECONDS), 409, "VERSION_CONFLICT");
        assertThat(documentRow(doc.id)).containsEntry("version", 2L).containsEntry("current_revision_id", Long.parseLong(v2))
                .containsEntry("confirmed_revision_id", null);
        assertThat(revisionRow(Long.parseLong(v1))).containsEntry("confirmed_at", null);
        assertError(send(confirm(doc.id, "2", v1)), 409, "CURRENT_REVISION_CHANGED");
    }

    @Test void editAndConfirmationStartedTogetherLeaveOneConsistentOutcome() throws Exception {
        for (int round = 0; round < 10; round++) {
            String label = "round " + round;
            Doc doc = document("srv2-both-" + round);
            String v1 = id(send(save(doc.id, "0", "제목", "본문")));
            CountDownLatch start = new CountDownLatch(1);
            HttpRequest edit = save(doc.id, "1", "제목", "동시에 고친 본문");
            HttpRequest conf = confirm(doc.id, "1", v1);
            var editing = CompletableFuture.supplyAsync(() -> { await(start); return sendUnchecked(edit); });
            var confirming = CompletableFuture.supplyAsync(() -> { await(start); return sendUnchecked(conf); });
            start.countDown();
            HttpResponse<String> edited = editing.get(WAIT, TimeUnit.SECONDS);
            HttpResponse<String> confirmed = confirming.get(WAIT, TimeUnit.SECONDS);
            Map<String, Object> row = documentRow(doc.id);
            assertThat(row).as(label).containsEntry("version", 2L);
            if (edited.statusCode() == 201) {
                assertError(confirmed, 409, "VERSION_CONFLICT");
                assertThat(row).containsEntry("current_revision_id", Long.parseLong(id(edited)))
                        .containsEntry("confirmed_revision_id", null);
                assertThat(revisionRow(Long.parseLong(v1))).containsEntry("confirmed_at", null);
            } else {
                assertError(edited, 409, "VERSION_CONFLICT");
                assertThat(confirmed.statusCode()).as(label).isEqualTo(200);
                assertThat(row).containsEntry("current_revision_id", Long.parseLong(v1))
                        .containsEntry("confirmed_revision_id", Long.parseLong(v1));
                assertThat(count("content_revision WHERE content_document_id = " + doc.id)).isOne();
            }
        }
    }

    // ---- 7. D-WK-04 product changes -------------------------------------------------------------------------

    @Test void documentWritesFirstMakeTheProductChangeWait() throws Exception {
        Doc doc = document("srv2-wfirst-01");
        long other = product("srv2-wfirst-other");
        String v1 = id(send(save(doc.id, "0", "제목", "본문")));

        Gate saving = clock.arm(ProductDescriptionService.class, "lambda$saveRevision");
        CompletableFuture<HttpResponse<String>> edit = async(save(doc.id, "1", "제목", "상품 변경 전 수정"));
        saving.awaitReached();
        CompletableFuture<HttpResponse<String>> change = async(patchProduct(doc.work, Long.toString(other)));
        awaitWaiting("from work_project", "for update", 1);
        saving.release();
        String v2 = id(edit.get(WAIT, TimeUnit.SECONDS));
        assertThat(change.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        HttpResponse<String> refused = send(save(doc.id, "2", "제목", "상품 변경 뒤"));
        assertError(refused, 409, "WORK_PRODUCT_CHANGED");
        assertThat(json(refused).get("error").get("details").get("workProductId").asString()).isEqualTo(Long.toString(other));

        assertThat(send(patchProduct(doc.work, Long.toString(doc.product))).statusCode()).isEqualTo(200);
        Gate confirming = clock.arm(ProductDescriptionService.class, "lambda$confirm");
        CompletableFuture<HttpResponse<String>> conf = async(confirm(doc.id, "2", v2));
        confirming.awaitReached();
        CompletableFuture<HttpResponse<String>> clear = async(patchProduct(doc.work, null));
        awaitWaiting("from work_project", "for update", 1);
        confirming.release();
        assertThat(conf.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertThat(clear.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT product_id FROM work_project WHERE work_project_id = ?", Long.class, doc.work)).isNull();
        assertThat(v1).isNotEqualTo(v2);
    }

    @Test void productChangeFirstMakesDocumentWritesWaitAndRefuse() throws Exception {
        Doc doc = document("srv2-pfirst-01");
        long other = product("srv2-pfirst-other");
        String v1 = id(send(save(doc.id, "0", "제목", "본문")));
        Map<String, Object> before = documentRow(doc.id);

        Gate changing = clock.arm(WorkProjectService.class, "lambda$update");
        CompletableFuture<HttpResponse<String>> change = async(patchProduct(doc.work, Long.toString(other)));
        changing.awaitReached();
        CompletableFuture<HttpResponse<String>> edit = async(save(doc.id, "1", "제목", "상품 변경 중"));
        CompletableFuture<HttpResponse<String>> conf = async(confirm(doc.id, "1", v1));
        awaitWaiting("from work_project", "for share", 2);
        changing.release();
        assertThat(change.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        for (HttpResponse<String> refused : List.of(edit.get(WAIT, TimeUnit.SECONDS), conf.get(WAIT, TimeUnit.SECONDS))) {
            assertError(refused, 409, "WORK_PRODUCT_CHANGED");
            assertThat(json(refused).get("error").get("details").get("documentProductId").asString())
                    .isEqualTo(Long.toString(doc.product));
        }
        assertThat(documentRow(doc.id)).isEqualTo(before);
        assertThat(revisionRow(Long.parseLong(v1))).containsEntry("confirmed_at", null);

        assertThat(send(patchProduct(doc.work, null)).statusCode()).isEqualTo(200);
        HttpResponse<String> cleared = send(confirm(doc.id, "1", v1));
        assertError(cleared, 409, "WORK_PRODUCT_CHANGED");
        assertThat(json(cleared).get("error").get("details").has("workProductId")).isTrue();
        assertThat(json(cleared).get("error").get("details").get("workProductId").isNull()).isTrue();
        assertThat(cleared.body()).contains("\"workProductId\":null");
        assertError(send(save(doc.id, "1", "제목", "해제 뒤")), 409, "WORK_PRODUCT_CHANGED");
        assertThat(documentRow(doc.id)).isEqualTo(before);

        assertThat(send(patchProduct(doc.work, Long.toString(doc.product))).statusCode()).isEqualTo(200);
        assertThat(send(confirm(doc.id, "1", v1)).statusCode()).isEqualTo(200);
        assertThat(send(patchProduct(doc.work, null)).statusCode()).isEqualTo(200);
        HttpResponse<String> repeat = send(confirm(doc.id, "1", v1));
        assertThat(repeat.statusCode()).as("the repeat answers before the product check").isEqualTo(200);
        assertError(send(save(doc.id, "2", "제목", "다른 본문")), 409, "WORK_PRODUCT_CHANGED");
    }

    // ---- 10. lost response, then the same request again --------------------------------------------------------

    /** Models the resend after a lost response (the first answer is ignored); the network is not cut. */
    @Test void resendAfterALostResponseFollowsEachEndpointsRule() throws Exception {
        Doc doc = document("srv2-lost-01");
        HttpRequest first = save(doc.id, "0", "제목", "전송한 본문\n");
        assertThat(send(first).statusCode()).isEqualTo(201);                   // answer "lost"
        Map<String, Object> saved = documentRow(doc.id);
        HttpResponse<String> resend = send(save(doc.id, "0", "제목", "전송한 본문\n"));
        assertError(resend, 409, "VERSION_CONFLICT");
        assertThat(json(resend).get("error").get("details").get("currentVersion").asString()).isEqualTo("1");
        assertThat(count("content_revision WHERE content_document_id = " + doc.id)).isOne();
        JsonNode current = json(send(get("/api/documents/" + doc.id))).get("data");
        assertThat(current.get("currentRevision").get("body").asString()).as("EP-WR-03 shows it was stored").isEqualTo("전송한 본문\n");
        HttpResponse<String> noOp = send(save(doc.id, current.get("document").get("version").asString(), "제목", "전송한 본문\n"));
        assertThat(noOp.statusCode()).isEqualTo(200);
        assertThat(noOp.headers().firstValue("Location")).isEmpty();
        assertThat(documentRow(doc.id)).isEqualTo(saved);

        String v1 = current.get("currentRevision").get("contentRevisionId").asString();
        assertThat(send(confirm(doc.id, "1", v1)).statusCode()).isEqualTo(200);   // answer "lost"
        Map<String, Object> confirmedDoc = documentRow(doc.id);
        Map<String, Object> confirmedRev = revisionRow(Long.parseLong(v1));
        HttpResponse<String> again = send(confirm(doc.id, "1", v1));
        assertThat(again.statusCode()).isEqualTo(200);
        assertThat(json(again).get("meta").get("replayed").asBoolean()).isFalse();
        assertThat(documentRow(doc.id)).isEqualTo(confirmedDoc);
        assertThat(revisionRow(Long.parseLong(v1))).isEqualTo(confirmedRev);
        assertThat(count("content_revision WHERE content_document_id = " + doc.id)).isOne();
    }

    // ---- 8. real onboarding confirmations next to W1 writes ----------------------------------------------------

    private enum Confirmation { DIRECTION_APPROVAL, ABOUT_ACCEPTANCE }

    /**
     * The onboarding confirmation holds the root and its result key and waits at the result INSERT (the profile row,
     * its FK parent, is held): W1 saves and confirmations neither wait nor are waited for.
     */
    @Test void w1WritesFinishWhileAConfirmationHoldsTheOnboardingRoot() throws Exception {
        for (Confirmation confirmation : Confirmation.values()) {
            resetOnboarding();
            HttpRequest confirm = ready(confirmation);
            Doc doc = document("srv2-obroot-" + confirmation.ordinal());
            String v1 = id(send(save(doc.id, "0", "제목", "본문")));
            CompletableFuture<HttpResponse<String>>[] confirming = new CompletableFuture[1];
            LockAssertions.whileHeld(tx, () -> jdbc.queryForList(
                    "SELECT creator_profile_id FROM creator_profile WHERE creator_profile_id = 1 FOR UPDATE"), () -> {
                confirming[0] = async(confirm);
                assertThat(awaitBlocked(() -> progress.findByProfileIdForUpdate(1L).orElseThrow())).as("root held").isTrue();
                HttpResponse<String> saved = within10s(async(save(doc.id, "1", "제목", "문답 확정 중 수정")));
                assertThat(saved.statusCode()).isEqualTo(201);
                HttpResponse<String> confirmedW1 = within10s(async(confirm(doc.id, "2", id(saved))));
                assertThat(confirmedW1.statusCode()).isEqualTo(200);
                assertThat(confirming[0].isDone()).as("the onboarding confirmation still waits").isFalse();
            });
            assertThat(confirming[0].get(WAIT, TimeUnit.SECONDS).statusCode()).as(confirmation.name()).isEqualTo(200);
            assertSeparated(confirmation, doc, 2);
            assertThat(v1).isNotNull();
        }
    }

    /** A W1 write paused inside its transaction (work share + document locks held) does not delay the confirmation. */
    @Test void confirmationFinishesWhileAW1WriteHoldsItsLocks() throws Exception {
        for (Confirmation confirmation : Confirmation.values()) {
            for (String method : new String[] {"lambda$saveRevision", "lambda$confirm"}) {
                resetOnboarding();
                HttpRequest confirm = ready(confirmation);
                Doc doc = document("srv2-obw1-" + confirmation.ordinal() + method.length());
                String v1 = id(send(save(doc.id, "0", "제목", "본문")));
                Gate gate = clock.arm(ProductDescriptionService.class, method);
                CompletableFuture<HttpResponse<String>> w1 = async(method.contains("save")
                        ? save(doc.id, "1", "제목", "멈춘 수정") : confirm(doc.id, "1", v1));
                gate.awaitReached();
                try {
                    assertThat(async(confirm).get(10, TimeUnit.SECONDS).statusCode()).as(confirmation + " " + method).isEqualTo(200);
                } finally {
                    gate.release();
                }
                assertThat(w1.get(WAIT, TimeUnit.SECONDS).statusCode()).isIn(200, 201);
                assertSeparated(confirmation, doc, method.contains("save") ? 2 : 1);
            }
        }
    }

    @Test void simultaneousConfirmationsAndW1WritesRepeatedWithoutDeadlock() throws Exception {
        for (Confirmation confirmation : Confirmation.values()) {
            for (int round = 0; round < 5; round++) {
                String label = confirmation + " round " + round;
                resetOnboarding();
                HttpRequest confirm = ready(confirmation);
                Doc doc = document("srv2-obrace-" + confirmation.ordinal() + "-" + round);
                String v1 = id(send(save(doc.id, "0", "제목", "본문")));
                boolean saveRound = round % 2 == 0;
                HttpRequest w1 = saveRound ? save(doc.id, "1", "제목", "동시 수정") : confirm(doc.id, "1", v1);
                CountDownLatch start = new CountDownLatch(1);
                var onboarding = CompletableFuture.supplyAsync(() -> { await(start); return sendUnchecked(confirm); });
                var writing = CompletableFuture.supplyAsync(() -> { await(start); return sendUnchecked(w1); });
                start.countDown();
                assertThat(onboarding.get(WAIT, TimeUnit.SECONDS).statusCode()).as(label).isEqualTo(200);
                assertThat(writing.get(WAIT, TimeUnit.SECONDS).statusCode()).as(label).isEqualTo(saveRound ? 201 : 200);
                assertSeparated(confirmation, doc, saveRound ? 2 : 1);
            }
        }
    }

    // ---- checks -----------------------------------------------------------------------------------------------

    private void assertOneSave(String label, Doc doc, List<HttpResponse<String>> done, Map<String, Object> confirmed,
                               long expectedVersion) throws Exception {
        assertThat(done).as(label).extracting(HttpResponse::statusCode).containsOnly(201, 409);
        List<HttpResponse<String>> created = done.stream().filter(r -> r.statusCode() == 201).toList();
        assertThat(created).as(label + ": exactly one 201").hasSize(1);
        HttpResponse<String> winner = created.getFirst();
        String winnerId = id(winner);
        assertThat(URI.create(winner.headers().firstValue("Location").orElseThrow()).getPath())
                .isEqualTo(revisions(doc.id) + "/" + winnerId);
        for (HttpResponse<String> loser : done) {
            if (loser == winner) continue;
            assertError(loser, 409, "VERSION_CONFLICT");
            assertThat(loser.headers().firstValue("Location")).isEmpty();
        }
        assertThat(jdbc.queryForList("SELECT revision_no FROM content_revision WHERE content_document_id = ? ORDER BY revision_no",
                Integer.class, doc.id)).as(label + ": one new row, no duplicate number").containsExactly(1, 2);
        assertThat(documentRow(doc.id)).as(label).containsEntry("current_revision_id", Long.parseLong(winnerId))
                .containsEntry("confirmed_revision_id", doc.v1).containsEntry("version", expectedVersion);
        assertThat(revisionRow(doc.v1)).as(label + ": confirmed version and its time kept").isEqualTo(confirmed);

        JsonNode detail = json(send(get("/api/documents/" + doc.id))).get("data");
        assertThat(detail.get("currentRevision")).isEqualTo(json(winner).get("data").get("revision"));
        assertThat(detail.get("confirmedRevision").get("contentRevisionId").asString()).isEqualTo(Long.toString(doc.v1));
        assertThat(detail.get("document").get("state").asString()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(json(send(get(revisions(doc.id)))).get("data").get("totalElements").asString()).isEqualTo("2");
        assertThat(json(send(get(revisions(doc.id) + "/" + winnerId))).get("data")).isEqualTo(detail.get("currentRevision"));
        assertThat(json(send(get("/api/work-projects/" + doc.work + "/document"))).get("data").get("document")).isEqualTo(detail);

        HttpResponse<String> next = send(save(doc.id, Long.toString(expectedVersion), "제목", label + " follow-up"));
        assertThat(next.statusCode()).as(label + ": the latest version saves").isEqualTo(201);
        assertThat(json(next).get("data").get("revision").get("revisionNo").asInt()).isEqualTo(3);
    }

    /** Onboarding result and product description stay separate documents; W1 confirmations are listed as results (W2-7). */
    private void assertSeparated(Confirmation confirmation, Doc doc, int w1Versions) throws Exception {
        String source = confirmation == Confirmation.DIRECTION_APPROVAL ? "BRAND_FIRST_DOCUMENT" : "CHECKPOINT_ABOUT";
        assertThat(count("content_document WHERE result_source = '" + source + "' AND work_project_id IS NULL")).isOne();
        assertThat(count("content_revision r JOIN content_document d ON d.content_document_id = r.content_document_id "
                + "WHERE d.result_source = '" + source + "' AND r.source_type = 'COMPOSED'")).isOne();
        assertThat(count("content_revision WHERE content_document_id = " + doc.id + " AND source_type = 'MANUAL_EDIT'"))
                .isEqualTo(w1Versions);
        JsonNode listed = json(send(get("/api/results"))).get("data").get("items");
        List<JsonNode> results = new ArrayList<>();
        int descriptions = 0;
        for (JsonNode row : listed) {
            if (row.get("resultSource").isNull()) {
                descriptions++;
                assertThat(row.get("documentId").asString()).isEqualTo(Long.toString(doc.id));
                assertThat(row.get("documentType").asString()).isEqualTo("PRODUCT_DESCRIPTION");
            } else {
                results.add(row);
            }
        }
        assertThat(results).as("exactly one onboarding result").hasSize(1);
        assertThat(descriptions).as("W2-7: the document's confirmed versions are results too, nothing else")
                .isEqualTo(count("content_revision WHERE content_document_id = " + doc.id + " AND confirmed_at IS NOT NULL"));
        assertThat(results.get(0).get("resultSource").asString()).isEqualTo(source);
        JsonNode heads = json(send(get("/api/onboarding"))).get("data").get("resultHeads");
        assertThat(heads).hasSize(1);
        long resultDocument = jdbc.queryForObject("SELECT content_document_id FROM content_document WHERE result_source = ?",
                Long.class, source);
        assertError(send(get(revisions(resultDocument))), 404, "RESOURCE_NOT_FOUND");
    }

    // ---- onboarding fixtures (as ProductDescriptionOnboardingConcurrencyMysqlTest, over real HTTP) ---------------

    /** 행 초기화는 계정도 지우므로(AUTH-FINAL) 초기화마다 새 시험 계정으로 다시 로그인한다. */
    private void resetOnboarding() throws Exception {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        jdbc.update("UPDATE creator_profile SET creator_name = '예시 작가', work_field = '도자', workshop_name = '새벽공방' "
                + "WHERE creator_profile_id = 1");
        loginAsProfileOne();
    }

    /** Brings the confirmation to "one HTTP call records the first result" and returns that call. */
    private HttpRequest ready(Confirmation confirmation) throws Exception {
        if (confirmation == Confirmation.DIRECTION_APPROVAL) {
            String candidate = directionBundle().getFirst();
            assertThat(send(request("PUT", "/api/onboarding/choice-items/DIRECTION/selection", "{\"expectedVersion\":\""
                    + itemVersion() + "\",\"candidateId\":\"" + candidate + "\"}", "application/json")).statusCode()).isEqualTo(200);
            return request("POST", "/api/onboarding/choice-items/DIRECTION/approval",
                    "{\"expectedVersion\":\"" + itemVersion() + "\"}", "application/json");
        }
        HttpResponse<String> built = send(request("POST", "/api/onboarding/checkpoints/ABOUT/build", null, null));
        assertThat(built.statusCode()).isEqualTo(200);
        JsonNode checkpoint = json(built).get("data").get("checkpoint");
        return request("POST", "/api/onboarding/checkpoints/ABOUT/acceptance", "{\"expectedVersion\":\""
                + checkpoint.get("version").asString() + "\",\"inputHash\":\"" + checkpoint.get("inputHash").asString() + "\"}",
                "application/json");
    }

    private List<String> directionBundle() {
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider, "
                + "model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, 'ONBOARDING_DIRECTION', "
                + "'w1-2-server-job-0001', REPEAT('a', 64), '{}', 'depth-template-v1', 'mock', 'depth-template-v1', "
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

    /** Bounded poll: true once {@code lock} times out (1 s lock wait), i.e. another transaction holds it. */
    private boolean awaitBlocked(Runnable lock) {
        for (int attempt = 0; attempt < 20; attempt++) {
            try {
                LockAssertions.withShortLockWait(tx, jdbc, lock);
            } catch (PessimisticLockingFailureException held) {
                return true;
            }
        }
        return false;
    }

    // ---- W1 fixtures ------------------------------------------------------------------------------------------

    /** A ready DETAIL_PAGE work draft (SQL) and its EMPTY document prepared through EP-WR-12. */
    private record Doc(long id, long work, long product, long v1) {}

    private Doc document(String key) throws Exception {
        long product = product(key + "-p");
        String workKey = (key + "-work-00000000000000").substring(0, 24);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, context, concept, step, "
                + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (1, 'DETAIL_PAGE', "
                + "'유기 그릇 상세페이지', ?, '손으로 두드린 결', '사용 장면 중심', 3, ?, REPEAT('b', 64), ?, ?)",
                product, workKey, TS, TS);
        long work = jdbc.queryForObject("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = ?",
                Long.class, workKey);
        HttpResponse<String> prepared = send(request("POST", "/api/work-projects/" + work + "/document", null, null));
        assertThat(prepared.statusCode()).isEqualTo(201);
        long id = Long.parseLong(json(prepared).get("data").get("document").get("contentDocumentId").asString());
        return new Doc(id, work, product, 0);
    }

    /** A document whose v1 is confirmed (version 2). */
    private Doc confirmedDocument(String key) throws Exception {
        Doc doc = document(key);
        String v1 = id(send(save(doc.id, "0", "제목", "확정본")));
        assertThat(send(confirm(doc.id, "1", v1)).statusCode()).isEqualTo(200);
        return new Doc(doc.id, doc.work, doc.product, Long.parseLong(v1));
    }

    private long product(String key) {
        String productKey = (key + "-product-0000000000").substring(0, 24);
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 1000, ?, REPEAT('a', 64), ?, ?)",
                productKey, TS, TS);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, productKey);
    }

    private HttpRequest patchProduct(long work, String productId) {
        String version = jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM work_project WHERE work_project_id = ?",
                String.class, work);
        String value = productId == null ? "null" : "\"" + productId + "\"";
        return request("PATCH", "/api/work-projects/" + work, "{\"expectedVersion\":\"" + version + "\",\"productId\":" + value + "}",
                "application/json");
    }

    private Map<String, Object> documentRow(long id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, "
                + "DATE_FORMAT(updated_at, '%Y-%m-%d %H:%i:%s.%f') AS updated FROM content_document WHERE content_document_id = ?", id);
    }

    private Map<String, Object> revisionRow(long id) {
        return jdbc.queryForMap("SELECT revision_no, title, body, source_type, "
                + "DATE_FORMAT(confirmed_at, '%Y-%m-%d %H:%i:%s.%f') AS confirmed_at FROM content_revision WHERE content_revision_id = ?", id);
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    // ---- HTTP helpers -----------------------------------------------------------------------------------------

    private static String revisions(long doc) {
        return "/api/documents/" + doc + "/revisions";
    }

    private static String confirmation(long doc) {
        return "/api/documents/" + doc + "/confirmation";
    }

    private HttpRequest save(long doc, String version, String title, String body) {
        return request("POST", revisions(doc), mapper.writeValueAsString(Map.of("expectedVersion", version, "title", title,
                "body", body)), "application/json");
    }

    private HttpRequest confirm(long doc, String version, String revisionId) {
        return request("PUT", confirmation(doc), "{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\""
                + revisionId + "\"}", "application/json");
    }

    private HttpRequest get(String path) {
        return request("GET", path, null, null);
    }

    private HttpRequest request(String method, String path, String body, String contentType) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (contentType != null) builder.header("Content-Type", contentType);
        return builder.build();
    }

    /** A syntactically valid save body of exactly {@code bytes} UTF-8 bytes (its body field is far over 50,000). */
    private static String jsonOfSize(long bytes) {
        String head = "{\"expectedVersion\":\"0\",\"title\":\"t\",\"body\":\"";
        String tail = "\"}";
        return head + "a".repeat((int) (bytes - head.length() - tail.length())) + tail;
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return session.send(request);
    }

    private HttpResponse<String> sendUnchecked(HttpRequest request) {
        try {
            return send(request);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private CompletableFuture<HttpResponse<String>> async(HttpRequest request) {
        return session.sendAsync(request);
    }

    /** The answer within 10 s (a request that waited for the other side's locks would not finish in time). */
    private static HttpResponse<String> within10s(CompletableFuture<HttpResponse<String>> response) {
        try {
            return response.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError("no answer within 10 s", e);
        }
    }

    private static List<HttpResponse<String>> collect(List<CompletableFuture<HttpResponse<String>>> responses) throws Exception {
        List<HttpResponse<String>> done = new ArrayList<>();
        for (var response : responses) done.add(response.get(WAIT, TimeUnit.SECONDS));
        return done;
    }

    private String id(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isIn(200, 201);
        return json(response).get("data").get("revision").get("contentRevisionId").asString();
    }

    private JsonNode json(HttpResponse<String> response) {
        return mapper.readTree(response.body());
    }

    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).get().asString().startsWith("application/json");
        JsonNode body = json(response);
        assertThat(body.get("error").get("code").asString()).isEqualTo(code);
        assertThat(body.get("meta").get("requestId").asString()).startsWith("req_");
        assertThat(body.get("meta").get("replayed").asBoolean()).isFalse();
        assertThat(body.has("data")).isFalse();
    }

    /** Bounded wait until {@code count} other connections of this account run a statement with both fragments. */
    private void awaitWaiting(String table, String lockClause, int count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID <> "
                    + "CONNECTION_ID() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ? AND LOWER(INFO) LIKE ?",
                    Integer.class, "%" + table + "%", "%" + lockClause + "%");
            if (waiting != null && waiting >= count) return;
            Thread.onSpinWait();
        }
        throw new AssertionError("no " + count + " statement(s) waiting on " + table + " " + lockClause);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT, TimeUnit.SECONDS)) throw new IllegalStateException("timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // ---- gated clock --------------------------------------------------------------------------------------

    static final class Gate {
        private final CountDownLatch reached = new CountDownLatch(1);
        private final CountDownLatch released = new CountDownLatch(1);

        void awaitReached() throws InterruptedException, TimeoutException {
            if (!reached.await(WAIT, TimeUnit.SECONDS)) throw new TimeoutException("gate not reached");
        }

        void release() { released.countDown(); }

        private void pass() {
            reached.countDown();
            await(released);
        }
    }

    /**
     * UTC system clock. When armed, the next {@code instant()} call whose stack contains {@code type}'s method whose
     * name contains {@code method} (e.g. {@code lambda$saveRevision}) stops until the gate is released. Test-only bean.
     */
    static final class GatedClock extends Clock {
        private record Arm(String type, String method, Gate gate) {}

        private final Clock base = Clock.systemUTC();
        private final AtomicReference<Arm> armed = new AtomicReference<>();

        Gate arm(Class<?> type, String method) {
            Gate gate = new Gate();
            armed.set(new Arm(type.getName(), method, gate));
            return gate;
        }

        void disarm() {
            Arm arm = armed.getAndSet(null);
            if (arm != null) arm.gate().release();
        }

        @Override public Instant instant() {
            Arm arm = armed.get();
            if (arm != null && calledFrom(arm) && armed.compareAndSet(arm, null)) arm.gate().pass();
            return base.instant();
        }

        private static boolean calledFrom(Arm arm) {
            return StackWalker.getInstance().walk(frames -> frames.anyMatch(
                    f -> f.getClassName().equals(arm.type()) && f.getMethodName().contains(arm.method())));
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return base.withZone(zone); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class GatedClockConfiguration {
        @Bean @Primary GatedClock gatedClock() {
            return new GatedClock();
        }
    }
}
