package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.coaching.dto.ContentReviewSuggestionResponse;
import com.axcoaching.backend.coaching.dto.SuggestionDecisionCommand;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.coaching.repository.ContentReviewRepository;
import com.axcoaching.backend.coaching.repository.ContentReviewSuggestionRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * W2-4-2: {@link ContentReviewDecisionService}(EP-RV-04)의 판정 순서·전이·no-op·잠금 범위를 저장소 mock으로 검증한다(DB 없음).
 * 실제 SQL 잠금·version 증가·커밋 값·동시 경쟁은 {@code ContentReviewDecisionApiMysqlTest}가 격리 MySQL로 확인한다.
 * mock 저장소는 JPA {@code @Version}을 올리지 않으므로 version +1은 여기서 확인하지 않는다.
 */
class ContentReviewDecisionServiceTest {
    private static final Instant T0 = Instant.parse("2026-12-04T01:00:00.123456Z");
    private static final Instant NOW = Instant.parse("2026-12-04T02:30:00.654321Z");
    private static final long REVIEW = 7L;
    private static final long SUGGESTION = 31L;
    private static final long SOURCE = 11L;
    private static final long DOCUMENT = 41L;

    private final ContentReviewRepository reviews = mock(ContentReviewRepository.class);
    private final ContentReviewSuggestionRepository suggestions = mock(ContentReviewSuggestionRepository.class);
    private final ProductDescriptionReviewSupport writing = mock(ProductDescriptionReviewSupport.class);
    private final ContentReviewDecisionService service = new ContentReviewDecisionService(reviews, suggestions, writing,
            Clock.fixed(NOW, ZoneOffset.UTC), mock(PlatformTransactionManager.class));

    private ContentReview review;

    /** 검토 7(원문 11, 문서 41)이 W1 문서에 속하고, 제안 31이 그 검토 소속인 정상 사전 조회를 준비한다. */
    @BeforeEach void setUp() {
        review = ContentReview.create(SOURCE, 80L, "요약", null, null, T0);
        ReflectionTestUtils.setField(review, "contentReviewId", REVIEW);
        when(reviews.findById(REVIEW)).thenReturn(Optional.of(review));
        when(writing.documentIdOfRevision(SOURCE)).thenReturn(Optional.of(DOCUMENT));
        when(writing.findDocument(1L, DOCUMENT)).thenReturn(Optional.of(mock(ContentDocument.class)));
        when(suggestions.findByReviewIdAndSuggestionId(REVIEW, SUGGESTION)).thenReturn(Optional.of(suggestion(0)));
    }

    // ---- 상태 전이 -------------------------------------------------------------------------------------

    /** PENDING → DEFERRED: 결정·결정 시각(서버 시계)·갱신 시각이 바뀌고 flush한다. 사전 조회가 잠금보다 먼저다. */
    @Test void defersAPendingSuggestion() {
        ContentReviewSuggestion locked = lock(suggestion(0));

        ContentReviewSuggestionResponse response = service.decide(1L, REVIEW, SUGGESTION, command(0, SuggestionDecision.DEFERRED));

        assertThat(response.decision()).isEqualTo("DEFERRED");
        assertThat(response.decidedAt()).isEqualTo("2026-12-04T02:30:00.654321Z");
        assertThat(response.updatedAt()).isEqualTo("2026-12-04T02:30:00.654321Z");
        assertThat(locked.getDecidedAt()).isEqualTo(NOW);
        assertThat(response.appliedRevisionId()).isNull();
        var order = inOrder(reviews, writing, suggestions);
        order.verify(reviews).findById(REVIEW);
        order.verify(writing).documentIdOfRevision(SOURCE);
        order.verify(writing).findDocument(1L, DOCUMENT);
        order.verify(suggestions).findByReviewIdAndSuggestionId(REVIEW, SUGGESTION);
        order.verify(suggestions).findByIdForUpdate(SUGGESTION);
        order.verify(suggestions).flush();
    }

    /** DEFERRED → PENDING: 결정 시각이 null로 돌아가고 flush한다. */
    @Test void restoresADeferredSuggestionToPending() {
        ContentReviewSuggestion locked = lock(deferred(1));

        ContentReviewSuggestionResponse response = service.decide(1L, REVIEW, SUGGESTION, command(1, SuggestionDecision.PENDING));

        assertThat(response.decision()).isEqualTo("PENDING");
        assertThat(response.decidedAt()).isNull();
        assertThat(response.updatedAt()).isEqualTo("2026-12-04T02:30:00.654321Z");
        assertThat(locked.getDecidedAt()).isNull();
        verify(suggestions).flush();
    }

