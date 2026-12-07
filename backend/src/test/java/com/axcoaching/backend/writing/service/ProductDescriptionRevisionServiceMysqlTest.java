package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.dto.WorkPatchCommand;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.service.WorkProjectService;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.dto.RevisionListQuery;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionService.Confirmation;
import com.axcoaching.backend.writing.service.ProductDescriptionService.SavedRevision;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W1-2-4: EP-WR-06/07/08/10 of {@link ProductDescriptionService} against the isolated {@code ax_coaching_isolated_test}
 * schema only (V7/V8, mock AI provider, no AI call). Every service call runs in its own real transactions on
 * pool connections; concurrent calls run on separate threads.
 *
 * <p>Ordering without sleeping: the context's primary {@link Clock} is a {@link GatedClock}. A thread armed with a
 * {@link Gate} stops inside its next {@code clock.instant()} call, which the services make <b>after</b> taking
 * their locks (EP-WR-08 before the INSERT, EP-WR-10 before the confirmation, D-WK-04 before changing the work),
 * so the paused call holds its real locks while a competitor is started. That a competitor is really waiting for
 * a lock is observed in {@code information_schema.PROCESSLIST} (the test account sees its own connections: the
 * waiting statement is still running), bounded by timeouts. Observations of "no deadlock" are observations of the
 * runs here, not a proof for every interleaving.
 */
@SpringBootTest(properties = "logging.level.org.hibernate.SQL=DEBUG")
@Tag("mysql")
@ExtendWith(OutputCaptureExtension.class)
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@Import(ProductDescriptionRevisionServiceMysqlTest.GatedClockConfiguration.class)
class ProductDescriptionRevisionServiceMysqlTest {
    private static final long PROFILE = CreatorProfile.SINGLETON_ID;
    private static final Instant T0 = Instant.parse("2026-11-27T02:00:00Z");
    private static final String STAMP = "2026-11-27 00:00:00.000000";
    private static final long WAIT_SECONDS = 15;

    @Autowired ProductDescriptionService service;
    @Autowired WorkProjectService workService;
    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired ResultRecorder recorder;
    @Autowired GatedClock clock;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;

    private ExecutorService pool;

