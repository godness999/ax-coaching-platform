package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiJobTargets;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.writing.service.ProductDescriptionGenerationJobs;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.service.WorkProjectService;
import com.axcoaching.backend.writing.controller.ProductDescriptionRevisionServerMysqlTest.Gate;
import com.axcoaching.backend.writing.controller.ProductDescriptionRevisionServerMysqlTest.GatedClock;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationRequest;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionGenerationService;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W1-3-5 EP-WR-05 / EP-WR-09 on the real embedded Tomcat (127.0.0.1, random port, isolated schema, mock provider,
 * worker off; accepted jobs are run on test threads through the real {@link AiJobExecution}, never over a network):
 * same-key resends over real connections (one document: serialized by the document lock; two documents: serialized by
 * the {@code ai_job} key UNIQUE and its MySQL 1062), different keys, edits / confirmations / D-WK-04 / result apply
 * racing an acceptance or a selection, and selections racing each other.
 *
 * <p>Ordering without sleeping, as in {@code ProductDescriptionRevisionServerMysqlTest} (whose {@link GatedClock} this
 * context reuses): a request armed through the clock stops at its first {@code clock.instant()} after its locks
 * (acceptance: after work/document locks; EP-WR-08/09/10 and D-WK-04: after their row locks; the result apply: in its
 * completion transaction after the {@code ai_job} lock, before the document lock), or a test transaction holds a row or
 * an uncommitted key. That a competitor really waits is observed in {@code information_schema.PROCESSLIST}; "does not
 * wait" is a competitor finishing within 10 s while the other side is still paused. Observations of these runs, not a
 * proof for every interleaving.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@Import(ProductDescriptionRevisionServerMysqlTest.GatedClockConfiguration.class)
class ProductDescriptionGenerationServerMysqlTest {
    private static final String TS = "2026-11-26 00:00:00.000000";
    private static final long WAIT = 20;

    @LocalServerPort int port;
    @Autowired Environment environment;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired TransactionTemplate tx;
    @Autowired ContentDocumentRepository documents;
    @Autowired AiJobExecution execution;
    @Autowired AiJobRepository jobs;
    @Autowired AiProperties ai;
    @Autowired ProductDescriptionGenerationJobs w1Jobs;
    @Autowired OnboardingInitializer initializer;
    @Autowired GatedClock clock;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    /** AUTH-1-2B: 프로필 1에 붙인 시험 계정의 실제 로그인 세션(쿠키·세션 문맥·CSRF). */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private AuthHttpSession session;
    private ExecutorService pool;
    private int keys;

    @BeforeEach void resetToStartupRows() {
        clock.disarm();
        pool = Executors.newFixedThreadPool(8);
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        TestAccounts.resetLoginLimits(limits);
        session = loginAsProfileOne();
    }

    @AfterEach void cleanRows() throws InterruptedException {
        clock.disarm();
        pool.shutdownNow();
        assertThat(pool.awaitTermination(WAIT, TimeUnit.SECONDS)).isTrue();
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void serverIsLocalOnlyWithTheMockProviderAndNoWorker() {
        assertThat(environment.getProperty("server.address")).isEqualTo("127.0.0.1");
        assertThat(environment.getProperty("ai.provider")).isEqualTo("mock");
        assertThat(environment.getProperty("ai.worker-enabled")).isEqualTo("false");
        assertThat(jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class)).isEqualTo(50);
    }

    // ---- same key, one document: the document lock serializes ---------------------------------------------

    @Test void sameKeyRequestsWaitingOnTheDocumentLockMakeOneJob() throws Exception {
        for (int requests : new int[] {2, 5}) {
            for (int round = 0; round < 2; round++) {
                String label = requests + " requests, round " + round;
                long doc = document("gsrv-skey-" + requests + "-" + round);
                Map<String, Object> before = documentRow(doc);
                String key = key();
                List<CompletableFuture<HttpResponse<String>>> responses = new ArrayList<>();
                LockAssertions.whileHeld(tx, () -> documents.findProductDescriptionByIdForUpdate(1L, doc).orElseThrow(), () -> {
                    for (int i = 0; i < requests; i++) responses.add(async(generate(doc, key, "0")));
                    awaitWaiting("from content_document", "for update", requests);
                    assertThat(responses).noneMatch(CompletableFuture::isDone);
                });
                assertOneJob(label, doc, key, collect(responses), before);
                retire();
            }
        }
    }

