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
import com.axcoaching.backend.onboarding.service.ChoiceGenerationService;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.profile.service.CreatorProfileService;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.writing.controller.ProductDescriptionRevisionServerMysqlTest.Gate;
import com.axcoaching.backend.writing.controller.ProductDescriptionRevisionServerMysqlTest.GatedClock;
import com.axcoaching.backend.writing.service.ProductDescriptionGenerationService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W1-3-6A: the shared AI acceptance gate over the real embedded Tomcat (127.0.0.1, isolated schema, mock provider,
 * worker off; jobs run on test threads, no network). Onboarding D-CH-02 and W1 EP-WR-05 share the limits and the
 * idempotency key space: cross-path concurrent acceptances never exceed the limits, the same key on both endpoints
 * ends as one job and one 409 (never 500), and the gate's lock interactions with D-PF-02, D-CH-02, EP-WR-12, the
 * result apply and cancellation. Holders and waiters are made explicit: the holder is paused by the gated clock after
 * its locks (or is a test transaction), the waiter is seen in {@code information_schema.PROCESSLIST}; "does not wait"
 * is an answer within 10 s while the holder is still paused. Observations of these runs, not proofs.
 *
 * <p>AUTH-1-2A: the gate is the dedicated {@code ai_job_acceptance_gate} row (V12), shared with the executor's claim.
 * It is no longer the {@code creator_profile} row, so D-PF-02 and creator_profile child INSERTs never wait for it; an
 * acceptance waits for a locked profile row only at its {@code ai_job} INSERT (FK shared lock), while holding the
 * gate. 이 클래스의 HTTP 요청은 인증 세션·CSRF를 보내지 않으므로 AUTH-1-1 이후 인증 클라이언트(AUTH-1-2B) 전에는
 * 실행해도 401이다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@Import(ProductDescriptionRevisionServerMysqlTest.GatedClockConfiguration.class)
class AiJobAcceptanceGateServerMysqlTest {
    private static final String TS = "2026-11-26 00:00:00.000000";
    private static final String DIRECTION = "/api/onboarding/choice-items/DIRECTION/generations";
    private static final long WAIT = 20;
    /** PROCESSLIST 조각: 접수와 실행 예약이 함께 쓰는 게이트 행 잠금. */
    private static final String GATE = "from ai_job_acceptance_gate";

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired TransactionTemplate tx;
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

    @BeforeEach void freshRows() {
        clock.disarm();
        pool = Executors.newFixedThreadPool(8);
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        TestAccounts.resetLoginLimits(limits);
        session = loginAsProfileOne();
        jdbc.update("UPDATE creator_profile SET creator_name = '작가', work_field = '유기', workshop_name = '놋 공방' "
                + "WHERE creator_profile_id = 1");
        jdbc.update("UPDATE story_answer SET answer_text = '처음 두드린 날의 기억이에요', version = version + 1 "
                + "WHERE question_key = 'ORIGIN'");
    }

