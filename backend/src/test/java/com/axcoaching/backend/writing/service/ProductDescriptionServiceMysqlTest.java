package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import com.axcoaching.backend.writing.dto.ResultListQuery;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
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
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W1-1-4 {@link ProductDescriptionService} against the isolated {@code ax_coaching_isolated_test} schema only
 * (API B13.4, B13.8, B13.9): committed results and re-reads, rejected preparations storing nothing, the
 * concurrent-preparation path through the UNIQUE key, lock interplay with work draft and product writers and
 * with {@link ResultRecorder}, the SQL the reads send, and the A-part result queries. Competing transactions
 * run on separate threads; waits are bounded ({@code Future.get} timeouts, {@link LockAssertions}' 1 s lock
 * wait), never plain sleeps. "No deadlock observed" below means none occurred in these runs, not a proof.
 */
@SpringBootTest(properties = "logging.level.org.hibernate.SQL=DEBUG")
@Tag("mysql")
@ExtendWith(OutputCaptureExtension.class)
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionServiceMysqlTest {
    private static final Instant T0 = Instant.parse("2026-11-26T03:00:00.123456Z");
    private static final String STAMP = "2026-11-26 00:00:00.000000";

    @Autowired ProductDescriptionService service;
    @Autowired ResultRecorder recorder;
    @Autowired ResultQueryService results;
    @Autowired ContentDocumentRepository documents;
    @Autowired WorkProjectRepository works;
    @Autowired ProductRepository products;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ---- EP-WR-12 / 13 / 03 committed state ---------------------------------------------------------------

    @Test void firstPreparationCreatesRepeatsReturnItAndEveryReadMatchesTheCommittedRow() {
        long product = product("svc-doc-product-0001", "놋쇠", "120000");
        long work = readyWork(product, "svc-doc-work-00000001");
        Map<String, Object> workBefore = workRow(work);

        var first = service.prepare(1L, work);
        assertThat(first.created()).isTrue();
        var document = first.document().document();
        assertThat(document.state()).isEqualTo("EMPTY");
        assertThat(document.version()).isEqualTo("0");
        assertThat(document.workProjectId()).isEqualTo(Long.toString(work));
        assertThat(document.productId()).isEqualTo(Long.toString(product));
        assertThat(first.document().currentRevision()).isNull();
        long documentId = Long.parseLong(document.contentDocumentId());
        assertThat(jdbc.queryForMap("SELECT work_project_id, product_id, document_type, result_source, version, "
                + "current_revision_id, confirmed_revision_id FROM content_document WHERE content_document_id = ?", documentId))
                .containsEntry("work_project_id", work).containsEntry("product_id", product)
                .containsEntry("document_type", "PRODUCT_DESCRIPTION").containsEntry("result_source", null)
                .containsEntry("version", 0L).containsEntry("current_revision_id", null);

        var again = service.prepare(1L, work);
        assertThat(again.created()).isFalse();
        assertThat(again.document()).isEqualTo(first.document());
        assertThat(service.workDocument(1L, work).document()).as("EP-WR-13 re-read").isEqualTo(first.document());
        assertThat(service.document(1L, documentId)).as("EP-WR-03 re-read").isEqualTo(first.document());
        assertThat(count("content_document")).isOne();
        assertThat(workRow(work)).as("work draft row, version and inputs untouched").isEqualTo(workBefore);
    }

    @Test void rejectedPreparationsStoreNothingAndUnknownIdsAre404() {
        long product = product("svc-doc-product-0002", "놋쇠", "1000");
        long print = work("PRINT", product, "작업", "이야기", "구성", 3, "svc-doc-work-00000002");
        long noMaterial = readyWork(product("svc-doc-product-0003", null, "1000"), "svc-doc-work-00000003");
        long step2 = work("DETAIL_PAGE", product, "작업", "이야기", null, 2, "svc-doc-work-00000004");
        long noProduct = work("DETAIL_PAGE", null, "작업", "이야기", "구성", 3, "svc-doc-work-00000005");

        assertThat(apiError(() -> service.prepare(1L, print)).fieldErrors()).extracting(ApiError.FieldError::field)
                .containsExactly("workType");
        assertThat(apiError(() -> service.prepare(1L, noMaterial)).code()).isEqualTo(ErrorCode.PRODUCT_NOT_READY);
        assertThat(apiError(() -> service.prepare(1L, noProduct)).code()).isEqualTo(ErrorCode.PRODUCT_NOT_READY);
        ApiException incomplete = apiError(() -> service.prepare(1L, step2));
        assertThat(incomplete.code()).isEqualTo(ErrorCode.WORK_STEP_INCOMPLETE);
        assertThat(incomplete.fieldErrors()).extracting(ApiError.FieldError::field).containsExactly("step", "concept");
        assertThat(apiError(() -> service.prepare(1L, print + 1000)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(apiError(() -> service.workDocument(1L, print + 1000)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(apiError(() -> service.document(1L, 999_999_999L)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        assertThat(count("content_document")).as("no partial rows").isZero();
        assertThat(service.workDocument(1L, step2).document()).as("work without a document: null, not created").isNull();
        assertThat(count("content_document")).isZero();
        assertThat(jdbc.queryForList("SELECT version FROM work_project", Long.class)).containsOnly(0L);
    }

    @Test void twoWorkDraftsOfTheSameProductGetTheirOwnDocuments() {
        long product = product("svc-doc-product-0004", "놋쇠", "1000");
        long a = readyWork(product, "svc-doc-work-00000006");
        long b = readyWork(product, "svc-doc-work-00000007");

        String docA = service.prepare(1L, a).document().document().contentDocumentId();
        String docB = service.prepare(1L, b).document().document().contentDocumentId();

        assertThat(docA).isNotEqualTo(docB);
        assertThat(service.workDocument(1L, a).document().document().contentDocumentId()).isEqualTo(docA);
        assertThat(service.workDocument(1L, b).document().document().contentDocumentId()).isEqualTo(docB);
        assertThat(service.prepare(1L, a).document().document().contentDocumentId()).isEqualTo(docA);
    }

    /** WU-02 default: reads stay allowed and report the mismatch; EP-WR-12 refuses until the product is back. */
    @Test void changedWorkProductBlocksPreparationButNotReadsAndRevertingRestoresIt() {
        long product = product("svc-doc-product-0005", "놋쇠", "1000");
        long other = product("svc-doc-product-0006", "은", "2000");
        long work = readyWork(product, "svc-doc-work-00000008");
        long documentId = Long.parseLong(service.prepare(1L, work).document().document().contentDocumentId());

        jdbc.update("UPDATE work_project SET product_id = ?, version = version + 1 WHERE work_project_id = ?", other, work);
        ApiException changed = apiError(() -> service.prepare(1L, work));
        assertThat(changed.code()).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertThat(changed.details()).containsEntry("documentProductId", Long.toString(product))
                .containsEntry("workProductId", Long.toString(other));
        assertThat(service.workDocument(1L, work).document().document().productMatchesWork()).isFalse();
        assertThat(service.document(1L, documentId).document().productId()).as("document keeps its product")
                .isEqualTo(Long.toString(product));

        jdbc.update("UPDATE work_project SET product_id = NULL WHERE work_project_id = ?", work);
        assertThat(apiError(() -> service.prepare(1L, work)).details()).containsEntry("workProductId", null);

        jdbc.update("UPDATE work_project SET product_id = ? WHERE work_project_id = ?", product, work);
        var restored = service.prepare(1L, work);
        assertThat(restored.created()).isFalse();
        assertThat(restored.document().document().productMatchesWork()).isTrue();
        assertThat(count("content_document")).isOne();
    }

    @Test void resultDocumentsAndTextsWithoutAWorkDraftAre404() {
        tx.executeWithoutResult(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "본문", "result-v1", T0));
        long resultDocument = id("SELECT content_document_id FROM content_document WHERE result_source = 'BRAND_DOCUMENT'");
        long product = product("svc-doc-product-0007", "놋쇠", "1000");
        jdbc.update("INSERT INTO content_document (creator_profile_id, product_id, document_type, created_at, updated_at) "
                + "VALUES (1, ?, 'PRODUCT_DESCRIPTION', ?, ?)", product, STAMP, STAMP);
        long withoutWork = id("SELECT content_document_id FROM content_document WHERE work_project_id IS NULL AND product_id IS NOT NULL");

        assertThat(apiError(() -> service.document(1L, resultDocument)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(apiError(() -> service.document(1L, withoutWork)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    /** Versions are inserted with SQL: W1-1 has no version writes (W1-2). The pointers decide, not MAX(revision_no). */
    @Test void detailFollowsThePointersInOneSnapshot() {
        long product = product("svc-doc-product-0008", "놋쇠", "1000");
        long work = readyWork(product, "svc-doc-work-00000009");
        long documentId = Long.parseLong(service.prepare(1L, work).document().document().contentDocumentId());
        long v1 = revision(documentId, 1, "2026-11-26 05:00:00.000000");
        long v2 = revision(documentId, 2, null);
        long v3 = revision(documentId, 3, null);
        jdbc.update("UPDATE content_document SET current_revision_id = ?, confirmed_revision_id = ?, version = 2 "
                + "WHERE content_document_id = ?", v2, v1, documentId);

        DocumentDetailResponse detail = service.document(1L, documentId);
        assertThat(detail.document().state()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(detail.currentRevision().contentRevisionId()).as("not the highest number v3").isEqualTo(Long.toString(v2));
        assertThat(detail.confirmedRevision().contentRevisionId()).isEqualTo(Long.toString(v1));
        assertThat(detail.confirmedRevision().confirmedAt()).isEqualTo("2026-11-26T05:00:00.000000Z");
        assertThat(service.prepare(1L, work).document()).as("EP-WR-12 for an existing document answers the same detail")
                .isEqualTo(detail);

        jdbc.update("UPDATE content_document SET confirmed_revision_id = ?, current_revision_id = ? WHERE content_document_id = ?",
                v1, v1, documentId);
        DocumentDetailResponse confirmed = service.workDocument(1L, work).document();
        assertThat(confirmed.document().state()).isEqualTo("CONFIRMED");
        assertThat(confirmed.currentRevision()).isEqualTo(confirmed.confirmedRevision());
        assertThat(v3).isGreaterThan(v2);
    }

    // ---- concurrent preparation of one work draft ------------------------------------------------------

    /**
     * Deterministic UNIQUE path: another transaction holds the uncommitted document INSERT of the same work
     * draft. The service's INSERT waits on that key; after the commit it fails with the V8 UNIQUE, rolls back
     * and re-reads in a new transaction (new snapshot): the committed document, created=false.
     */
    @Test void preparationWaitingOnACommittedConcurrentInsertReturnsThatDocument() throws Exception {
        long product = product("svc-doc-product-0009", "놋쇠", "1000");
        long work = readyWork(product, "svc-doc-work-00000010");
        long[] holderDocument = new long[1];
        var pool = Executors.newSingleThreadExecutor();
        try {
            Future<ProductDescriptionService.PreparedDocument>[] prepared = new Future[1];
            LockAssertions.whileHeld(tx, () -> holderDocument[0] = insertSequence(work, product), () -> {
                prepared[0] = pool.submit(() -> service.prepare(1L, work));
                assertThatThrownBy(() -> prepared[0].get(1, TimeUnit.SECONDS)).as("waits on the uncommitted UNIQUE key")
                        .isInstanceOf(TimeoutException.class);
            });
            var result = prepared[0].get(15, TimeUnit.SECONDS);
            assertThat(result.created()).isFalse();
            assertThat(result.document().document().contentDocumentId()).isEqualTo(Long.toString(holderDocument[0]));
            assertThat(count("content_document WHERE work_project_id = " + work)).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    /** The same wait, but the holder rolls back: the waiting INSERT then succeeds and is the creation. */
    @Test void preparationWaitingOnARolledBackConcurrentInsertCreatesTheDocument() throws Exception {
        long product = product("svc-doc-product-0010", "놋쇠", "1000");
        long work = readyWork(product, "svc-doc-work-00000011");
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> holder = pool.submit(() -> tx.executeWithoutResult(status -> {
                insertSequence(work, product);
                locked.countDown();
                await(release);
                status.setRollbackOnly();
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<ProductDescriptionService.PreparedDocument> prepared = pool.submit(() -> service.prepare(1L, work));
            assertThatThrownBy(() -> prepared.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
            assertThat(prepared.get(15, TimeUnit.SECONDS).created()).isTrue();
            assertThat(count("content_document WHERE work_project_id = " + work)).isOne();
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    /** Unsynchronized races, repeated: always one row and exactly one created=true per work draft. */
    @Test void racingPreparationsOfOneWorkDraftMakeOneDocumentEveryTime() throws Exception {
        long product = product("svc-doc-product-0011", "놋쇠", "1000");
        for (int round = 0; round < 10; round++) {
            long work = readyWork(product, String.format("svc-doc-race-%08d", round));
            List<ProductDescriptionService.PreparedDocument> outcomes = race(4, () -> service.prepare(1L, work));
            assertThat(outcomes).as("round " + round).filteredOn(ProductDescriptionService.PreparedDocument::created).hasSize(1);
            assertThat(outcomes).extracting(o -> o.document().document().contentDocumentId()).containsOnly(
                    outcomes.get(0).document().document().contentDocumentId());
            assertThat(count("content_document WHERE work_project_id = " + work)).isOne();
        }
    }

    @Test void preparationsOfDifferentWorkDraftsDoNotWaitForEachOther() throws Exception {
        long product = product("svc-doc-product-0012", "놋쇠", "1000");
        long a = readyWork(product, "svc-doc-work-00000012");
        long b = readyWork(product, "svc-doc-work-00000013");
        var pool = Executors.newSingleThreadExecutor();
        try {
            LockAssertions.whileHeld(tx, () -> insertSequence(a, product), () -> {
                Future<ProductDescriptionService.PreparedDocument> other = pool.submit(() -> service.prepare(1L, b));
                try {
                    assertThat(other.get(5, TimeUnit.SECONDS).created()).isTrue();
                } catch (Exception e) {
                    throw new AssertionError("work draft B waited for A's uncommitted document", e);
                }
            });
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("content_document")).isEqualTo(2);
    }

    // ---- interplay with work draft and product writers -----------------------------------------------------

    /** A D-WK-04 writer holds the work row: preparation waits and then checks the committed state. */
    @Test void preparationWaitsForAWorkDraftWriterAndSeesItsCommit() throws Exception {
        long product = product("svc-doc-product-0013", "놋쇠", "1000");
        long work = readyWork(product, "svc-doc-work-00000014");
        var outcome = whileHeldThenRun(() -> {
            works.findByIdAndCreatorProfileIdForUpdate(work, 1L).orElseThrow();
            jdbc.update("UPDATE work_project SET concept = NULL, version = version + 1 WHERE work_project_id = ?", work);
        }, () -> service.prepare(1L, work));
        assertThat(outcome).isInstanceOf(ApiException.class);
        assertThat(((ApiException) outcome).fieldErrors()).extracting(ApiError.FieldError::field).containsExactly("concept");
        assertThat(count("content_document")).isZero();
    }

    /** A product writer holds the product row: preparation waits after the work lock and sees the commit. */
    @Test void preparationWaitsForAProductWriterAndSeesItsCommit() throws Exception {
        long product = product("svc-doc-product-0014", "놋쇠", "1000");
        long work = readyWork(product, "svc-doc-work-00000015");
        var outcome = whileHeldThenRun(() -> {
            products.findByIdAndCreatorProfileIdForUpdate(product, 1L).orElseThrow();
            jdbc.update("UPDATE product SET price = 0 WHERE product_id = ?", product);
        }, () -> service.prepare(1L, work));
        assertThat(outcome).isInstanceOf(ApiException.class);
        assertThat(((ApiException) outcome).code()).isEqualTo(ErrorCode.PRODUCT_NOT_READY);
        assertThat(count("content_document")).isZero();
    }

    /**
     * Lock order work_project → product: while the preparation holds the work share lock and waits for the
     * product (held by a product writer), a D-WK-04 {@code FOR UPDATE} of the work waits for the preparation.
     * When the product writer commits, the preparation finishes and the work writer can proceed.
     */
    @Test void workWriterWaitsForAPreparationThatHoldsTheWorkShareLock() throws Exception {
        long product = product("svc-doc-product-0015", "놋쇠", "1000");
        long work = readyWork(product, "svc-doc-work-00000016");
        var pool = Executors.newSingleThreadExecutor();
        try {
            Future<ProductDescriptionService.PreparedDocument>[] prepared = new Future[1];
            LockAssertions.whileHeld(tx, () -> products.findByIdAndCreatorProfileIdForUpdate(product, 1L).orElseThrow(), () -> {
                prepared[0] = pool.submit(() -> service.prepare(1L, work));
                // bounded poll for "the preparation holds the work share lock" (no sleep): a work writer times out
                boolean blocked = false;
                for (int attempt = 0; attempt < 20 && !blocked; attempt++) {
                    try {
                        LockAssertions.withShortLockWait(tx, jdbc,
                                () -> works.findByIdAndCreatorProfileIdForUpdate(work, 1L).orElseThrow());
                    } catch (PessimisticLockingFailureException expected) {
                        blocked = true;
                    }
                }
                assertThat(blocked).as("D-WK-04 waits for the preparation's work share lock").isTrue();
                assertThat(prepared[0].isDone()).as("the preparation waits for the product writer").isFalse();
            });
            assertThat(prepared[0].get(15, TimeUnit.SECONDS).created()).isTrue();
        } finally {
            pool.shutdownNow();
        }
        tx.executeWithoutResult(status -> works.findByIdAndCreatorProfileIdForUpdate(work, 1L).orElseThrow());
    }

    // ---- interplay with onboarding result records ------------------------------------------------------------

    /**
     * ResultRecorder's first record of a source (FOR UPDATE on the empty (creator_profile_id, result_source)
     * key, then INSERT of the result document and version) held open while EP-WR-12 inserts into the same
     * UNIQUE index with result_source NULL, and the reverse. Both must finish once the holder commits, with no
     * deadlock or lock timeout. Repeated; whether the preparation had to wait is not asserted (gap locks
     * depend on the index layout).
     */
    @Test void resultRecordingAndPreparationFinishInEitherOrderWithoutDeadlock() throws Exception {
        long product = product("svc-doc-product-0016", "놋쇠", "1000");
        ResultSource[] sources = {ResultSource.BRAND_DOCUMENT, ResultSource.DESIGN_SYSTEM, ResultSource.CHECKPOINT_ABOUT,
                ResultSource.CHECKPOINT_START, ResultSource.CHECKPOINT_BRAND};
        for (int round = 0; round < sources.length; round++) {
            ResultSource source = sources[round];
            long first = readyWork(product, String.format("svc-doc-rr-a-%08d", round));
            long second = readyWork(product, String.format("svc-doc-rr-b-%08d", round));

            HeldOutcome preparation = heldOutcome(
                    () -> recorder.recordComposed(1L, source, "결과", "본문 " + source, "result-v1", T0),
                    () -> service.prepare(1L, first));
            assertThat(preparation.failure()).as("round " + round + ": preparation after a held result record").isNull();

            HeldOutcome record = heldOutcome(() -> insertSequence(second, product),
                    () -> tx.execute(status -> recorder.recordComposed(1L, source, "결과", "다른 본문 " + source, "result-v1", T0)));
            assertThat(record.failure()).as("round " + round + ": result record after a held preparation").isNull();
            System.out.println("W1-RR-OBSERVATION round=" + round + " source=" + source
                    + " preparationWaitedForRecord=" + preparation.waited() + " recordWaitedForPreparation=" + record.waited());
        }
        assertThat(count("content_document WHERE work_project_id IS NOT NULL")).isEqualTo(2 * sources.length);
        assertThat(count("content_revision")).as("two versions per source").isEqualTo(2 * sources.length);
    }

    @Test void racingResultRecordsAndPreparationsHaveNoDeadlock() throws Exception {
        long product = product("svc-doc-product-0017", "놋쇠", "1000");
        for (int round = 0; round < 10; round++) {
            IsolatedRows.deleteResults(jdbc);
            long work = readyWork(product, String.format("svc-doc-rr-race-%05d", round));
            String body = "본문 " + round;
            List<Object> outcomes = race(2, List.of(
                    () -> service.prepare(1L, work),
                    () -> tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "결과", body, "result-v1", T0))));
            assertThat(outcomes).as("round " + round).hasSize(2);
            assertThat(count("content_document WHERE work_project_id = " + work)).isOne();
            assertThat(count("content_document WHERE result_source = 'BRAND_DOCUMENT'")).isOne();
        }
    }

    // ---- SQL and locks of the reads --------------------------------------------------------------------------

    @Test void readsSendNoLockingSqlAndPreparationOnlySharedLocks(CapturedOutput output) {
        long product = product("svc-doc-product-0018", "놋쇠", "1000");
        long work = readyWork(product, "svc-doc-work-00000017");
        tx.executeWithoutResult(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "본문", "result-v1", T0));
        long resultDocument = id("SELECT content_document_id FROM content_document WHERE result_source = 'BRAND_DOCUMENT'");

        List<String> prepare = sql(output, () -> service.prepare(1L, work));
        long documentId = id("SELECT content_document_id FROM content_document WHERE work_project_id = " + work);
        List<String> reads = new ArrayList<>();
        reads.addAll(sql(output, () -> service.workDocument(1L, work)));
        reads.addAll(sql(output, () -> service.document(1L, documentId)));
        reads.addAll(sql(output, () -> catchThrowable(() -> service.document(1L, resultDocument))));
        reads.addAll(sql(output, () -> catchThrowable(() -> service.document(1L, Long.MAX_VALUE - 1))));

        assertThat(prepare).filteredOn(s -> s.contains(" for share")).hasSize(2);
        // AUTH-2-2: 첫 SQL은 별도 읽기 전용 트랜잭션의 잠금 없는 소유 확인(작업), 쓰기 트랜잭션의 첫 SQL은 작업 FOR SHARE다.
        assertThat(prepare.get(0)).contains("from work_project").doesNotContain(" for share").doesNotContain(" for update");
        assertThat(prepare.get(1)).contains("from work_project").contains(" for share");
        assertThat(prepare).noneMatch(s -> s.contains(" for update"));
        assertThat(prepare).anyMatch(s -> s.startsWith("insert into content_document"));
        assertThat(reads).isNotEmpty().noneMatch(s -> s.contains(" for update") || s.contains(" for share"));
    }

    /** A failed lookup leaves no lock behind, even when called inside a caller's transaction. */
    @Test void failedLookupsLeaveNoRowOrGapLocks() throws Exception {
        tx.executeWithoutResult(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "본문", "result-v1", T0));
        long resultDocument = id("SELECT content_document_id FROM content_document WHERE result_source = 'BRAND_DOCUMENT'");
        long product = product("svc-doc-product-0019", "놋쇠", "1000");
        long work = readyWork(product, "svc-doc-work-00000018");

        LockAssertions.assertDoesNotBlock(tx, jdbc, () -> {
            assertThat(catchThrowable(() -> service.document(1L, resultDocument))).isInstanceOf(ApiException.class);
            assertThat(catchThrowable(() -> service.document(1L, Long.MAX_VALUE - 1))).isInstanceOf(ApiException.class);
            assertThat(service.workDocument(1L, work).document()).isNull();
        }, () -> {
            documents.findResultDocumentForUpdate(1L, ResultSource.BRAND_DOCUMENT).orElseThrow();
            insertSequence(work, product);
        });
    }

    /** The classifier against real MySQL errors: the V8 duplicate is recognized, an FK violation is not. */
    @Test void realMysqlErrorsAreClassifiedPrecisely() {
        long product = product("svc-doc-product-0020", "놋쇠", "1000");
        long work = readyWork(product, "svc-doc-work-00000019");
        service.prepare(1L, work);

        Throwable duplicate = catchThrowable(() -> tx.executeWithoutResult(status -> em.createNativeQuery(
                "INSERT INTO content_document (creator_profile_id, product_id, work_project_id, document_type, created_at, "
                        + "updated_at) VALUES (1, " + product + ", " + work + ", 'PRODUCT_DESCRIPTION', NOW(6), NOW(6))")
                .executeUpdate()));
        Throwable foreignKey = catchThrowable(() -> tx.executeWithoutResult(status -> em.createNativeQuery(
                "INSERT INTO content_document (creator_profile_id, product_id, work_project_id, document_type, created_at, "
                        + "updated_at) VALUES (1, " + product + ", 999999999, 'PRODUCT_DESCRIPTION', NOW(6), NOW(6))")
                .executeUpdate()));

        assertThat(ProductDescriptionService.isWorkDocumentDuplicate(duplicate)).as(String.valueOf(duplicate)).isTrue();
        assertThat(ProductDescriptionService.isWorkDocumentDuplicate(foreignKey)).as(String.valueOf(foreignKey)).isFalse();
        assertThat(count("content_document")).isOne();
    }

    // ---- A part ------------------------------------------------------------------------------------------

    @Test void onboardingResultsAndTheirHistoryAreUnaffected() {
        tx.executeWithoutResult(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "A", "result-v1", T0));
        tx.executeWithoutResult(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "B", "result-v1", T0));
        List<Map<String, Object>> before = jdbc.queryForList("SELECT content_revision_id, revision_no, body, confirmed_at "
                + "FROM content_revision ORDER BY content_revision_id");
        long product = product("svc-doc-product-0021", "놋쇠", "1000");
        service.prepare(1L, readyWork(product, "svc-doc-work-00000020"));
        service.prepare(1L, readyWork(product, "svc-doc-work-00000021"));

        assertThat(results.heads(1L)).extracting(h -> h.resultSource()).containsExactly("BRAND_DOCUMENT");
        assertThat(results.list(1L, new ResultListQuery(0, 100, null, null)).items())
                .extracting(r -> r.resultSource()).containsExactly("BRAND_DOCUMENT", "BRAND_DOCUMENT");
        assertThat(jdbc.queryForList("SELECT content_revision_id, revision_no, body, confirmed_at FROM content_revision "
                + "ORDER BY content_revision_id")).isEqualTo(before);
        var third = tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "A", "result-v1", T0));
        assertThat(third.created()).isTrue();
        assertThat(third.version().version()).isEqualTo(3);
    }

    // ---- helpers --------------------------------------------------------------------------------------

    /** EP-WR-12's repository sequence in the caller's transaction (work share → product share → INSERT). */
    private long insertSequence(long workId, long productId) {
        WorkProject work = works.findByIdAndCreatorProfileIdForShare(workId, 1L).orElseThrow();
        Product product = products.findByIdAndCreatorProfileIdForShare(productId, 1L).orElseThrow();
        return documents.saveAndFlush(ContentDocument.forProductDescription(work, product, T0)).getContentDocumentId();
    }

    /** {@code call}'s failure (null on success) and whether it was still running 1 s after it started. */
    private record HeldOutcome(Throwable failure, boolean waited) {}

    /**
     * Holds {@code hold} in one transaction, starts {@code call} on another thread, gives it a bounded time
     * to finish or wait, commits the holder and returns {@code call}'s failure (null on success). Lock waits
     * longer than the default timeout or deadlocks would surface as the failure.
     */
    private Throwable whileHeldThenRun(Runnable hold, Callable<?> call) throws Exception {
        return heldOutcome(hold, call).failure();
    }

    private HeldOutcome heldOutcome(Runnable hold, Callable<?> call) throws Exception {
        var pool = Executors.newSingleThreadExecutor();
        try {
            Future<?>[] running = new Future[1];
            boolean[] waited = new boolean[1];
            LockAssertions.whileHeld(tx, hold, () -> {
                running[0] = pool.submit(call);
                try {
                    running[0].get(1, TimeUnit.SECONDS);
                } catch (TimeoutException stillWaiting) {
                    waited[0] = true; // released next
                } catch (Exception finished) {
                    // finished (with a failure) without waiting; collected below
                }
            });
            try {
                running[0].get(20, TimeUnit.SECONDS);
                return new HeldOutcome(null, waited[0]);
            } catch (ExecutionException failure) {
                return new HeldOutcome(failure.getCause(), waited[0]);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static <T> List<T> race(int count, Callable<T> call) throws Exception {
        List<Callable<T>> calls = new ArrayList<>();
        for (int i = 0; i < count; i++) calls.add(call);
        return race(count, calls);
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> race(int count, List<? extends Callable<?>> calls) throws Exception {
        var pool = Executors.newFixedThreadPool(count);
        var start = new CountDownLatch(1);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (Callable<?> call : calls) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<T> outcomes = new ArrayList<>();
            for (Future<?> future : futures) outcomes.add((T) future.get(30, TimeUnit.SECONDS));
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Lock test timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** SQL statements Hibernate logged on this thread's output while {@code action} ran, lower case. */
    private static List<String> sql(CapturedOutput output, Runnable action) {
        int before = output.getOut().length();
        action.run();
        List<String> statements = new ArrayList<>();
        for (String line : output.getOut().substring(before).split("\\R")) {
            if (!line.contains("org.hibernate.SQL")) continue;
            int at = line.indexOf(" : ");
            if (at >= 0) statements.add(line.substring(at + 3).trim().toLowerCase(Locale.ROOT));
        }
        return statements;
    }

    private static ApiException apiError(Runnable call) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    private long readyWork(long productId, String key) {
        return work("DETAIL_PAGE", productId, "유기 그릇 상세페이지", "손으로 두드린 결", "사용 장면 중심", 3, key);
    }

    private long work(String type, Long productId, String title, String context, String concept, int step, String key) {
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, context, concept, step, "
                + "creation_idempotency_key, creation_request_hash, created_at, updated_at) "
                + "VALUES (1, ?, ?, ?, ?, ?, ?, ?, REPEAT('b', 64), ?, ?)",
                type, title, productId, context, concept, step, key, STAMP, STAMP);
        return id("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = '" + key + "'");
    }

    private long product(String key, String material, String price) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', ?, ?, ?, REPEAT('a', 64), ?, ?)",
                material, price, key, STAMP, STAMP);
        return id("SELECT product_id FROM product WHERE creation_idempotency_key = '" + key + "'");
    }

    private long revision(long documentId, int no, String confirmedAt) {
        jdbc.update("INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, confirmed_at, "
                + "created_at) VALUES (?, ?, ?, ?, 'MANUAL_EDIT', ?, ?)", documentId, no, "제목 " + no, "본문 " + no,
                confirmedAt, STAMP);
        return id("SELECT content_revision_id FROM content_revision WHERE content_document_id = " + documentId
                + " AND revision_no = " + no);
    }

    private Map<String, Object> workRow(long work) {
        return jdbc.queryForMap("SELECT version, step, title, context, concept, product_id, "
                + "DATE_FORMAT(updated_at, '%Y-%m-%d %H:%i:%s.%f') AS updated FROM work_project WHERE work_project_id = ?", work);
    }

    private long id(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }
}
