package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import com.axcoaching.backend.writing.dto.SelectGeneratedRevisionCommand;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

/**
 * Mock unit tests of EP-WR-09 ({@link ProductDescriptionService#selectGenerated}, API B13.4): decision order (404 →
 * 409 version → 409 product → 422 not AI → no-op → move), that only the current pointer moves (no version created,
 * no body copied, confirmed pointer and {@code confirmedAt} kept), and that no lock is taken for a 404 document. The
 * plain lookup and the locked document are different instances, so every decision uses the locked state.
 * {@code sourceChanged} is a stub here (true for AI drafts); its computation is {@code ProductDescriptionSourceChanges}'s.
 */
class ProductDescriptionSelectionServiceTest {
    private static final long PROFILE = CreatorProfile.SINGLETON_ID;
    private static final long WORK = 31L;
    private static final long PRODUCT = 12L;
    private static final long DOCUMENT = 41L;
    private static final Instant CREATED = Instant.parse("2026-11-27T00:00:00Z");
    private static final Instant CONFIRMED = Instant.parse("2026-11-27T02:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00.123456Z");

    private final ContentDocumentRepository documents = mock(ContentDocumentRepository.class);
    private final ContentRevisionRepository revisions = mock(ContentRevisionRepository.class);
    private final WorkProjectRepository works = mock(WorkProjectRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final ProductDescriptionSourceChanges sourceChanges = mock(ProductDescriptionSourceChanges.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);
    private final CreatorProfile profile = instanceWithId(CreatorProfile.class, "creatorProfileId", PROFILE);
    private final Product product = product(PRODUCT);
    private final ProductDescriptionService service = new ProductDescriptionService(documents, revisions, works,
            products, sourceChanges, Clock.fixed(NOW, ZoneOffset.UTC), transactions);

    @BeforeEach void setUp() {
        when(transactions.getTransaction(any())).thenReturn(transaction);
        ProductDescriptionSourceChanges.Changes stub =
                revision -> revision.getSourceType() == RevisionSourceType.AI_GENERATED ? Boolean.TRUE : null;
        when(sourceChanges.of(any(ContentDocument.class), anyCollection())).thenReturn(stub);
    }

    @Test void movesOnlyTheCurrentPointerToTheAiDraft() {
        // v1 manual confirmed, v2 AI draft in the history, v3 manual current
        ContentDocument locked = document(5L, 103L, 101L);
        ContentRevision v1 = manual(101L, locked, 1, CONFIRMED);
        ContentRevision v2 = ai(102L, locked, 2);
        ContentRevision v3 = manual(103L, locked, 3, null);
        writeSetup(document(5L, 103L, 101L), locked, work(PRODUCT));
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(v1));
        when(revisions.findByIdAndDocumentId(102L, DOCUMENT)).thenReturn(Optional.of(v2));
        when(revisions.findByIdAndDocumentId(103L, DOCUMENT)).thenReturn(Optional.of(v3));

        DocumentDetailResponse detail = service.selectGenerated(1L, DOCUMENT, new SelectGeneratedRevisionCommand(5, 102L));

        assertThat(locked.getCurrentRevisionId()).isEqualTo(102L);
        assertThat(locked.getConfirmedRevisionId()).as("confirmed pointer kept").isEqualTo(101L);
        assertThat(locked.getUpdatedAt()).isEqualTo(NOW);
        assertThat(v1.getConfirmedAt()).isEqualTo(CONFIRMED);
        assertThat(v2.getConfirmedAt()).isNull();
        assertThat(detail.currentRevision().contentRevisionId()).isEqualTo("102");
        assertThat(detail.currentRevision().sourceType()).isEqualTo("AI_GENERATED");
        assertThat(detail.currentRevision().isCurrent()).isTrue();
        assertThat(detail.currentRevision().sourceChanged()).as("an outdated draft may be chosen").isTrue();
        assertThat(detail.confirmedRevision().contentRevisionId()).isEqualTo("101");
        assertThat(detail.document().state()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        verify(revisions, never()).saveAndFlush(any());
        verify(revisions, never()).findMaxRevisionNo(anyLong());
        var order = inOrder(documents, works, revisions, transactions);
        order.verify(documents).findProductDescriptionById(PROFILE, DOCUMENT);
        order.verify(transactions).commit(transaction);
        order.verify(works).findByIdAndCreatorProfileIdForShare(WORK, PROFILE);
        order.verify(documents).findProductDescriptionByIdForUpdate(PROFILE, DOCUMENT);
        order.verify(revisions).findByIdAndDocumentId(102L, DOCUMENT);
        order.verify(documents).flush();
        order.verify(transactions).commit(transaction);
    }

    @Test void alreadyCurrentIsANoOpAfterTheVersionCheck() {
        ContentDocument locked = document(5L, 102L, null);
        ContentRevision v2 = ai(102L, locked, 2);
        writeSetup(document(5L, 102L, null), locked, work(PRODUCT));
        when(revisions.findByIdAndDocumentId(102L, DOCUMENT)).thenReturn(Optional.of(v2));

        DocumentDetailResponse detail = service.selectGenerated(1L, DOCUMENT, new SelectGeneratedRevisionCommand(5, 102L));
        assertThat(detail.document().version()).isEqualTo("5");
        assertThat(locked.getUpdatedAt()).as("not touched").isEqualTo(CREATED);
        verify(documents, never()).flush();

        // the same selection with a stale version is still a conflict, never a no-op
        assertThat(code(() -> service.selectGenerated(1L, DOCUMENT, new SelectGeneratedRevisionCommand(4, 102L))))
                .isEqualTo(ErrorCode.VERSION_CONFLICT);
    }

    @Test void unknownDocumentIs404WithoutAnyLock() {
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.empty());
        assertThat(code(() -> service.selectGenerated(1L, DOCUMENT, new SelectGeneratedRevisionCommand(1, 102L))))
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(works, never()).findByIdAndCreatorProfileIdForShare(anyLong(), anyLong());
        verify(documents, never()).findProductDescriptionByIdForUpdate(anyLong(), anyLong());
    }

