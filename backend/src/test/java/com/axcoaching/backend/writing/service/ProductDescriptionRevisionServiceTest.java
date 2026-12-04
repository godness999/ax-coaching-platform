package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.dto.RevisionListQuery;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

/**
 * Mock unit tests of the W1-2 methods of {@link ProductDescriptionService} (API B13.4 EP-WR-06/07/08/10): decision
 * order, error codes and details, which repository calls happen (and which never do, e.g. no lock for a 404),
 * the result flags, commit/rollback. The plain W1 lookup and the locked document are different instances, as in
 * the two real transactions, so every decision is shown to use the locked state. Real locks, snapshots, version
 * increments and concurrency are in {@code ProductDescriptionRevisionServiceMysqlTest}.
 */
class ProductDescriptionRevisionServiceTest {
    private static final long PROFILE = 1L;
    private static final long WORK = 31L;
    private static final long PRODUCT = 12L;
    private static final long DOCUMENT = 41L;
    private static final Instant CREATED = Instant.parse("2026-11-27T00:00:00Z");
    private static final Instant EARLIER = Instant.parse("2026-11-27T01:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00.123456789Z");

    private final ContentDocumentRepository documents = mock(ContentDocumentRepository.class);
    private final ContentRevisionRepository revisions = mock(ContentRevisionRepository.class);
    private final WorkProjectRepository works = mock(WorkProjectRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);
    private final CreatorProfile profile = instanceWithId(CreatorProfile.class, "creatorProfileId", PROFILE);
    private final Product product = product(PRODUCT);
    private final CreatorProfileRepository profiles = mock(CreatorProfileRepository.class);
    private final AiJobRepository jobs = mock(AiJobRepository.class);
    private final ProductDescriptionService service = new ProductDescriptionService(documents, revisions, works,
            products, new ProductDescriptionSourceChanges(
                    new ProductDescriptionInputReader(profiles, products, works, revisions), jobs),
            Clock.fixed(NOW, ZoneOffset.UTC), transactions);

    @BeforeEach void setUp() {
        when(transactions.getTransaction(any())).thenReturn(transaction);
    }

    // ---- EP-WR-06 / 07 ---------------------------------------------------------------------------------

