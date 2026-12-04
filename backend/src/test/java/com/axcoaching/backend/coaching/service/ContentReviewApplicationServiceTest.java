package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.dto.ApplySuggestionsCommand;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.coaching.repository.ContentReviewRepository;
import com.axcoaching.backend.coaching.repository.ContentReviewSuggestionRepository;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.dto.ContentDocumentResponse;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.dto.DocumentRevisionMutationResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.Source;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport.LockedTarget;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

/**
 * W2-4-4(API B14.3 EP-RV-05): {@link ContentReviewApplicationService}의 사전 읽기 404, 잠금 순서, 반복 판정, 오류 우선순위,
 * 치환 결과와 writing 계약 호출, 제안 상태 변경, 커밋·롤백을 저장소·writing mock으로 확인한다. 사전 읽기의 엔티티와 쓰기의 잠금
 * 엔티티는 실제 두 트랜잭션처럼 다른 인스턴스이며, 판정이 잠금으로 읽은 값만 쓰는지 본다. 실제 잠금·스냅샷·커밋은
 * {@code ContentReviewApplicationServiceMysqlTest}가 확인한다.
 */
class ContentReviewApplicationServiceTest {
    private static final Instant T0 = Instant.parse("2026-12-04T01:00:00.123456Z");
    private static final Instant NOW = Instant.parse("2026-12-04T06:00:00.123456789Z");
    private static final long REVIEW = 71L;
    private static final long JOB = 501L;
    private static final long DOCUMENT = 41L;
    private static final long WORK = 31L;
    private static final long PRODUCT = 12L;
    private static final long SOURCE = 101L;
    private static final long NEW_REVISION = 102L;
    private static final String TITLE = "유기 그릇";
    private static final String BODY = "첫 문장. 두 번째 문장. 세 번째 문장.";
    private static final String[] ORIGINALS = {"첫 문장.", "두 번째 문장.", "세 번째 문장."};
    private static final String[] REPLACEMENTS = {"처음으로 길게 고친 문장.", "둘.", "셋째 문장."};