    @Test void sameKeyRequestsStartedTogetherMakeOneJob() throws Exception {
        for (int round = 0; round < 5; round++) {
            long doc = document("gsrv-sraw-" + round);
            Map<String, Object> before = documentRow(doc);
            String key = key();
            assertOneJob("ungated round " + round, doc, key, together(4, i -> generate(doc, key, "0")), before);
            retire();
        }
    }

    // ---- same key, two documents: the ai_job key UNIQUE serializes ------------------------------------------

    /**
     * Deterministic 1062 path: a test transaction holds an uncommitted job with the key. The request passes every
     * check (its plain lookup cannot see that row), waits at its INSERT on the key, and after the holder commits gets
     * MySQL 1062, rolls back and re-reads: the holder's hash decides replay (202) or 409. After a rollback the same
     * request simply inserts. Since W1-3-6A only one of the two requests reaches its INSERT: the other waits at the
     * shared acceptance gate the first one holds, and after the commit finds the holder's job by its key lookup.
     */
    @Test void insertWaitingOnAnUncommittedSameKeyResolvesAfterTheHolderEnds() throws Exception {
        long a = document("gsrv-uniq-a");
        long b = document("gsrv-uniq-b");

        // (1) the holder is "doc A, version 0" and commits: the same request is a replay, doc B's is a conflict
        String key = key();
        Holder holder = holdJob(key, ProductDescriptionGenerationRequest.requestHash(a, 0), a);
        CompletableFuture<HttpResponse<String>> sameRequest = async(generate(a, key, "0"));
        CompletableFuture<HttpResponse<String>> otherDocument = async(generate(b, key, "0"));
        awaitWaiting("insert into ai_job", "", 1);
        awaitWaiting("from ai_job_acceptance_gate", "for update", 1);
        assertThat(sameRequest.isDone() || otherDocument.isDone()).isFalse();
        long held = holder.commit();
        HttpResponse<String> replay = sameRequest.get(WAIT, TimeUnit.SECONDS);
        assertThat(replay.statusCode()).as(replay.body()).isEqualTo(202);
        assertThat(json(replay).get("data").get("aiJobId").asString()).isEqualTo(Long.toString(held));
        assertThat(json(replay).get("data").get("replayed").asBoolean()).isTrue();
        assertThat(json(replay).get("meta").get("replayed").asBoolean()).isTrue();
        assertThat(replay.headers().firstValue("Location")).contains("/api/ai-jobs/" + held);
        assertError(otherDocument.get(WAIT, TimeUnit.SECONDS), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(count("ai_job WHERE idempotency_key = '" + key + "'")).isOne();

        // (2) the holder rolls back: the waiting INSERT completes as a new acceptance
        String second = key();
        Holder rolledBack = holdJob(second, ProductDescriptionGenerationRequest.requestHash(a, 0), a);
        CompletableFuture<HttpResponse<String>> fresh = async(generate(b, second, "0"));
        awaitWaiting("insert into ai_job", "", 1);
        rolledBack.rollback();
        HttpResponse<String> created = fresh.get(WAIT, TimeUnit.SECONDS);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(202);
        assertThat(json(created).get("data").get("replayed").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("SELECT request_hash FROM ai_job WHERE idempotency_key = ?", String.class, second))
                .isEqualTo(ProductDescriptionGenerationRequest.requestHash(b, 0));
        assertThat(documentRow(a)).containsEntry("version", 0L);
        assertThat(documentRow(b)).containsEntry("version", 0L);
    }

    @Test void sameKeyForTwoDocumentsStartedTogetherMakesOneJobAndOneConflict() throws Exception {
        for (int round = 0; round < 5; round++) {
            long a = document("gsrv-twod-a" + round);
            long b = document("gsrv-twod-b" + round);
            String key = key();
            List<HttpResponse<String>> responses = together(2, i -> generate(i == 0 ? a : b, key, "0"));
            List<Integer> statuses = responses.stream().map(HttpResponse::statusCode).sorted().toList();
            assertThat(statuses).as("round " + round + ": " + bodies(responses)).containsExactly(202, 409);
            HttpResponse<String> won = responses.stream().filter(r -> r.statusCode() == 202).findFirst().orElseThrow();
            assertThat(json(won).get("data").get("replayed").asBoolean()).isFalse();
            assertError(responses.stream().filter(r -> r.statusCode() == 409).findFirst().orElseThrow(), 409,
                    "IDEMPOTENCY_KEY_REUSED");
            assertThat(count("ai_job WHERE idempotency_key = '" + key + "'")).isOne();
            retire();
        }
    }

    @Test void differentKeysOnOneDocumentAreAllAccepted() throws Exception {
        long doc = document("gsrv-dkey-01");
        Map<String, Object> before = documentRow(doc);
        List<HttpResponse<String>> responses = together(4, i -> generate(doc, key(), "0"));
        Set<String> ids = new HashSet<>();
        for (HttpResponse<String> response : responses) {
            assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
            assertThat(json(response).get("data").get("replayed").asBoolean()).isFalse();
            ids.add(json(response).get("data").get("aiJobId").asString());
        }
        assertThat(ids).hasSize(4);
        assertThat(count("ai_job WHERE status = 'PENDING' AND purpose = 'PRODUCT_DESCRIPTION'")).isEqualTo(4);
        assertThat(documentRow(doc)).isEqualTo(before);
        assertThat(count("content_revision")).isZero();
    }

    // ---- acceptance vs edit / D-WK-04 / result apply ---------------------------------------------------------

    @Test void editHoldingTheLockMakesTheAcceptanceWaitAndConflict() throws Exception {
        long doc = document("gsrv-edit-01");
        Gate gate = clock.arm(ProductDescriptionService.class, "lambda$saveRevision");
        CompletableFuture<HttpResponse<String>> editing = async(save(doc, "0", "먼저 고친 본문"));
        gate.awaitReached();
        CompletableFuture<HttpResponse<String>> accepting = async(generate(doc, key(), "0"));
        awaitWaiting("from content_document", "for update", 1);
        gate.release();

        assertThat(editing.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(201);
        HttpResponse<String> conflict = accepting.get(WAIT, TimeUnit.SECONDS);
        assertError(conflict, 409, "VERSION_CONFLICT");
        assertThat(json(conflict).get("error").get("details").get("currentVersion").asString()).isEqualTo("1");
        assertThat(count("ai_job")).isZero();
    }

    @Test void acceptanceHoldingTheLockMakesTheEditWaitButNotFail() throws Exception {
        long doc = document("gsrv-edit-02");
        Gate gate = clock.arm(ProductDescriptionGenerationService.class, "attempt");
        CompletableFuture<HttpResponse<String>> accepting = async(generate(doc, key(), "0"));
        gate.awaitReached();
        CompletableFuture<HttpResponse<String>> editing = async(save(doc, "0", "접수 중 수정"));
        awaitWaiting("from content_document", "for update", 1);
        assertThat(editing.isDone()).isFalse();
        gate.release();

        HttpResponse<String> accepted = accepting.get(WAIT, TimeUnit.SECONDS);
        assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(202);
        assertThat(editing.get(WAIT, TimeUnit.SECONDS).statusCode()).as("acceptance does not change the version").isEqualTo(201);
        assertThat(documentRow(doc)).containsEntry("version", 1L);
        // the job still expects version 0: its draft will only be history
        String jobId = json(accepted).get("data").get("aiJobId").asString();
        assertThat(execution.run(Long.parseLong(jobId))).isTrue();
        assertThat(documentRow(doc)).containsEntry("version", 1L);
        assertThat(count("content_revision WHERE content_document_id = " + doc)).isEqualTo(2);
    }

    @Test void productChangeHoldingTheWorkMakesTheAcceptanceWaitAndConflict() throws Exception {
        long doc = document("gsrv-prod-01");
        long work = workOf(doc);
        long other = product("gsrv-prod-01-other");
        Gate changing = clock.arm(WorkProjectService.class, "lambda$update");
        CompletableFuture<HttpResponse<String>> change = async(patchProduct(work, Long.toString(other)));
        changing.awaitReached();
        CompletableFuture<HttpResponse<String>> accepting = async(generate(doc, key(), "0"));
        awaitWaiting("from work_project", "for share", 1);
        changing.release();

        assertThat(change.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        HttpResponse<String> refused = accepting.get(WAIT, TimeUnit.SECONDS);
        assertError(refused, 409, "WORK_PRODUCT_CHANGED");
        assertThat(json(refused).get("error").get("details").get("workProductId").asString()).isEqualTo(Long.toString(other));
        assertThat(count("ai_job")).isZero();
    }

    @Test void acceptanceHoldingTheWorkMakesTheProductChangeWait() throws Exception {
        long doc = document("gsrv-prod-02");
        long work = workOf(doc);
        Gate gate = clock.arm(ProductDescriptionGenerationService.class, "attempt");
        CompletableFuture<HttpResponse<String>> accepting = async(generate(doc, key(), "0"));
        gate.awaitReached();
        CompletableFuture<HttpResponse<String>> change = async(patchProduct(work, null));
        awaitWaiting("from work_project", "for update", 1);
        assertThat(change.isDone()).isFalse();
        gate.release();

        HttpResponse<String> accepted = accepting.get(WAIT, TimeUnit.SECONDS);
        assertThat(accepted.statusCode()).isEqualTo(202);
        assertThat(change.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        // the job was accepted for the old product; its result can only be history (apply condition 4)
        assertThat(execution.run(Long.parseLong(json(accepted).get("data").get("aiJobId").asString()))).isTrue();
        assertThat(documentRow(doc)).containsEntry("current_revision_id", null).containsEntry("version", 0L);
        assertThat(count("content_revision WHERE content_document_id = " + doc)).isOne();
    }

    /**
     * The result apply holds its job row (paused after the ai_job lock): a resend of that job's key and a new key on
     * the same document do not wait for it (an acceptance never locks an existing job), and the resend reports the
     * job's state at that moment.
     */
    @Test void acceptanceNeverWaitsForAJobRowLockedByItsApply() throws Exception {
        long doc = document("gsrv-apply-01");
        String key = key();
        String jobId = json(send(generate(doc, key, "0"))).get("data").get("aiJobId").asString();
        Gate applying = clock.arm(AiJobExecution.class, "complete");
        Future<Boolean> run = pool.submit(() -> execution.run(Long.parseLong(jobId)));
        applying.awaitReached();

        HttpResponse<String> replay = within10s(async(generate(doc, key, "0")));
        assertThat(replay.statusCode()).isEqualTo(202);
        assertThat(json(replay).get("data").get("status").asString()).isEqualTo("RUNNING");
        assertThat(json(replay).get("data").get("pollAfterMs").asInt()).isEqualTo(2000);
        assertThat(json(replay).get("data").get("replayed").asBoolean()).isTrue();
        HttpResponse<String> another = within10s(async(generate(doc, key(), "0")));
        assertThat(another.statusCode()).isEqualTo(202);
        applying.release();
        assertThat(run.get(WAIT, TimeUnit.SECONDS)).isTrue();

        HttpResponse<String> after = send(generate(doc, key, "0"));
        assertThat(json(after).get("data").get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(json(after).get("data").get("replayed").asBoolean()).isTrue();
        assertThat(count("ai_job")).isEqualTo(2);
    }

    /**
     * Acceptance holds the document lock and the gate; the apply of a job claimed before it (holding its job row)
     * waits for the document, and a claim of another PENDING job of the same document (holding that job row) waits for
     * the gate (W2-3-7A-R1-2); no cycle, all three finish.
     */
    @Test void applyWaitingForAnAcceptanceDocumentLockIsNotADeadlock() throws Exception {
        for (int round = 0; round < 3; round++) {
            long doc = document("gsrv-apply-2" + round);
            String jobId = json(send(generate(doc, key(), "0"))).get("data").get("aiJobId").asString();
            String claimId = json(send(generate(doc, key(), "0"))).get("data").get("aiJobId").asString();
            var generating = new CountDownLatch(1);
            var finishGenerating = new CountDownLatch(1);
            Future<Boolean> run = pool.submit(() -> heldExecution(generating, finishGenerating).run(Long.parseLong(jobId)));
            assertThat(generating.await(WAIT, TimeUnit.SECONDS)).as("claimed before the acceptance").isTrue();
            Gate gate = clock.arm(ProductDescriptionGenerationService.class, "attempt");
            CompletableFuture<HttpResponse<String>> accepting = async(generate(doc, key(), "0"));
            gate.awaitReached();
            finishGenerating.countDown();
            awaitWaiting("from content_document", "for update", 1);
            Future<Boolean> claim = pool.submit(() -> execution.run(Long.parseLong(claimId)));
            awaitWaiting("from ai_job_acceptance_gate", "for update", 1);
            assertThat(run.isDone() || claim.isDone()).isFalse();
            gate.release();

            assertThat(accepting.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(202);
            assertThat(run.get(WAIT, TimeUnit.SECONDS)).isTrue();
            assertThat(claim.get(WAIT, TimeUnit.SECONDS)).isTrue();
            for (String job : List.of(jobId, claimId)) {
                assertThat(jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, Long.parseLong(job)))
                        .isEqualTo("SUCCEEDED");
            }
            assertThat(documentRow(doc)).as("one draft moved the current text, the other stayed in the history")
                    .containsEntry("version", 1L);
            retire();
        }
    }

    /** The production executor whose W1 provider call stops after the claim until {@code release} opens. */
    private AiJobExecution heldExecution(CountDownLatch started, CountDownLatch release) {
        ProductDescriptionGenerationJobs held = mock(ProductDescriptionGenerationJobs.class, delegatesTo(w1Jobs));
        doAnswer(call -> {
            started.countDown();
            if (!release.await(WAIT, TimeUnit.SECONDS)) throw new IllegalStateException("provider not released");
            return w1Jobs.execute(call.getArgument(0));
        }).when(held).execute(any());
        return new AiJobExecution(jobs, new AiJobTargets(List.of(held)), tx, ai, clock);
    }

    // ---- EP-WR-09 races --------------------------------------------------------------------------------------

    @Test void twoSelectionsWaitingOnTheDocumentLockOneWinsTheOtherConflicts() throws Exception {
        for (int round = 0; round < 3; round++) {
            Drafts d = drafts("gsrv-sel2-" + round, 3);   // d0 current (version 1), d1 and d2 in the history
            List<CompletableFuture<HttpResponse<String>>> responses = new ArrayList<>();
            LockAssertions.whileHeld(tx, () -> documents.findProductDescriptionByIdForUpdate(1L, d.doc).orElseThrow(), () -> {
                responses.add(async(select(d.doc, "1", d.ids.get(1))));
                responses.add(async(select(d.doc, "1", d.ids.get(2))));
                awaitWaiting("from content_document", "for update", 2);
            });
            assertOneSelection(d, collect(responses));
        }
        for (int round = 0; round < 5; round++) {
            Drafts d = drafts("gsrv-selr-" + round, 3);
            assertOneSelection(d, together(2, i -> select(d.doc, "1", d.ids.get(1 + i))));
        }
    }

    @Test void editAndSelectionEachWaitForTheOtherAndTheLaterConflicts() throws Exception {
        // selection first
        Drafts d = drafts("gsrv-sele-01", 2);
        Gate selecting = clock.arm(ProductDescriptionService.class, "lambda$selectGenerated");
        CompletableFuture<HttpResponse<String>> select = async(select(d.doc, "1", d.ids.get(1)));
        selecting.awaitReached();
        CompletableFuture<HttpResponse<String>> edit = async(save(d.doc, "1", "선택 중 수정"));
        awaitWaiting("from content_document", "for update", 1);
        selecting.release();
        assertThat(select.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertError(edit.get(WAIT, TimeUnit.SECONDS), 409, "VERSION_CONFLICT");
        assertThat(documentRow(d.doc)).containsEntry("current_revision_id", Long.parseLong(d.ids.get(1))).containsEntry("version", 2L);
        assertThat(count("content_revision WHERE content_document_id = " + d.doc)).isEqualTo(2);

        // edit first
        Drafts e = drafts("gsrv-sele-02", 2);
        Gate editing = clock.arm(ProductDescriptionService.class, "lambda$saveRevision");
        CompletableFuture<HttpResponse<String>> edit2 = async(save(e.doc, "1", "먼저 수정"));
        editing.awaitReached();
        CompletableFuture<HttpResponse<String>> select2 = async(select(e.doc, "1", e.ids.get(1)));
        awaitWaiting("from content_document", "for update", 1);
        editing.release();
        HttpResponse<String> saved = edit2.get(WAIT, TimeUnit.SECONDS);
        assertThat(saved.statusCode()).isEqualTo(201);
        assertError(select2.get(WAIT, TimeUnit.SECONDS), 409, "VERSION_CONFLICT");
        String manual = json(saved).get("data").get("revision").get("contentRevisionId").asString();
        assertThat(documentRow(e.doc)).containsEntry("current_revision_id", Long.parseLong(manual)).containsEntry("version", 2L);
    }

    @Test void confirmationAndSelectionEachWaitForTheOtherAndTheLaterConflicts() throws Exception {
        // confirmation first: the selection then conflicts, the confirmed draft stays confirmed and current
        Drafts d = drafts("gsrv-selc-01", 2);
        Gate confirming = clock.arm(ProductDescriptionService.class, "lambda$confirm");
        CompletableFuture<HttpResponse<String>> confirm = async(confirm(d.doc, "1", d.ids.get(0)));
        confirming.awaitReached();
        CompletableFuture<HttpResponse<String>> select = async(select(d.doc, "1", d.ids.get(1)));
        awaitWaiting("from content_document", "for update", 1);
        confirming.release();
        assertThat(confirm.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertError(select.get(WAIT, TimeUnit.SECONDS), 409, "VERSION_CONFLICT");
        assertThat(documentRow(d.doc)).containsEntry("current_revision_id", Long.parseLong(d.ids.get(0)))
                .containsEntry("confirmed_revision_id", Long.parseLong(d.ids.get(0))).containsEntry("version", 2L);

        // selection first: the confirmation of the old current text conflicts; nothing is confirmed
        Drafts e = drafts("gsrv-selc-02", 2);
        Gate selecting = clock.arm(ProductDescriptionService.class, "lambda$selectGenerated");
        CompletableFuture<HttpResponse<String>> select2 = async(select(e.doc, "1", e.ids.get(1)));
        selecting.awaitReached();
        CompletableFuture<HttpResponse<String>> confirm2 = async(confirm(e.doc, "1", e.ids.get(0)));
        awaitWaiting("from content_document", "for update", 1);
        selecting.release();
        assertThat(select2.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertError(confirm2.get(WAIT, TimeUnit.SECONDS), 409, "VERSION_CONFLICT");
        assertThat(documentRow(e.doc)).containsEntry("current_revision_id", Long.parseLong(e.ids.get(1)))
                .containsEntry("confirmed_revision_id", null).containsEntry("version", 2L);
        assertThat(count("content_revision WHERE confirmed_at IS NOT NULL AND content_document_id = " + e.doc)).isZero();
        // with the fresh version the old text is no longer current
        assertError(send(confirm(e.doc, "2", e.ids.get(0))), 409, "CURRENT_REVISION_CHANGED");
    }

    @Test void selectionAndResultApplyEitherOrderNeverOverwriteTheSelection() throws Exception {
        // apply paused after its job lock, selection commits first: the late draft is history only
        Drafts d = drafts("gsrv-sela-01", 2);
        String late = json(send(generate(d.doc, key(), "1"))).get("data").get("aiJobId").asString();
        Gate applying = clock.arm(AiJobExecution.class, "complete");
        Future<Boolean> run = pool.submit(() -> execution.run(Long.parseLong(late)));
        applying.awaitReached();
        HttpResponse<String> selected = within10s(async(select(d.doc, "1", d.ids.get(1))));
        assertThat(selected.statusCode()).as("the selection does not wait for the job row").isEqualTo(200);
        applying.release();
        assertThat(run.get(WAIT, TimeUnit.SECONDS)).isTrue();
        assertThat(documentRow(d.doc)).containsEntry("current_revision_id", Long.parseLong(d.ids.get(1))).containsEntry("version", 2L);
        assertThat(count("content_revision WHERE content_document_id = " + d.doc)).isEqualTo(3);

        // selection holds the document, the apply waits for it, then finds a new version: history only
        Drafts e = drafts("gsrv-sela-02", 2);
        String late2 = json(send(generate(e.doc, key(), "1"))).get("data").get("aiJobId").asString();
        Gate selecting = clock.arm(ProductDescriptionService.class, "lambda$selectGenerated");
        CompletableFuture<HttpResponse<String>> select2 = async(select(e.doc, "1", e.ids.get(1)));
        selecting.awaitReached();
        Future<Boolean> run2 = pool.submit(() -> execution.run(Long.parseLong(late2)));
        awaitWaiting("from content_document", "for update", 1);
        selecting.release();
        assertThat(select2.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertThat(run2.get(WAIT, TimeUnit.SECONDS)).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, Long.parseLong(late2)))
                .isEqualTo("SUCCEEDED");
        assertThat(documentRow(e.doc)).containsEntry("current_revision_id", Long.parseLong(e.ids.get(1))).containsEntry("version", 2L);
        assertThat(count("content_revision WHERE content_document_id = " + e.doc)).isEqualTo(3);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    private record Drafts(long doc, List<String> ids) {}

    /** A document with {@code n} AI drafts accepted at version 0: the first run became current (version 1). */
    private Drafts drafts(String key, int n) throws Exception {
        long doc = document(key);
        List<String> jobs = new ArrayList<>();
        for (int i = 0; i < n; i++) jobs.add(json(send(generate(doc, key(), "0"))).get("data").get("aiJobId").asString());
        List<String> ids = new ArrayList<>();
        for (String job : jobs) {
            assertThat(execution.run(Long.parseLong(job))).isTrue();
            ids.add(jdbc.queryForObject("SELECT CAST(content_revision_id AS CHAR) FROM content_revision WHERE ai_job_id = ?",
                    String.class, Long.parseLong(job)));
        }
        assertThat(documentRow(doc)).containsEntry("current_revision_id", Long.parseLong(ids.getFirst())).containsEntry("version", 1L);
        retire();
        return new Drafts(doc, ids);
    }

    private void assertOneJob(String label, long doc, String key, List<HttpResponse<String>> responses,
                              Map<String, Object> before) {
        Set<String> ids = new HashSet<>();
        int fresh = 0;
        for (HttpResponse<String> response : responses) {
            assertThat(response.statusCode()).as(label + ": " + response.body()).isEqualTo(202);
            JsonNode data = json(response).get("data");
            ids.add(data.get("aiJobId").asString());
            assertThat(response.headers().firstValue("Location")).contains("/api/ai-jobs/" + data.get("aiJobId").asString());
            assertThat(json(response).get("meta").get("replayed").asBoolean()).isEqualTo(data.get("replayed").asBoolean());
            if (!data.get("replayed").asBoolean()) fresh++;
        }
        assertThat(ids).as(label).hasSize(1);
        assertThat(fresh).as(label + ": exactly one acceptance").isOne();
        assertThat(count("ai_job WHERE idempotency_key = '" + key + "'")).as(label).isOne();
        assertThat(documentRow(doc)).as(label).isEqualTo(before);
    }

    private void assertOneSelection(Drafts d, List<HttpResponse<String>> responses) {
        List<Integer> statuses = responses.stream().map(HttpResponse::statusCode).sorted().toList();
        assertThat(statuses).as(bodies(responses)).containsExactly(200, 409);
        HttpResponse<String> won = responses.stream().filter(r -> r.statusCode() == 200).findFirst().orElseThrow();
        assertError(responses.stream().filter(r -> r.statusCode() == 409).findFirst().orElseThrow(), 409, "VERSION_CONFLICT");
        String chosen = json(won).get("data").get("document").get("currentRevisionId").asString();
        assertThat(chosen).isIn(d.ids.get(1), d.ids.get(2));
        assertThat(documentRow(d.doc)).containsEntry("current_revision_id", Long.parseLong(chosen)).containsEntry("version", 2L);
        assertThat(count("content_revision WHERE content_document_id = " + d.doc)).isEqualTo(3);
    }

    /** Ages every job out of the rate window and ends the unfinished ones, so later steps are not limited. */
    private void retire() {
        jdbc.update("UPDATE ai_job SET status = 'FAILED', error_code = 'QUEUE_EXPIRED', finished_at = updated_at "
                + "WHERE status IN ('PENDING', 'RUNNING')");
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR");
    }

    /** An uncommitted job row with {@code key}, held on a pool thread until committed or rolled back. */
    private Holder holdJob(String key, String hash, long doc) throws InterruptedException {
        long product = jdbc.queryForObject("SELECT product_id FROM content_document WHERE content_document_id = ?", Long.class, doc);
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch end = new CountDownLatch(1);
        boolean[] rollback = new boolean[1];
        Future<Long> future = pool.submit(() -> tx.execute(status -> {
            jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, product_id, idempotency_key, request_hash, "
                    + "input_snapshot, prompt_version, provider, model_name, status, created_at, updated_at) VALUES (1, "
                    + "'PRODUCT_DESCRIPTION', ?, ?, ?, '{}', 'product-description-template-v1', 'mock', 'depth-template-v1', "
                    + "'PENDING', ?, ?)", product, key, hash, TS, TS);
            Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            held.countDown();
            await(end);
            if (rollback[0]) status.setRollbackOnly();
            return id;
        }));
        if (!held.await(WAIT, TimeUnit.SECONDS)) throw new AssertionError("holder did not start");
        return new Holder(end, rollback, future);
    }

    private record Holder(CountDownLatch end, boolean[] rollbackFlag, Future<Long> future) {
        long commit() throws Exception {
            end.countDown();
            return future.get(WAIT, TimeUnit.SECONDS);
        }

        void rollback() throws Exception {
            rollbackFlag[0] = true;
            end.countDown();
            future.get(WAIT, TimeUnit.SECONDS);
        }
    }

    private long document(String key) throws Exception {
        long product = product(key);
        String workKey = (key + "-work-00000000000000").substring(0, 24);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, context, concept, step, "
                + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (1, 'DETAIL_PAGE', "
                + "'유기 그릇 상세페이지', ?, '손으로 두드린 결', '사용 장면 중심', 3, ?, REPEAT('b', 64), ?, ?)",
                product, workKey, TS, TS);
        long work = jdbc.queryForObject("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = ?",
                Long.class, workKey);
        HttpResponse<String> prepared = send(request("POST", "/api/work-projects/" + work + "/document", null));
        assertThat(prepared.statusCode()).isEqualTo(201);
        return Long.parseLong(json(prepared).get("data").get("document").get("contentDocumentId").asString());
    }

    private long product(String key) {
        String productKey = (key + "-product-0000000000").substring(0, 24);
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 1000, ?, REPEAT('a', 64), ?, ?)",
                productKey, TS, TS);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, productKey);
    }

    private long workOf(long doc) {
        return jdbc.queryForObject("SELECT work_project_id FROM content_document WHERE content_document_id = ?", Long.class, doc);
    }

    private Map<String, Object> documentRow(long id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, "
                + "DATE_FORMAT(updated_at, '%Y-%m-%d %H:%i:%s.%f') AS updated FROM content_document WHERE content_document_id = ?", id);
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    private String key() {
        return "gsrv-key-" + System.nanoTime() + "-" + (++keys);
    }

    private HttpRequest generate(long doc, String key, String version) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/documents/" + doc + "/generations"))
                .timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString("{\"expectedVersion\":\"" + version + "\"}")).build();
    }

    private HttpRequest select(long doc, String version, String revision) {
        return request("PUT", "/api/documents/" + doc + "/current-revision",
                "{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\"" + revision + "\"}");
    }

    private HttpRequest save(long doc, String version, String body) {
        return request("POST", "/api/documents/" + doc + "/revisions",
                mapper.writeValueAsString(Map.of("expectedVersion", version, "title", "제목", "body", body)));
    }

    private HttpRequest confirm(long doc, String version, String revision) {
        return request("PUT", "/api/documents/" + doc + "/confirmation",
                "{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\"" + revision + "\"}");
    }

    private HttpRequest patchProduct(long work, String productId) {
        String version = jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM work_project WHERE work_project_id = ?",
                String.class, work);
        String value = productId == null ? "null" : "\"" + productId + "\"";
        return request("PATCH", "/api/work-projects/" + work, "{\"expectedVersion\":\"" + version + "\",\"productId\":" + value + "}");
    }

    private HttpRequest request(String method, String path, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) builder.header("Content-Type", "application/json");
        return builder.build();
    }