    /** 맞는 version으로 같은 결정을 반복하면 아무것도 쓰지 않는다(flush 없음, 결정 시각·갱신 시각 불변). */
    @Test void repeatingTheSameDecisionIsANoOp() {
        ContentReviewSuggestion pending = lock(suggestion(2));
        ContentReviewSuggestionResponse same = service.decide(1L, REVIEW, SUGGESTION, command(2, SuggestionDecision.PENDING));
        assertThat(same.decision()).isEqualTo("PENDING");
        assertThat(same.decidedAt()).isNull();
        assertThat(same.updatedAt()).isEqualTo("2026-12-04T01:00:00.123456Z");
        assertThat(same.version()).isEqualTo("2");
        assertThat(pending.getUpdatedAt()).isEqualTo(T0);

        ContentReviewSuggestion deferred = lock(deferred(3));
        ContentReviewSuggestionResponse again = service.decide(1L, REVIEW, SUGGESTION, command(3, SuggestionDecision.DEFERRED));
        assertThat(again.decidedAt()).as("처음 보류한 시각 그대로").isEqualTo("2026-12-04T01:00:00.123456Z");
        assertThat(deferred.getDecidedAt()).isEqualTo(T0);
        verify(suggestions, never()).flush();
    }

    // ---- 오류 판정 순서 --------------------------------------------------------------------------------

