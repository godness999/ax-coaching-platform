package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.dto.DocumentRevisionMutationResponse;
import com.axcoaching.backend.writing.dto.RevisionCreateRequest;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * W2-4-3(API B14.3 EP-RV-05 12번, B14.8): {@link ProductDescriptionReviewSupport}의 반영 버전 기록 계약을 저장소 mock으로
 * 확인한다. 잠금 조회 재사용, 번호 계산({@code MAX+1}), {@code REVIEW_APPLIED} 필드, INSERT → current 이동 → 문서 flush → 응답
 * 순서, 확정 포인터 보존, 저장 전제조건과 반영 뒤 본문 규칙을 본다. 트랜잭션 상태는 {@link TransactionSynchronizationManager}
 * 스레드 값으로 흉내 내며, 실제 잠금·커밋·롤백은 {@code ProductDescriptionReviewApplicationMysqlTest}가 확인한다.
 */
class ProductDescriptionReviewApplicationTest {
    private static final long PROFILE = CreatorProfile.SINGLETON_ID;
    private static final long WORK = 31L;
    private static final long PRODUCT = 12L;
    private static final long DOCUMENT = 41L;
    private static final Instant CREATED = Instant.parse("2026-12-04T00:00:00Z");
    private static final Instant CONFIRMED = Instant.parse("2026-12-04T01:00:00.123456Z");
    private static final Instant NOW = Instant.parse("2026-12-04T06:00:00.123456789Z");
    private static final String TITLE = "  유기 그릇 ✨\t";
    private static final String SOURCE_BODY = "첫 문장. 두 번째 문장.";

    private final ContentDocumentRepository documents = mock(ContentDocumentRepository.class);
    private final ContentRevisionRepository revisions = mock(ContentRevisionRepository.class);
    private final WorkProjectRepository works = mock(WorkProjectRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final CreatorProfile profile = instanceWithId(CreatorProfile.class, "creatorProfileId", PROFILE);
    private final Product product = product(PRODUCT);
    private final ProductDescriptionSourceChanges sourceChanges = new ProductDescriptionSourceChanges(
            new ProductDescriptionInputReader(mock(CreatorProfileRepository.class), products, works, revisions),
            mock(AiJobRepository.class));
    private final ProductDescriptionService service = new ProductDescriptionService(documents, revisions, works,
            products, sourceChanges, Clock.fixed(NOW, ZoneOffset.UTC), mock(PlatformTransactionManager.class));
    private final ProductDescriptionReviewSupport support = new ProductDescriptionReviewSupport(documents, revisions,
            sourceChanges, mock(ProductDescriptionInputReader.class), service, entityManager);

    /** 기본은 실제 쓰기 트랜잭션 안의 호출이다. 각 테스트가 필요한 경우만 바꾼다. */
    @BeforeEach void writeTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
    }