    private final ContentReviewRepository reviews = mock(ContentReviewRepository.class);
    private final ContentReviewSuggestionRepository suggestionRepository = mock(ContentReviewSuggestionRepository.class);
    private final AiJobRepository jobs = mock(AiJobRepository.class);
    private final ProductDescriptionReviewSupport writing = mock(ProductDescriptionReviewSupport.class);
    private final LockedTarget locked = mock(LockedTarget.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    /** 사전 읽기(읽기 전용)와 쓰기 트랜잭션을 구분한다. 커밋·롤백 검증은 쓰기 트랜잭션 기준이다. */
    private final TransactionStatus readTransaction = mock(TransactionStatus.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);
    private final ContentReviewApplicationService service = new ContentReviewApplicationService(reviews,
            suggestionRepository, jobs, writing, Clock.fixed(NOW, ZoneOffset.UTC), transactions);

    private ContentDocument document;
    private ContentRevision source;
    private ContentReview review;
    /** 잠금 조회가 돌려주는 최신 제안(쓰기 트랜잭션의 엔티티). ID 701·702·703 = 순번 1·2·3. */
    private final Map<Long, ContentReviewSuggestion> lockedRows = new LinkedHashMap<>();
    private final Map<Long, Long> versionsBeforeFlush = new HashMap<>();
    private String currentHash;
    private final AtomicReference<String> recordedBody = new AtomicReference<>();

    @BeforeEach void setUp() {
        when(transactions.getTransaction(any())).thenAnswer(call ->
                ((TransactionDefinition) call.getArgument(0)).isReadOnly() ? readTransaction : transaction);
        document = document(3L, SOURCE, null);
        source = revision(ContentRevision.manualEdit(document, 1, TITLE, BODY, T0), SOURCE);
        review = review();
        ProductDescriptionInputs inputs = inputs("놋쇠");
        currentHash = inputs.inputHash();
        AiJob job = reviewJob(inputs, BODY);
        for (int i = 1; i <= 3; i++) {
            lockedRows.put(700L + i, suggestion(i, 0L));
        }

        when(reviews.findById(REVIEW)).thenReturn(Optional.of(review));
        when(jobs.findById(JOB)).thenReturn(Optional.of(job));
        when(writing.documentIdOfRevision(SOURCE)).thenReturn(Optional.of(DOCUMENT));
        when(writing.findDocument(1L, DOCUMENT)).thenReturn(Optional.of(document));
        when(suggestionRepository.findAllByReviewIdAndSuggestionIdIn(eq(REVIEW), any())).thenAnswer(call -> {
            Collection<Long> ids = call.getArgument(1);
            List<ContentReviewSuggestion> found = new ArrayList<>();
            for (long id : ids) {
                // 사전 읽기는 별도 인스턴스(잠금 행과 다른 객체)를 돌려준다.
                if (lockedRows.containsKey(id)) found.add(suggestion(lockedRows.get(id).getSequenceNo(), 9L));
            }
            return found;
        });
        when(suggestionRepository.findByIdForUpdate(anyLong()))
                .thenAnswer(call -> Optional.ofNullable(lockedRows.get((Long) call.getArgument(0))));
        when(suggestionRepository.findAllByReviewIdAndAppliedRevisionId(eq(REVIEW), anyLong())).thenAnswer(call -> {
            long revisionId = call.getArgument(1);
            return lockedRows.values().stream().filter(s -> Long.valueOf(revisionId).equals(s.getAppliedRevisionId())).toList();
        });
        doAnswer(call -> {
            // JPA @Version 증가를 흉내 낸다: 이번 트랜잭션에서 APPLIED가 된 행만 +1.
            for (ContentReviewSuggestion s : lockedRows.values()) {
                Long before = versionsBeforeFlush.get(s.getContentReviewSuggestionId());
                if (before != null && s.getDecision() == SuggestionDecision.APPLIED && s.getVersion().equals(before)) {
                    ReflectionTestUtils.setField(s, "version", before + 1);
                }
            }
            return null;
        }).when(suggestionRepository).flush();

        when(writing.lockForApplication(1L, DOCUMENT, WORK)).thenAnswer(call -> {
            lockedRows.values().forEach(s -> versionsBeforeFlush.put(s.getContentReviewSuggestionId(), s.getVersion()));
            return locked;
        });
        when(locked.document()).thenAnswer(call -> document);
        doAnswer(call -> {
            long expected = call.getArgument(0);
            if (expected != document.getVersion()) throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(),
                    Map.of("resourceType", "CONTENT_DOCUMENT"));
            return null;
        }).when(locked).requireVersion(anyLong());
        when(locked.documentResponse()).thenAnswer(call -> ContentDocumentResponse.from(document, PRODUCT));
        when(writing.requireRevision(any(), eq(SOURCE))).thenAnswer(call -> source);
        when(writing.currentInputHash(any())).thenAnswer(call -> currentHash);
        when(writing.recordReviewApplied(eq(locked), eq(SOURCE), anyString())).thenAnswer(call -> {
            recordedBody.set(call.getArgument(2));
            ContentRevision created = revision(ContentRevision.reviewApplied(document, 2, TITLE, call.getArgument(2), NOW),
                    NEW_REVISION);
            ReflectionTestUtils.setField(document, "currentRevisionId", NEW_REVISION);
            ReflectionTestUtils.setField(document, "version", document.getVersion() + 1);
            return new DocumentRevisionMutationResponse(ContentDocumentResponse.from(document, PRODUCT),
                    ContentRevisionResponse.from(created, document, null));
        });
        when(writing.appliedRevisionResponse(eq(locked), anyLong())).thenAnswer(call -> {
            long id = call.getArgument(1);
            ContentRevision applied = revision(ContentRevision.reviewApplied(document, 2, TITLE, "반영 본문", T0), id);
            return ContentRevisionResponse.from(applied, document, null);
        });
    }