    @Test void listChoosesTheRepositoryByConfirmedOnlyAndUsesTheDocumentPointers() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 6L, 104L, 103L);
        ContentRevision v4 = revision(104L, document, 4, null);
        ContentRevision v3 = revision(103L, document, 3, NOW);
        ContentRevision v1 = revision(101L, document, 1, EARLIER);
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.of(document));
        when(revisions.findPageByDocumentId(any(Long.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(v4, v3), PageRequest.of(0, 2), 4));
        when(revisions.findConfirmedPageByDocumentId(any(Long.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(v3, v1), PageRequest.of(0, 20), 2));

        var all = service.revisionPage(1L, DOCUMENT, new RevisionListQuery(0, 2, false));
        assertThat(all.items()).extracting(r -> r.contentRevisionId()).containsExactly("104", "103");
        assertThat(all.items()).extracting(r -> r.isCurrent()).containsExactly(true, false);
        assertThat(all.items()).extracting(r -> r.isLatestConfirmed()).containsExactly(false, true);
        assertThat(all.items()).allSatisfy(r -> assertThat(r.sourceChanged()).isNull());
        assertThat(all.totalElements()).isEqualTo("4");
        assertThat(all.hasNext()).isTrue();
        verify(revisions).findPageByDocumentId(DOCUMENT, PageRequest.of(0, 2));
        verify(revisions, never()).findConfirmedPageByDocumentId(anyLong(), any());

        var confirmed = service.revisionPage(1L, DOCUMENT, new RevisionListQuery(0, 20, true));
        assertThat(confirmed.items()).extracting(r -> r.revisionNo()).containsExactly(3, 1);
        assertThat(confirmed.items()).extracting(r -> r.isLatestConfirmed()).as("past confirmed v1 is not the latest")
                .containsExactly(true, false);
        assertThat(confirmed.items().get(1).confirmedAt()).isEqualTo("2026-11-27T01:00:00.000000Z");
        verify(revisions).findConfirmedPageByDocumentId(DOCUMENT, PageRequest.of(0, 20));
        verify(works, never()).findByIdAndCreatorProfileIdForShare(anyLong(), anyLong());
        verify(documents, never()).findProductDescriptionByIdForUpdate(anyLong(), anyLong());
    }

    @Test void emptyAndBeyondTheLastPageKeepTheirTotals() {
        ContentDocument document = document(work(PRODUCT), 0L, null, null);
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.of(document));
        when(revisions.findPageByDocumentId(any(Long.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(5, 20), 7));

        var empty = service.revisionPage(1L, DOCUMENT, new RevisionListQuery(0, 20, false));
        assertThat(empty.items()).isEmpty();
        assertThat(empty.totalElements()).isEqualTo("0");
        var beyond = service.revisionPage(1L, DOCUMENT, new RevisionListQuery(5, 20, false));
        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.page()).isEqualTo(5);
        assertThat(beyond.totalElements()).isEqualTo("7");
        assertThat(beyond.totalPages()).isEqualTo(1);
    }

    @Test void readsOfUnknownOrNonW1DocumentsAndForeignVersionsAre404WithoutLocks() {
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.empty());
        assertThat(code(() -> service.revisionPage(1L, DOCUMENT, new RevisionListQuery(0, 20, false))))
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(code(() -> service.revisionDetail(1L, DOCUMENT, 101L))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(revisions, never()).findPageByDocumentId(anyLong(), any());
        verify(revisions, never()).findByIdAndDocumentId(anyLong(), anyLong());

        ContentDocument document = document(work(PRODUCT), 1L, 101L, null);
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.of(document));
        when(revisions.findByIdAndDocumentId(999L, DOCUMENT)).thenReturn(Optional.empty());
        assertThat(code(() -> service.revisionDetail(1L, DOCUMENT, 999L))).as("unknown or another document's version")
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(documents, never()).findProductDescriptionByIdForUpdate(anyLong(), anyLong());
    }

    @Test void detailIsReadableAfterTheWorksProductChangedAndDoesNotAssumeTheHighestNumberIsCurrent() {
        WorkProject work = work(99L);                     // product changed since the document was made
        ContentDocument document = document(work, 5L, 101L, 101L);
        ReflectionTestUtils.setField(document, "product", product);
        ContentRevision v1 = revision(101L, document, 1, EARLIER);
        ContentRevision v3 = revision(103L, document, 3, null);
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.of(document));
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(v1));
        when(revisions.findByIdAndDocumentId(103L, DOCUMENT)).thenReturn(Optional.of(v3));

        assertThat(service.revisionDetail(1L, DOCUMENT, 101L).isCurrent()).isTrue();
        var highest = service.revisionDetail(1L, DOCUMENT, 103L);
        assertThat(highest.isCurrent()).as("v3 is the highest number, but v1 is current").isFalse();
        assertThat(highest.isLatestConfirmed()).isFalse();
        verify(works, never()).findByIdAndCreatorProfileIdForShare(anyLong(), anyLong());
    }

    // ---- EP-WR-08 ---------------------------------------------------------------------------------------

    @Test void firstVersionOfAnEmptyDocumentIsNumberOneInTheContractedOrder() {
        WorkProject work = work(PRODUCT);
        ContentDocument plain = document(work, 0L, null, null);
        ContentDocument locked = document(work, 0L, null, null);
        writeSetup(plain, locked, work);
        when(revisions.findMaxRevisionNo(DOCUMENT)).thenReturn(0);
        when(revisions.saveAndFlush(any(ContentRevision.class))).thenAnswer(call -> withId(call.getArgument(0), 101L));

        var saved = service.saveRevision(1L, DOCUMENT, new RevisionCreateCommand(0, "제목", "첫 본문"));

        assertThat(saved.created()).isTrue();
        assertThat(saved.result().revision().revisionNo()).isEqualTo(1);
        assertThat(saved.result().revision().sourceType()).isEqualTo("MANUAL_EDIT");
        assertThat(saved.result().revision().aiJobId()).isNull();
        assertThat(saved.result().revision().confirmedAt()).isNull();
        assertThat(saved.result().revision().createdAt()).isEqualTo("2026-11-27T06:00:00.123456Z");
        assertThat(saved.result().document().state()).isEqualTo("DRAFT");
        assertThat(saved.result().document().currentRevisionId()).isEqualTo("101");
        assertThat(saved.result().document().confirmedRevisionId()).isNull();
        assertThat(saved.result().document().updatedAt()).isEqualTo("2026-11-27T06:00:00.123456Z");
        assertThat(plain.getCurrentRevisionId()).as("the plain-read instance is not written").isNull();
        var order = inOrder(documents, works, revisions, transactions);
        order.verify(documents).findProductDescriptionById(PROFILE, DOCUMENT);
        order.verify(transactions).commit(transaction);                 // read-only step ends before any lock
        order.verify(works).findByIdAndCreatorProfileIdForShare(WORK, PROFILE);
        order.verify(documents).findProductDescriptionByIdForUpdate(PROFILE, DOCUMENT);
        order.verify(revisions).findMaxRevisionNo(DOCUMENT);
        order.verify(revisions).saveAndFlush(any(ContentRevision.class));
        order.verify(documents).flush();
        order.verify(transactions).commit(transaction);
    }

    @Test void editsAreNewVersionsNumberedFromTheHighestNumberAndKeepTheConfirmedPointer() {
        WorkProject work = work(PRODUCT);
        ContentDocument locked = document(work, 7L, 101L, 101L);   // current v1 (confirmed), highest number 3
        ContentRevision v1 = revision(101L, locked, 1, EARLIER);
        writeSetup(document(work, 6L, 101L, 101L), locked, work);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(v1));
        when(revisions.findMaxRevisionNo(DOCUMENT)).thenReturn(3);
        when(revisions.saveAndFlush(any(ContentRevision.class))).thenAnswer(call -> withId(call.getArgument(0), 104L));

        var saved = service.saveRevision(1L, DOCUMENT, new RevisionCreateCommand(7, "제목", "확정 뒤 고친 본문"));

        assertThat(saved.created()).isTrue();
        assertThat(saved.result().revision().revisionNo()).as("MAX+1, not current+1").isEqualTo(4);
        assertThat(saved.result().document().state()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(saved.result().document().confirmedRevisionId()).isEqualTo("101");
        assertThat(v1.getBody()).isEqualTo("본문");
        assertThat(v1.getConfirmedAt()).isEqualTo(EARLIER);
    }

    @Test void onlyAnExactlyEqualTitleAndBodyIsANoOp() {
        WorkProject work = work(PRODUCT);
        String[][] changes = {{"다른 제목", "본문"}, {"제목", "다른 본문"}, {"제목 ", "본문"}, {"제목", "본문\n"},
                {"제목", " 본문"}};
        for (String[] change : changes) {
            ContentDocument locked = document(work, 2L, 101L, null);
            when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(revision(101L, locked, 1, null)));
            writeSetup(document(work, 2L, 101L, null), locked, work);
            when(revisions.findMaxRevisionNo(DOCUMENT)).thenReturn(1);
            when(revisions.saveAndFlush(any(ContentRevision.class))).thenAnswer(call -> withId(call.getArgument(0), 102L));
            var saved = service.saveRevision(1L, DOCUMENT, new RevisionCreateCommand(2, change[0], change[1]));
            assertThat(saved.created()).as(change[0] + "|" + change[1]).isTrue();
            assertThat(saved.result().revision().title()).isEqualTo(change[0]);
            assertThat(saved.result().revision().body()).isEqualTo(change[1]);
        }

        ContentDocument locked = document(work, 2L, 101L, null);
        ContentRevision current = revision(101L, locked, 1, null);
        writeSetup(document(work, 2L, 101L, null), locked, work);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(current));
        org.mockito.Mockito.clearInvocations(revisions, documents);
        var same = service.saveRevision(1L, DOCUMENT, new RevisionCreateCommand(2, "제목", "본문"));
        assertThat(same.created()).isFalse();
        assertThat(same.result().revision().contentRevisionId()).isEqualTo("101");
        assertThat(same.result().document().version()).isEqualTo("2");
        assertThat(locked.getUpdatedAt()).as("not touched").isEqualTo(CREATED);
        verify(revisions, never()).saveAndFlush(any());
        verify(revisions, never()).findMaxRevisionNo(anyLong());
        verify(documents, never()).flush();
    }

    @Test void versionIsCheckedOnTheLockedStateBeforeProductAndNoOp() {
        WorkProject work = work(PRODUCT);
        ContentDocument plain = document(work, 2L, 101L, null);
        ContentDocument locked = document(work, 3L, 101L, null);   // another write committed meanwhile
        writeSetup(plain, locked, work);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(revision(101L, locked, 1, null)));

        ApiException stale = apiError(() -> service.saveRevision(1L, DOCUMENT, new RevisionCreateCommand(2, "제목", "본문")));
        assertThat(stale.code()).as("same text, stale version: not a success").isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(stale.details()).containsExactly(Map.entry("resourceType", "CONTENT_DOCUMENT"),
                Map.entry("resourceId", "41"), Map.entry("currentVersion", "3"));
        verify(revisions, never()).saveAndFlush(any());
        verify(transactions).rollback(transaction);

        WorkProject moved = work(99L);
        ContentDocument lockedMoved = document(moved, 3L, 101L, null);
        ReflectionTestUtils.setField(lockedMoved, "product", product);
        writeSetup(lockedMoved, lockedMoved, moved);
        assertThat(code(() -> service.saveRevision(1L, DOCUMENT, new RevisionCreateCommand(2, "제목", "새 본문"))))
                .as("version before product").isEqualTo(ErrorCode.VERSION_CONFLICT);
    }

    @Test void changedOrRemovedWorkProductIs409WithBothIds() {
        for (Long workProduct : new Long[] {99L, null}) {
            WorkProject work = work(workProduct);
            ContentDocument locked = document(work, 2L, null, null);
            ReflectionTestUtils.setField(locked, "product", product);
            writeSetup(locked, locked, work);
            ApiException error = apiError(() -> service.saveRevision(1L, DOCUMENT, new RevisionCreateCommand(2, "제목", "본문")));
            assertThat(error.code()).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
            assertThat(error.details()).containsEntry("documentProductId", "12")
                    .containsEntry("workProductId", workProduct == null ? null : "99");
            assertThat(error.details()).containsKey("workProductId");
        }
        verify(revisions, never()).saveAndFlush(any());
        verify(revisions, never()).findMaxRevisionNo(anyLong());
    }

    @Test void writesOfUnknownOrNonW1DocumentsAre404WithoutAnyLock() {
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.empty());
        assertThat(code(() -> service.saveRevision(1L, DOCUMENT, new RevisionCreateCommand(0, "제목", "본문"))))
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(code(() -> service.confirm(1L, DOCUMENT, new ConfirmRevisionCommand(0, 101L))))
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(works, never()).findByIdAndCreatorProfileIdForShare(anyLong(), anyLong());
        verify(documents, never()).findProductDescriptionByIdForUpdate(anyLong(), anyLong());
    }

    @Test void failedInsertOrNumberOverflowIsNotReportedAsSuccess() {
        WorkProject work = work(PRODUCT);
        ContentDocument locked = document(work, 0L, null, null);
        writeSetup(locked, locked, work);
        when(revisions.findMaxRevisionNo(DOCUMENT)).thenReturn(0);
        when(revisions.saveAndFlush(any(ContentRevision.class)))
                .thenThrow(new DataIntegrityViolationException("uq_content_revision_document_no"));
        assertThat(catchThrowable(() -> service.saveRevision(1L, DOCUMENT, new RevisionCreateCommand(0, "제목", "본문"))))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(locked.getCurrentRevisionId()).isNull();
        verify(documents, never()).flush();
        verify(transactions).rollback(transaction);

        when(revisions.findMaxRevisionNo(DOCUMENT)).thenReturn(Integer.MAX_VALUE);
        assertThat(catchThrowable(() -> service.saveRevision(1L, DOCUMENT, new RevisionCreateCommand(0, "제목", "본문"))))
                .as("INT revision_no cannot grow").isInstanceOf(ArithmeticException.class);
    }

    // ---- EP-WR-10 ---------------------------------------------------------------------------------------

    @Test void firstConfirmationStampsTheCurrentVersionAndMovesThePointer() {
        WorkProject work = work(PRODUCT);
        ContentDocument locked = document(work, 1L, 101L, null);
        ContentRevision v1 = revision(101L, locked, 1, null);
        writeSetup(document(work, 1L, 101L, null), locked, work);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(v1));

        var confirmed = service.confirm(1L, DOCUMENT, new ConfirmRevisionCommand(1, 101L));

        assertThat(confirmed.confirmedNow()).isTrue();
        assertThat(v1.getConfirmedAt()).isEqualTo(Instant.parse("2026-11-27T06:00:00.123456Z"));
        assertThat(confirmed.document().document().state()).isEqualTo("CONFIRMED");
        assertThat(confirmed.document().confirmedRevision().confirmedAt()).isEqualTo("2026-11-27T06:00:00.123456Z");
        var order = inOrder(works, documents, revisions);
        order.verify(works).findByIdAndCreatorProfileIdForShare(WORK, PROFILE);
        order.verify(documents).findProductDescriptionByIdForUpdate(PROFILE, DOCUMENT);
        order.verify(revisions).findByIdAndDocumentId(101L, DOCUMENT);
        order.verify(documents).flush();
    }

    @Test void repeatedConfirmationAnswersBeforeVersionAndProductChecksAndWritesNothing() {
        WorkProject moved = work(99L);
        ContentDocument locked = document(moved, 2L, 101L, 101L);
        ReflectionTestUtils.setField(locked, "product", product);
        ContentRevision v1 = revision(101L, locked, 1, EARLIER);
        writeSetup(locked, locked, moved);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(v1));

        var repeat = service.confirm(1L, DOCUMENT, new ConfirmRevisionCommand(1, 101L));   // stale version 1, product moved

        assertThat(repeat.confirmedNow()).isFalse();
        assertThat(v1.getConfirmedAt()).as("first confirmation time kept").isEqualTo(EARLIER);
        assertThat(repeat.document().document().version()).isEqualTo("2");
        assertThat(repeat.document().document().updatedAt()).isEqualTo("2026-11-27T00:00:00.000000Z");
        verify(documents, never()).flush();
    }

    @Test void confirmationErrorsFollowTheContractOrder() {
        WorkProject work = work(PRODUCT);
        ContentDocument locked = document(work, 3L, 102L, 101L);
        writeSetup(locked, locked, work);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(revision(101L, locked, 1, EARLIER)));
        when(revisions.findByIdAndDocumentId(102L, DOCUMENT)).thenReturn(Optional.of(revision(102L, locked, 2, null)));
        when(revisions.findByIdAndDocumentId(555L, DOCUMENT)).thenReturn(Optional.empty());

        assertThat(code(() -> service.confirm(1L, DOCUMENT, new ConfirmRevisionCommand(1, 555L))))
                .as("another document's version: 404 before the version check").isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(code(() -> service.confirm(1L, DOCUMENT, new ConfirmRevisionCommand(1, 101L))))
                .as("stale version before 'not current'").isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(code(() -> service.confirm(1L, DOCUMENT, new ConfirmRevisionCommand(3, 101L))))
                .as("confirmed, past version is not the current text").isEqualTo(ErrorCode.CURRENT_REVISION_CHANGED);

        ContentDocument empty = document(work, 0L, null, null);
        writeSetup(empty, empty, work);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(revision(101L, empty, 1, null)));
        assertThat(code(() -> service.confirm(1L, DOCUMENT, new ConfirmRevisionCommand(0, 101L))))
                .as("a version exists only in history (W1-3 AI draft), no current text").isEqualTo(ErrorCode.DOCUMENT_EMPTY);
        assertThat(code(() -> service.confirm(1L, DOCUMENT, new ConfirmRevisionCommand(5, 101L))))
                .as("version before empty").isEqualTo(ErrorCode.VERSION_CONFLICT);

        for (Long workProduct : new Long[] {99L, null}) {
            WorkProject moved = work(workProduct);
            ContentDocument draft = document(moved, 3L, 102L, 101L);
            ReflectionTestUtils.setField(draft, "product", product);
            writeSetup(draft, draft, moved);
            when(revisions.findByIdAndDocumentId(102L, DOCUMENT)).thenReturn(Optional.of(revision(102L, draft, 2, null)));
            assertThat(code(() -> service.confirm(1L, DOCUMENT, new ConfirmRevisionCommand(3, 102L))))
                    .isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        }
        verify(documents, never()).flush();
    }

    /** The defect to avoid: a current version that already has confirmedAt still moves the confirmed pointer. */
    @Test void reconfirmingAnEarlierConfirmedVersionMovesThePointerAndKeepsItsTime() {
        WorkProject work = work(PRODUCT);
        ContentDocument locked = document(work, 8L, 101L, 102L);   // v1 confirmed earlier, current again (W1-3 path)
        ContentRevision v1 = revision(101L, locked, 1, EARLIER);
        ContentRevision v2 = revision(102L, locked, 2, NOW.minusSeconds(60));
        writeSetup(locked, locked, work);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(v1));
        when(revisions.findByIdAndDocumentId(102L, DOCUMENT)).thenReturn(Optional.of(v2));

        var result = service.confirm(1L, DOCUMENT, new ConfirmRevisionCommand(8, 101L));

        assertThat(result.confirmedNow()).as("not a repeat: confirmed pointer named v2").isTrue();
        assertThat(locked.getConfirmedRevisionId()).isEqualTo(101L);
        assertThat(v1.getConfirmedAt()).as("earlier confirmation time kept").isEqualTo(EARLIER);
        assertThat(v2.getConfirmedAt()).isEqualTo(NOW.minusSeconds(60));
        assertThat(result.document().document().state()).isEqualTo("CONFIRMED");
        verify(documents).flush();
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    /** Step 1 (plain read) returns {@code plain}; step 2 locks the work draft and returns {@code locked}. */
    private void writeSetup(ContentDocument plain, ContentDocument locked, WorkProject work) {
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.of(plain));
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(documents.findProductDescriptionByIdForUpdate(PROFILE, DOCUMENT)).thenReturn(Optional.of(locked));
    }

    private WorkProject work(Long productId) {
        Product current = productId == null ? null : productId == PRODUCT ? product : product(productId);
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "작업",
                "work-key-31-0000000", "a".repeat(64), CREATED);
        ReflectionTestUtils.setField(work, "workProjectId", WORK);
        ReflectionTestUtils.setField(work, "version", 4L);
        ReflectionTestUtils.setField(work, "product", current);
        return work;
    }

    /** A W1 document made for {@link #PRODUCT}; pointers and version as the locked row would have them. */
    private ContentDocument document(WorkProject work, long version, Long current, Long confirmed) {
        Product original = (Product) ReflectionTestUtils.getField(work, "product");
        ReflectionTestUtils.setField(work, "product", product);
        ContentDocument document = ContentDocument.forProductDescription(work, product, CREATED);
        ReflectionTestUtils.setField(work, "product", original);
        ReflectionTestUtils.setField(document, "contentDocumentId", DOCUMENT);
        ReflectionTestUtils.setField(document, "version", version);
        ReflectionTestUtils.setField(document, "currentRevisionId", current);
        ReflectionTestUtils.setField(document, "confirmedRevisionId", confirmed);
        return document;
    }

    private static ContentRevision revision(long id, ContentDocument document, int no, Instant confirmedAt) {
        ContentRevision revision = ContentRevision.manualEdit(document, no, "제목", "본문", CREATED);
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        ReflectionTestUtils.setField(revision, "confirmedAt", confirmedAt);
        return revision;
    }

    private static ContentRevision withId(ContentRevision revision, long id) {
        assertThat(revision.getSourceType()).isEqualTo(RevisionSourceType.MANUAL_EDIT);
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        return revision;
    }

    private Product product(long id) {
        Product product = new Product(profile, new Product.Content("유기 그릇", "놋쇠", new BigDecimal("120000"), null,
                null, null), "product-key-" + id + "-000000", "b".repeat(64), CREATED);
        ReflectionTestUtils.setField(product, "productId", id);
        return product;
    }

    private static ErrorCode code(Runnable call) {
        return apiError(call).code();
    }

    private static ApiException apiError(Runnable call) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    private static <T> T instanceWithId(Class<T> type, String field, Object id) {
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            T instance = constructor.newInstance();
            ReflectionTestUtils.setField(instance, field, id);
            return instance;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