    @AfterEach void clearTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
    }

    // ---- 잠금 조회 ----------------------------------------------------------------------------------------

    @Test void lockForApplicationReusesTheW1WriteLockOrderWithoutAPlainRead() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 3L, 101L, null);
        lockSetup(work, document);

        var locked = support.lockForApplication(1L, DOCUMENT, WORK);

        assertThat(locked.document()).isSameAs(document);
        var order = inOrder(works, documents);
        order.verify(works).findByIdAndCreatorProfileIdForShare(WORK, PROFILE);
        order.verify(documents).findProductDescriptionByIdForUpdate(PROFILE, DOCUMENT);
        verify(documents, never()).findProductDescriptionById(anyLong(), anyLong());
        verifyNoInteractions(revisions);
        locked.requireVersion(3L);
        locked.requireSameProduct();
        assertThat(code(() -> locked.requireVersion(2L))).isEqualTo(ErrorCode.VERSION_CONFLICT);
    }

    @Test void lockForApplicationRefusesReadOnlyOrMissingTransactionsBeforeAnyLock() {
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        assertThatThrownBy(() -> support.lockForApplication(1L, DOCUMENT, WORK))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("read-only");
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
        TransactionSynchronizationManager.setActualTransactionActive(false);
        assertThatThrownBy(() -> support.lockForApplication(1L, DOCUMENT, WORK))
                .isInstanceOf(IllegalTransactionStateException.class);
        verifyNoInteractions(works, documents, revisions);
    }

    // ---- 정상 기록 ----------------------------------------------------------------------------------------

    /**
     * 현재 글(번호 3)보다 큰 번호(7)가 이력에 있어도 번호는 MAX+1=8이다. 제목은 원문 그대로, 본문은 받은 그대로다. INSERT·flush
     * → current 이동 → 문서 flush 순서이며, 응답은 문서 flush 뒤의 version으로 만든다(flush가 version을 올리는 것을 흉내 냄).
     */
    @Test void recordsAReviewAppliedVersionWithMaxPlusOneAndMovesOnlyTheCurrentPointer() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 5L, 103L, null);
        ContentRevision source = revision(103L, document, 3, RevisionSourceType.MANUAL_EDIT, SOURCE_BODY, null);
        var locked = lockedWith(work, document);
        when(revisions.findByIdAndDocumentId(103L, DOCUMENT)).thenReturn(Optional.of(source));
        when(revisions.findMaxRevisionNo(DOCUMENT)).thenReturn(7);
        List<ContentRevision> inserted = new ArrayList<>();
        when(revisions.saveAndFlush(any(ContentRevision.class))).thenAnswer(call -> {
            ContentRevision created = call.getArgument(0);
            inserted.add(created);
            assertThat(document.getCurrentRevisionId()).as("INSERT 전에는 포인터를 옮기지 않는다").isEqualTo(103L);
            return withId(created, 108L);
        });
        doAnswer(call -> {
            assertThat(document.getCurrentRevisionId()).as("문서 flush 전에 current 이동").isEqualTo(108L);
            ReflectionTestUtils.setField(document, "version", document.getVersion() + 1);
            return null;
        }).when(documents).flush();
        String body = " 고친 첫 문장.\r\n\n두 번째 문장 👍🏽 é\t ";

        DocumentRevisionMutationResponse result = support.recordReviewApplied(locked, 103L, body);

        ContentRevision created = inserted.getFirst();
        assertThat(created.getSourceType()).isEqualTo(RevisionSourceType.REVIEW_APPLIED);
        assertThat(created.getRevisionNo()).isEqualTo(8);
        assertThat(created.getTitle()).isEqualTo(TITLE);
        assertThat(created.getBody()).isEqualTo(body);
        assertThat(created.getAiJobId()).isNull();
        assertThat(created.getCompositionVersion()).isNull();
        assertThat(created.getConfirmedAt()).isNull();
        assertThat(created.getCreatedAt()).isEqualTo(Instant.parse("2026-12-04T06:00:00.123456Z"));
        assertThat(created.getContentDocument()).isSameAs(document);
        var order = inOrder(revisions, documents);
        order.verify(revisions).findByIdAndDocumentId(103L, DOCUMENT);
        order.verify(revisions).findMaxRevisionNo(DOCUMENT);
        order.verify(revisions).saveAndFlush(created);
        order.verify(documents).flush();

        assertThat(document.getCurrentRevisionId()).isEqualTo(108L);
        assertThat(document.getConfirmedRevisionId()).isNull();
        assertThat(document.getUpdatedAt()).isEqualTo(created.getCreatedAt());
        assertThat(source.getBody()).isEqualTo(SOURCE_BODY);
        assertThat(result.document().currentRevisionId()).isEqualTo("108");
        assertThat(result.document().confirmedRevisionId()).isNull();
        assertThat(result.document().version()).as("flush 뒤 version").isEqualTo("6");
        assertThat(result.document().state()).isEqualTo("DRAFT");
        assertThat(result.document().productMatchesWork()).isTrue();
        assertReviewApplied(result.revision(), "108", 8, body);
    }

    /** 기존 확정본(101)과 그 확정 시각은 그대로이고 새 버전은 확정되지 않는다. */
    @Test void keepsTheConfirmedPointerAndItsConfirmedAt() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 4L, 102L, 101L);
        ContentRevision confirmed = revision(101L, document, 1, RevisionSourceType.MANUAL_EDIT, "확정본", CONFIRMED);
        ContentRevision source = revision(102L, document, 2, RevisionSourceType.AI_GENERATED, SOURCE_BODY, null);
        var locked = lockedWith(work, document);
        when(revisions.findByIdAndDocumentId(102L, DOCUMENT)).thenReturn(Optional.of(source));
        when(revisions.findMaxRevisionNo(DOCUMENT)).thenReturn(2);
        when(revisions.saveAndFlush(any(ContentRevision.class))).thenAnswer(call -> withId(call.getArgument(0), 103L));

        var result = support.recordReviewApplied(locked, 102L, "고친 본문.");

        assertThat(document.getConfirmedRevisionId()).isEqualTo(101L);
        assertThat(confirmed.getConfirmedAt()).isEqualTo(CONFIRMED);
        assertThat(source.getConfirmedAt()).isNull();
        assertThat(result.document().confirmedRevisionId()).isEqualTo("101");
        assertThat(result.document().state()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertReviewApplied(result.revision(), "103", 3, "고친 본문.");
        verify(revisions, never()).findAllByIdInAndDocumentId(any(), anyLong());
    }

    /** 원문과 같은 본문이어도 W1 직접 수정의 no-op과 달리 새 버전을 만든다(반복 판정은 coaching 몫). */
    @Test void anUnchangedBodyStillCreatesANewVersion() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 1L, 101L, null);
        var locked = lockedWith(work, document);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(
                revision(101L, document, 1, RevisionSourceType.REVIEW_APPLIED, SOURCE_BODY, null)));
        when(revisions.findMaxRevisionNo(DOCUMENT)).thenReturn(1);
        when(revisions.saveAndFlush(any(ContentRevision.class))).thenAnswer(call -> withId(call.getArgument(0), 102L));

        var result = support.recordReviewApplied(locked, 101L, SOURCE_BODY);

        assertThat(result.revision().contentRevisionId()).isEqualTo("102");
        assertThat(result.revision().revisionNo()).isEqualTo(2);
        verify(revisions).saveAndFlush(any(ContentRevision.class));
        verify(documents).flush();
    }

    // ---- 저장 전제조건 ------------------------------------------------------------------------------------

    @Test void aSourceOfAnotherDocumentIsAPreconditionFailureWithoutWrites() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 2L, 101L, null);
        var locked = lockedWith(work, document);
        when(revisions.findByIdAndDocumentId(999L, DOCUMENT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> support.recordReviewApplied(locked, 999L, "본문"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("999");
        assertNothingWritten(document, 101L, 2L);
    }

    @Test void aSourceThatIsNoLongerCurrentIsAPreconditionFailureWithoutWrites() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 3L, 102L, null);
        var locked = lockedWith(work, document);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(
                revision(101L, document, 1, RevisionSourceType.MANUAL_EDIT, SOURCE_BODY, null)));

        assertThatThrownBy(() -> support.recordReviewApplied(locked, 101L, "본문"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not the current version");
        assertNothingWritten(document, 102L, 3L);
    }

    @Test void aChangedWorkProductIsAPreconditionFailureWithoutWrites() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 2L, 101L, null);
        ReflectionTestUtils.setField(work, "product", product(99L));
        var locked = lockedWith(work, document);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(
                revision(101L, document, 1, RevisionSourceType.MANUAL_EDIT, SOURCE_BODY, null)));

        assertThatThrownBy(() -> support.recordReviewApplied(locked, 101L, "본문"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("product");
        assertNothingWritten(document, 101L, 2L);
    }

    /** 잠금 기록이 없는 문서(잠금 없이 채워졌거나 다른 트랜잭션에서 분리됨)와 작업으로는 쓰지 않는다. */
    @Test void requiresTheDocumentAndWorkLocksOfTheCurrentPersistenceContext() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 2L, 101L, null);
        var locked = lockedWith(work, document);

        for (LockModeType weak : List.of(LockModeType.NONE, LockModeType.OPTIMISTIC, LockModeType.PESSIMISTIC_READ)) {
            when(entityManager.getLockMode(document)).thenReturn(weak);
            assertThatThrownBy(() -> support.recordReviewApplied(locked, 101L, "본문"))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("document is held with " + weak);
        }
        when(entityManager.getLockMode(document)).thenThrow(new IllegalArgumentException("not managed"));
        assertThatThrownBy(() -> support.recordReviewApplied(locked, 101L, "본문"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not locked in the current transaction");

        doReturn(LockModeType.PESSIMISTIC_WRITE).when(entityManager).getLockMode(document);
        when(entityManager.getLockMode(work)).thenReturn(LockModeType.NONE);
        assertThatThrownBy(() -> support.recordReviewApplied(locked, 101L, "본문"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("work draft is held with NONE");
        verify(revisions, never()).findByIdAndDocumentId(anyLong(), anyLong());
        assertNothingWritten(document, 101L, 2L);
    }

    @Test void refusesReadOnlyOrMissingTransactionsWithoutWrites() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 2L, 101L, null);
        var locked = lockedWith(work, document);

        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        assertThatThrownBy(() -> support.recordReviewApplied(locked, 101L, "본문"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("read-only");
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
        TransactionSynchronizationManager.setActualTransactionActive(false);
        assertThatThrownBy(() -> support.recordReviewApplied(locked, 101L, "본문"))
                .isInstanceOf(IllegalTransactionStateException.class);
        verify(revisions, never()).findByIdAndDocumentId(anyLong(), anyLong());
        assertNothingWritten(document, 101L, 2L);
    }

    // ---- 반영 뒤 본문 규칙 ---------------------------------------------------------------------------------

    @Test void invalidBodiesAre422OnTheBodyFieldWithoutWrites() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 2L, 101L, null);
        var locked = lockedWith(work, document);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(
                revision(101L, document, 1, RevisionSourceType.MANUAL_EDIT, SOURCE_BODY, null)));

        List<String> invalid = List.of("", " \n\t\r ", "　", "가".repeat(50_001), "a\uD83Db", "a\uDC4Db", "끝\uD83D");
        for (String body : invalid) {
            ApiException error = apiError(() -> support.recordReviewApplied(locked, 101L, body));
            assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
            assertThat(error.fieldErrors()).extracting(ApiError.FieldError::field).containsExactly("body");
        }
        assertThatThrownBy(() -> support.recordReviewApplied(locked, 101L, null)).isInstanceOf(NullPointerException.class);
        assertNothingWritten(document, 101L, 2L);
    }

    /** 경계값(UTF-16 50,000, UTF-8 150,000바이트)과 서로게이트 쌍은 그대로 저장한다. 자르거나 trim하지 않는다. */
    @Test void boundaryBodiesAreStoredExactly() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 2L, 101L, null);
        var locked = lockedWith(work, document);
        when(revisions.findByIdAndDocumentId(101L, DOCUMENT)).thenReturn(Optional.of(
                revision(101L, document, 1, RevisionSourceType.MANUAL_EDIT, SOURCE_BODY, null)));
        when(revisions.findMaxRevisionNo(DOCUMENT)).thenReturn(1);
        when(revisions.saveAndFlush(any(ContentRevision.class))).thenAnswer(call -> withId(call.getArgument(0), 102L));
        String longest = "가".repeat(49_998) + "😀";

        var result = support.recordReviewApplied(locked, 101L, longest);

        assertThat(longest.length()).isEqualTo(RevisionCreateRequest.BODY_MAX_LENGTH);
        assertThat(result.revision().body()).isEqualTo(longest);
    }

    /** 공통화한 본문 규칙은 EP-WR-08 요청 검사와 같은 판정·문구다(W1 오류 계약 회귀). */
    @Test void theSharedBodyRuleMatchesTheW1RequestValidation() {
        for (String body : List.of("", "  ", "가".repeat(50_001), "a\uD83D", "정상 본문", "가".repeat(50_000))) {
            ApiException fromRequest = catchApi(() -> new RevisionCreateRequest("0", "제목", body).toCommand());
            ApiException fromRule = catchApi(() -> RevisionCreateRequest.requireValidBody(body));
            if (fromRequest == null) {
                assertThat(fromRule).as(body.length() + "자").isNull();
            } else {
                assertThat(fromRule).isNotNull();
                assertThat(fromRule.code()).isEqualTo(fromRequest.code());
                assertThat(fromRule.fieldErrors()).isEqualTo(fromRequest.fieldErrors());
            }
        }
        ApiException missing = catchApi(() -> RevisionCreateRequest.requireValidBody(null));
        assertThat(missing.fieldErrors()).containsExactly(
                new ApiError.FieldError("body", "VALIDATION_FAILED", "필수 항목이에요."));
    }

    // ---- 반복 응답용 조회 ----------------------------------------------------------------------------------

    /** 과거 반영 버전은 current로 되돌리지 않고 지금 포인터로 표시한다. 아무것도 쓰지 않는다. */
    @Test void appliedRevisionResponseUsesTheCurrentPointersAndWritesNothing() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 7L, 105L, 103L);
        ContentRevision applied = revision(103L, document, 3, RevisionSourceType.REVIEW_APPLIED, "반영 본문", CONFIRMED);
        var locked = lockedWith(work, document);
        when(revisions.findByIdAndDocumentId(103L, DOCUMENT)).thenReturn(Optional.of(applied));

        ContentRevisionResponse response = support.appliedRevisionResponse(locked, 103L);

        assertThat(response.sourceType()).isEqualTo("REVIEW_APPLIED");
        assertThat(response.isCurrent()).isFalse();
        assertThat(response.isLatestConfirmed()).isTrue();
        assertThat(response.sourceChanged()).isNull();
        assertThat(response.aiJobId()).isNull();
        assertThat(locked.documentResponse().currentRevisionId()).isEqualTo("105");
        assertThat(locked.documentResponse().version()).isEqualTo("7");
        assertNothingWritten(document, 105L, 7L);
    }

    @Test void appliedRevisionResponseRejectsMissingOrNonAppliedVersions() {
        WorkProject work = work(PRODUCT);
        ContentDocument document = document(work, 7L, 105L, null);
        var locked = lockedWith(work, document);
        when(revisions.findByIdAndDocumentId(104L, DOCUMENT)).thenReturn(Optional.empty());
        when(revisions.findByIdAndDocumentId(105L, DOCUMENT)).thenReturn(Optional.of(
                revision(105L, document, 5, RevisionSourceType.MANUAL_EDIT, "직접", null)));

        assertThatThrownBy(() -> support.appliedRevisionResponse(locked, 104L))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("missing");
        assertThatThrownBy(() -> support.appliedRevisionResponse(locked, 105L))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not REVIEW_APPLIED");
        when(entityManager.getLockMode(document)).thenReturn(LockModeType.NONE);
        assertThatThrownBy(() -> support.appliedRevisionResponse(locked, 105L)).isInstanceOf(IllegalStateException.class);
    }

    // ---- fixtures ----------------------------------------------------------------------------------------

    /** 잠금 조회가 {@code work}·{@code document}를 돌려주고, 영속성 컨텍스트가 두 잠금을 기록한 상태다. */
    private ProductDescriptionReviewSupport.LockedTarget lockedWith(WorkProject work, ContentDocument document) {
        lockSetup(work, document);
        when(entityManager.getLockMode(document)).thenReturn(LockModeType.PESSIMISTIC_WRITE);
        when(entityManager.getLockMode(work)).thenReturn(LockModeType.PESSIMISTIC_READ);
        return support.lockForApplication(1L, DOCUMENT, WORK);
    }

    private void lockSetup(WorkProject work, ContentDocument document) {
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(work));
        when(documents.findProductDescriptionByIdForUpdate(PROFILE, DOCUMENT)).thenReturn(Optional.of(document));
    }

    private void assertNothingWritten(ContentDocument document, Long current, long version) {
        verify(revisions, never()).findMaxRevisionNo(anyLong());
        verify(revisions, never()).saveAndFlush(any());
        verify(documents, never()).flush();
        assertThat(document.getCurrentRevisionId()).isEqualTo(current);
        assertThat(document.getVersion()).isEqualTo(version);
        assertThat(document.getUpdatedAt()).isEqualTo(CREATED);
    }

    private static void assertReviewApplied(ContentRevisionResponse revision, String id, int no, String body) {
        assertThat(revision.contentRevisionId()).isEqualTo(id);
        assertThat(revision.contentDocumentId()).isEqualTo(String.valueOf(DOCUMENT));
        assertThat(revision.revisionNo()).isEqualTo(no);
        assertThat(revision.title()).isEqualTo(TITLE);
        assertThat(revision.body()).isEqualTo(body);
        assertThat(revision.sourceType()).isEqualTo("REVIEW_APPLIED");
        assertThat(revision.aiJobId()).isNull();
        assertThat(revision.sourceChanged()).isNull();
        assertThat(revision.confirmedAt()).isNull();
        assertThat(revision.createdAt()).isEqualTo("2026-12-04T06:00:00.123456Z");
        assertThat(revision.isCurrent()).isTrue();
        assertThat(revision.isLatestConfirmed()).isFalse();
    }

    private WorkProject work(Long productId) {
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "작업",
                "work-key-31-0000000", "a".repeat(64), CREATED);
        ReflectionTestUtils.setField(work, "workProjectId", WORK);
        ReflectionTestUtils.setField(work, "version", 4L);
        ReflectionTestUtils.setField(work, "product", productId == PRODUCT ? product : product(productId));
        return work;
    }

    /** {@link #PRODUCT}로 만든 W1 문서. 포인터와 version은 잠금 조회한 행의 값이다. */
    private ContentDocument document(WorkProject work, long version, Long current, Long confirmed) {
        ContentDocument document = ContentDocument.forProductDescription(work, product, CREATED);
        ReflectionTestUtils.setField(document, "contentDocumentId", DOCUMENT);
        ReflectionTestUtils.setField(document, "version", version);
        ReflectionTestUtils.setField(document, "currentRevisionId", current);
        ReflectionTestUtils.setField(document, "confirmedRevisionId", confirmed);
        return document;
    }

    private static ContentRevision revision(long id, ContentDocument document, int no, RevisionSourceType type,
                                            String body, Instant confirmedAt) {
        ContentRevision revision = switch (type) {
            case MANUAL_EDIT -> ContentRevision.manualEdit(document, no, TITLE, body, CREATED);
            case AI_GENERATED -> ContentRevision.aiGenerated(document, no, TITLE, body, 900L + id, CREATED);
            case REVIEW_APPLIED -> ContentRevision.reviewApplied(document, no, TITLE, body, CREATED);
            default -> throw new IllegalArgumentException(type.name());
        };
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        ReflectionTestUtils.setField(revision, "confirmedAt", confirmedAt);
        return revision;
    }

    private static ContentRevision withId(ContentRevision revision, long id) {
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

    private static ApiException catchApi(Runnable call) {
        Throwable thrown = catchThrowable(call::run);
        if (thrown == null) return null;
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