    // ---- A. 정상 반영 -----------------------------------------------------------------------------------

    @Test void appliesOneTwoOrThreeSuggestionsFromTheBackAndRecordsThemTogether() {
        var one = service.apply(1L, REVIEW, command(3, item(702, 0)));
        assertThat(one.created()).isTrue();
        assertThat(recordedBody.get()).isEqualTo("첫 문장. 둘. 세 번째 문장.");
        assertApplied(one.result().suggestions(), 702);
        verify(transactions).commit(transaction);
    }

    @Test void appliesThreeSuggestionsInRequestOrderUnrelatedToPositionsAndAnswersInSequenceOrder() {
        var result = service.apply(1L, REVIEW, command(3, item(703, 0), item(701, 0), item(702, 0)));

        assertThat(result.created()).isTrue();
        assertThat(recordedBody.get()).isEqualTo("처음으로 길게 고친 문장. 둘. 셋째 문장.");
        verify(writing, times(1)).recordReviewApplied(eq(locked), eq(SOURCE), anyString());
        assertApplied(result.result().suggestions(), 701, 702, 703);
        assertThat(result.result().suggestions()).extracting(s -> s.sequenceNo()).containsExactly(1, 2, 3);
        assertThat(lockedRows.values()).allSatisfy(s -> {
            assertThat(s.getDecidedAt()).as("한 번의 반영은 같은 결정 시각").isEqualTo(Instant.parse("2026-12-04T06:00:00.123456Z"));
            assertThat(s.getVersion()).isEqualTo(1L);
        });
        assertThat(result.result().document().currentRevisionId()).isEqualTo("102");
        assertThat(result.result().document().version()).isEqualTo("4");
        assertThat(result.result().revision().sourceType()).isEqualTo("REVIEW_APPLIED");
        var order = inOrder(writing, suggestionRepository, transactions);
        order.verify(writing).recordReviewApplied(eq(locked), eq(SOURCE), anyString());
        order.verify(suggestionRepository).flush();
        order.verify(transactions).commit(transaction);
    }

    @Test void deferredSuggestionsMayBeAppliedExplicitlyAndUnselectedOnesStayAsTheyAre() {
        lockedRows.get(701L).changeDecision(SuggestionDecision.DEFERRED, T0);
        lockedRows.get(703L).changeDecision(SuggestionDecision.DEFERRED, T0);
        ContentReviewSuggestion unselected = lockedRows.get(703L);
        Instant unselectedDecidedAt = unselected.getDecidedAt();

        var result = service.apply(1L, REVIEW, command(3, item(701, 0), item(702, 0)));

        assertApplied(result.result().suggestions(), 701, 702);
        assertThat(recordedBody.get()).isEqualTo("처음으로 길게 고친 문장. 둘. 세 번째 문장.");
        assertThat(unselected.getDecision()).isEqualTo(SuggestionDecision.DEFERRED);
        assertThat(unselected.getDecidedAt()).isEqualTo(unselectedDecidedAt);
        assertThat(unselected.getVersion()).isZero();
        verify(suggestionRepository, never()).findByIdForUpdate(703L);
    }

    // ---- A. 사전 읽기 404 ---------------------------------------------------------------------------------

