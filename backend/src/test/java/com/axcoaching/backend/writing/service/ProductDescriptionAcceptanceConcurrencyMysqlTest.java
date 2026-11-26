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
import java.util.concurrent.Callable;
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

    private ExecutorService pool;
    private int acceptKeys;

    @BeforeEach void startPool() {
        pool = Executors.newFixedThreadPool(8);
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
        Future<Object> selecting = pool.submit(() -> outcome(() -> service.selectGenerated(d.documentId(),
                new SelectGeneratedRevisionCommand(1, history))));
        awaitWaiting("from content_document", "for update", 1);
        assertThat(selecting.isDone()).isFalse();
        insert.release();

        assertThat(applying.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(selecting.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", aiRevisionId(late)).containsEntry("version", 2L);
        // with the fresh version the older history draft can still be chosen
        assertThat(service.selectGenerated(d.documentId(), new SelectGeneratedRevisionCommand(2, history))
                .document().currentRevisionId()).isEqualTo(Long.toString(history));
        assertThat(count("content_revision WHERE content_document_id = " + d.documentId())).isEqualTo(3);
    }

    // ---- shared limits across documents ---------------------------------------------------------------------

    /**
     * Reproduction of a known limitation (reported, not fixed in W1-3-5): the queue and rate counts are plain reads
     * that no lock serializes across documents, so two acceptances of different documents that both count before
     * either commits can both insert. A test transaction holds the gap after the last {@code ai_job} row so both
     * requests stop at their INSERT after counting; released, both succeed and the 60 s window holds 6 jobs (limit 5).
     * The next acceptance sees the real count and is limited again. If acceptance is made atomic, this test must be
     * changed to expect one 429.
     */
    @Test void rateLimitIsNotAtomicAcrossDocuments() throws Exception {
        Draft a = draft("acc-rate-a");
        Draft b = draft("acc-rate-b");
        for (int i = 0; i < 4; i++) recentJob("SUCCEEDED");
        long last = jdbc.queryForObject("SELECT MAX(ai_job_id) FROM ai_job", Long.class);
        Holder gap = hold(() -> jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE ai_job_id > ? FOR UPDATE", last));

        Future<Object> first = pool.submit(() -> outcome(() -> acceptReal(a, acceptKey(), 0)));
        Future<Object> second = pool.submit(() -> outcome(() -> acceptReal(b, acceptKey(), 0)));
        awaitWaiting("insert into ai_job", "", 2);
        gap.release();

        assertThat(first.get(WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(AiJobAcceptedResponse.class);
        assertThat(second.get(WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(AiJobAcceptedResponse.class);
        assertThat(count("ai_job WHERE created_at >= UTC_TIMESTAMP(6) - INTERVAL 60 SECOND"))
                .as("both counted 4 < 5 before either committed").isEqualTo(6);
        assertThat(outcome(() -> acceptReal(a, acceptKey(), 0))).isEqualTo(ErrorCode.AI_RATE_LIMITED);
    }

    /** The same for the unfinished-job limit (10): 9 unfinished, two concurrent acceptances, 11 unfinished. */
    @Test void queueLimitIsNotAtomicAcrossDocuments() throws Exception {
        Draft a = draft("acc-queue-a");
        Draft b = draft("acc-queue-b");
        for (int i = 0; i < 9; i++) accept(a);   // PENDING, accepted long before the rate window
        long last = jdbc.queryForObject("SELECT MAX(ai_job_id) FROM ai_job", Long.class);
        Holder gap = hold(() -> jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE ai_job_id > ? FOR UPDATE", last));

        Future<Object> first = pool.submit(() -> outcome(() -> acceptReal(a, acceptKey(), 0)));
        Future<Object> second = pool.submit(() -> outcome(() -> acceptReal(b, acceptKey(), 0)));
        awaitWaiting("insert into ai_job", "", 2);
        gap.release();

        assertThat(first.get(WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(AiJobAcceptedResponse.class);
        assertThat(second.get(WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(AiJobAcceptedResponse.class);
        assertThat(count("ai_job WHERE status IN ('PENDING', 'RUNNING')")).isEqualTo(11);
        assertThat(outcome(() -> acceptReal(b, acceptKey(), 0))).isEqualTo(ErrorCode.AI_QUEUE_FULL);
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

    private String acceptKey() {
        return "acc-key-" + System.nanoTime() + "-" + (++acceptKeys);
    }

    /** EP-WR-05 through the real service (configured mock provider, real clock). */
    private AiJobAcceptedResponse acceptReal(Draft d, String key, long version) {
        return generation.accept(new ProductDescriptionGenerationCommand(d.documentId(), version, key,
                ProductDescriptionGenerationRequest.requestHash(d.documentId(), version)));
    }

    /** A finished onboarding job accepted a few seconds ago: counted by the rate window only. */
    private void recentJob(String status) {
        jdbc.update("INSERT INTO ai_job (purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider, "
                + "model_name, status, started_at, finished_at, created_at, updated_at) VALUES ('ONBOARDING_DIRECTION', ?, "
                + "REPEAT('d', 64), '{}', 'depth-template-v1', 'mock', 'depth-template-v1', ?, UTC_TIMESTAMP(6), "
                + "UTC_TIMESTAMP(6), UTC_TIMESTAMP(6) - INTERVAL 5 SECOND, UTC_TIMESTAMP(6))", acceptKey(), status);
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