    /** 오래된 version은 같은 결정이어도 409 VERSION_CONFLICT이며 details 세 값을 싣고 아무것도 바꾸지 않는다. */
    @Test void staleVersionConflictsEvenForTheSameDecision() {
        ContentReviewSuggestion locked = lock(suggestion(4));

        for (SuggestionDecision decision : new SuggestionDecision[] {SuggestionDecision.PENDING, SuggestionDecision.DEFERRED}) {
            ApiException e = catchThrowableOfType(ApiException.class,
                    () -> service.decide(1L, REVIEW, SUGGESTION, command(3, decision)));
            assertThat(e.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
            assertThat(e.details()).containsOnly(Map.entry("resourceType", "CONTENT_REVIEW_SUGGESTION"),
                    Map.entry("resourceId", "31"), Map.entry("currentVersion", "4"));
        }
        assertThat(locked.getDecision()).isEqualTo(SuggestionDecision.PENDING);
        assertThat(locked.getUpdatedAt()).isEqualTo(T0);
        verify(suggestions, never()).flush();
    }

    /** 반영된 제안은 version이 맞든 어긋나든, 어떤 결정이든 409 SUGGESTION_ALREADY_APPLIED다(version 검사보다 먼저). */
    @Test void appliedSuggestionIsRefusedBeforeTheVersionCheck() {
        ContentReviewSuggestion locked = lock(applied(5));

        for (long expected : new long[] {5, 4, 0}) {
            for (SuggestionDecision decision : new SuggestionDecision[] {SuggestionDecision.PENDING, SuggestionDecision.DEFERRED}) {
                ApiException e = catchThrowableOfType(ApiException.class,
                        () -> service.decide(1L, REVIEW, SUGGESTION, command(expected, decision)));
                assertThat(e.code()).isEqualTo(ErrorCode.SUGGESTION_ALREADY_APPLIED);
                assertThat(e.details()).isEmpty();
            }
        }
        assertThat(locked.getDecision()).isEqualTo(SuggestionDecision.APPLIED);
        assertThat(locked.getAppliedRevisionId()).isEqualTo(99L);
        assertThat(locked.getUpdatedAt()).isEqualTo(T0);
        verify(suggestions, never()).flush();
    }

    // ---- 404와 사전 조회 -------------------------------------------------------------------------------

    /** 없는 검토·W1이 아닌 문서·다른 검토의 제안은 404이며, 제안 잠금과 쓰기 트랜잭션에 들어가지 않는다. */
    @Test void membershipFailuresAre404WithoutLocking() {
        when(reviews.findById(REVIEW)).thenReturn(Optional.empty());
        assertNotFound();

        when(reviews.findById(REVIEW)).thenReturn(Optional.of(review));
        when(writing.findDocument(1L, DOCUMENT)).thenReturn(Optional.empty());
        assertNotFound();

        when(writing.findDocument(1L, DOCUMENT)).thenReturn(Optional.of(mock(ContentDocument.class)));
        when(suggestions.findByReviewIdAndSuggestionId(REVIEW, SUGGESTION)).thenReturn(Optional.empty());
        assertNotFound();

        verify(suggestions, never()).findByIdForUpdate(anyLong());
        verify(suggestions, never()).flush();
    }

    /** 사전 조회 뒤 잠금 조회가 행을 못 찾거나 다른 검토 소속이면 404다(변경 없음). */
    @Test void lockedRowMissingOrFromAnotherReviewIs404() {
        when(suggestions.findByIdForUpdate(SUGGESTION)).thenReturn(Optional.empty());
        assertNotFound();

        ContentReview other = ContentReview.create(SOURCE, 81L, "요약", null, null, T0);
        ReflectionTestUtils.setField(other, "contentReviewId", 8L);
        ContentReviewSuggestion foreign = ContentReviewSuggestion.create(other, 1, "첫 문장.", "이유", "고친 문장.", 0, 4, T0);
        ReflectionTestUtils.setField(foreign, "contentReviewSuggestionId", SUGGESTION);
        ReflectionTestUtils.setField(foreign, "version", 0L);
        when(suggestions.findByIdForUpdate(SUGGESTION)).thenReturn(Optional.of(foreign));
        assertNotFound();
        verify(suggestions, never()).flush();
        assertThat(foreign.getDecision()).isEqualTo(SuggestionDecision.PENDING);
    }

    /** 원문 버전이 없는 검토는 FK가 막는 데이터 불일치라 404가 아니라 IllegalStateException(500)이다. */
    @Test void missingSourceVersionIsADataMismatch() {
        when(writing.documentIdOfRevision(SOURCE)).thenReturn(Optional.empty());

        assertThatIllegalStateException().isThrownBy(
                () -> service.decide(1L, REVIEW, SUGGESTION, command(0, SuggestionDecision.DEFERRED)));
        verify(suggestions, never()).findByIdForUpdate(anyLong());
    }

    /**
     * 사전 조회가 돌려준 Entity의 상태는 쓰기 판정에 쓰지 않는다: 사전 조회는 version 0이었지만 잠금 조회(최신 행)가 version 3
     * 이면 그 최신 값으로 409를 판정한다.
     */
    @Test void decisionUsesTheLockedRowNotThePreReadEntity() {
        when(suggestions.findByReviewIdAndSuggestionId(REVIEW, SUGGESTION)).thenReturn(Optional.of(suggestion(0)));
        lock(deferred(3));

        ApiException e = catchThrowableOfType(ApiException.class,
                () -> service.decide(1L, REVIEW, SUGGESTION, command(0, SuggestionDecision.DEFERRED)));

        assertThat(e.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(e.details()).containsEntry("currentVersion", "3");
        verify(suggestions, never()).flush();
    }

    /** 이 경로는 제안 행만 잠근다: 문서·작업 잠금(접수·반영용 writing 계약)과 쓰기 대상 조회를 쓰지 않는다. */
    @Test void locksOnlyTheSuggestionRow() {
        lock(suggestion(0));

        service.decide(1L, REVIEW, SUGGESTION, command(0, SuggestionDecision.DEFERRED));

        verify(writing, never()).writeTarget(anyLong(), anyLong());
        verify(writing, never()).lockForAcceptance(anyLong(), anyLong(), anyLong());
        verify(writing, never()).currentInputHash(any());
        verify(writing, never()).currentInputs(any());
    }

    // ---- 도우미 ----------------------------------------------------------------------------------------

    private void assertNotFound() {
        ApiException e = catchThrowableOfType(ApiException.class,
                () -> service.decide(1L, REVIEW, SUGGESTION, command(0, SuggestionDecision.DEFERRED)));
        assertThat(e).isNotNull();
        assertThat(e.code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    private static SuggestionDecisionCommand command(long expectedVersion, SuggestionDecision decision) {
        return new SuggestionDecisionCommand(expectedVersion, decision);
    }

    /** 잠금 조회가 돌려줄 행을 지정한다. */
    private ContentReviewSuggestion lock(ContentReviewSuggestion row) {
        when(suggestions.findByIdForUpdate(SUGGESTION)).thenReturn(Optional.of(row));
        return row;
    }

    /** 검토 7의 PENDING 제안 31(JPA version은 반사로 채움). */
    private ContentReviewSuggestion suggestion(long version) {
        ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(review, 1, "첫 문장.", "이유", "고친 문장.", 0, 4, T0);
        ReflectionTestUtils.setField(suggestion, "contentReviewSuggestionId", SUGGESTION);
        ReflectionTestUtils.setField(suggestion, "version", version);
        return suggestion;
    }

    private ContentReviewSuggestion deferred(long version) {
        ContentReviewSuggestion suggestion = suggestion(version);
        suggestion.changeDecision(SuggestionDecision.DEFERRED, T0);
        return suggestion;
    }

    /** 반영 버전 99에 반영된 제안. */
    private ContentReviewSuggestion applied(long version) {
        ContentReviewSuggestion suggestion = suggestion(version);
        suggestion.apply(99L, T0);
        return suggestion;
    }
}