    @Test void unknownReviewsNonW1DocumentsAndForeignOrMissingSuggestionsAre404WithoutAWriteTransaction() {
        when(reviews.findById(999L)).thenReturn(Optional.empty());
        assertThat(code(() -> service.apply(1L, 999L, command(3, item(701, 0))))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        when(writing.findDocument(1L, DOCUMENT)).thenReturn(Optional.empty());
        assertThat(code(() -> service.apply(1L, REVIEW, command(3, item(701, 0))))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        when(writing.findDocument(1L, DOCUMENT)).thenReturn(Optional.of(document));

        assertThat(code(() -> service.apply(1L, REVIEW, command(3, item(701, 0), item(799, 0)))))
                .as("없는 제안·다른 검토의 제안은 조회 결과에 없다").isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        verify(writing, never()).lockForApplication(anyLong(), anyLong(), anyLong());
        verify(suggestionRepository, never()).findByIdForUpdate(anyLong());
        verify(transactions, times(3)).getTransaction(any());          // 사전 읽기 트랜잭션만
    }

    @Test void aSourceVersionWithoutItsDocumentIsADataErrorNotA404() {
        when(writing.documentIdOfRevision(SOURCE)).thenReturn(Optional.empty());
        Throwable thrown = catchThrowable(() -> service.apply(1L, REVIEW, command(3, item(701, 0))));
        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining("is missing");
    }

    @Test void aLockedRowOfAnotherReviewIs404() {
        ContentReview other = ContentReview.create(SOURCE, JOB, "다른 검토", null, null, T0);
        ReflectionTestUtils.setField(other, "contentReviewId", 72L);
        ReflectionTestUtils.setField(lockedRows.get(702L), "contentReview", other);
        assertThat(code(() -> service.apply(1L, REVIEW, command(3, item(702, 0))))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertNothingWritten();
    }

    // ---- A. 잠금 순서와 첫 일반 읽기 ---------------------------------------------------------------------------

    /** 작업·문서 잠금 → 제안 ID 오름차순 잠금(요청 순서 무관) → 그 뒤에야 일반 읽기(검토·작업·원문·현재 입력). */
    @Test void locksWorkDocumentThenSuggestionsInAscendingIdOrderBeforeAnyPlainRead() {
        service.apply(1L, REVIEW, command(3, item(703, 0), item(701, 0), item(702, 0)));

        var order = inOrder(writing, suggestionRepository, reviews, jobs);
        order.verify(writing).lockForApplication(1L, DOCUMENT, WORK);
        order.verify(suggestionRepository).findByIdForUpdate(701L);
        order.verify(suggestionRepository).findByIdForUpdate(702L);
        order.verify(suggestionRepository).findByIdForUpdate(703L);
        order.verify(reviews).findById(REVIEW);
        order.verify(jobs).findById(JOB);
        order.verify(writing).requireRevision(any(), eq(SOURCE));
        order.verify(writing).currentInputHash(any());
        order.verify(writing).recordReviewApplied(eq(locked), eq(SOURCE), anyString());
        verify(reviews, times(2)).findById(REVIEW);                    // 사전 읽기 1 + 쓰기 1
        verify(writing, never()).writeTarget(anyLong(), anyLong());                // 사전 읽기에서 작업 ID를 얻어 중복 조회 없음
    }

    // ---- A. 반복 판정 -----------------------------------------------------------------------------------

    /** 최초 집합과 같은 반복: 요청 순서·오래된 version·바뀐 현재 글과 무관하게 아무것도 쓰지 않는다. */
    @Test void anExactRepeatAnswersWithoutWritingEvenWithStaleVersionsAndAMovedCurrentPointer() {
        markApplied(105L, 701, 702);
        ReflectionTestUtils.setField(document, "currentRevisionId", 109L);   // 반영 뒤 다른 저장
        currentHash = "f".repeat(64);                                         // 근거도 바뀜

        var result = service.apply(1L, REVIEW, command(0, item(702, 0), item(701, 0)));

        assertThat(result.created()).isFalse();
        assertThat(result.result().revision().contentRevisionId()).isEqualTo("105");
        assertThat(result.result().revision().isCurrent()).isFalse();
        assertThat(result.result().document().currentRevisionId()).isEqualTo("109");
        assertThat(result.result().document().version()).isEqualTo("3");
        assertThat(result.result().suggestions()).extracting(s -> s.contentReviewSuggestionId()).containsExactly("701", "702");
        assertThat(lockedRows.get(701L).getVersion()).isEqualTo(1L);
        verify(writing).appliedRevisionResponse(locked, 105L);
        verify(locked, never()).requireVersion(anyLong());
        verify(locked, never()).requireSameProduct();
        verify(writing, never()).currentInputHash(any());
        assertNothingWritten();
        verify(transactions).commit(transaction);
    }

    @Test void subsetsSupersetsAndMixedVersionsAreAlreadyAppliedWithSortedDistinctDetails() {
        markApplied(105L, 701, 702);

        ApiException subset = apiError(() -> service.apply(1L, REVIEW, command(3, item(702, 1))));
        assertAlreadyApplied(subset, List.of("702"), List.of("105"));

        ApiException superset = apiError(() -> service.apply(1L, REVIEW, command(3, item(703, 0), item(702, 1), item(701, 1))));
        assertAlreadyApplied(superset, List.of("701", "702"), List.of("105"));

        ReflectionTestUtils.setField(lockedRows.get(703L), "decision", SuggestionDecision.APPLIED);
        ReflectionTestUtils.setField(lockedRows.get(703L), "appliedRevisionId", 104L);
        ApiException mixed = apiError(() -> service.apply(1L, REVIEW, command(3, item(703, 1), item(701, 1))));
        assertAlreadyApplied(mixed, List.of("701", "703"), List.of("104", "105"));

        assertNothingWritten();
    }

    // ---- B. 오류 우선순위 ---------------------------------------------------------------------------------

    @Test void alreadyAppliedWinsOverTheDocumentVersion() {
        markApplied(105L, 701);
        assertThat(code(() -> service.apply(1L, REVIEW, command(0, item(701, 5), item(702, 7)))))
                .isEqualTo(ErrorCode.SUGGESTION_ALREADY_APPLIED);
        assertNothingWritten();
    }

    @Test void theDocumentVersionWinsOverSuggestionVersions() {
        ApiException error = apiError(() -> service.apply(1L, REVIEW, command(2, item(701, 5))));
        assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(error.details()).containsEntry("resourceType", "CONTENT_DOCUMENT");
        assertNothingWritten();
    }

    /** 제안 version은 작업 상품보다 먼저이며, 여러 개가 어긋나면 요청에 적힌 순서의 첫 불일치를 알린다. */
    @Test void suggestionVersionsWinOverTheProductAndReportTheFirstMismatchInRequestOrder() {
        doThrow(new ApiException(ErrorCode.WORK_PRODUCT_CHANGED)).when(locked).requireSameProduct();
        ReflectionTestUtils.setField(lockedRows.get(701L), "version", 4L);
        ReflectionTestUtils.setField(lockedRows.get(703L), "version", 6L);

        ApiException error = apiError(() -> service.apply(1L, REVIEW, command(3, item(703, 0), item(701, 0))));

        assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(error.details()).isEqualTo(Map.of(
                "resourceType", "CONTENT_REVIEW_SUGGESTION", "resourceId", "703", "currentVersion", "6"));
        assertNothingWritten();
    }

    @Test void theProductWinsOverTheCurrentRevision() {
        doThrow(new ApiException(ErrorCode.WORK_PRODUCT_CHANGED)).when(locked).requireSameProduct();
        ReflectionTestUtils.setField(document, "currentRevisionId", 109L);
        assertThat(code(() -> service.apply(1L, REVIEW, command(3, item(701, 0))))).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertNothingWritten();
    }

    @Test void theCurrentRevisionWinsOverTheInputHash() {
        ReflectionTestUtils.setField(document, "currentRevisionId", 109L);
        currentHash = "f".repeat(64);
        assertThat(code(() -> service.apply(1L, REVIEW, command(3, item(701, 0))))).isEqualTo(ErrorCode.CURRENT_REVISION_CHANGED);
        verify(writing, never()).currentInputHash(any());
        assertNothingWritten();
    }

    @Test void theInputHashWinsOverTheRanges() {
        currentHash = "f".repeat(64);
        ReflectionTestUtils.setField(lockedRows.get(701L), "originalText", "어긋난 발췌");
        assertThat(code(() -> service.apply(1L, REVIEW, command(3, item(701, 0))))).isEqualTo(ErrorCode.REVIEW_SOURCE_CHANGED);
        assertNothingWritten();
    }

    /** 문서 version만 검토 때와 다른 것(확정 등)은 막지 않는다. 스냅샷의 version과 비교하지 않는다. */
    @Test void aDifferentDocumentVersionThanAtReviewTimeIsNotASourceChange() {
        ReflectionTestUtils.setField(document, "version", 9L);
        assertThat(service.apply(1L, REVIEW, command(9, item(701, 0))).created()).isTrue();
    }

    @Test void theRangesWinOverTheFinalBody() {
        ReflectionTestUtils.setField(lockedRows.get(701L), "endOffset", 6);
        assertThat(code(() -> service.apply(1L, REVIEW, command(3, item(701, 0), item(702, 0)))))
                .as("701(0~6)과 702(6~)는 맞닿지만 701 발췌가 맞지 않음").isEqualTo(ErrorCode.SUGGESTION_RANGE_INVALID);
        assertNothingWritten();
    }

    @Test void overlappingSelectedRangesAreRejectedBeforeAnyWrite() {
        ReflectionTestUtils.setField(lockedRows.get(702L), "startOffset", 4);
        ReflectionTestUtils.setField(lockedRows.get(702L), "originalText", BODY.substring(4, 14));
        assertThat(code(() -> service.apply(1L, REVIEW, command(3, item(701, 0), item(702, 0)))))
                .isEqualTo(ErrorCode.SUGGESTION_RANGE_INVALID);
        assertNothingWritten();
    }

    /** 최종 본문 규칙 위반(writing 계약의 422)은 제안 상태를 바꾸지 않고 롤백한다. */
    @Test void anInvalidFinalBodyLeavesTheSuggestionsUntouched() {
        when(writing.recordReviewApplied(eq(locked), eq(SOURCE), anyString())).thenThrow(new ApiException(
                ErrorCode.VALIDATION_FAILED, List.of(new ApiError.FieldError("body", "VALIDATION_FAILED", "x")), Map.of()));
        ApiException error = apiError(() -> service.apply(1L, REVIEW, command(3, item(701, 0))));
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).extracting(ApiError.FieldError::field).containsExactly("body");
        assertThat(lockedRows.get(701L).getDecision()).isEqualTo(SuggestionDecision.PENDING);
        verify(suggestionRepository, never()).flush();
        verify(transactions).rollback(transaction);
    }

    /** 저장된 스냅샷 자체의 결함은 500(IllegalStateException)이며 REVIEW_SOURCE_CHANGED로 숨기지 않는다. */
    @Test void snapshotIntegrityFailuresAreServerErrors() {
        AiJob running = AiJob.accept(1L, AiJobPurpose.CONTENT_REVIEW, PRODUCT, "apply-test-job-running-0000", "d".repeat(64),
                snapshot(inputs("놋쇠"), BODY).canonicalJson(), 1, "content-review-template-v1", "mock", "depth", T0);
        ReflectionTestUtils.setField(running, "aiJobId", JOB);
        when(jobs.findById(JOB)).thenReturn(Optional.of(running));
        currentHash = "f".repeat(64);
        assertServerError(() -> service.apply(1L, REVIEW, command(3, item(701, 0))), "not SUCCEEDED");

        when(jobs.findById(JOB)).thenReturn(Optional.of(reviewJob(inputs("놋쇠"), BODY + " 다른 사본")));
        assertServerError(() -> service.apply(1L, REVIEW, command(3, item(701, 0))), "differs from source");

        AiJob wrongPurpose = AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, PRODUCT, "apply-test-job-purpose-000",
                "d".repeat(64), "{}", 1, "product-description-template-v1", "mock", "depth", T0);
        ReflectionTestUtils.setField(wrongPurpose, "aiJobId", JOB);
        when(jobs.findById(JOB)).thenReturn(Optional.of(wrongPurpose));
        assertServerError(() -> service.apply(1L, REVIEW, command(3, item(701, 0))), "not a content review job");
        assertNothingWritten();
    }

    // ---- 원자성 ------------------------------------------------------------------------------------------

    /** writing 기록 뒤 제안 flush가 실패하면 성공으로 돌려주지 않고 트랜잭션을 롤백한다. */
    @Test void aFailureAfterTheWritingStepRollsBackTheWholeTransaction() {
        doThrow(new IllegalStateException("suggestion flush failed")).when(suggestionRepository).flush();
        Throwable thrown = catchThrowable(() -> service.apply(1L, REVIEW, command(3, item(701, 0))));
        assertThat(thrown).hasMessageContaining("suggestion flush failed");
        verify(writing).recordReviewApplied(eq(locked), eq(SOURCE), anyString());
        verify(transactions).rollback(transaction);
        verify(transactions, never()).commit(transaction);
    }

    /** 응답 불변조건 위반(반영 버전이 아닌 revision)도 500이며 롤백된다. */
    @Test void aResponseInvariantFailureRollsBack() {
        when(writing.recordReviewApplied(eq(locked), eq(SOURCE), anyString())).thenAnswer(call -> {
            ContentRevision wrong = revision(ContentRevision.manualEdit(document, 2, TITLE, "본문", NOW), NEW_REVISION);
            ReflectionTestUtils.setField(document, "currentRevisionId", NEW_REVISION);
            return new DocumentRevisionMutationResponse(ContentDocumentResponse.from(document, PRODUCT),
                    ContentRevisionResponse.from(wrong, document, null));
        });
        Throwable thrown = catchThrowable(() -> service.apply(1L, REVIEW, command(3, item(701, 0))));
        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining("not a review applied version");
        verify(transactions).rollback(transaction);
        verify(transactions, never()).commit(transaction);
    }

    // ---- fixtures ----------------------------------------------------------------------------------------

    private void assertNothingWritten() {
        verify(writing, never()).recordReviewApplied(any(), anyLong(), anyString());
        verify(suggestionRepository, never()).flush();
        for (ContentReviewSuggestion s : lockedRows.values()) {
            if (s.getAppliedRevisionId() == null) {
                assertThat(s.getDecision()).isNotEqualTo(SuggestionDecision.APPLIED);
            }
        }
    }

    private void assertApplied(List<com.axcoaching.backend.coaching.dto.ContentReviewSuggestionResponse> responses,
                               long... ids) {
        assertThat(responses).extracting(r -> r.contentReviewSuggestionId())
                .containsExactly(java.util.Arrays.stream(ids).mapToObj(String::valueOf).toArray(String[]::new));
        assertThat(responses).allSatisfy(r -> {
            assertThat(r.decision()).isEqualTo("APPLIED");
            assertThat(r.appliedRevisionId()).isEqualTo("102");
            assertThat(r.version()).isEqualTo("1");
        });
    }

    private static void assertAlreadyApplied(ApiException error, List<String> suggestionIds, List<String> revisionIds) {
        assertThat(error.code()).isEqualTo(ErrorCode.SUGGESTION_ALREADY_APPLIED);
        assertThat(error.details()).containsOnlyKeys("suggestionIds", "appliedRevisionIds");
        assertThat(error.details().get("suggestionIds")).isEqualTo(suggestionIds);
        assertThat(error.details().get("appliedRevisionIds")).isEqualTo(revisionIds);
    }

    private static void assertServerError(Runnable call, String message) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining(message);
    }