    @BeforeEach void setUp() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        pool = Executors.newFixedThreadPool(8);
    }

    @AfterEach void tearDown() throws InterruptedException {
        pool.shutdownNow();
        assertThat(pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ---- 12.1 storage and re-read -----------------------------------------------------------------------

    @Test void firstWriteEditsAndReadsAgreeAfterCommit() {
        long doc = document(work(product("svc-p-0001"), "svc-w-00000001"));

        SavedRevision first = save(doc, 0, " 제목 ", "첫 본문\n\n  둘째 줄 ");
        assertThat(first.created()).isTrue();
        long v1 = id(first);
        assertThat(revisionRow(v1)).containsEntry("revision_no", 1).containsEntry("source_type", "MANUAL_EDIT")
                .containsEntry("title", " 제목 ").containsEntry("body", "첫 본문\n\n  둘째 줄 ")
                .containsEntry("ai_job_id", null).containsEntry("confirmed_at", null);
        assertThat(documentRow(doc)).containsEntry("current_revision_id", v1).containsEntry("confirmed_revision_id", null)
                .containsEntry("version", 1L);
        assertThat(first.result().document().version()).as("response carries the flushed version").isEqualTo("1");
        Map<String, Object> v1Row = revisionRow(v1);

        SavedRevision second = save(doc, 1, " 제목 ", "고친 본문");
        long v2 = id(second);
        assertThat(revisionRow(v2)).containsEntry("revision_no", 2);
        assertThat(revisionRow(v1)).as("earlier text untouched").isEqualTo(v1Row);
        assertThat(documentRow(doc)).containsEntry("current_revision_id", v2).containsEntry("version", 2L);

        var detail = service.document(1L, doc);                                 // W1-1 EP-WR-03
        assertThat(detail.currentRevision().contentRevisionId()).isEqualTo(Long.toString(v2));
        assertThat(detail.document().state()).isEqualTo("DRAFT");
        assertThat(detail.document().version()).isEqualTo("2");
        var page = service.revisionPage(1L, doc, new RevisionListQuery(0, 20, false));
        assertThat(page.items()).extracting(r -> r.revisionNo()).containsExactly(2, 1);
        assertThat(page.items().getFirst()).isEqualTo(service.revisionDetail(1L, doc, v2));
        assertThat(page.items().get(1)).isEqualTo(service.revisionDetail(1L, doc, v1));
        assertThat(service.workDocument(1L, workOf(doc)).document()).isEqualTo(detail);   // W1-1 EP-WR-13
    }

    @Test void sameTitleAndBodyWritesNothing(CapturedOutput output) {
        long doc = document(work(product("svc-p-0002"), "svc-w-00000002"));
        long v1 = id(save(doc, 0, "제목", "본문\n"));
        Map<String, Object> before = documentRow(doc);

        int start = output.getOut().length();
        SavedRevision same = save(doc, 1, "제목", "본문\n");
        assertThat(same.created()).isFalse();
        assertThat(same.result().revision().contentRevisionId()).isEqualTo(Long.toString(v1));
        assertThat(statements(output, start)).as("no INSERT/UPDATE").noneMatch(s -> s.startsWith("insert")
                || s.startsWith("update") || s.startsWith("delete"));
        assertThat(documentRow(doc)).as("version and updated_at unchanged").isEqualTo(before);
        assertThat(count("content_revision WHERE content_document_id = " + doc)).isOne();

        assertThat(code(() -> save(doc, 0, "제목", "본문\n"))).as("same text with a stale version is a conflict")
                .isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(save(doc, 1, "제목", "본문").created()).as("trailing line break differs").isTrue();
    }

    @Test void confirmationPersistsOnceAndTheRepeatChangesNothing(CapturedOutput output) {
        long doc = document(work(product("svc-p-0003"), "svc-w-00000003"));
        long v1 = id(save(doc, 0, "제목", "본문"));

        Confirmation first = service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1));
        assertThat(first.confirmedNow()).isTrue();
        Map<String, Object> confirmedRow = revisionRow(v1);
        assertThat(confirmedRow.get("confirmed_at")).isNotNull();
        Map<String, Object> afterFirst = documentRow(doc);
        assertThat(afterFirst).containsEntry("confirmed_revision_id", v1).containsEntry("version", 2L);
        assertThat(first.document().document().state()).isEqualTo("CONFIRMED");
        assertThat(first.document().confirmedRevision().confirmedAt())
                .isEqualTo(confirmedRow.get("confirmed_iso"));

        for (long expected : new long[] {2, 1, 0}) {
            int start = output.getOut().length();
            Confirmation repeat = service.confirm(1L, doc, new ConfirmRevisionCommand(expected, v1));
            assertThat(repeat.confirmedNow()).as("repeat with expectedVersion " + expected).isFalse();
            assertThat(repeat.document()).isEqualTo(first.document());
            assertThat(statements(output, start)).noneMatch(s -> s.startsWith("update") || s.startsWith("insert"));
        }
        assertThat(revisionRow(v1)).isEqualTo(confirmedRow);
        assertThat(documentRow(doc)).isEqualTo(afterFirst);
    }

    @Test void editingAfterConfirmationAndConfirmingAgainKeepEveryConfirmationTime() {
        ResultSource source = ResultSource.BRAND_DOCUMENT;
        var result = tx.execute(s -> recorder.recordComposed(1L, source, "브랜드", "브랜드 본문", "result-v1", T0));
        assertThat(result).isNotNull();
        long doc = document(work(product("svc-p-0004"), "svc-w-00000004"));
        long v1 = id(save(doc, 0, "제목", "첫 확정"));
        service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1));
        Map<String, Object> v1Confirmed = revisionRow(v1);

        SavedRevision edit = save(doc, 2, "제목", "확정 뒤 고친 본문");
        long v2 = id(edit);
        assertThat(edit.result().document().state()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(documentRow(doc)).containsEntry("current_revision_id", v2).containsEntry("confirmed_revision_id", v1);
        assertThat(code(() -> service.confirm(1L, doc, new ConfirmRevisionCommand(3, v1))))
                .as("old confirmed version is not the current text").isEqualTo(ErrorCode.CURRENT_REVISION_CHANGED);

        Confirmation again = service.confirm(1L, doc, new ConfirmRevisionCommand(3, v2));
        assertThat(again.confirmedNow()).isTrue();
        assertThat(revisionRow(v1)).as("v1 keeps its body and confirmedAt").isEqualTo(v1Confirmed);
        var history = service.revisionPage(1L, doc, new RevisionListQuery(0, 20, true));
        assertThat(history.items()).extracting(r -> r.contentRevisionId()).containsExactly(Long.toString(v2), Long.toString(v1));
        assertThat(history.items()).extracting(r -> r.isLatestConfirmed()).containsExactly(true, false);
        assertThat(service.revisionDetail(1L, doc, v1).confirmedAt()).isEqualTo(v1Confirmed.get("confirmed_iso"));

        // W2-7 (WU-03 변경): both confirmations of the description stay listed next to the onboarding result.
        assertThat(revisions.findResults(PROFILE, null, null, PageRequest.of(0, 100)).getContent())
                .extracting(ContentRevision::getContentRevisionId).containsExactly(result.revisionId(), v1, v2);
        List<?> heads = tx.execute(s -> documents.findResultHeads(PROFILE));
        assertThat(heads).hasSize(1);
    }

    /** A current version that already has confirmedAt (set up through the entity, W1-3 selects AI drafts). */
    @Test void reconfirmingAnEarlierConfirmedVersionMovesOnlyThePointer() {
        long doc = document(work(product("svc-p-0005"), "svc-w-00000005"));
        long v1 = id(save(doc, 0, "제목", "첫 본문"));
        service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1));
        long v2 = id(save(doc, 2, "제목", "둘째 본문"));
        service.confirm(1L, doc, new ConfirmRevisionCommand(3, v2));
        tx.executeWithoutResult(s -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(PROFILE, doc).orElseThrow();
            assertThat(document.moveCurrent(revisions.findByIdAndDocumentId(v1, doc).orElseThrow(), T0)).isTrue();
            documents.flush();
        });
        Map<String, Object> v1Row = revisionRow(v1);
        assertThat(documentRow(doc)).containsEntry("current_revision_id", v1).containsEntry("confirmed_revision_id", v2)
                .containsEntry("version", 5L);

        Confirmation result = service.confirm(1L, doc, new ConfirmRevisionCommand(5, v1));
        assertThat(result.confirmedNow()).as("has confirmedAt, but is not the confirmed pointer: not a repeat").isTrue();
        assertThat(documentRow(doc)).containsEntry("confirmed_revision_id", v1).containsEntry("version", 6L);
        assertThat(revisionRow(v1)).as("first confirmation time kept").isEqualTo(v1Row);
        assertThat(service.confirm(1L, doc, new ConfirmRevisionCommand(6, v1)).confirmedNow()).as("now it is a repeat").isFalse();
    }

    /** The write transaction's first statements are the two locking reads; the plain W1 lookup ran before it. */
    @Test void writeTakesTheWorkShareLockThenTheDocumentLockBeforeAnyPlainRead(CapturedOutput output) {
        long doc = document(work(product("svc-p-0006"), "svc-w-00000006"));
        save(doc, 0, "제목", "본문");

        int start = output.getOut().length();
        save(doc, 1, "제목", "새 본문");
        List<String> sql = statements(output, start);
        int share = indexOf(sql, s -> s.contains("from work_project") && s.matches(".* for share of \\w+$"));
        int update = indexOf(sql, s -> s.contains("from content_document") && s.matches(".* for update of \\w+$"));
        int plain = indexOf(sql, s -> s.contains("from content_document") && !s.contains(" for "));
        assertThat(plain).as("plain W1 lookup first (own read-only transaction)").isZero();
        assertThat(share).isEqualTo(1);
        assertThat(update).isEqualTo(2);
        assertThat(sql.get(3)).as("first plain read after the locks: the current version (no-op check)")
                .contains("from content_revision").contains("content_revision_id=?").doesNotContain(" for ");
        assertThat(sql.get(4)).as("then MAX(revision_no)").contains("max(").contains("from content_revision");
        assertThat(sql.get(5)).startsWith("insert into content_revision");
        assertThat(sql.get(6)).startsWith("update content_document");
        assertThat(sql).hasSize(7);
    }

    // ---- 12.2 concurrent saves --------------------------------------------------------------------------

    @Test void concurrentSavesWithTheSameVersionCreateExactlyOneVersion() throws Exception {
        long doc = document(work(product("svc-p-0007"), "svc-w-00000007"));
        save(doc, 0, "제목", "시작");
        for (int round = 0; round < 5; round++) {
            long version = (Long) documentRow(doc).get("version");
            int before = count("content_revision WHERE content_document_id = " + doc);
            int writers = 4;
            CyclicBarrier start = new CyclicBarrier(writers);
            List<Future<SavedRevision>> futures = new ArrayList<>();
            for (int i = 0; i < writers; i++) {
                String body = "round " + round + " writer " + i;
                futures.add(pool.submit(() -> {
                    start.await(WAIT_SECONDS, TimeUnit.SECONDS);
                    return save(doc, version, "제목", body);
                }));
            }
            List<SavedRevision> won = new ArrayList<>();
            int conflicts = 0;
            for (Future<SavedRevision> future : futures) {
                Object outcome = outcome(future);
                if (outcome instanceof SavedRevision saved) won.add(saved);
                else if (outcome == ErrorCode.VERSION_CONFLICT) conflicts++;
                else throw new AssertionError("unexpected outcome " + outcome);
            }
            assertThat(won).as("round " + round).hasSize(1);
            assertThat(conflicts).isEqualTo(writers - 1);
            assertThat(count("content_revision WHERE content_document_id = " + doc)).isEqualTo(before + 1);
            assertThat(documentRow(doc)).containsEntry("current_revision_id", id(won.getFirst()))
                    .containsEntry("version", version + 1);
        }
        List<Integer> numbers = jdbc.queryForList("SELECT revision_no FROM content_revision WHERE content_document_id = ? "
                + "ORDER BY revision_no", Integer.class, doc);
        assertThat(numbers).containsExactly(1, 2, 3, 4, 5, 6);
    }

    /**
     * A writer that waits for the document lock decides on the committed state: with the old version it gets 409,
     * with the new one it numbers after the version committed while it waited (its snapshot starts after the lock).
     */
    @Test void waitingWriterSeesTheCommittedVersionAndTheCommittedNumbers() throws Exception {
        long doc = document(work(product("svc-p-0008"), "svc-w-00000008"));
        save(doc, 0, "제목", "v1");

        Gate gate = new Gate();
        Future<SavedRevision> holder = paused(gate, () -> save(doc, 1, "제목", "v2 (holder)"));
        gate.awaitReached();
        Future<SavedRevision> stale = pool.submit(() -> save(doc, 1, "제목", "stale"));
        Future<SavedRevision> fresh = pool.submit(() -> save(doc, 2, "제목", "v3 (waited)"));
        awaitWaiting("from content_document", "for update", 2);
        assertThat(stale.isDone()).isFalse();
        gate.release();

        assertThat(holder.get(WAIT_SECONDS, TimeUnit.SECONDS).created()).isTrue();
        assertThat(outcome(stale)).isEqualTo(ErrorCode.VERSION_CONFLICT);
        SavedRevision waited = fresh.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(waited.result().revision().revisionNo()).as("MAX read after the lock includes v2").isEqualTo(3);
        assertThat(documentRow(doc)).containsEntry("version", 3L).containsEntry("current_revision_id", id(waited));
    }

    /**
     * Why the W1 lookup runs in its own transaction: inside one transaction an entity read before the lock is not
     * refreshed by the lock query, and the REPEATABLE READ snapshot of the earlier plain read hides a version
     * committed meanwhile. The stale state fails on the UNIQUE number or on the optimistic version, never silently.
     */
    @Test void singleTransactionWithAPlainReadBeforeTheLockSeesStaleState() throws Exception {
        long doc = document(work(product("svc-p-0009"), "svc-w-00000009"));
        CountDownLatch readDone = new CountDownLatch(1);
        CountDownLatch committed = new CountDownLatch(1);
        Future<?> other = pool.submit(() -> {
            await(readDone);
            save(doc, 0, "제목", "committed meanwhile");
            committed.countDown();
            return null;
        });

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            ContentDocument plain = documents.findProductDescriptionById(PROFILE, doc).orElseThrow();
            readDone.countDown();
            await(committed);
            ContentDocument locked = documents.findProductDescriptionByIdForUpdate(PROFILE, doc).orElseThrow();
            assertThat(locked).as("same managed instance, not re-hydrated").isSameAs(plain);
            assertThat(locked.getVersion()).as("stale entity version").isZero();
            assertThat(jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ? FOR SHARE",
                    Long.class, doc)).as("committed version").isEqualTo(1L);
            assertThat(revisions.findMaxRevisionNo(doc)).as("snapshot of the first plain read").isZero();
            assertThat(jdbc.queryForObject("SELECT MAX(revision_no) FROM content_revision WHERE content_document_id = ? "
                    + "FOR SHARE", Integer.class, doc)).isOne();
            ContentRevision next = revisions.saveAndFlush(ContentRevision.manualEdit(locked, 2, "제목", "stale", T0));
            locked.moveCurrent(next, T0);
            documents.flush();
        })).as("UPDATE ... WHERE version = 0 matches no row").isInstanceOf(OptimisticLockingFailureException.class);
        other.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(count("content_revision WHERE content_document_id = " + doc)).as("rolled back").isOne();
        assertThat(documentRow(doc)).containsEntry("version", 1L);

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            ContentDocument plain = documents.findProductDescriptionById(PROFILE, doc).orElseThrow();
            assertThat(plain.getVersion()).isEqualTo(1L);
            revisions.saveAndFlush(ContentRevision.manualEdit(plain, 1, "제목", "same number", T0));
        })).as("UNIQUE number is the last defence").isInstanceOf(DataIntegrityViolationException.class)
                .rootCause().hasMessageContaining("uq_content_revision_document_no");
    }

    // ---- 12.3 concurrent confirmations ------------------------------------------------------------------

    @Test void concurrentConfirmationsConfirmOnceAndRepeatForTheOthers() throws Exception {
        for (int round = 0; round < 5; round++) {
            long doc = document(work(product("svc-p-01" + round), "svc-w-000000" + (10 + round)));
            long v1 = id(save(doc, 0, "제목", "본문"));
            int callers = 4;
            CyclicBarrier start = new CyclicBarrier(callers);
            List<Future<Confirmation>> futures = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                futures.add(pool.submit(() -> {
                    start.await(WAIT_SECONDS, TimeUnit.SECONDS);
                    return service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1));
                }));
            }
            List<Confirmation> results = new ArrayList<>();
            for (Future<Confirmation> future : futures) results.add(future.get(WAIT_SECONDS, TimeUnit.SECONDS));
            assertThat(results).filteredOn(Confirmation::confirmedNow).as("round " + round).hasSize(1);
            Set<String> confirmedAt = new HashSet<>();
            results.forEach(r -> confirmedAt.add(r.document().confirmedRevision().confirmedAt()));
            assertThat(confirmedAt).as("every answer shows the one first confirmation time").hasSize(1);
            assertThat(documentRow(doc)).containsEntry("version", 2L).containsEntry("confirmed_revision_id", v1);
            assertThat(count("content_revision WHERE content_document_id = " + doc)).isOne();
        }
    }

    // ---- 12.4 edit vs confirmation ----------------------------------------------------------------------

    @Test void confirmationFirstThenTheWaitingEditGetsAVersionConflict() throws Exception {
        long doc = document(work(product("svc-p-0020"), "svc-w-00000020"));
        long v1 = id(save(doc, 0, "제목", "본문"));
        Gate gate = new Gate();
        Future<Confirmation> confirm = paused(gate, () -> service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1)));
        gate.awaitReached();
        Future<SavedRevision> edit = pool.submit(() -> save(doc, 1, "제목", "확정 중 고친 본문"));
        awaitWaiting("from content_document", "for update", 1);
        gate.release();

        assertThat(confirm.get(WAIT_SECONDS, TimeUnit.SECONDS).confirmedNow()).isTrue();
        assertThat(outcome(edit)).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(count("content_revision WHERE content_document_id = " + doc)).isOne();
        assertThat(documentRow(doc)).containsEntry("version", 2L).containsEntry("confirmed_revision_id", v1);
        assertThat(save(doc, 2, "제목", "다시 고친 본문").created()).as("retry with the new version").isTrue();
    }

    @Test void editFirstThenTheWaitingConfirmationGetsAConflict() throws Exception {
        long doc = document(work(product("svc-p-0021"), "svc-w-00000021"));
        long v1 = id(save(doc, 0, "제목", "본문"));
        Gate gate = new Gate();
        Future<SavedRevision> edit = paused(gate, () -> save(doc, 1, "제목", "먼저 고친 본문"));
        gate.awaitReached();
        Future<Confirmation> confirm = pool.submit(() -> service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1)));
        awaitWaiting("from content_document", "for update", 1);
        gate.release();

        long v2 = id(edit.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertThat(outcome(confirm)).as("v1 is no longer current and the version moved").isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(revisionRow(v1)).containsEntry("confirmed_at", null);
        assertThat(documentRow(doc)).containsEntry("confirmed_revision_id", null).containsEntry("current_revision_id", v2);
        assertThat(code(() -> service.confirm(1L, doc, new ConfirmRevisionCommand(2, v1))))
                .as("refreshed version, old text").isEqualTo(ErrorCode.CURRENT_REVISION_CHANGED);
        assertThat(service.confirm(1L, doc, new ConfirmRevisionCommand(2, v2)).confirmedNow()).isTrue();
    }

    @Test void editAndConfirmationStartedTogetherLeaveOneConsistentOutcome() throws Exception {
        for (int round = 0; round < 10; round++) {
            long doc = document(work(product("svc-p-03" + round), "svc-w-000000" + (30 + round)));
            long v1 = id(save(doc, 0, "제목", "본문"));
            CyclicBarrier start = new CyclicBarrier(2);
            Future<SavedRevision> edit = pool.submit(() -> {
                start.await(WAIT_SECONDS, TimeUnit.SECONDS);
                return save(doc, 1, "제목", "동시에 고친 본문");
            });
            Future<Confirmation> confirm = pool.submit(() -> {
                start.await(WAIT_SECONDS, TimeUnit.SECONDS);
                return service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1));
            });
            Object edited = outcome(edit);
            Object confirmed = outcome(confirm);
            Map<String, Object> row = documentRow(doc);
            assertThat(row).as("round " + round).containsEntry("version", 2L);
            if (edited instanceof SavedRevision saved) {
                assertThat(confirmed).isEqualTo(ErrorCode.VERSION_CONFLICT);
                assertThat(row).containsEntry("current_revision_id", id(saved)).containsEntry("confirmed_revision_id", null);
                assertThat(revisionRow(v1)).containsEntry("confirmed_at", null);
            } else {
                assertThat(edited).isEqualTo(ErrorCode.VERSION_CONFLICT);
                assertThat(confirmed).isInstanceOf(Confirmation.class);
                assertThat(row).containsEntry("current_revision_id", v1).containsEntry("confirmed_revision_id", v1);
                assertThat(count("content_revision WHERE content_document_id = " + doc)).isOne();
            }
        }
    }

    // ---- 12.5 work product changes (D-WK-04) --------------------------------------------------------------

    @Test void documentWriteFirstMakesTheProductChangeWait() throws Exception {
        long product = product("svc-p-0040");
        long other = product("svc-p-0041");
        long work = work(product, "svc-w-00000040");
        long doc = document(work);
        long v1 = id(save(doc, 0, "제목", "본문"));

        Gate gate = new Gate();
        Future<SavedRevision> edit = paused(gate, () -> save(doc, 1, "제목", "상품 변경 전 고친 본문"));
        gate.awaitReached();
        Future<?> change = pool.submit(() -> changeProduct(work, other));
        awaitWaiting("from work_project", "for update", 1);
        gate.release();
        assertThat(edit.get(WAIT_SECONDS, TimeUnit.SECONDS).created()).isTrue();
        change.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(workProduct(work)).isEqualTo(other);

        ApiException after = apiError(() -> save(doc, 2, "제목", "상품 변경 뒤"));
        assertThat(after.code()).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertThat(after.details()).containsEntry("documentProductId", Long.toString(product))
                .containsEntry("workProductId", Long.toString(other));
        assertThat(service.revisionDetail(1L, doc, v1).revisionNo()).as("reads still allowed").isEqualTo(1);

        gate = new Gate();
        Gate confirmGate = gate;
        long v2 = (Long) documentRow(doc).get("current_revision_id");
        changeProduct(work, product);                                        // restored: writes continue
        Future<Confirmation> confirm = paused(confirmGate, () -> service.confirm(1L, doc, new ConfirmRevisionCommand(2, v2)));
        confirmGate.awaitReached();
        Future<?> clear = pool.submit(() -> changeProduct(work, null));
        awaitWaiting("from work_project", "for update", 1);
        confirmGate.release();
        assertThat(confirm.get(WAIT_SECONDS, TimeUnit.SECONDS).confirmedNow()).isTrue();
        clear.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(workProduct(work)).isNull();
    }

    @Test void productChangeFirstMakesTheDocumentWriteWaitAndThenRefuse() throws Exception {
        long product = product("svc-p-0042");
        long other = product("svc-p-0043");
        long work = work(product, "svc-w-00000042");
        long doc = document(work);
        long v1 = id(save(doc, 0, "제목", "본문"));
        Map<String, Object> before = documentRow(doc);

        Gate gate = new Gate();
        Future<?> change = paused(gate, () -> {
            changeProduct(work, other);
            return null;
        });
        gate.awaitReached();
        Future<SavedRevision> edit = pool.submit(() -> save(doc, 1, "제목", "상품 변경 중"));
        Future<Confirmation> confirm = pool.submit(() -> service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1)));
        awaitWaiting("from work_project", "for share", 2);
        gate.release();
        change.get(WAIT_SECONDS, TimeUnit.SECONDS);

        assertThat(outcome(edit)).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertThat(outcome(confirm)).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertThat(documentRow(doc)).isEqualTo(before);
        assertThat(revisionRow(v1)).containsEntry("confirmed_at", null);

        changeProduct(work, null);
        ApiException cleared = apiError(() -> service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1)));
        assertThat(cleared.code()).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertThat(cleared.details()).containsEntry("workProductId", null).containsKey("workProductId");
        assertThat(code(() -> save(doc, 1, "제목", "해제 뒤"))).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertThat(documentRow(doc)).isEqualTo(before);
    }

    // ---- 12.7 no unnecessary locks ------------------------------------------------------------------------

    @Test void rejectedIdsTakeNoLockAndReadsDoNotWaitForWriters() throws Exception {
        tx.executeWithoutResult(s -> recorder.recordComposed(1L, ResultSource.CHECKPOINT_ABOUT, "정리", "정리", "result-v1", T0));
        long resultDoc = jdbc.queryForObject("SELECT content_document_id FROM content_document WHERE result_source = "
                + "'CHECKPOINT_ABOUT'", Long.class);
        long product = product("svc-p-0050");
        long doc = document(work(product, "svc-w-00000050"));
        save(doc, 0, "제목", "본문");
        long otherWork = work(product, "svc-w-00000051");

        // A result document held by a writer: the W1 write answers 404 without waiting for that row.
        LockAssertions.whileHeld(tx,
                () -> documents.findResultDocumentForUpdate(PROFILE, ResultSource.CHECKPOINT_ABOUT).orElseThrow(),
                () -> {
                    assertThat(code(() -> save(resultDoc, 0, "제목", "본문"))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
                    assertThat(code(() -> service.confirm(1L, resultDoc, new ConfirmRevisionCommand(0, 1L))))
                            .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
                    assertThat(code(() -> service.revisionPage(1L, resultDoc, new RevisionListQuery(0, 20, false))))
                            .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
                });
        // An uncommitted new document: a write to its ID is 404 at once (a lock read would wait on the row).
        CountDownLatch inserted = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicLong insertedId = new java.util.concurrent.atomic.AtomicLong();
        Future<Long> creator = pool.submit(() -> tx.execute(s -> {
            WorkProject w = em.find(WorkProject.class, otherWork);
            long id = documents.saveAndFlush(ContentDocument.forProductDescription(w, em.find(Product.class, product), T0))
                    .getContentDocumentId();
            insertedId.set(id);
            inserted.countDown();
            await(finish);
            return id;
        }));
        await(inserted);
        long uncommitted = insertedId.get();
        Future<?> rejected = pool.submit(() -> code(() -> save(uncommitted, 0, "제목", "본문")));
        assertThat(rejected.get(5, TimeUnit.SECONDS)).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        Future<?> missing = pool.submit(() -> code(() -> service.confirm(1L, uncommitted + 1000, new ConfirmRevisionCommand(0, 1L))));
        assertThat(missing.get(5, TimeUnit.SECONDS)).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        finish.countDown();
        assertThat(creator.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(uncommitted);

        // Reads do not wait for a held document write lock.
        long v1 = (Long) documentRow(doc).get("current_revision_id");
        LockAssertions.assertDoesNotBlock(tx, jdbc,
                () -> documents.findProductDescriptionByIdForUpdate(PROFILE, doc).orElseThrow(),
                () -> {
                    assertThat(service.revisionPage(1L, doc, new RevisionListQuery(0, 20, false)).totalElements()).isEqualTo("1");
                    assertThat(service.revisionDetail(1L, doc, v1).revisionNo()).isEqualTo(1);
                });
    }

    @Test void readsSendNoLockingStatements(CapturedOutput output) {
        long doc = document(work(product("svc-p-0052"), "svc-w-00000052"));
        long v1 = id(save(doc, 0, "제목", "본문"));
        int start = output.getOut().length();
        service.revisionPage(1L, doc, new RevisionListQuery(0, 1, false));
        service.revisionPage(1L, doc, new RevisionListQuery(3, 1, true));
        service.revisionDetail(1L, doc, v1);
        assertThat(statements(output, start)).isNotEmpty()
                .allSatisfy(s -> assertThat(s).startsWith("select ").doesNotContain(" for "));
    }

    @Test void writesOfDifferentDocumentsDoNotWaitForEachOther() throws Exception {
        long product = product("svc-p-0053");
        long docA = document(work(product, "svc-w-00000053"));
        long docB = document(work(product, "svc-w-00000054"));
        Gate gate = new Gate();
        Future<SavedRevision> a = paused(gate, () -> save(docA, 0, "제목", "A"));
        gate.awaitReached();
        try {
            assertThat(pool.submit(() -> save(docB, 0, "제목", "B")).get(5, TimeUnit.SECONDS).created())
                    .as("same product, other work draft: no shared lock contention").isTrue();
            long vb = (Long) documentRow(docB).get("current_revision_id");
            assertThat(pool.submit(() -> service.confirm(1L, docB, new ConfirmRevisionCommand(1, vb)))
                    .get(5, TimeUnit.SECONDS).confirmedNow()).isTrue();
        } finally {
            gate.release();
        }
        assertThat(a.get(WAIT_SECONDS, TimeUnit.SECONDS).created()).isTrue();
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private SavedRevision save(long doc, long version, String title, String body) {
        return service.saveRevision(1L, doc, new RevisionCreateCommand(version, title, body));
    }

    private static long id(SavedRevision saved) {
        return Long.parseLong(saved.result().revision().contentRevisionId());
    }

    private void changeProduct(long work, Long productId) {
        long version = jdbc.queryForObject("SELECT version FROM work_project WHERE work_project_id = ?", Long.class, work);
        workService.update(1L, work, new WorkPatchCommand(version, PatchValue.absent(), PatchValue.supplied(productId),
                PatchValue.absent(), PatchValue.absent(), PatchValue.absent()));
    }

    private Long workProduct(long work) {
        return jdbc.queryForObject("SELECT product_id FROM work_project WHERE work_project_id = ?", Long.class, work);
    }

    private long workOf(long doc) {
        return jdbc.queryForObject("SELECT work_project_id FROM content_document WHERE content_document_id = ?",
                Long.class, doc);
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

    /**
     * Waits (bounded) until {@code count} other connections of this account are running a statement containing
     * both fragments, i.e. are blocked on a lock while the gate holds it.
     */
    private void awaitWaiting(String table, String lockClause, int count) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID <> "
                    + "CONNECTION_ID() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ? AND LOWER(INFO) LIKE ?",
                    Integer.class, "%" + table + "%", "%" + lockClause + "%");
            if (waiting != null && waiting >= count) return;
            TimeUnit.MILLISECONDS.sleep(20);
        }
        throw new AssertionError("no " + count + " statement(s) waiting on " + table + " " + lockClause);
    }

    private static Object outcome(Future<?> future) throws InterruptedException, TimeoutException {
        try {
            return future.get(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof ApiException api) return api.code();
            throw new AssertionError("unexpected failure", e.getCause());
        }
    }

    private static ErrorCode code(Runnable call) {
        return apiError(call).code();
    }

    private static ApiException apiError(Runnable call) {
        try {
            call.run();
        } catch (ApiException e) {
            return e;
        }
        throw new AssertionError("expected an ApiException");
    }

    private long product(String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 120000, ?, ?, ?, ?)",
                key, "a".repeat(64), STAMP, STAMP);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private long work(long productId, String key) {
        Long id = tx.execute(status -> {
            WorkProject work = new WorkProject(em.find(CreatorProfile.class, PROFILE), WorkProject.WorkType.DETAIL_PAGE,
                    em.getReference(Product.class, productId), "유기 그릇 상세페이지", key, "b".repeat(64), T0);
            em.persist(work);
            em.flush();
            return work.getWorkProjectId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private long document(long workId) {
        Long id = tx.execute(status -> {
            WorkProject work = em.find(WorkProject.class, workId);
            return documents.saveAndFlush(ContentDocument.forProductDescription(work,
                    em.find(Product.class, work.getProductId()), T0)).getContentDocumentId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private Map<String, Object> revisionRow(long id) {
        return jdbc.queryForMap("SELECT revision_no, title, body, source_type, ai_job_id, confirmed_at, "
                + "CASE WHEN confirmed_at IS NULL THEN NULL ELSE CONCAT(DATE_FORMAT(confirmed_at, '%Y-%m-%dT%H:%i:%s.%f'), 'Z') "
                + "END AS confirmed_iso, created_at FROM content_revision WHERE content_revision_id = ?", id);
    }

    private Map<String, Object> documentRow(long id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, updated_at "
                + "FROM content_document WHERE content_document_id = ?", id);
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    private static int indexOf(List<String> statements, java.util.function.Predicate<String> match) {
        for (int i = 0; i < statements.size(); i++) if (match.test(statements.get(i))) return i;
        return -1;
    }

    private static List<String> statements(CapturedOutput output, int start) {
        List<String> statements = new ArrayList<>();
        for (String line : output.getOut().substring(start).split("\\R")) {
            int at = line.indexOf("org.hibernate.SQL");
            if (at < 0) continue;
            int colon = line.indexOf(" : ", at);
            if (colon >= 0) statements.add(line.substring(colon + 3).trim().toLowerCase(Locale.ROOT));
        }
        return statements;
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) throw new IllegalStateException("timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // ---- gated clock --------------------------------------------------------------------------------------

    /** Where an armed thread stops: {@link #awaitReached} returns once it stopped, {@link #release} lets it go on. */
    static final class Gate {
        private final CountDownLatch reached = new CountDownLatch(1);
        private final CountDownLatch released = new CountDownLatch(1);

        void awaitReached() throws InterruptedException {
            if (!reached.await(WAIT_SECONDS, TimeUnit.SECONDS)) throw new AssertionError("gate not reached");
        }

        void release() {
            released.countDown();
        }

        private void pass() {
            reached.countDown();
            await(released);
        }
    }

    /** The UTC system clock; a thread armed with a gate stops once inside {@code instant()}. Test-only bean. */
    static final class GatedClock extends Clock {
        private final Clock base = Clock.systemUTC();
        private final ThreadLocal<Gate> armed = new ThreadLocal<>();

        void arm(Gate gate) { armed.set(gate); }
        void disarm() { armed.remove(); }

        @Override public Instant instant() {
            Gate gate = armed.get();
            if (gate != null) {
                armed.remove();
                gate.pass();
            }
            return base.instant();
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
