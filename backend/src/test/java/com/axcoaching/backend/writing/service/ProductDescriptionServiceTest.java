package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Mock unit tests of {@link ProductDescriptionService} (W1-1, API B13.4): decision order, error codes, which
 * repositories are (not) called, commit/rollback and the single re-read after a lost INSERT race. Real
 * locking, UNIQUE waits and snapshots are in {@code ProductDescriptionServiceMysqlTest}.
 */
class ProductDescriptionServiceTest {
    private static final long PROFILE = 1L;
    private static final long WORK = 31L;
    private static final long PRODUCT = 12L;
    private static final long DOCUMENT = 41L;
    private static final Instant CREATED = Instant.parse("2026-11-26T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-26T06:00:00.123456789Z");

    private final ContentDocumentRepository documents = mock(ContentDocumentRepository.class);
    private final ContentRevisionRepository revisions = mock(ContentRevisionRepository.class);
    private final WorkProjectRepository works = mock(WorkProjectRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);
    private final CreatorProfile profile = profile();
    private final CreatorProfileRepository profiles = mock(CreatorProfileRepository.class);
    private final AiJobRepository jobs = mock(AiJobRepository.class);
    private final ProductDescriptionService service = new ProductDescriptionService(documents, revisions, works,
            products, new ProductDescriptionSourceChanges(
                    new ProductDescriptionInputReader(profiles, products, works, revisions), jobs),
            Clock.fixed(NOW, ZoneOffset.UTC), transactions);