    @Test void versionOfAnotherDocumentIs404BeforeTheVersionAndProductChecks() {
        ContentDocument locked = document(5L, 103L, null);
        writeSetup(document(5L, 103L, null), locked, work(99L));
        when(revisions.findByIdAndDocumentId(777L, DOCUMENT)).thenReturn(Optional.empty());
        assertThat(code(() -> service.selectGenerated(1L, DOCUMENT, new SelectGeneratedRevisionCommand(1, 777L))))
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(documents, never()).flush();
    }

    @Test void versionThenProductThenSourceTypeOnTheLockedRow() {
        ContentDocument locked = document(6L, 103L, 101L);   // the plain lookup saw version 5
        ContentRevision v1 = manual(101L, locked, 1, CONFIRMED);
        writeSetup(document(5L, 103L, 101L), locked, work(99L));
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(v1));

        ApiException conflict = apiError(() -> service.selectGenerated(1L, DOCUMENT, new SelectGeneratedRevisionCommand(5, 101L)));
        assertThat(conflict.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(conflict.details()).containsEntry("currentVersion", "6").containsEntry("resourceType", "CONTENT_DOCUMENT");

        ApiException changed = apiError(() -> service.selectGenerated(1L, DOCUMENT, new SelectGeneratedRevisionCommand(6, 101L)));
        assertThat(changed.code()).as("product before the source type").isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertThat(changed.details()).containsExactly(Map.entry("documentProductId", "12"), Map.entry("workProductId", "99"));

        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(work(PRODUCT)));
        assertThat(code(() -> service.selectGenerated(1L, DOCUMENT, new SelectGeneratedRevisionCommand(6, 101L))))
                .isEqualTo(ErrorCode.REVISION_NOT_AI_GENERATED);
        assertThat(locked.getCurrentRevisionId()).isEqualTo(103L);
        verify(documents, never()).flush();
    }

    @Test void theCurrentManualEditIsNotAiGeneratedEither() {
        ContentDocument locked = document(5L, 103L, null);
        writeSetup(document(5L, 103L, null), locked, work(PRODUCT));
        when(revisions.findByIdAndDocumentId(103L, DOCUMENT)).thenReturn(Optional.of(manual(103L, locked, 3, null)));
        assertThat(code(() -> service.selectGenerated(1L, DOCUMENT, new SelectGeneratedRevisionCommand(5, 103L))))
                .isEqualTo(ErrorCode.REVISION_NOT_AI_GENERATED);
    }

    @Test void anEmptyDocumentCanTakeAnAiDraftFromItsHistory() {
        ContentDocument locked = document(0L, null, null);
        ContentRevision v1 = ai(101L, locked, 1);
        writeSetup(document(0L, null, null), locked, work(PRODUCT));
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(v1));
        DocumentDetailResponse detail = service.selectGenerated(1L, DOCUMENT, new SelectGeneratedRevisionCommand(0, 101L));
        assertThat(locked.getCurrentRevisionId()).isEqualTo(101L);
        assertThat(detail.document().state()).isEqualTo("DRAFT");
        assertThat(detail.confirmedRevision()).isNull();
        verify(documents).flush();
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    private void writeSetup(ContentDocument plain, ContentDocument locked, WorkProject work) {
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.of(plain));
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(documents.findProductDescriptionByIdForUpdate(PROFILE, DOCUMENT)).thenReturn(Optional.of(locked));
    }

    private WorkProject work(Long productId) {
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "작업",
                "work-key-31-0000000", "a".repeat(64), CREATED);
        ReflectionTestUtils.setField(work, "workProjectId", WORK);
        ReflectionTestUtils.setField(work, "version", 4L);
        ReflectionTestUtils.setField(work, "product", productId == null ? null : productId == PRODUCT ? product : product(productId));
        return work;
    }

    private ContentDocument document(long version, Long current, Long confirmed) {
        WorkProject work = work(PRODUCT);
        ContentDocument document = ContentDocument.forProductDescription(work, product, CREATED);
        ReflectionTestUtils.setField(document, "contentDocumentId", DOCUMENT);
        ReflectionTestUtils.setField(document, "version", version);
        ReflectionTestUtils.setField(document, "currentRevisionId", current);
        ReflectionTestUtils.setField(document, "confirmedRevisionId", confirmed);
        return document;
    }

    private static ContentRevision manual(long id, ContentDocument document, int no, Instant confirmedAt) {
        ContentRevision revision = ContentRevision.manualEdit(document, no, "직접 쓴 제목", "직접 쓴 본문", CREATED);
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        ReflectionTestUtils.setField(revision, "confirmedAt", confirmedAt);
        return revision;
    }

    private static ContentRevision ai(long id, ContentDocument document, int no) {
        ContentRevision revision = ContentRevision.aiGenerated(document, no, "AI 제목", "AI 본문", 900L + id, CREATED);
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
