package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.dto.AiJobResponse;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.writing.entity.ResultSource;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

/**
 * W1-3-4 races of the {@code PRODUCT_DESCRIPTION} result apply against real MySQL locks (B13.6/B13.8): two drafts of
 * one document, EP-WR-08/10, D-WK-04, the onboarding result record, D-AI-02 cancellation and recovery, plus failures
 * injected inside the completion transaction. Ordering never sleeps: one side is paused while holding its real locks
 * (gated clock, or the gate right before the AI version INSERT), and that the other side really waits is observed in
 * {@code information_schema.PROCESSLIST}; "does not wait" is shown by the other side finishing while the first one is
 * still paused. These are observations of the runs here, not a proof for every interleaving. Mock template only.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@Import(ProductDescriptionGenerationMysqlSupport.GenerationTestConfiguration.class)
class ProductDescriptionGenerationConcurrencyMysqlTest extends ProductDescriptionGenerationMysqlSupport {
    private ExecutorService pool;

    @BeforeEach void startPool() {
        pool = Executors.newFixedThreadPool(8);
    }

    @AfterEach void stopPool() throws InterruptedException {
        pool.shutdownNow();
        assertThat(pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
    }

    // ---- two drafts of one document ----------------------------------------------------------------------------

    @Test void twoDraftsWaitingOnTheDocumentLockAreBothStoredAndOnlyOneBecomesCurrent() throws Exception {
        Draft d = draft("race-two-001");
        save(d.documentId(), 0, "v1");
        long first = accept(d);
        long second = accept(d);

        Holder holder = holdDocument(d.documentId());
        Future<Boolean> a = runAsync(first, null, null);
        Future<Boolean> b = runAsync(second, null, null);
        awaitWaiting("from content_document", "for update", 2);
        holder.release();
        assertThat(a.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(b.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

        assertBothStoredOneCurrent(d, first, second, 2L);
        assertThat(jdbc.queryForList("SELECT revision_no FROM content_revision WHERE content_document_id = ? ORDER BY revision_no",
                Integer.class, d.documentId())).as("numbers after the lock wait include the other commit").containsExactly(1, 2, 3);
    }

    @Test void draftsCompletingTogetherNeverShareANumberOrMoveCurrentTwice() throws Exception {
        Draft d = draft("race-two-002");
        save(d.documentId(), 0, "v1");
        for (int round = 0; round < 5; round++) {
            long version = (Long) documentRow(d.documentId()).get("version");
            long first = accept(d);
            long second = accept(d);
            CyclicBarrier together = new CyclicBarrier(2);
            Runnable meet = () -> {
                try {
                    together.await(WAIT_SECONDS, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            };
            Future<Boolean> a = runAsync(first, meet, null);
            Future<Boolean> b = runAsync(second, meet, null);
            a.get(WAIT_SECONDS, TimeUnit.SECONDS);
            b.get(WAIT_SECONDS, TimeUnit.SECONDS);
            assertBothStoredOneCurrent(d, first, second, version + 1);
        }
        List<Integer> numbers = jdbc.queryForList("SELECT revision_no FROM content_revision WHERE content_document_id = ?",
                Integer.class, d.documentId());
        assertThat(numbers).hasSize(11).doesNotHaveDuplicates();
        assertThat(count("content_revision WHERE ai_job_id IS NOT NULL")).isEqualTo(10);
    }

    // ---- EP-WR-08 / EP-WR-10 ------------------------------------------------------------------------------------

    @Test void editHoldingTheDocumentFirstLeavesTheDraftInTheHistory() throws Exception {
        Draft d = draft("race-edit-001");
        save(d.documentId(), 0, "v1");
        long job = accept(d);
        Gate gate = new Gate();
        Future<Long> edit = paused(gate, () -> save(d.documentId(), 1, "먼저 잠근 수정"));
        gate.awaitReached();
        Future<Boolean> ai = runAsync(job, null, null);
        awaitWaiting("from content_document", "for update", 1);
        assertThat(ai.isDone()).isFalse();
        gate.release();

        long edited = edit.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(ai.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(job(job).status()).isEqualTo("SUCCEEDED");
        assertThat(aiRevision(job)).containsEntry("revision_no", 3);
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", edited).containsEntry("version", 2L);
    }

    @Test void draftHoldingTheDocumentFirstMakesTheWaitingEditConflict() throws Exception {
        Draft d = draft("race-edit-002");
        save(d.documentId(), 0, "v1");
        long job = accept(d);
        Gate insert = new Gate();
        Future<Boolean> ai = runAsync(job, null, insert);
        insert.awaitReached();
        Future<Object> edit = pool.submit(() -> outcome(() -> save(d.documentId(), 1, "늦은 수정")));
        awaitWaiting("from content_document", "for update", 1);
        insert.release();

        assertThat(ai.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(edit.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", aiRevisionId(job)).containsEntry("version", 2L);
        assertThat(count("content_revision WHERE content_document_id = " + d.documentId())).isEqualTo(2);
    }

    @Test void confirmationHoldingTheDocumentFirstKeepsTheConfirmedText() throws Exception {
        Draft d = draft("race-confirm-001");
        long v1 = save(d.documentId(), 0, "확정할 본문");
        long job = accept(d);
        Gate gate = new Gate();
        Future<Long> confirmation = paused(gate, () -> {
            confirm(d.documentId(), 1, v1);
            return v1;
        });
        gate.awaitReached();
        Future<Boolean> ai = runAsync(job, null, null);
        awaitWaiting("from content_document", "for update", 1);
        gate.release();

        confirmation.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(ai.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", v1)
                .containsEntry("confirmed_revision_id", v1).containsEntry("version", 2L);
        assertThat(aiRevision(job)).containsEntry("confirmed_at", null);
    }

    @Test void draftHoldingTheDocumentFirstMakesTheWaitingConfirmationConflict() throws Exception {
        Draft d = draft("race-confirm-002");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        Gate insert = new Gate();
        Future<Boolean> ai = runAsync(job, null, insert);
        insert.awaitReached();
        Future<Object> confirmation = pool.submit(() -> outcome(() -> confirm(d.documentId(), 1, v1)));
        awaitWaiting("from content_document", "for update", 1);
        insert.release();

        assertThat(ai.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(confirmation.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", aiRevisionId(job))
                .containsEntry("confirmed_revision_id", null).containsEntry("version", 2L);
        assertThat(jdbc.queryForObject("SELECT confirmed_at FROM content_revision WHERE content_revision_id = ?",
                Object.class, v1)).isNull();
    }

    // ---- D-WK-04 (work product change): plain reads, no lock wait in either order ---------------------------------

    /**
     * D-WK-04 holds work_project FOR UPDATE: the apply reads the work row without a lock (consistent read of the last
     * commit), so it neither waits nor sees the uncommitted change. Contract consequence (B13.6): the draft of the
     * document's own product becomes current; productMatchesWork reports the change afterwards.
     */
    @Test void productChangeHoldingTheWorkDoesNotBlockTheApply() throws Exception {
        Draft d = draft("race-work-001");
        long other = product("race-work-001-other");
        save(d.documentId(), 0, "v1");
        long job = accept(d);
        Gate gate = new Gate();
        Future<Long> change = paused(gate, () -> {
            changeProduct(d.workId(), other);
            return other;
        });
        gate.awaitReached();
        assertThat(runAsync(job, null, null).get(WAIT_SECONDS, TimeUnit.SECONDS)).as("finished while D-WK-04 holds the work").isTrue();
        assertThat(change.isDone()).isFalse();
        gate.release();
        change.get(WAIT_SECONDS, TimeUnit.SECONDS);

        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", aiRevisionId(job)).containsEntry("version", 2L);
        assertThat(service.document(1L, d.documentId()).document().productMatchesWork()).isFalse();
        assertThat(outcome(() -> save(d.documentId(), 2, "상품 변경 뒤"))).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
    }

    @Test void draftHoldingTheDocumentDoesNotBlockTheProductChange() throws Exception {
        Draft d = draft("race-work-002");
        long other = product("race-work-002-other");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        Gate insert = new Gate();
        Future<Boolean> ai = runAsync(job, null, insert);
        insert.awaitReached();
        pool.submit(() -> changeProduct(d.workId(), other)).get(WAIT_SECONDS, TimeUnit.SECONDS);
        insert.release();
        assertThat(ai.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

        assertThat(job(job).status()).isEqualTo("SUCCEEDED");
        assertThat(aiRevision(job)).isNotNull();
        assertThat(jdbc.queryForObject("SELECT product_id FROM work_project WHERE work_project_id = ?", Long.class, d.workId()))
                .isEqualTo(other);
        assertThat(documentRow(d.documentId()).get("current_revision_id")).isIn(v1, aiRevisionId(job));
        assertThat(service.document(1L, d.documentId()).document().productMatchesWork()).isFalse();
    }

    // ---- onboarding result record (ResultRecorder): different rows, no lock wait -----------------------------------

    @Test void firstBrandRecordHeldOpenDoesNotBlockTheApplyAndIsSeenAfterItCommits() throws Exception {
        Draft d = draft("race-result-001");
        save(d.documentId(), 0, "v1");
        List<?> headsBefore = resultHeads();
        long job = accept(d);
        // W2-3-7A-R1-2: the claim takes the creator_profile gate, which the open brand INSERT's FK shared lock would
        // delay, so the brand record is opened after the claim committed, while the provider is generating.
        var opened = new java.util.concurrent.atomic.AtomicReference<Holder>();
        assertThat(runAsync(job, () -> {
            try {
                opened.set(hold(() -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서", "브랜드 첫 문장",
                        "result-v1", T0)));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }, null).get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        Holder holder = opened.get();
        assertThat(holder).as("brand record held open during the apply").isNotNull();
        assertThat(documentRow(d.documentId())).as("uncommitted brand text is not an input yet")
                .containsEntry("current_revision_id", aiRevisionId(job));
        assertThat(job(job).sourceChanged()).isFalse();
        holder.release();

        assertThat(job(job).sourceChanged()).as("committed brand result changes the inputs").isTrue();
        assertThat(resultHeads()).hasSize(headsBefore.size() + 1);
        assertThat(count("content_revision r JOIN content_document c ON c.content_document_id = r.content_document_id "
                + "WHERE c.result_source = 'BRAND_DOCUMENT'")).isOne();
    }

    @Test void draftHoldingTheDocumentDoesNotBlockTheResultRecord() throws Exception {
        Draft d = draft("race-result-002");
        brand("브랜드 A");
        save(d.documentId(), 0, "v1");
        long job = accept(d);
        Gate insert = new Gate();
        Future<Boolean> ai = runAsync(job, null, insert);
        insert.awaitReached();
        pool.submit(() -> brand("브랜드 B")).get(WAIT_SECONDS, TimeUnit.SECONDS);
        insert.release();
        assertThat(ai.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(job(job).status()).isEqualTo("SUCCEEDED");
        assertThat(job(job).sourceChanged()).isTrue();
        assertThat(count("content_revision r JOIN content_document c ON c.content_document_id = r.content_document_id "
                + "WHERE c.result_source = 'BRAND_DOCUMENT'")).isEqualTo(2);
    }

    // ---- D-AI-02 cancellation and recovery against the completion (ai_job lock) ----------------------------------

    @Test void completionHoldingTheJobFirstMakesTheCancellationANoOp() throws Exception {
        Draft d = draft("race-cancel-001");
        save(d.documentId(), 0, "v1");
        long job = accept(d);
        Gate gate = new Gate();
        Future<Boolean> ai = runAsync(job, () -> clock.arm(gate), null);   // stops in the completion, job locked
        gate.awaitReached();
        Future<AiJobResponse> cancel = pool.submit(() -> aiJobs.cancel(1L, job));
        awaitWaiting("from ai_job", "for update", 1);
        gate.release();

        assertThat(ai.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        AiJobResponse cancelled = cancel.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(cancelled.status()).isEqualTo("SUCCEEDED");
        assertThat(cancelled.cancelRequestedAt()).isNull();
        assertThat(cancelled.result().url()).endsWith("/revisions/" + aiRevisionId(job));
    }

    @Test void cancellationHoldingTheJobFirstDiscardsTheDraft() throws Exception {
        Draft d = draft("race-cancel-002");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        CountDownLatch generating = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        Future<Boolean> ai = runAsync(job, () -> {
            generating.countDown();
            await(finish);
        }, null);
        await(generating);
        Gate gate = new Gate();
        Future<AiJobResponse> cancel = paused(gate, () -> aiJobs.cancel(1L, job));
        gate.awaitReached();
        finish.countDown();
        awaitWaiting("from ai_job", "for update", 1);
        gate.release();

        assertThat(cancel.get(WAIT_SECONDS, TimeUnit.SECONDS).status()).isEqualTo("RUNNING");
        assertThat(ai.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(job(job).status()).isEqualTo("CANCELLED");
        assertThat(job(job).result()).isNull();
        assertThat(aiRevision(job)).isNull();
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", v1).containsEntry("version", 1L);
    }

    @Test void recoveryHoldingTheJobFirstLeavesNoDraft() throws Exception {
        Draft d = draft("race-recover-001");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        CountDownLatch generating = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        Future<Boolean> ai = runAsync(job, () -> {
            generating.countDown();
            await(finish);
        }, null);
        await(generating);
        overdue(job);
        Gate gate = new Gate();
        Future<Boolean> recovery = pool.submit(() -> {
            clock.arm(gate, 1);              // recover() reads the clock once before locking the job
            try {
                execution.recover();
                return true;
            } finally {
                clock.disarm();
            }
        });
        gate.awaitReached();
        finish.countDown();
        awaitWaiting("from ai_job", "for update", 1);
        gate.release();

        recovery.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(ai.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(job(job).errorCode()).isEqualTo("WORKER_INTERRUPTED");
        assertThat(aiRevision(job)).isNull();
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", v1).containsEntry("version", 1L);
    }

    @Test void completionHoldingTheJobFirstMakesTheRecoverySkipIt() throws Exception {
        Draft d = draft("race-recover-002");
        save(d.documentId(), 0, "v1");
        long job = accept(d);
        Gate gate = new Gate();
        Future<Boolean> ai = runAsync(job, () -> {
            overdue(job);
            clock.arm(gate);
        }, null);
        gate.awaitReached();
        Future<?> recovery = pool.submit(() -> execution.recover());
        awaitWaiting("from ai_job", "for update", 1);
        gate.release();

        assertThat(ai.get(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        recovery.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(job(job).status()).isEqualTo("SUCCEEDED");
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", aiRevisionId(job));
    }

    // ---- failures inside the completion transaction ---------------------------------------------------------------

    @Test void saveFailuresRollBackTheVersionAndThePointerTogether() {
        Draft d = draft("race-fail-001");
        long v1 = save(d.documentId(), 0, "v1");
        confirm(d.documentId(), 1, v1);
        Map<String, Object> before = documentRow(d.documentId());
        List<Map<String, Object>> versions = revisionRows(d.documentId());

        for (Fault fault : List.of(Fault.BEFORE_INSERT, Fault.AFTER_INSERT, Fault.AFTER_POINTER_FLUSH)) {
            long job = accept(d);
            FAULT.set(fault);
            assertThat(run(job, null)).isTrue();
            assertThat(FAULT.get()).as(fault + " was injected").isEqualTo(Fault.NONE);
            AiJobResponse failed = job(job);
            assertThat(failed.status()).as(fault.name()).isEqualTo("FAILED");
            assertThat(failed.errorCode()).isEqualTo("RESULT_SAVE_FAILED");
            assertThat(failed.errorMessage()).doesNotContain("injected");
            assertThat(failed.result()).isNull();
            assertThat(revisionRows(d.documentId())).as("no partial version after " + fault).isEqualTo(versions);
            assertThat(documentRow(d.documentId())).as("pointers and version after " + fault).isEqualTo(before);
        }
        long retry = accept(d);
        run(retry, null);
        assertThat(aiRevision(retry)).as("no number was used by the failed attempts").containsEntry("revision_no", 2);
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", aiRevisionId(retry))
                .containsEntry("confirmed_revision_id", v1).containsEntry("version", 3L);
    }

    // ---- helpers -------------------------------------------------------------------------------------------------

    private void assertBothStoredOneCurrent(Draft d, long first, long second, long expectedVersion) {
        assertThat(job(first).status()).isEqualTo("SUCCEEDED");
        assertThat(job(second).status()).isEqualTo("SUCCEEDED");
        long a = aiRevisionId(first);
        long b = aiRevisionId(second);
        assertThat(a).isNotEqualTo(b);
        Map<String, Object> row = documentRow(d.documentId());
        assertThat(row.get("current_revision_id")).isIn(a, b);
        assertThat(row).containsEntry("version", expectedVersion);
        Set<Object> numbers = new HashSet<>(List.of(aiRevision(first).get("revision_no"), aiRevision(second).get("revision_no")));
        assertThat(numbers).hasSize(2);
    }

    private void overdue(long job) {
        jdbc.update("UPDATE ai_job SET started_at = started_at - INTERVAL 1 HOUR WHERE ai_job_id = ?", job);
    }

    /** Runs the job on a pool thread with its provider moment and (optional) gate before the version INSERT. */
    private Future<Boolean> runAsync(long job, Runnable during, Gate insertGate) {
        return pool.submit(() -> {
            if (insertGate != null) INSERT_GATE.set(insertGate);
            try {
                return run(job, during);
            } finally {
                clearThread();
                clock.disarm();
            }
        });
    }

    /** Runs {@code call} on a pool thread that stops in its next {@code clock.instant()} until {@code gate} opens. */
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

    /** A transaction on a pool thread that ran {@code body} and stays open (locks held) until released. */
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

    private Holder holdDocument(long doc) throws InterruptedException {
        return hold(() -> documents.findProductDescriptionByIdForUpdate(PROFILE, doc).orElseThrow());
    }

    private record Holder(CountDownLatch latch, Future<?> future) {
        void release() throws InterruptedException, ExecutionException, TimeoutException {
            latch.countDown();
            future.get(WAIT_SECONDS, TimeUnit.SECONDS);
        }
    }

    /** The call's error code, or the call's normal completion marker. */
    private static Object outcome(Runnable call) {
        try {
            call.run();
            return "OK";
        } catch (ApiException e) {
            return e.code();
        }
    }
}