    /** 이미 반영된 상태: 결정 APPLIED, 반영 버전, version 1. */
    private void markApplied(long revisionId, long... ids) {
        for (long id : ids) {
            ContentReviewSuggestion s = lockedRows.get(id);
            s.apply(revisionId, T0);
            ReflectionTestUtils.setField(s, "version", 1L);
        }
    }

    private static ApplySuggestionsCommand command(long documentVersion, ApplySuggestionsCommand.Item... items) {
        return new ApplySuggestionsCommand(documentVersion, List.of(items));
    }

    private static ApplySuggestionsCommand.Item item(long id, long version) {
        return new ApplySuggestionsCommand.Item(id, version);
    }

    private ContentReviewSuggestion suggestion(int sequence, long version) {
        String original = ORIGINALS[sequence - 1];
        int start = BODY.indexOf(original);
        ContentReviewSuggestion s = ContentReviewSuggestion.create(review == null ? review() : review, sequence, original,
                "이유", REPLACEMENTS[sequence - 1], start, start + original.length(), T0);
        ReflectionTestUtils.setField(s, "contentReviewSuggestionId", 700L + sequence);
        ReflectionTestUtils.setField(s, "version", version);
        return s;
    }

    private static ContentReview review() {
        ContentReview review = ContentReview.create(SOURCE, JOB, "요약", null, null, T0);
        ReflectionTestUtils.setField(review, "contentReviewId", REVIEW);
        return review;
    }

