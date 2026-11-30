package com.axcoaching.backend.coaching.entity;

import static com.axcoaching.backend.coaching.entity.SuggestionDecision.APPLIED;
import static com.axcoaching.backend.coaching.entity.SuggestionDecision.DEFERRED;
import static com.axcoaching.backend.coaching.entity.SuggestionDecision.PENDING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

/** DB 없이 제안의 입력 계약과 상태 전이를 검사한다. Hibernate의 버전 증가는 DB 검증 대상이다. */
class ContentReviewSuggestionTest {
    private static final Instant CREATED_AT = Instant.parse("2026-11-30T01:02:03.123456789Z");
    private static final Instant STORED_CREATED_AT = Instant.parse("2026-11-30T01:02:03.123456Z");
    private static final Instant DEFERRED_AT = Instant.parse("2026-11-30T01:03:00.987654321Z");
    private static final Instant STORED_DEFERRED_AT = Instant.parse("2026-11-30T01:03:00.987654Z");
    private static final Instant NEXT_AT = Instant.parse("2026-11-30T01:04:00.000001999Z");
    private static final Instant STORED_NEXT_AT = Instant.parse("2026-11-30T01:04:00.000001Z");
    private static final String ORIGINAL = "원문🪴";
    private static final String REASON = " 설명을 덧붙여요\n";
    private static final String REPLACEMENT = " 다른 문장\n";

    /** 제안은 처음에는 미결정이고 저장 후에만 Hibernate가 버전을 부여한다. */
    @ParameterizedTest
    @ValueSource(ints = {1, 3})
    void createsPendingSuggestionAtSequenceBoundaries(int sequenceNo) {
        ContentReview review = insertedReview();
        ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(
                review, sequenceNo, ORIGINAL, REASON, REPLACEMENT, 2, 6, CREATED_AT);

        assertThat(suggestion.getContentReviewSuggestionId()).isNull();
        assertThat(suggestion.getContentReview()).isSameAs(review);
        assertThat(suggestion.getSequenceNo()).isEqualTo(sequenceNo);
        assertThat(suggestion.getOriginalText()).isEqualTo(ORIGINAL);
        assertThat(suggestion.getReason()).isEqualTo(REASON);
        assertThat(suggestion.getReplacementText()).isEqualTo(REPLACEMENT);
        assertThat(suggestion.getStartOffset()).isEqualTo(2);
        assertThat(suggestion.getEndOffset()).isEqualTo(6);
        assertDecision(suggestion, PENDING, null, null, STORED_CREATED_AT);
        assertThat(suggestion.getVersion()).isNull();
    }

    /** 검토를 먼저 저장해 ID를 발급받고 제안의 최초 기록 시각도 제공해야 한다. */
    @Test
    void requiresReviewIdAndCreationTime() {
        ContentReview unsaved = ContentReview.create(11L, 23L, "요약", null, null, CREATED_AT);

        assertThatNullPointerException().isThrownBy(() -> ContentReviewSuggestion.create(
                null, 1, ORIGINAL, REASON, REPLACEMENT, 0, 4, CREATED_AT));
        assertThatNullPointerException().isThrownBy(() -> ContentReviewSuggestion.create(
                unsaved, 1, ORIGINAL, REASON, REPLACEMENT, 0, 4, CREATED_AT));
        ReflectionTestUtils.setField(unsaved, "contentReviewId", 0L);
        assertThatIllegalArgumentException().isThrownBy(() -> ContentReviewSuggestion.create(
                unsaved, 1, ORIGINAL, REASON, REPLACEMENT, 0, 4, CREATED_AT));
        assertThatNullPointerException().isThrownBy(() -> ContentReviewSuggestion.create(
                insertedReview(), 1, ORIGINAL, REASON, REPLACEMENT, 0, 4, null));
    }

    /** 순번은 검토별 최대 세 제안을 보장하는 DB 범위와 일치해야 한다. */
    @ParameterizedTest
    @ValueSource(ints = {0, 4})
    void rejectsSequenceOutsideContract(int sequenceNo) {
        assertThatIllegalArgumentException().isThrownBy(() -> ContentReviewSuggestion.create(
                insertedReview(), sequenceNo, ORIGINAL, REASON, REPLACEMENT, 0, 4, CREATED_AT));
    }

    /** 음수 시작과 비어 있거나 역전된 대체 범위를 거절한다. */
    @ParameterizedTest
    @CsvSource({"-1, 4", "2, 2", "2, 1"})
    void rejectsInvalidOffsetShape(int startOffset, int endOffset) {
        assertThatIllegalArgumentException().isThrownBy(() -> ContentReviewSuggestion.create(
                insertedReview(), 1, ORIGINAL, REASON, REPLACEMENT, startOffset, endOffset, CREATED_AT));
    }