    private interface RequestFactory {
        HttpRequest create(int index) throws Exception;
    }

    /** {@code n} requests released at once from their own threads. */
    private List<HttpResponse<String>> together(int n, RequestFactory factory) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<HttpResponse<String>>> responses = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            HttpRequest request = factory.create(i);
            responses.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                return sendUnchecked(request);
            }, pool));
        }
        start.countDown();
        return collect(responses);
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

    private static String bodies(List<HttpResponse<String>> responses) {
        return responses.stream().map(r -> r.statusCode() + " " + r.body()).toList().toString();
    }

    private JsonNode json(HttpResponse<String> response) {
        return mapper.readTree(response.body());
    }

    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).get().asString().startsWith("application/json");
        assertThat(response.headers().firstValue("Location")).isEmpty();
        JsonNode body = json(response);
        assertThat(body.get("error").get("code").asString()).isEqualTo(code);
        assertThat(body.get("meta").get("requestId").asString()).startsWith("req_");
        assertThat(body.get("meta").get("replayed").asBoolean()).isFalse();
        assertThat(body.has("data")).isFalse();
    }

    /** Bounded wait until {@code count} other connections of this account run a statement with both fragments. */
    private void awaitWaiting(String fragment, String other, int count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID <> "
                    + "CONNECTION_ID() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ? AND LOWER(INFO) LIKE ?",
                    Integer.class, "%" + fragment + "%", "%" + other + "%");
            if (waiting != null && waiting >= count) return;
            Thread.onSpinWait();
        }
        throw new AssertionError("no " + count + " statement(s) waiting on " + fragment + " " + other);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT, TimeUnit.SECONDS)) throw new IllegalStateException("timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** 시작 초기화의 프로필 1에 계정을 붙이고 실제 인증 API로 로그인한다(AUTH-1-2B). */
    private AuthHttpSession loginAsProfileOne() {
        try {
            return AuthHttpSession.login(port, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("p1")),
                    TestAccounts.PASSWORD);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