    @BeforeEach void setUp() {
        when(transactions.getTransaction(any())).thenReturn(transaction);
        // AUTH-2-2: EP-WR-12의 사전 소유 확인(별도 읽기 전용 트랜잭션의 일반 조회)은 이 프로필 작업이면 통과한다.
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(anyLong(), org.mockito.ArgumentMatchers.eq(PROFILE)))
                .thenReturn(Optional.of(mock(WorkProject.class)));
    }

    /** AUTH-2-2: 남의 작업 문서 준비는 작업 공유 잠금 조회 없이 404다. */
    @Test void foreignWorkDraftIsRefusedBeforeTheSharedLock() {
        assertThat(apiError(() -> service.prepare(2L, WORK)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(works, never()).findByIdAndCreatorProfileIdForShare(anyLong(), anyLong());
        verify(documents, never()).findProductDescriptionByWorkProjectId(anyLong(), anyLong());
    }

    // ---- EP-WR-12: creation --------------------------------------------------------------------------

    @Test void firstPreparationCreatesAnEmptyDocumentInTheContractedOrder() {
        Product product = product(PRODUCT, "놋쇠", "120000", null);
        WorkProject work = readyWork(WORK, product);
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(documents.findProductDescriptionByWorkProjectId(PROFILE, WORK)).thenReturn(Optional.empty());
        when(products.findByIdAndCreatorProfileIdForShare(PRODUCT, PROFILE)).thenReturn(Optional.of(product));
        when(documents.saveAndFlush(any(ContentDocument.class))).thenAnswer(call -> persisted((ContentDocument) call.getArgument(0), DOCUMENT, 0L));

        var prepared = service.prepare(1L, WORK);

        assertThat(prepared.created()).isTrue();
        var document = prepared.document().document();
        assertThat(document.contentDocumentId()).isEqualTo("41");
        assertThat(document.workProjectId()).isEqualTo("31");
        assertThat(document.productId()).isEqualTo("12");
        assertThat(document.state()).isEqualTo("EMPTY");
        assertThat(document.version()).isEqualTo("0");
        assertThat(document.productMatchesWork()).isTrue();
        assertThat(document.createdAt()).as("clock, microseconds").isEqualTo("2026-11-26T06:00:00.123456Z");
        assertThat(prepared.document().currentRevision()).isNull();
        assertThat(prepared.document().confirmedRevision()).isNull();
        var order = inOrder(works, documents, products, transactions);
        order.verify(works).findByIdAndCreatorProfileIdForShare(WORK, PROFILE);
        order.verify(documents).findProductDescriptionByWorkProjectId(PROFILE, WORK);
        order.verify(products).findByIdAndCreatorProfileIdForShare(PRODUCT, PROFILE);
        order.verify(documents).saveAndFlush(org.mockito.ArgumentMatchers.argThat(d -> d.getWorkProjectId() == WORK
                && d.getProductId() == PRODUCT && d.getCurrentRevisionId() == null));
        order.verify(transactions).commit(transaction);
        verify(revisions, never()).findByIdAndDocumentId(anyLong(), anyLong());
        assertThat(work.getVersion()).as("the work draft row is not written").isEqualTo(4L);
        assertThat(work.getStep()).isEqualTo(3);
    }

    @Test void existingDocumentIsReturnedWithoutCreationChecksAndWithItsCurrentVersions() {
        WorkProject work = persisted(new WorkProject(profile, WorkProject.WorkType.SNS_IMAGE,
                product(PRODUCT, null, null, Instant.parse("2026-11-26T01:00:00Z")), null, "work-key-31-0000000",
                "a".repeat(64), CREATED), WORK, 9L);
        ContentDocument document = document(work, DOCUMENT, 2L, 7L, 7L);
        ContentRevision confirmed = revision(7L, document, 1, RevisionSourceType.MANUAL_EDIT, NOW);
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(documents.findProductDescriptionByWorkProjectId(PROFILE, WORK)).thenReturn(Optional.of(document));
        when(revisions.findByIdAndDocumentId(7L, DOCUMENT)).thenReturn(Optional.of(confirmed));

        var prepared = service.prepare(1L, WORK);

        assertThat(prepared.created()).isFalse();
        assertThat(prepared.document().document().state()).isEqualTo("CONFIRMED");
        assertThat(prepared.document().currentRevision()).isSameAs(prepared.document().confirmedRevision());
        verify(revisions, times(1)).findByIdAndDocumentId(7L, DOCUMENT);
        verify(products, never()).findByIdAndCreatorProfileIdForShare(anyLong(), anyLong());
        verify(documents, never()).saveAndFlush(any());
        verify(transactions, times(2)).commit(transaction);   // 소유 확인(읽기 전용) + 쓰기
    }

    @Test void existingDocumentOfAChangedOrClearedWorkProductIs409WithBothProductIds() {
        WorkProject changed = readyWork(WORK, product(99L, "놋쇠", "1000", null));
        ContentDocument document = document(readyWork(WORK, product(PRODUCT, "놋쇠", "1000", null)), DOCUMENT, 0L, null, null);
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(changed));
        when(documents.findProductDescriptionByWorkProjectId(PROFILE, WORK)).thenReturn(Optional.of(document));

        ApiException error = apiError(() -> service.prepare(1L, WORK));
        assertThat(error.code()).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertThat(error.code().status).isEqualTo(409);
        assertThat(error.details()).containsExactly(java.util.Map.entry("documentProductId", "12"),
                java.util.Map.entry("workProductId", "99"));

        WorkProject cleared = readyWork(WORK, null);
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(cleared));
        ApiException clearedError = apiError(() -> service.prepare(1L, WORK));
        assertThat(clearedError.code()).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertThat(clearedError.details()).containsEntry("documentProductId", "12").containsEntry("workProductId", null);
        verify(documents, never()).saveAndFlush(any());
        verify(transactions, times(2)).rollback(transaction);
    }

    @Test void nullDetailValueIsSerializedAsJsonNull() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        JsonMapper mapper = builder.build();
        var details = new java.util.LinkedHashMap<String, String>();
        details.put("documentProductId", "12");
        details.put("workProductId", null);
        ApiException error = new ApiException(ErrorCode.WORK_PRODUCT_CHANGED, List.of(), details);
        JsonNode json = mapper.readTree(mapper.writeValueAsString(new ApiError(new ApiError.Error(error.code().name(),
                error.code().message, error.fieldErrors(), error.details()), ApiError.Meta.fresh())));
        assertThat(json.get("error").get("details").propertyNames()).containsExactly("documentProductId", "workProductId");
        assertThat(json.get("error").get("details").get("workProductId").isNull()).isTrue();
    }

    @Test void missingWorkDraftIs404AndNothingElseIsRead() {
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.empty());
        assertThat(apiError(() -> service.prepare(1L, WORK)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(documents, never()).findProductDescriptionByWorkProjectId(anyLong(), anyLong());
        verify(transactions).rollback(transaction);
    }

    @Test void anotherOwnerCannotReadDocumentOrItsRevision() {
        long otherOwner = 22L;
        assertThat(apiError(() -> service.document(otherOwner, DOCUMENT)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(apiError(() -> service.revisionDetail(otherOwner, DOCUMENT, 71L)).code())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(documents, times(2)).findProductDescriptionById(otherOwner, DOCUMENT);
        verifyNoInteractions(revisions, works);
    }

    @Test void onlyDetailPageWorkDraftsGetADocumentAndTheProductIsNotLockedFirst() {
        WorkProject work = persisted(new WorkProject(profile, WorkProject.WorkType.PRINT,
                product(PRODUCT, "놋쇠", "1000", null), "작업", "work-key-31-0000000", "a".repeat(64), CREATED), WORK, 0L);
        noDocumentFor(work);

        ApiException error = apiError(() -> service.prepare(1L, WORK));
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).extracting(ApiError.FieldError::field).containsExactly("workType");
        verify(products, never()).findByIdAndCreatorProfileIdForShare(anyLong(), anyLong());
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void productMustBeLinkedNotArchivedWithMaterialAndPositivePriceBeforeTheStepCheck() {
        // product check comes before the step check: this work is also at step 0 with nothing filled in
        WorkProject noProduct = persisted(new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, null, null,
                "work-key-31-0000000", "a".repeat(64), CREATED), WORK, 0L);
        noDocumentFor(noProduct);
        assertThat(apiError(() -> service.prepare(1L, WORK)).code()).isEqualTo(ErrorCode.PRODUCT_NOT_READY);
        verify(products, never()).findByIdAndCreatorProfileIdForShare(anyLong(), anyLong());

        for (Product notReady : List.of(product(PRODUCT, "놋쇠", "1000", NOW), product(PRODUCT, null, "1000", null),
                product(PRODUCT, "놋쇠", null, null), product(PRODUCT, "놋쇠", "0", null))) {
            WorkProject work = readyWork(WORK, notReady);
            noDocumentFor(work);
            when(products.findByIdAndCreatorProfileIdForShare(PRODUCT, PROFILE)).thenReturn(Optional.of(notReady));
            assertThat(apiError(() -> service.prepare(1L, WORK)).code()).isEqualTo(ErrorCode.PRODUCT_NOT_READY);
        }
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void storedStepAndEveryMissingRequiredValueAreReportedTogether() {
        Product product = product(PRODUCT, "놋쇠", "1000", null);
        WorkProject work = persisted(new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "  ",
                "work-key-31-0000000", "a".repeat(64), CREATED), WORK, 1L);
        noDocumentFor(work);
        when(products.findByIdAndCreatorProfileIdForShare(PRODUCT, PROFILE)).thenReturn(Optional.of(product));

        ApiException error = apiError(() -> service.prepare(1L, WORK));
        assertThat(error.code()).isEqualTo(ErrorCode.WORK_STEP_INCOMPLETE);
        assertThat(error.fieldErrors()).extracting(ApiError.FieldError::field)
                .containsExactly("step", "title", "context", "concept");
        assertThat(error.fieldErrors()).extracting(ApiError.FieldError::code).containsOnly("WORK_STEP_INCOMPLETE");

        WorkProject onlyStepMissing = readyWork(WORK, product);
        onlyStepMissing.changeDraft("작업", product, "이야기", "구성", 2, NOW);
        noDocumentFor(onlyStepMissing);
        assertThat(apiError(() -> service.prepare(1L, WORK)).fieldErrors()).extracting(ApiError.FieldError::field)
                .containsExactly("step");
        verify(documents, never()).saveAndFlush(any());
    }

    // ---- EP-WR-12: lost INSERT race ----------------------------------------------------------------------

    @Test void lostInsertRaceRollsBackAndReadsTheCommittedDocumentInANewTransaction() {
        Product product = product(PRODUCT, "놋쇠", "1000", null);
        WorkProject work = readyWork(WORK, product);
        ContentDocument committed = document(work, DOCUMENT, 0L, null, null);
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(documents.findProductDescriptionByWorkProjectId(PROFILE, WORK))
                .thenReturn(Optional.empty(), Optional.of(committed));
        when(products.findByIdAndCreatorProfileIdForShare(PRODUCT, PROFILE)).thenReturn(Optional.of(product));
        when(documents.saveAndFlush(any(ContentDocument.class)))
                .thenThrow(violation(1062, "content_document.uq_content_document_work_project"));

        var prepared = service.prepare(1L, WORK);

        assertThat(prepared.created()).isFalse();
        assertThat(prepared.document().document().contentDocumentId()).isEqualTo("41");
        var order = inOrder(transactions, documents);
        order.verify(documents).saveAndFlush(any());
        order.verify(transactions).rollback(transaction);
        order.verify(documents).findProductDescriptionByWorkProjectId(PROFILE, WORK);
        order.verify(transactions).commit(transaction);
        verify(transactions, times(3)).getTransaction(any());   // 소유 확인 + 실패한 쓰기 + 다시 읽는 쓰기
        verify(documents, times(1)).saveAndFlush(any());
    }

    @Test void otherConstraintViolationsAndLockTimeoutsAreRethrownWithoutAReRead() {
        Product product = product(PRODUCT, "놋쇠", "1000", null);
        WorkProject work = readyWork(WORK, product);
        noDocumentFor(work);
        when(products.findByIdAndCreatorProfileIdForShare(PRODUCT, PROFILE)).thenReturn(Optional.of(product));
        List<RuntimeException> failures = List.of(
                violation(1452, "fk_content_document_work_project"),
                violation(1062, "uq_content_document_profile_source"),
                violation(1062, null),
                violation(1451, "uq_content_document_work_project"),
                new DataIntegrityViolationException("no constraint information"),
                new PessimisticLockingFailureException("lock wait timeout"));
        for (RuntimeException failure : failures) {
            when(documents.saveAndFlush(any(ContentDocument.class))).thenThrow(failure);
            assertThat(catchThrowable(() -> service.prepare(1L, WORK))).as(String.valueOf(failure.getCause()))
                    .isSameAs(failure);
        }
        verify(transactions, times(2 * failures.size())).getTransaction(any());   // 매번 소유 확인 + 쓰기
        verify(transactions, times(failures.size())).commit(any());   // 소유 확인만 커밋, 쓰기는 하나도 커밋하지 않음
        verify(transactions, times(failures.size())).rollback(transaction);
    }

    @Test void lostInsertWithoutACommittedDocumentIsAServerErrorNotASuccess() {
        Product product = product(PRODUCT, "놋쇠", "1000", null);
        WorkProject work = readyWork(WORK, product);
        noDocumentFor(work);
        when(products.findByIdAndCreatorProfileIdForShare(PRODUCT, PROFILE)).thenReturn(Optional.of(product));
        RuntimeException duplicate = violation(1062, "uq_content_document_work_project");
        when(documents.saveAndFlush(any(ContentDocument.class))).thenThrow(duplicate);

        Throwable thrown = catchThrowable(() -> service.prepare(1L, WORK));
        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasCause(duplicate);
        verify(documents, times(1)).saveAndFlush(any());
        verify(transactions, times(1)).commit(any());   // 소유 확인(읽기 전용)만 커밋, 쓰기는 커밋하지 않음
    }

    // ---- EP-WR-13 ----------------------------------------------------------------------------------------

    @Test void workWithoutADocumentAnswersNullAndCreatesNothing() {
        WorkProject work = readyWork(WORK, product(PRODUCT, "놋쇠", "1000", null));
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(documents.findProductDescriptionByWorkProjectId(PROFILE, WORK)).thenReturn(Optional.empty());

        var answer = service.workDocument(1L, WORK);
        assertThat(answer.workProjectId()).isEqualTo("31");
        assertThat(answer.document()).isNull();
        verify(documents, never()).saveAndFlush(any());
        verify(works, never()).findByIdAndCreatorProfileIdForShare(anyLong(), anyLong());
        verify(works, never()).findByIdAndCreatorProfileIdForUpdate(anyLong(), anyLong());
    }

    @Test void workDocumentReportsAChangedProductInsteadOfRefusingToRead() {
        WorkProject work = readyWork(WORK, product(99L, "놋쇠", "1000", null));
        ContentDocument document = document(readyWork(WORK, product(PRODUCT, "놋쇠", "1000", null)), DOCUMENT, 0L, null, null);
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(documents.findProductDescriptionByWorkProjectId(PROFILE, WORK)).thenReturn(Optional.of(document));

        var answer = service.workDocument(1L, WORK);
        assertThat(answer.document().document().state()).isEqualTo("EMPTY");
        assertThat(answer.document().document().productMatchesWork()).isFalse();
        assertThat(answer.document().document().productId()).isEqualTo("12");
    }

    @Test void missingWorkDraftIs404ForTheWorkDocument() {
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(WORK, PROFILE)).thenReturn(Optional.empty());
        assertThat(apiError(() -> service.workDocument(1L, WORK)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(documents, never()).findProductDescriptionByWorkProjectId(anyLong(), anyLong());
    }

    // ---- EP-WR-03 ----------------------------------------------------------------------------------------

    @Test void documentDetailFollowsThePointersNotTheHighestRevisionNumber() {
        WorkProject work = readyWork(WORK, product(PRODUCT, "놋쇠", "1000", null));
        ContentDocument document = document(work, DOCUMENT, 3L, 8L, 7L);
        ContentRevision current = revision(8L, document, 2, RevisionSourceType.MANUAL_EDIT, null);
        ContentRevision confirmed = revision(7L, document, 1, RevisionSourceType.MANUAL_EDIT, NOW);
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.of(document));
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(revisions.findByIdAndDocumentId(8L, DOCUMENT)).thenReturn(Optional.of(current));
        when(revisions.findByIdAndDocumentId(7L, DOCUMENT)).thenReturn(Optional.of(confirmed));

        DocumentDetailResponse detail = service.document(1L, DOCUMENT);

        assertThat(detail.document().state()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(detail.currentRevision().contentRevisionId()).isEqualTo("8");
        assertThat(detail.confirmedRevision().contentRevisionId()).isEqualTo("7");
        verify(revisions, never()).findMaxRevisionNo(anyLong());
    }

    @Test void nonW1DocumentsAndUnknownIdsAre404WithoutLocks() {
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.empty());
        assertThat(apiError(() -> service.document(1L, DOCUMENT)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(documents, never()).findProductDescriptionByIdForUpdate(anyLong(), anyLong());
        verify(works, never()).findByWorkProjectIdAndCreatorProfile_CreatorProfileId(anyLong(), anyLong());
    }

    @Test void pointerWhoseVersionCannotBeReadIsAServerErrorNotAnEmptyDocument() {
        WorkProject work = readyWork(WORK, product(PRODUCT, "놋쇠", "1000", null));
        ContentDocument document = document(work, DOCUMENT, 1L, 8L, null);
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.of(document));
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(revisions.findByIdAndDocumentId(8L, DOCUMENT)).thenReturn(Optional.empty());

        assertThatIllegalStateException().isThrownBy(() -> service.document(1L, DOCUMENT)).withMessageContaining("version 8");
    }

    /** A draft with a current but no confirmed version answers {@code confirmedRevision: null} (no read of inputs). */
    @Test void currentWithoutConfirmedVersionMapsOnlyTheCurrentOne() {
        WorkProject work = readyWork(WORK, product(PRODUCT, "놋쇠", "1000", null));
        ContentDocument document = document(work, DOCUMENT, 1L, 8L, null);
        ContentRevision manual = revision(8L, document, 1, RevisionSourceType.MANUAL_EDIT, null);
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.of(document));
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(revisions.findByIdAndDocumentId(8L, DOCUMENT)).thenReturn(Optional.of(manual));

        var detail = service.document(1L, DOCUMENT);
        assertThat(detail.currentRevision().contentRevisionId()).isEqualTo("8");
        assertThat(detail.currentRevision().sourceChanged()).isNull();
        assertThat(detail.confirmedRevision()).isNull();
        verify(jobs, never()).findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any());
        verify(profiles, never()).findById(anyLong());
    }

    /** W1-3-2: an AI draft whose job cannot be read is a server error, never a guessed {@code sourceChanged=false}. */
    @Test void aiDraftWithoutItsJobFailsInsteadOfGuessingSourceChanged() {
        WorkProject work = readyWork(WORK, product(PRODUCT, "놋쇠", "1000", null));
        ContentDocument document = document(work, DOCUMENT, 1L, 8L, null);
        ContentRevision ai = revision(8L, document, 1, RevisionSourceType.AI_GENERATED, null);
        ReflectionTestUtils.setField(ai, "aiJobId", 70L);
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.of(document));
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(revisions.findByIdAndDocumentId(8L, DOCUMENT)).thenReturn(Optional.of(ai));
        when(jobs.findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(List.of());

        assertThatIllegalStateException().as("no guessed sourceChanged=false")
                .isThrownBy(() -> service.document(1L, DOCUMENT)).withMessageContaining("AI job 70");
    }

    // ---- constraint classifier ------------------------------------------------------------------------

    @Test void onlyTheWorkDocumentDuplicateIsRecognized() {
        assertThat(ProductDescriptionService.isWorkDocumentDuplicate(violation(1062, "uq_content_document_work_project"))).isTrue();
        assertThat(ProductDescriptionService.isWorkDocumentDuplicate(
                violation(1062, "content_document.uq_content_document_work_project"))).isTrue();
        assertThat(ProductDescriptionService.isWorkDocumentDuplicate(violation(1062, "x_uq_content_document_work_project"))).isFalse();
        assertThat(ProductDescriptionService.isWorkDocumentDuplicate(violation(1452, "fk_content_document_work_project"))).isFalse();
        assertThat(ProductDescriptionService.isWorkDocumentDuplicate(new IllegalStateException())).isFalse();
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    private void noDocumentFor(WorkProject work) {
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(documents.findProductDescriptionByWorkProjectId(PROFILE, WORK)).thenReturn(Optional.empty());
    }

    private static DataIntegrityViolationException violation(int errorCode, String constraint) {
        return new DataIntegrityViolationException("could not execute statement", new ConstraintViolationException(
                "could not execute statement", new SQLException("Duplicate or FK", "23000", errorCode), constraint));
    }

    private static ApiException apiError(Runnable call) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    /** A DETAIL_PAGE work draft at step 3 with every required value, version 4. */
    private WorkProject readyWork(long id, Product product) {
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "작업",
                "work-key-" + id + "-0000000", "a".repeat(64), CREATED);
        work.changeDraft("유기 그릇 상세페이지", product, "손으로 두드린 결", "사용 장면 중심", 3, CREATED);
        return persisted(work, id, 4L);
    }

    private static WorkProject persisted(WorkProject work, long id, long version) {
        ReflectionTestUtils.setField(work, "workProjectId", id);
        ReflectionTestUtils.setField(work, "version", version);
        return work;
    }

    private static ContentDocument persisted(ContentDocument document, long id, long version) {
        ReflectionTestUtils.setField(document, "contentDocumentId", id);
        ReflectionTestUtils.setField(document, "version", version);
        return document;
    }

    private ContentDocument document(WorkProject work, long id, long version, Long current, Long confirmed) {
        ContentDocument document = persisted(ContentDocument.forProductDescription(work, work.getProduct(), CREATED),
                id, version);
        ReflectionTestUtils.setField(document, "currentRevisionId", current);
        ReflectionTestUtils.setField(document, "confirmedRevisionId", confirmed);
        return document;
    }

    private static ContentRevision revision(long id, ContentDocument document, int no, RevisionSourceType type,
                                            Instant confirmedAt) {
        ContentRevision revision = instance(ContentRevision.class);
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        ReflectionTestUtils.setField(revision, "contentDocument", document);
        ReflectionTestUtils.setField(revision, "revisionNo", no);
        ReflectionTestUtils.setField(revision, "title", "제목");
        ReflectionTestUtils.setField(revision, "body", "본문");
        ReflectionTestUtils.setField(revision, "sourceType", type);
        ReflectionTestUtils.setField(revision, "confirmedAt", confirmedAt);
        ReflectionTestUtils.setField(revision, "createdAt", CREATED);
        return revision;
    }

    private Product product(long id, String material, String price, Instant archivedAt) {
        Product product = new Product(profile, new Product.Content("유기 그릇", material,
                price == null ? null : new BigDecimal(price), null, null, null), "product-key-" + id + "-000000",
                "b".repeat(64), CREATED);
        ReflectionTestUtils.setField(product, "productId", id);
        ReflectionTestUtils.setField(product, "archivedAt", archivedAt);
        return product;
    }

    private static CreatorProfile profile() {
        CreatorProfile profile = instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", PROFILE);
        return profile;
    }

    private static <T> T instance(Class<T> type) {
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
