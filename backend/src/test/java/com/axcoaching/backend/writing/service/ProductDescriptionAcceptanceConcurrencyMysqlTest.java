package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationCommand;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationRequest;
import com.axcoaching.backend.writing.dto.SelectGeneratedRevisionCommand;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

/**
 * W1-3-5 races of EP-WR-05 acceptance and EP-WR-09 selection against the W1-3-4 result apply while the apply holds
 * <em>both</em> its locks ({@code ai_job} → {@code content_document}, paused right before its version INSERT), and a
 * reproduction of the shared acceptance limits across documents. Real MySQL locks, real services, mock template only;
 * ordering never sleeps (gates and {@code information_schema.PROCESSLIST}). Observations of these runs, not a proof for
 * every interleaving.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@Import(ProductDescriptionGenerationMysqlSupport.GenerationTestConfiguration.class)
class ProductDescriptionAcceptanceConcurrencyMysqlTest extends ProductDescriptionGenerationMysqlSupport {
    @Autowired ProductDescriptionGenerationService generation;
    @Autowired AiProperties properties;

    /** PROCESSLIST 조각: 접수와 실행 예약이 함께 쓰는 게이트 행 잠금(V12 전용 행). */
    private static final String GATE = "from ai_job_acceptance_gate";

    private ExecutorService pool;
    /** Keys are made on pool threads (acceptKey() inside the concurrent calls): the counter must be atomic. */
    private final AtomicInteger acceptKeys = new AtomicInteger();

    private long profileVersion;

    @BeforeEach void startPool() {
        pool = Executors.newFixedThreadPool(10);
        properties.setRateLimit(5);
        properties.setMaxUnfinished(10);
        profileVersion = jdbc.queryForObject("SELECT version FROM creator_profile WHERE creator_profile_id = 1", Long.class);
    }

    @AfterEach void stopPool() throws InterruptedException {
        pool.shutdownNow();
        assertThat(pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
    }

    // ---- apply holding ai_job + content_document ---------------------------------------------------------------

    /**
     * The apply holds its job row and the document: an acceptance waits on the document only (not on the job row),
     * then sees the version the apply committed. No cycle: the apply never waits for anything the acceptance holds.
     */
    @Test void acceptanceWaitsForAnApplyHoldingTheDocumentThenSeesItsVersion() throws Exception {
        Draft d = draft("acc-apply-01");
        String key = acceptKey();
        AiJobAcceptedResponse first = acceptReal(d, key, 0);
        long job = Long.parseLong(first.aiJobId());
        Gate insert = new Gate();
        Future<Boolean> applying = runAsync(job, insert);
        insert.awaitReached();

        Future<Object> stale = pool.submit(() -> outcome(() -> acceptReal(d, acceptKey(), 0)));
        Future<Object> resend = pool.submit(() -> outcome(() -> acceptReal(d, key, 0)));
        awaitWaiting("from content_document", "for update", 2);
        assertThat(stale.isDone() || resend.isDone()).isFalse();
        insert.release();

        assertThat(applying.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(stale.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(ErrorCode.VERSION_CONFLICT);
        AiJobAcceptedResponse replay = (AiJobAcceptedResponse) resend.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(replay.aiJobId()).isEqualTo(first.aiJobId());
        assertThat(replay.status()).as("the resend read after the apply committed").isEqualTo("SUCCEEDED");
        assertThat(replay.replayed()).isTrue();
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", aiRevisionId(job)).containsEntry("version", 1L);
        assertThat(count("ai_job")).isOne();
        assertThat(acceptReal(d, acceptKey(), 1).replayed()).as("the fresh version is accepted").isFalse();
    }

    @Test void selectionWaitsForAnApplyHoldingTheDocumentAndConflictsAfterIt() throws Exception {
        Draft d = draft("acc-apply-02");
        long first = Long.parseLong(acceptReal(d, acceptKey(), 0).aiJobId());
        long second = Long.parseLong(acceptReal(d, acceptKey(), 0).aiJobId());
        assertThat(run(first, null)).isTrue();                     // current, version 1
        long late = Long.parseLong(acceptReal(d, acceptKey(), 1).aiJobId());
        assertThat(run(second, null)).isTrue();                    // history: accepted at version 0
        long history = aiRevisionId(second);

        Gate insert = new Gate();
        Future<Boolean> applying = runAsync(late, insert);
        insert.awaitReached();
        Future<Object> selecting = pool.submit(() -> outcome(() -> service.selectGenerated(1L, d.documentId(),
                new SelectGeneratedRevisionCommand(1, history))));
        awaitWaiting("from content_document", "for update", 1);
        assertThat(selecting.isDone()).isFalse();
        insert.release();

        assertThat(applying.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(selecting.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", aiRevisionId(late)).containsEntry("version", 2L);
        // with the fresh version the older history draft can still be chosen
        assertThat(service.selectGenerated(1L, d.documentId(), new SelectGeneratedRevisionCommand(2, history))
                .document().currentRevisionId()).isEqualTo(Long.toString(history));
        assertThat(count("content_revision WHERE content_document_id = " + d.documentId())).isEqualTo(3);
    }

    // ---- shared limits across documents ---------------------------------------------------------------------

    /**
     * W1-3-6A: the shared gate makes the counts exact across documents. The gap after the last {@code ai_job} row is
     * held so the first acceptance stops at its INSERT after counting 4; the second one does not reach its count: it
     * waits at the gate ({@code ai_job_acceptance_gate FOR UPDATE}) until the first commits, then counts 5 and is limited.
     * (Before the gate both counted 4 and the window held 6 jobs.)
     */
    @Test void rateLimitHoldsAcrossDocuments() throws Exception {
        Draft a = draft("acc-rate-a");
        Draft b = draft("acc-rate-b");
        for (int i = 0; i < 4; i++) recentJob("SUCCEEDED");
        long last = jdbc.queryForObject("SELECT MAX(ai_job_id) FROM ai_job", Long.class);
        Holder gap = hold(() -> jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE ai_job_id > ? FOR UPDATE", last));

        Future<Object> first = pool.submit(() -> outcome(() -> acceptReal(a, acceptKey(), 0)));
        awaitWaiting("insert into ai_job", "", 1);
        Future<Object> second = pool.submit(() -> outcome(() -> acceptReal(b, acceptKey(), 0)));
        awaitWaiting(GATE, "for update", 1);
        gap.release();

        assertThat(first.get(WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(AiJobAcceptedResponse.class);
        assertThat(second.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(ErrorCode.AI_RATE_LIMITED);
        assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND")).isEqualTo(5);
        assertThat(count("ai_job WHERE purpose = 'PRODUCT_DESCRIPTION'")).as("the refused request made no job").isOne();
    }

    /**
     * AUTH-1-2A: 접수 한도는 계정별이 아니라 전역이다. 프로필 1의 최근 작업 4개 뒤 프로필 2의 접수가 INSERT에서 멈추고
     * (4개를 셈), 프로필 1의 접수는 같은 게이트에서 기다렸다가 5개를 세어 429다. 프로필이 달라도 게이트가 같다.
     */
    @Test void rateLimitHoldsAcrossProfiles() throws Exception {
        Draft other = draftOf(2L, "acc-prof-b");
        Draft own = draft("acc-prof-a");
        for (int i = 0; i < 4; i++) recentJob("SUCCEEDED");
        long last = jdbc.queryForObject("SELECT MAX(ai_job_id) FROM ai_job", Long.class);
        Holder gap = hold(() -> jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE ai_job_id > ? FOR UPDATE", last));

        Future<Object> first = pool.submit(() -> outcome(() -> acceptReal(2L, other, acceptKey(), 0)));
        awaitWaiting("insert into ai_job", "", 1);
        Future<Object> second = pool.submit(() -> outcome(() -> acceptReal(own, acceptKey(), 0)));
        awaitWaiting(GATE, "for update", 1);
        gap.release();

        assertThat(first.get(WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(AiJobAcceptedResponse.class);
        assertThat(second.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(ErrorCode.AI_RATE_LIMITED);
        assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND")).isEqualTo(5);
        assertThat(jdbc.queryForList("SELECT creator_profile_id FROM ai_job WHERE purpose = 'PRODUCT_DESCRIPTION'",
                Long.class)).as("only the other profile's acceptance made a job").containsExactly(2L);
    }

    /**
     * AUTH-1-2A: 멱등 키 범위는 프로필별이다(V12 UNIQUE(creator_profile_id, idempotency_key)). 같은 키로 두 프로필이 동시에
     * 접수하면 서로의 재전송·409가 되지 않고 작업 2개가 생긴다. 각 프로필의 재전송은 자기 작업을 돌려받고, 같은 키의
     * 다른 요청은 그 프로필 안에서만 409다.
     */
    @Test void sameKeyInTwoProfilesMakesTwoIndependentJobs() throws Exception {
        Draft own = draft("acc-key-a");
        Draft other = draftOf(2L, "acc-key-b");
        Draft otherSecond = draftOf(2L, "acc-key-c");
        for (int round = 0; round < 3; round++) {
            String key = acceptKey();
            List<Object> outcomes = together(2, i -> i == 0 ? acceptReal(own, key, 0) : acceptReal(2L, other, key, 0));
            assertThat(outcomes).as("round " + round + " " + outcomes).allSatisfy(o ->
                    assertThat(o).isInstanceOfSatisfying(AiJobAcceptedResponse.class, r -> assertThat(r.replayed()).isFalse()));
            String ownJob = ((AiJobAcceptedResponse) outcomes.get(0)).aiJobId();
            String otherJob = ((AiJobAcceptedResponse) outcomes.get(1)).aiJobId();
            assertThat(ownJob).isNotEqualTo(otherJob);
            assertThat(jdbc.queryForList("SELECT creator_profile_id FROM ai_job WHERE idempotency_key = ? "
                    + "ORDER BY creator_profile_id", Long.class, key)).containsExactly(1L, 2L);

            AiJobAcceptedResponse ownReplay = acceptReal(own, key, 0);
            AiJobAcceptedResponse otherReplay = acceptReal(2L, other, key, 0);
            assertThat(ownReplay.replayed()).isTrue();
            assertThat(ownReplay.aiJobId()).isEqualTo(ownJob);
            assertThat(otherReplay.replayed()).isTrue();
            assertThat(otherReplay.aiJobId()).isEqualTo(otherJob);
            assertThat(outcome(() -> acceptReal(2L, otherSecond, key, 0))).as("same key, other request, same profile")
                    .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            assertThat(count("ai_job WHERE idempotency_key = '" + key + "'")).isEqualTo(2);
            // 다음 반복을 위해 작업을 끝내고 접수 시간 창에서 뺀다(한도는 그대로).
            jdbc.update("UPDATE ai_job SET status = 'FAILED', error_code = 'QUEUE_EXPIRED', finished_at = updated_at, "
                    + "created_at = created_at - INTERVAL 1 HOUR WHERE status = 'PENDING'");
        }
    }

    /** The same for the unfinished-job limit (10): 9 unfinished, two acceptances of two documents, exactly 10. */
    @Test void queueLimitHoldsAcrossDocuments() throws Exception {
        Draft a = draft("acc-queue-a");
        Draft b = draft("acc-queue-b");
        for (int i = 0; i < 9; i++) accept(a);   // PENDING, accepted long before the rate window
        long last = jdbc.queryForObject("SELECT MAX(ai_job_id) FROM ai_job", Long.class);
        Holder gap = hold(() -> jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE ai_job_id > ? FOR UPDATE", last));

        Future<Object> first = pool.submit(() -> outcome(() -> acceptReal(a, acceptKey(), 0)));
        awaitWaiting("insert into ai_job", "", 1);
        Future<Object> second = pool.submit(() -> outcome(() -> acceptReal(b, acceptKey(), 0)));
        awaitWaiting(GATE, "for update", 1);
        gap.release();

        assertThat(first.get(WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(AiJobAcceptedResponse.class);
        assertThat(second.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(ErrorCode.AI_QUEUE_FULL);
        assertThat(count("ai_job WHERE status IN ('PENDING', 'RUNNING')")).isEqualTo(10);
    }

    /** Eight documents at once on an empty window: exactly five jobs, three 429s, in several rounds. */
    @Test void manyDocumentsAtOnceNeverExceedTheRateLimit() throws Exception {
        Draft[] drafts = new Draft[8];
        for (int i = 0; i < drafts.length; i++) drafts[i] = draft("acc-many-" + i);
        for (int round = 0; round < 3; round++) {
            List<Object> outcomes = together(drafts.length, i -> acceptReal(drafts[i], acceptKey(), 0));
            assertThat(outcomes.stream().filter(AiJobAcceptedResponse.class::isInstance).count()).as("round " + round + " " + outcomes).isEqualTo(5);
            assertThat(outcomes.stream().filter(ErrorCode.AI_RATE_LIMITED::equals).count()).as("round " + round + " " + outcomes).isEqualTo(3);
            assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND")).isEqualTo(5);
            assertThat(count("ai_job")).isEqualTo(5 * (round + 1));
            // age the round out of the window and end its jobs
            jdbc.update("UPDATE ai_job SET status = 'FAILED', error_code = 'QUEUE_EXPIRED', finished_at = updated_at, "
                    + "created_at = created_at - INTERVAL 1 HOUR WHERE status = 'PENDING'");
        }
    }

    /** Seven unfinished jobs and eight documents at once: exactly three more, five 503s, 10 unfinished. */
    @Test void manyDocumentsAtOnceNeverExceedTheQueueLimit() throws Exception {
        properties.setRateLimit(100);
        try {
            Draft[] drafts = new Draft[8];
            for (int i = 0; i < drafts.length; i++) drafts[i] = draft("acc-mq-" + i);
            for (int i = 0; i < 7; i++) accept(drafts[0]);
            List<Object> outcomes = together(drafts.length, i -> acceptReal(drafts[i], acceptKey(), 0));
            assertThat(outcomes.stream().filter(AiJobAcceptedResponse.class::isInstance).count()).as(outcomes.toString()).isEqualTo(3);
            assertThat(outcomes.stream().filter(ErrorCode.AI_QUEUE_FULL::equals).count()).as(outcomes.toString()).isEqualTo(5);
            assertThat(count("ai_job WHERE status IN ('PENDING', 'RUNNING')")).isEqualTo(10);

            // one job finishing (RUNNING → SUCCEEDED) frees exactly one place
            long running = jdbc.queryForObject("SELECT MIN(ai_job_id) FROM ai_job WHERE status = 'PENDING' "
                    + "AND input_snapshot LIKE '%contentDocumentId%'", Long.class);
            assertThat(outcome(() -> acceptReal(drafts[1], acceptKey(), 0))).isEqualTo(ErrorCode.AI_QUEUE_FULL);
            assertThat(run(running, null)).isTrue();
            Object freed = outcome(() -> acceptReal(drafts[3], acceptKey(), 0));
            assertThat(freed).isInstanceOf(AiJobAcceptedResponse.class);
            assertThat(outcome(() -> acceptReal(drafts[4], acceptKey(), 0))).isEqualTo(ErrorCode.AI_QUEUE_FULL);
            assertThat(count("ai_job WHERE status IN ('PENDING', 'RUNNING')")).isEqualTo(10);
        } finally {
            properties.setRateLimit(5);
        }
    }

    /**
     * REPEATABLE READ check: another transaction holds the gate and commits a job while this acceptance waits for it.
     * The waiting acceptance must count that job (its snapshot starts after the gate), so 4 + 1 = 5 → 429. A plain
     * read before the gate would have fixed the snapshot at 4 and accepted a sixth job.
     */
    @Test void aJobCommittedWhileWaitingForTheGateIsCounted() throws Exception {
        Draft d = draft("acc-rr-01");
        for (int i = 0; i < 4; i++) recentJob("SUCCEEDED");
        Holder gate = hold(() -> {
            jdbc.queryForList("SELECT gate_id FROM ai_job_acceptance_gate WHERE gate_id = 1 FOR UPDATE");
            recentJob("SUCCEEDED");
        });
        Future<Object> waiting = pool.submit(() -> outcome(() -> acceptReal(d, acceptKey(), 0)));
        awaitWaiting(GATE, "for update", 1);
        assertThat(waiting.isDone()).isFalse();
        gate.release();
        assertThat(waiting.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(ErrorCode.AI_RATE_LIMITED);
        assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND")).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT version FROM creator_profile WHERE creator_profile_id = 1", Long.class))
                .as("the gate never writes the profile").isEqualTo(profileVersion);
    }

    /** One document: the document lock serializes acceptances, so its own acceptances never overshoot. */
    @Test void rateLimitIsExactForOneDocument() throws Exception {
        Draft d = draft("acc-rate-one");
        for (int i = 0; i < 4; i++) recentJob("SUCCEEDED");
        Gate gate = new Gate();
        Future<Object> first = paused(gate, () -> outcome(() -> acceptReal(d, acceptKey(), 0)));
        gate.awaitReached();
        Future<Object> second = pool.submit(() -> outcome(() -> acceptReal(d, acceptKey(), 0)));
        awaitWaiting("from content_document", "for update", 1);
        gate.release();
        assertThat(first.get(WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(AiJobAcceptedResponse.class);
        assertThat(second.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(ErrorCode.AI_RATE_LIMITED);
        assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND")).isEqualTo(5);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    private interface Call {
        Object run(int index) throws Exception;
    }

    /** {@code n} calls released at once from pool threads; each result or API error code. */
    private List<Object> together(int n, Call call) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Object>> futures = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int index = i;
            futures.add(pool.submit(() -> {
                await(start);
                return outcome(() -> call.run(index));
            }));
        }
        start.countDown();
        List<Object> outcomes = new ArrayList<>();
        for (Future<Object> future : futures) outcomes.add(future.get(WAIT_SECONDS, TimeUnit.SECONDS));
        return outcomes;
    }

    private String acceptKey() {
        return "acc-key-" + System.nanoTime() + "-" + acceptKeys.incrementAndGet();
    }

    /** EP-WR-05 through the real service (configured mock provider, real clock). */
    private AiJobAcceptedResponse acceptReal(Draft d, String key, long version) {
        return acceptReal(1L, d, key, version);
    }

    /** EP-WR-05 as {@code profileId} (the session profile of AUTH-1-1). */
    private AiJobAcceptedResponse acceptReal(long profileId, Draft d, String key, long version) {
        return generation.accept(profileId, new ProductDescriptionGenerationCommand(d.documentId(), version, key,
                ProductDescriptionGenerationRequest.requestHash(d.documentId(), version)));
    }

    /**
     * AUTH-1-2A: {@code profileId}의 프로필 값·상품·준비된 작업과 빈 상품 소개글(EP-WR-12 서비스). 프로필 행이 없으면
     * 만든다. {@code IsolatedRows.deleteAll}이 정리한다.
     */
    private Draft draftOf(long profileId, String key) {
        jdbc.update("INSERT INTO creator_profile (creator_profile_id, workshop_name, creator_name, work_field, activity_years, "
                + "version, created_at, updated_at) VALUES (?, '다른 공방', '이유기', '유기', 12, 0, UTC_TIMESTAMP(6), "
                + "UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE creator_profile_id = creator_profile_id", profileId);
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, production_method, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (?, '유기 수저', '놋쇠', 21000, '방짜', ?, REPEAT('a', 64), "
                + "?, ?)", profileId, key + "-product", STAMP, STAMP);
        long product = jdbc.queryForObject("SELECT product_id FROM product WHERE creator_profile_id = ? "
                + "AND creation_idempotency_key = ?", Long.class, profileId, key + "-product");
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, context, concept, step, "
                + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (?, 'DETAIL_PAGE', "
                + "'유기 수저 상세페이지', ?, '선물용', '단정함', 3, ?, REPEAT('b', 64), ?, ?)",
                profileId, product, key + "-work00", STAMP, STAMP);
        long work = jdbc.queryForObject("SELECT work_project_id FROM work_project WHERE creator_profile_id = ? "
                + "AND creation_idempotency_key = ?", Long.class, profileId, key + "-work00");
        long document = Long.parseLong(service.prepare(profileId, work).document().document().contentDocumentId());
        return new Draft(document, work, product);
    }

    /** A finished onboarding job of profile 1 accepted a few seconds ago: counted by the rate window only. */
    private void recentJob(String status) {
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, "
                + "prompt_version, provider, model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, "
                + "'ONBOARDING_DIRECTION', ?, REPEAT('d', 64), '{}', 'depth-template-v1', 'mock', 'depth-template-v1', ?, "
                + "UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6) - INTERVAL 5 SECOND, UTC_TIMESTAMP(6))", acceptKey(),
                status);
    }

    private Future<Boolean> runAsync(long job, Gate insertGate) {
        return pool.submit(() -> {
            if (insertGate != null) INSERT_GATE.set(insertGate);
            try {
                return run(job, null);
            } finally {
                clearThread();
                clock.disarm();
            }
        });
    }

    private <T> Future<T> paused(Gate gate, Callable<T> call) {
        return pool.submit(() -> {
            clock.arm(gate);
            try {
                return call.call();
            } finally {
                clock.disarm();
            }
        });
    }

    private Holder hold(Runnable body) throws InterruptedException {
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> future = pool.submit(() -> tx.executeWithoutResult(status -> {
            body.run();
            held.countDown();
            await(release);
        }));
        if (!held.await(WAIT_SECONDS, TimeUnit.SECONDS)) throw new AssertionError("holder did not start");
        return new Holder(release, future);
    }

    private record Holder(CountDownLatch latch, Future<?> future) {
        void release() throws Exception {
            latch.countDown();
            future.get(WAIT_SECONDS, TimeUnit.SECONDS);
        }
    }

    /** The call's result, or its API error code. */
    private static Object outcome(Callable<?> call) {
        try {
            return call.call();
        } catch (ApiException e) {
            return e.code();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