    @AfterEach void cleanRows() throws InterruptedException {
        clock.disarm();
        pool.shutdownNow();
        assertThat(pool.awaitTermination(WAIT, TimeUnit.SECONDS)).isTrue();
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ---- shared limits across D-CH-02 and EP-WR-05 ------------------------------------------------------------

    @Test void crossPathRateLimitNeverExceeded() throws Exception {
        long[] docs = {document("gate-rate-1"), document("gate-rate-2"), document("gate-rate-3")};
        for (int round = 0; round < 5; round++) {
            for (int i = 0; i < 4; i++) finishedJob("UTC_TIMESTAMP(6) - INTERVAL 10 SECOND");
            String version = directionVersion();
            List<HttpResponse<String>> responses = together(4, i -> i == 0 ? direction(key(), version)
                    : generate(docs[i - 1], key(), "0"));
            assertThat(statuses(responses)).as("round " + round + " " + bodies(responses)).containsExactly(202, 429, 429, 429);
            for (HttpResponse<String> r : responses) {
                if (r.statusCode() == 429) assertThat(r.headers().firstValue("Retry-After")).isPresent();
            }
            assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND")).isEqualTo(5);
            retire();
        }
    }

    @Test void crossPathQueueLimitNeverExceeded() throws Exception {
        long[] docs = {document("gate-queue-1"), document("gate-queue-2"), document("gate-queue-3")};
        for (int round = 0; round < 5; round++) {
            for (int i = 0; i < 9; i++) unfinishedJob(i % 3 == 0 ? "RUNNING" : "PENDING");
            String version = directionVersion();
            List<HttpResponse<String>> responses = together(4, i -> i == 0 ? direction(key(), version)
                    : generate(docs[i - 1], key(), "0"));
            assertThat(statuses(responses)).as("round " + round + " " + bodies(responses)).containsExactly(202, 503, 503, 503);
            for (HttpResponse<String> r : responses) {
                if (r.statusCode() == 503) assertThat(json(r).get("error").get("code").asString()).isEqualTo("AI_QUEUE_FULL");
            }
            assertThat(count("ai_job WHERE status IN ('PENDING', 'RUNNING')")).isEqualTo(10);
            retire();
        }
    }

    // ---- one idempotency key on D-CH-02 and EP-WR-05 --------------------------------------------------------

    /** Both requests wait at the gate held by a test transaction; released, one job and one 409, both orders. */
    @Test void sameKeyOnBothEndpointsWaitingAtTheGateMakesOneJobAndOne409() throws Exception {
        long doc = document("gate-skey-1");
        for (int round = 0; round < 4; round++) {
            String key = key();
            String version = directionVersion();
            List<CompletableFuture<HttpResponse<String>>> responses = new ArrayList<>();
            Holder gate = holdGate();
            if (round % 2 == 0) {
                responses.add(async(direction(key, version)));
                awaitWaiting(GATE, "for update", 1);
                responses.add(async(generate(doc, key, "0")));
            } else {
                responses.add(async(generate(doc, key, "0")));
                awaitWaiting(GATE, "for update", 1);
                responses.add(async(direction(key, version)));
            }
            awaitWaiting(GATE, "for update", 2);
            gate.release();
            List<HttpResponse<String>> done = collect(responses);
            assertThat(statuses(done)).as("round " + round + " " + bodies(done)).containsExactly(202, 409);
            HttpResponse<String> first = done.getFirst();
            assertThat(first.statusCode()).as("the first waiter got the gate first").isEqualTo(202);
            assertThat(json(done.get(1)).get("error").get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
            assertThat(count("ai_job WHERE idempotency_key = '" + key + "'")).isOne();
            cancelAll();
        }
    }

    @Test void sameKeyOnBothEndpointsStartedTogetherMakesOneJobAndOne409() throws Exception {
        long doc = document("gate-sraw-1");
        for (int round = 0; round < 6; round++) {
            String key = key();
            String version = directionVersion();
            List<HttpResponse<String>> done = together(2, i -> i == 0 ? direction(key, version) : generate(doc, key, "0"));
            assertThat(statuses(done)).as("round " + round + " " + bodies(done)).containsExactly(202, 409);
            assertThat(count("ai_job WHERE idempotency_key = '" + key + "'")).isOne();
            cancelAll();
        }
    }

    /** Committed first, in both directions, including finished jobs: the other endpoint is 409, the same one replays. */
    @Test void keyOfACommittedJobIsReplayedOnItsEndpointAnd409OnTheOther() throws Exception {
        long doc = document("gate-done-1");
        // W1 first, run to SUCCEEDED
        String w1Key = key();
        String w1Job = json(send(generate(doc, w1Key, "0"))).get("data").get("aiJobId").asString();
        assertThat(execution.run(Long.parseLong(w1Job))).isTrue();
        assertError(send(direction(w1Key, directionVersion())), 409, "IDEMPOTENCY_KEY_REUSED");
        HttpResponse<String> w1Replay = send(generate(doc, w1Key, "0"));
        assertThat(w1Replay.statusCode()).isEqualTo(202);
        assertThat(json(w1Replay).get("data").get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(json(w1Replay).get("data").get("replayed").asBoolean()).isTrue();

        // D-CH-02 first, cancelled
        String version = directionVersion();
        String aKey = key();
        String aJob = json(send(direction(aKey, version))).get("data").get("aiJobId").asString();
        assertThat(send(request("POST", "/api/ai-jobs/" + aJob + "/cancellation", null)).statusCode()).isEqualTo(200);
        assertError(send(generate(doc, aKey, "1")), 409, "IDEMPOTENCY_KEY_REUSED");
        HttpResponse<String> aReplay = send(direction(aKey, version));
        assertThat(aReplay.statusCode()).as("lost response resend").isEqualTo(202);
        assertThat(json(aReplay).get("data").get("status").asString()).isEqualTo("CANCELLED");
        assertThat(json(aReplay).get("data").get("replayed").asBoolean()).isTrue();
        assertThat(count("ai_job")).isEqualTo(2);
    }

    /**
     * Last line of defence for D-CH-02 (the A-part defect): a writer outside the gate holds an uncommitted job with the
     * key, D-CH-02 passes its checks and waits at its INSERT. Committed → MySQL 1062 → rolled back and re-read → 409
     * (before W1-3-6A this was 500). Same hash → replay. Rolled back → D-CH-02 inserts normally.
     */
    @Test void onboardingAcceptanceResolvesADuplicateKeyInsteadOf500() throws Exception {
        long doc = document("gate-dup-1");
        String version = directionVersion();

        String key = key();
        Holder outsider = holdJob(key, "c".repeat(64));
        CompletableFuture<HttpResponse<String>> waiting = async(direction(key, version));
        awaitWaiting("insert into ai_job", "", 1);
        outsider.commit();
        assertError(waiting.get(WAIT, TimeUnit.SECONDS), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(directionVersion()).as("the refused acceptance rolled back").isEqualTo(version);
        assertThat(jdbc.queryForObject("SELECT pending_ai_job_id FROM choice_item WHERE item_key = 'DIRECTION'", Long.class)).isNull();

        String same = key();
        Holder sameRequest = holdJob(same, com.axcoaching.backend.onboarding.dto.ChoiceGenerationRequest.requestHash(
                com.axcoaching.backend.onboarding.entity.ChoiceItemKey.DIRECTION, Long.parseLong(version)));
        CompletableFuture<HttpResponse<String>> replaying = async(direction(same, version));
        awaitWaiting("insert into ai_job", "", 1);
        long held = sameRequest.commit();
        HttpResponse<String> replay = replaying.get(WAIT, TimeUnit.SECONDS);
        assertThat(replay.statusCode()).as(replay.body()).isEqualTo(202);
        assertThat(json(replay).get("data").get("aiJobId").asString()).isEqualTo(Long.toString(held));
        assertThat(json(replay).get("meta").get("replayed").asBoolean()).isTrue();

        String third = key();
        Holder rolledBack = holdJob(third, "d".repeat(64));
        CompletableFuture<HttpResponse<String>> fresh = async(direction(third, version));
        awaitWaiting("insert into ai_job", "", 1);
        rolledBack.rollback();
        HttpResponse<String> created = fresh.get(WAIT, TimeUnit.SECONDS);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(202);
        assertThat(json(created).get("data").get("replayed").asBoolean()).isFalse();
        assertThat(count("ai_job WHERE idempotency_key = '" + third + "'")).isOne();
        assertThat(count("ai_job")).isEqualTo(3);
        assertThat(doc).isPositive();
    }

    // ---- lock interactions ---------------------------------------------------------------------------------

    /**
     * AUTH-1-2A: EP-WR-05 holding the gate (paused before its INSERT) does not delay D-PF-02, which locks only the root
     * and the profile row. D-PF-02 holding the profile row makes EP-WR-05 wait at its {@code ai_job} INSERT (FK shared
     * lock of the owner profile) with the gate held; D-PF-02 never waits for the gate, so there is no cycle.
     */
    @Test void profileSaveNeverWaitsForTheGateAndW1AcceptanceWaitsForTheProfileRowAtItsInsert() throws Exception {
        long doc = document("gate-pf-1");
        long profileVersion = profileVersion();
        // EP-WR-05 holds the gate; D-PF-02 (root, then the profile row) does not wait
        Gate accepting = clock.arm(ProductDescriptionGenerationService.class, "attempt");
        CompletableFuture<HttpResponse<String>> accept = async(generate(doc, key(), "0"));
        accepting.awaitReached();
        assertThat(within10s(async(patchProfile(profileVersion, "작가 하나"))).statusCode()).isEqualTo(200);
        assertThat(accept.isDone()).as("the acceptance is still paused, holding the gate").isFalse();
        accepting.release();
        assertThat(accept.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(202);
        assertThat(profileVersion()).as("only D-PF-02 changed the profile").isEqualTo(profileVersion + 1);

        // D-PF-02 holds root + profile; EP-WR-05 takes the gate and waits at its INSERT (FK shared lock)
        Gate saving = clock.arm(CreatorProfileService.class, "update");
        CompletableFuture<HttpResponse<String>> save2 = async(patchProfile(profileVersion + 1, "작가 둘"));
        saving.awaitReached();
        CompletableFuture<HttpResponse<String>> accept2 = async(generate(doc, key(), "0"));
        awaitWaiting("insert into ai_job", "", 1);
        saving.release();
        assertThat(save2.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertThat(accept2.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(202);
        assertThat(profileVersion()).isEqualTo(profileVersion + 2);
    }

    @Test void profileSaveAndOnboardingAcceptanceAreSerializedByTheRoot() throws Exception {
        long profileVersion = profileVersion();
        Gate accepting = clock.arm(ChoiceGenerationService.class, "attempt");
        CompletableFuture<HttpResponse<String>> accept = async(direction(key(), directionVersion()));
        accepting.awaitReached();
        CompletableFuture<HttpResponse<String>> save = async(patchProfile(profileVersion, "작가 셋"));
        awaitWaiting("from onboarding_progress", "for update", 1);
        accepting.release();
        assertThat(accept.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(202);
        assertThat(save.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        cancelAll();

        Gate saving = clock.arm(CreatorProfileService.class, "update");
        CompletableFuture<HttpResponse<String>> save2 = async(patchProfile(profileVersion + 1, "작가 넷"));
        saving.awaitReached();
        CompletableFuture<HttpResponse<String>> accept2 = async(direction(key(), directionVersion()));
        awaitWaiting("from onboarding_progress", "for update", 1);
        saving.release();
        assertThat(save2.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        HttpResponse<String> accepted = accept2.get(WAIT, TimeUnit.SECONDS);
        assertThat(accepted.statusCode()).as(accepted.body()).isIn(202, 409);   // 409 if the profile change released DIRECTION
    }

    @Test void onboardingAndW1AcceptancesWaitAtTheGateInBothOrders() throws Exception {
        long doc = document("gate-ab-1");
        Gate w1 = clock.arm(ProductDescriptionGenerationService.class, "attempt");
        CompletableFuture<HttpResponse<String>> accept = async(generate(doc, key(), "0"));
        w1.awaitReached();
        CompletableFuture<HttpResponse<String>> onboarding = async(direction(key(), directionVersion()));
        awaitWaiting(GATE, "for update", 1);
        w1.release();
        assertThat(accept.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(202);
        assertThat(onboarding.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(202);
        cancelAll();

        Gate a = clock.arm(ChoiceGenerationService.class, "attempt");
        CompletableFuture<HttpResponse<String>> onboarding2 = async(direction(key(), directionVersion()));
        a.awaitReached();
        CompletableFuture<HttpResponse<String>> accept2 = async(generate(doc, key(), "0"));
        awaitWaiting(GATE, "for update", 1);
        a.release();
        assertThat(onboarding2.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(202);
        assertThat(accept2.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(202);
        assertThat(count("ai_job")).isEqualTo(4);
    }

    /**
     * While an acceptance holds the gate, cancellation, the result apply of a running job and reads do not wait.
     * W2-3-7A-R1-2: the claim (PENDING → RUNNING) does wait — it counts RUNNING jobs under the gate — and starts once
     * the acceptance commits. The running job was claimed before the gate was taken; its provider call is held.
     */
    @Test void cancellationAndResultApplyDoNotWaitForTheGateButTheClaimDoes() throws Exception {
        long doc = document("gate-run-1");
        long other = document("gate-run-2");
        String toCancel = json(send(generate(other, key(), "0"))).get("data").get("aiJobId").asString();
        String toRun = json(send(generate(other, key(), "0"))).get("data").get("aiJobId").asString();
        String toClaim = json(send(generate(other, key(), "0"))).get("data").get("aiJobId").asString();
        String onboardingJob = json(send(direction(key(), directionVersion()))).get("data").get("aiJobId").asString();
        var generating = new CountDownLatch(1);
        var finishGenerating = new CountDownLatch(1);
        Future<Boolean> run = pool.submit(() -> heldExecution(generating, finishGenerating).run(Long.parseLong(toRun)));
        assertThat(generating.await(WAIT, TimeUnit.SECONDS)).as("claimed, provider call in progress").isTrue();

        Gate holding = clock.arm(ProductDescriptionGenerationService.class, "attempt");
        CompletableFuture<HttpResponse<String>> accept = async(generate(doc, key(), "0"));
        holding.awaitReached();
        assertThat(within10s(async(request("POST", "/api/ai-jobs/" + toCancel + "/cancellation", null))).statusCode()).isEqualTo(200);
        assertThat(within10s(async(request("POST", "/api/ai-jobs/" + onboardingJob + "/cancellation", null))).statusCode())
                .as("onboarding cancellation: ai_job → root → choice_item, no gate").isEqualTo(200);
        finishGenerating.countDown();
        assertThat(run.get(10, TimeUnit.SECONDS)).as("result apply: ai_job → document, no gate").isTrue();
        assertThat(within10s(async(request("GET", "/api/ai-jobs/" + toRun, null))).statusCode()).isEqualTo(200);
        Future<Boolean> claim = pool.submit(() -> execution.run(Long.parseLong(toClaim)));
        awaitWaiting(GATE, "for update", 1);
        assertThat(claim.isDone()).as("the claim waits for the gate").isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, Long.parseLong(toClaim)))
                .isEqualTo("PENDING");
        assertThat(accept.isDone()).as("the acceptance is still paused, holding the gate").isFalse();
        holding.release();
        assertThat(accept.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(202);
        assertThat(claim.get(WAIT, TimeUnit.SECONDS)).isTrue();
        for (String job : List.of(toRun, toClaim)) {
            assertThat(jdbc.queryForObject("SELECT status FROM ai_job WHERE ai_job_id = ?", String.class, Long.parseLong(job)))
                    .isEqualTo("SUCCEEDED");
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

    /**
     * AUTH-1-2A: inserts of creator_profile children (EP-WR-12, D-WK-02) take FK shared locks on the profile, product
     * and work rows only; the dedicated gate row is none of them, so they finish while an acceptance holds the gate.
     */
    @Test void childInsertsDoNotWaitForTheGate() throws Exception {
        long doc = document("gate-ins-1");
        long work = readyWork("gate-ins-2");
        long product = product("gate-ins-3");
        Gate holding = clock.arm(ProductDescriptionGenerationService.class, "attempt");
        CompletableFuture<HttpResponse<String>> accept = async(generate(doc, key(), "0"));
        holding.awaitReached();
        CompletableFuture<HttpResponse<String>> prepare = async(request("POST", "/api/work-projects/" + work + "/document", null));
        CompletableFuture<HttpResponse<String>> create = async(HttpRequest.newBuilder(URI.create(url("/api/work-projects")))
                .timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json").header("Idempotency-Key", key())
                .POST(HttpRequest.BodyPublishers.ofString("{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product
                        + "\",\"title\":\"새 작업\"}")).build());
        assertThat(within10s(prepare).statusCode()).isEqualTo(201);
        assertThat(within10s(create).statusCode()).isEqualTo(201);
        assertThat(accept.isDone()).as("the acceptance is still paused, holding the gate").isFalse();
        holding.release();
        assertThat(accept.get(WAIT, TimeUnit.SECONDS).statusCode()).isEqualTo(202);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    private String directionVersion() {
        return jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'", String.class);
    }

    private long profileVersion() {
        return jdbc.queryForObject("SELECT version FROM creator_profile WHERE creator_profile_id = 1", Long.class);
    }

    /** Cancels every unfinished job through D-AI-02 (clears DIRECTION's pending pointer) and ages the window. */
    private void cancelAll() throws Exception {
        for (Long id : jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE status IN ('PENDING', 'RUNNING')", Long.class)) {
            assertThat(send(request("POST", "/api/ai-jobs/" + id + "/cancellation", null)).statusCode()).isEqualTo(200);
        }
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR");
    }

    /**
     * Ends the synthetic queue/rate rows by SQL (they belong to no item or document, so D-AI-02's release cannot run
     * for them), cancels the real ones through D-AI-02 (clears DIRECTION's pending pointer), ages the window.
     */
    private void retire() throws Exception {
        jdbc.update("UPDATE ai_job SET status = 'FAILED', error_code = 'QUEUE_EXPIRED', finished_at = updated_at "
                + "WHERE purpose IN ('BRAND_LAYER', 'DESIGN_ITEM') AND status IN ('PENDING', 'RUNNING')");
        cancelAll();
    }

    private void finishedJob(String createdAt) {
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, "
                + "prompt_version, provider, model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, "
                + "'BRAND_LAYER', ?, REPEAT('e', 64), "
                + "'{}', 'depth-template-v1', 'mock', 'depth-template-v1', 'SUCCEEDED', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), "
                + createdAt + ", UTC_TIMESTAMP(6))", key());
    }

    /** An unfinished job of no item (counted by the queue only: accepted an hour ago). */
    private void unfinishedJob(String status) {
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, "
                + "prompt_version, provider, model_name, status, started_at, created_at, updated_at) VALUES (1, 'DESIGN_ITEM', ?, "
                + "REPEAT('e', 64), '{}', "
                + "'depth-template-v1', 'mock', 'depth-template-v1', ?, " + (status.equals("RUNNING") ? "UTC_TIMESTAMP(6)" : "NULL")
                + ", UTC_TIMESTAMP(6) - INTERVAL 1 HOUR, UTC_TIMESTAMP(6))", key(), status);
    }

    /** A test transaction holding the gate row until released. */
    private Holder holdGate() throws InterruptedException {
        return hold(() -> {
            jdbc.queryForList("SELECT gate_id FROM ai_job_acceptance_gate WHERE gate_id = 1 FOR UPDATE");
            return 0L;
        });
    }

    /** A writer outside the gate: an uncommitted onboarding job row with {@code key}. */
    private Holder holdJob(String key, String hash) throws InterruptedException {
        return hold(() -> {
            jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, "
                    + "prompt_version, provider, model_name, status, created_at, updated_at) VALUES (1, 'ONBOARDING_DIRECTION', ?, "
                    + "?, '{}', 'depth-template-v1', 'mock', 'depth-template-v1', 'PENDING', ?, ?)", key, hash, TS, TS);
            return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        });
    }

    private interface Body {
        Long run();
    }

    private Holder hold(Body body) throws InterruptedException {
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch end = new CountDownLatch(1);
        boolean[] rollback = new boolean[1];
        Future<Long> future = pool.submit(() -> tx.execute(status -> {
            Long id = body.run();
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

        void release() throws Exception {
            commit();
        }

        void rollback() throws Exception {
            rollbackFlag[0] = true;
            end.countDown();
            future.get(WAIT, TimeUnit.SECONDS);
        }
    }

    private long readyWork(String key) {
        long product = product(key);
        String workKey = (key + "-work-00000000000000").substring(0, 24);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, context, concept, step, "
                + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (1, 'DETAIL_PAGE', "
                + "'유기 그릇 상세페이지', ?, '손으로 두드린 결', '사용 장면 중심', 3, ?, REPEAT('b', 64), ?, ?)",
                product, workKey, TS, TS);
        return jdbc.queryForObject("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = ?", Long.class, workKey);
    }

    private long document(String key) throws Exception {
        long work = readyWork(key);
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

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    private String key() {
        return "gate-key-" + System.nanoTime() + "-" + (++keys);
    }

    private String url(String path) {
        return "http://127.0.0.1:" + port + path;
    }

    private HttpRequest generate(long doc, String key, String version) {
        return HttpRequest.newBuilder(URI.create(url("/api/documents/" + doc + "/generations")))
                .timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString("{\"expectedVersion\":\"" + version + "\"}")).build();
    }

    private HttpRequest direction(String key, String version) {
        return HttpRequest.newBuilder(URI.create(url(DIRECTION)))
                .timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString("{\"expectedVersion\":\"" + version + "\"}")).build();
    }

    private HttpRequest patchProfile(long version, String name) {
        return request("PATCH", "/api/creator-profile",
                "{\"expectedVersion\":\"" + version + "\",\"creatorName\":\"" + name + "\"}");
    }

    private HttpRequest request(String method, String path, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(path))).timeout(Duration.ofSeconds(30))
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) builder.header("Content-Type", "application/json");
        return builder.build();
    }

    private interface RequestFactory {
        HttpRequest create(int index) throws Exception;
    }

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

    private static List<Integer> statuses(List<HttpResponse<String>> responses) {
        return responses.stream().map(HttpResponse::statusCode).sorted().toList();
    }

    private static String bodies(List<HttpResponse<String>> responses) {
        return responses.stream().map(r -> r.statusCode() + " " + r.body()).toList().toString();
    }

    private JsonNode json(HttpResponse<String> response) {
        return mapper.readTree(response.body());
    }

    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        JsonNode body = json(response);
        assertThat(body.get("error").get("code").asString()).isEqualTo(code);
        assertThat(body.get("meta").get("replayed").asBoolean()).isFalse();
        assertThat(body.has("data")).isFalse();
    }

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