    private static ContentDocument document(long version, Long current, Long confirmed) {
        CreatorProfile profile = instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
        Product product = instance(Product.class);
        ReflectionTestUtils.setField(product, "productId", PRODUCT);
        ReflectionTestUtils.setField(product, "creatorProfile", profile);
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "유기 그릇 상세페이지",
                "review-apply-work-key-1", "a".repeat(64), T0);
        ReflectionTestUtils.setField(work, "workProjectId", WORK);
        ContentDocument document = ContentDocument.forProductDescription(work, product, T0);
        ReflectionTestUtils.setField(document, "contentDocumentId", DOCUMENT);
        ReflectionTestUtils.setField(document, "version", version);
        ReflectionTestUtils.setField(document, "currentRevisionId", current);
        ReflectionTestUtils.setField(document, "confirmedRevisionId", confirmed);
        return document;
    }

    private static ContentRevision revision(ContentRevision revision, long id) {
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        return revision;
    }

    private AiJob reviewJob(ProductDescriptionInputs inputs, String body) {
        AiJob job = AiJob.accept(1L, AiJobPurpose.CONTENT_REVIEW, PRODUCT, "apply-test-job-" + body.length() + "-00000000",
                "d".repeat(64), snapshot(inputs, body).canonicalJson(), 1, "content-review-template-v1", "mock",
                "depth-template-v1", T0);
        ReflectionTestUtils.setField(job, "aiJobId", JOB);
        job.start(T0);
        job.succeed(T0, null, null);
        return job;
    }

    private ContentReviewSnapshot snapshot(ProductDescriptionInputs inputs, String body) {
        return new ContentReviewSnapshot(new ContentReviewSnapshot.Target(DOCUMENT, WORK, PRODUCT, 3, SOURCE),
                new ContentReviewSnapshot.Text(SOURCE, 1, source.getSourceType(), TITLE, body), inputs, inputs.inputHash());
    }

    private static ProductDescriptionInputs inputs(String material) {
        Map<String, Object> product = new LinkedHashMap<>();
        for (String field : ProductDescriptionInputs.PRODUCT_FIELDS) product.put(field, null);
        product.put("name", "유기 그릇");
        product.put("material", material);
        Map<String, Object> profile = new LinkedHashMap<>();
        for (String field : ProductDescriptionInputs.PROFILE_FIELDS) profile.put(field, null);
        Map<String, Object> work = new LinkedHashMap<>();
        for (String field : ProductDescriptionInputs.WORK_FIELDS) work.put(field, null);
        work.put("workType", "DETAIL_PAGE");
        return new ProductDescriptionInputs(new Source(PRODUCT, 1, product), new Source(1, 1, profile),
                new Source(WORK, 1, work), null);
    }

    private static ErrorCode code(Runnable call) {
        return apiError(call).code();
    }

    private static ApiException apiError(Runnable call) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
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