    /** 원문, 수정 이유, 대체 문구는 모두 필요하며 빈 대체로 원문을 삭제할 수 없다. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t\n", "\u00a0\ufeff"})
    void rejectsMissingOrBlankSuggestionText(String blank) {
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion(blank, REASON, REPLACEMENT));
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion(ORIGINAL, blank, REPLACEMENT));
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion(ORIGINAL, REASON, blank));
    }

    /** 원문과 대체 문구를 그대로 비교하고 실제 변경이 있는 경우 공백도 보존한다. */
    @Test
    void rejectsExactReplacementMatch() {
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion(ORIGINAL, REASON, ORIGINAL));

        ContentReviewSuggestion changed = suggestion(ORIGINAL, REASON, ORIGINAL + " ");
        assertThat(changed.getReplacementText()).isEqualTo(ORIGINAL + " ");
    }

    /** 제안 문구에도 검토 결과와 같은 UTF-16 및 UTF-8 상한을 적용한다. */
    @Test
    void enforcesTextLimitsForAllSuggestionFields() {
        String atLimit = "한".repeat(5_000);
        ContentReviewSuggestion accepted = suggestion(atLimit, atLimit, "나".repeat(5_000));
        assertThat(accepted.getOriginalText()).hasSize(5_000);
        assertThat(accepted.getReason()).hasSize(5_000);
        assertThat(accepted.getReplacementText()).hasSize(5_000);

        String aboveUtf16Limit = atLimit + " ";
        String aboveUtf8Limit = "한".repeat(20_001);
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion(aboveUtf16Limit, REASON, REPLACEMENT));
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion(ORIGINAL, aboveUtf16Limit, REPLACEMENT));
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion(ORIGINAL, REASON, aboveUtf16Limit));
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion(ORIGINAL, REASON, aboveUtf8Limit))
                .withMessageContaining("UTF-8");
    }

    /** 잘못된 유니코드 문구는 발췌나 대체 문자열로 보관할 수 없다. */
    @Test
    void rejectsUnpairedSurrogatesInSuggestionText() {
        String malformed = "원문\uD83E";
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion(malformed, REASON, REPLACEMENT));
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion(ORIGINAL, malformed, REPLACEMENT));
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion(ORIGINAL, REASON, malformed));
    }

    /** 보류는 결정 시각을 남기며 미결정으로 돌아가면 결정 시각을 비운다. */
    @Test
    void changesBetweenPendingAndDeferred() {
        ContentReviewSuggestion suggestion = suggestion(ORIGINAL, REASON, REPLACEMENT);

        suggestion.changeDecision(DEFERRED, DEFERRED_AT);
        assertDecision(suggestion, DEFERRED, null, STORED_DEFERRED_AT, STORED_DEFERRED_AT);

        suggestion.changeDecision(PENDING, NEXT_AT);
        assertDecision(suggestion, PENDING, null, null, STORED_NEXT_AT);
    }

    /** 동일 결정은 시각을 다시 쓰지 않으며 업무 메서드가 Hibernate 버전을 건드리지 않는다. */
    @Test
    void preservesDecisionTimesAndVersionForNoOp() {
        ContentReviewSuggestion suggestion = suggestion(ORIGINAL, REASON, REPLACEMENT);
        ReflectionTestUtils.setField(suggestion, "version", 7L);

        suggestion.changeDecision(PENDING, DEFERRED_AT);
        assertDecision(suggestion, PENDING, null, null, STORED_CREATED_AT);
        assertThat(suggestion.getVersion()).isEqualTo(7L);

        suggestion.changeDecision(DEFERRED, DEFERRED_AT);
        suggestion.changeDecision(DEFERRED, NEXT_AT);
        assertDecision(suggestion, DEFERRED, null, STORED_DEFERRED_AT, STORED_DEFERRED_AT);
        assertThat(suggestion.getVersion()).isEqualTo(7L);
    }

    /** 미결정 제안과 보류한 제안 모두 명시적으로 반영할 수 있고 당시 제안 내용은 보존한다. */
    @ParameterizedTest
    @EnumSource(value = SuggestionDecision.class, names = {"PENDING", "DEFERRED"})
    void appliesSuggestionWithoutChangingItsSource(SuggestionDecision startingDecision) {
        ContentReviewSuggestion suggestion = suggestion(ORIGINAL, REASON, REPLACEMENT);
        ContentReview review = suggestion.getContentReview();
        suggestion.changeDecision(startingDecision, DEFERRED_AT);

        suggestion.apply(42L, NEXT_AT);

        assertDecision(suggestion, APPLIED, 42L, STORED_NEXT_AT, STORED_NEXT_AT);
        assertThat(suggestion.getContentReview()).isSameAs(review);
        assertThat(suggestion.getSequenceNo()).isEqualTo(1);
        assertThat(suggestion.getOriginalText()).isEqualTo(ORIGINAL);
        assertThat(suggestion.getReason()).isEqualTo(REASON);
        assertThat(suggestion.getReplacementText()).isEqualTo(REPLACEMENT);
        assertThat(suggestion.getStartOffset()).isZero();
        assertThat(suggestion.getEndOffset()).isEqualTo(4);
    }

    /** 이미 반영한 제안은 보류, 되돌리기, 새 반영 및 개별 재반영으로 바꿀 수 없다. */
    @Test
    void preservesAppliedDecisionWhenMutationIsRejected() {
        ContentReviewSuggestion suggestion = suggestion(ORIGINAL, REASON, REPLACEMENT);
        suggestion.apply(42L, DEFERRED_AT);

        assertThatIllegalStateException().isThrownBy(() -> suggestion.changeDecision(PENDING, NEXT_AT));
        assertThatIllegalStateException().isThrownBy(() -> suggestion.changeDecision(DEFERRED, NEXT_AT));
        assertThatIllegalStateException().isThrownBy(() -> suggestion.changeDecision(APPLIED, NEXT_AT));
        assertThatIllegalStateException().isThrownBy(() -> suggestion.apply(42L, NEXT_AT));
        assertThatIllegalStateException().isThrownBy(() -> suggestion.apply(43L, NEXT_AT));

        assertDecision(suggestion, APPLIED, 42L, STORED_DEFERRED_AT, STORED_DEFERRED_AT);
    }

    /** 반영 버전이나 변경 시각이 유효하지 않으면 기존 보류 결정 전체를 보존한다. */
    @Test
    void preservesDeferredDecisionWhenTransitionInputIsInvalid() {
        ContentReviewSuggestion suggestion = suggestion(ORIGINAL, REASON, REPLACEMENT);
        suggestion.changeDecision(DEFERRED, DEFERRED_AT);

        assertThatNullPointerException().isThrownBy(() -> suggestion.apply(null, NEXT_AT));
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion.apply(0L, NEXT_AT));
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion.apply(-1L, NEXT_AT));
        assertThatNullPointerException().isThrownBy(() -> suggestion.apply(42L, null));
        assertThatNullPointerException().isThrownBy(() -> suggestion.changeDecision(PENDING, null));
        assertThatNullPointerException().isThrownBy(() -> suggestion.changeDecision(null, NEXT_AT));
        assertThatIllegalArgumentException().isThrownBy(() -> suggestion.changeDecision(APPLIED, NEXT_AT));

        assertDecision(suggestion, DEFERRED, null, STORED_DEFERRED_AT, STORED_DEFERRED_AT);
    }

    /** 보류에 필요한 시각이 누락되면 미결정 제안의 어떤 값도 바뀌지 않는다. */
    @Test
    void requiresTimeWhenDeferring() {
        ContentReviewSuggestion suggestion = suggestion(ORIGINAL, REASON, REPLACEMENT);

        assertThatNullPointerException().isThrownBy(() -> suggestion.changeDecision(DEFERRED, null));

        assertDecision(suggestion, PENDING, null, null, STORED_CREATED_AT);
    }

    /** DB 없이 IDENTITY로 생성된 검토 ID가 있는 객체를 준비한다. */
    private static ContentReview insertedReview() {
        ContentReview review = ContentReview.create(11L, 23L, "요약", null, null, CREATED_AT);
        ReflectionTestUtils.setField(review, "contentReviewId", 7L);
        return review;
    }

    /** 원문과 제안 문구를 바꿔 생성 검증을 확인할 수 있는 기본 제안을 만든다. */
    private static ContentReviewSuggestion suggestion(String original, String reason, String replacement) {
        return ContentReviewSuggestion.create(insertedReview(), 1, original, reason, replacement, 0, 4, CREATED_AT);
    }

    /** 상태별 반영 ID, 결정·갱신 시각 조합과 생성 시각 보존을 함께 검사한다. */
    private static void assertDecision(ContentReviewSuggestion suggestion, SuggestionDecision decision,
                                       Long appliedRevisionId, Instant decidedAt, Instant updatedAt) {
        assertThat(suggestion.getDecision()).isEqualTo(decision);
        assertThat(suggestion.getAppliedRevisionId()).isEqualTo(appliedRevisionId);
        assertThat(suggestion.getDecidedAt()).isEqualTo(decidedAt);
        assertThat(suggestion.getUpdatedAt()).isEqualTo(updatedAt);
        assertThat(suggestion.getCreatedAt()).isEqualTo(STORED_CREATED_AT);
    }
}
