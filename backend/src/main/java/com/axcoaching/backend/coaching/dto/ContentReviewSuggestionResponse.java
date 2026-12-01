package com.axcoaching.backend.coaching.dto;

import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;

/**
 * W2-2-2(API B14.4) {@code ContentReviewSuggestion}: 검토 원문의 한 구간을 바꾸자는 제안과 사용자의 결정이다. EP-RV-03 상세의
 * {@code suggestions} 항목이며, 이후 EP-RV-04·05 응답도 같은 형태를 쓴다.
 *
 * <p>직렬화 규칙: 모든 필드를 쓰며 {@code appliedRevisionId}·{@code decidedAt}이 null이어도 생략하지 않는다. ID와
 * {@code version}은 10진 문자열, {@code sequenceNo}·{@code startOffset}·{@code endOffset}은 JSON 정수다. 위치는 원문 본문의
 * 0 기반 UTF-16 코드 단위이며 끝은 제외한다(저장값 그대로). 원문·대체 문장·이유는 정규화하지 않고 저장된 그대로다.
 * ‘반영 가능’ 같은 별도 파생 필드는 두지 않는다(서버가 EP-RV-05에서 다시 판정, B14.4).
 *
 * <p>결정별 조합(ERD 4.14, V9 CHECK와 Entity 전이 규칙): {@code PENDING}은 반영 버전·결정 시각 모두 null,
 * {@code DEFERRED}는 반영 버전 null·결정 시각 있음, {@code APPLIED}는 둘 다 있음. 다른 조합이나 순번(1~3)·위치 범위를
 * 벗어난 행은 저장 데이터 불일치이므로 {@link IllegalStateException}으로 알린다(500). 오류 문구에 원문을 싣지 않는다.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ContentReviewSuggestionResponse(
        String contentReviewSuggestionId, String contentReviewId, int sequenceNo, String originalText,
        String replacementText, String reason, int startOffset, int endOffset, String decision,
        String appliedRevisionId, String decidedAt, String version, String createdAt, String updatedAt) {

    /**
     * 저장된 제안 하나를 응답으로 바꾼다. 소속 검토는 ID만 읽으며(지연 로딩 프록시여도 추가 조회 없음) 다른 행을 읽지 않는다.
     *
     * @throws IllegalStateException 저장 전 행, 순번·위치 범위 위반, 결정과 반영 버전·결정 시각의 조합 위반
     */
    public static ContentReviewSuggestionResponse from(ContentReviewSuggestion suggestion) {
        Objects.requireNonNull(suggestion, "suggestion");
        Long id = suggestion.getContentReviewSuggestionId();
        ContentReview review = suggestion.getContentReview();
        if (id == null || review == null || review.getContentReviewId() == null || suggestion.getVersion() == null) {
            throw new IllegalStateException("suggestion " + id + " is not persisted");
        }
        int sequenceNo = suggestion.getSequenceNo();
        if (sequenceNo < 1 || sequenceNo > 3) {
            throw new IllegalStateException("suggestion " + id + " has sequence " + sequenceNo + ", expected 1~3");
        }
        if (suggestion.getStartOffset() < 0 || suggestion.getEndOffset() <= suggestion.getStartOffset()) {
            throw new IllegalStateException("suggestion " + id + " has an empty or negative range");
        }
        SuggestionDecision decision = Objects.requireNonNull(suggestion.getDecision(), "decision");
        requireDecisionFields(id, decision, suggestion.getAppliedRevisionId() != null, suggestion.getDecidedAt() != null);
        return new ContentReviewSuggestionResponse(
                DecimalStrings.id(id),
                DecimalStrings.id(review.getContentReviewId()),
                sequenceNo,
                suggestion.getOriginalText(),
                suggestion.getReplacementText(),
                suggestion.getReason(),
                suggestion.getStartOffset(),
                suggestion.getEndOffset(),
                decision.name(),
                suggestion.getAppliedRevisionId() == null ? null : DecimalStrings.id(suggestion.getAppliedRevisionId()),
                UtcTimestamps.formatNullable(suggestion.getDecidedAt()),
                DecimalStrings.version(suggestion.getVersion()),
                UtcTimestamps.format(suggestion.getCreatedAt()),
                UtcTimestamps.format(suggestion.getUpdatedAt()));
    }

    /** 결정마다 허용되는 반영 버전·결정 시각의 유무를 확인한다(PENDING: 둘 다 없음, DEFERRED: 시각만, APPLIED: 둘 다). */
    private static void requireDecisionFields(Long id, SuggestionDecision decision, boolean applied, boolean decided) {
        boolean valid = switch (decision) {
            case PENDING -> !applied && !decided;
            case DEFERRED -> !applied && decided;
            case APPLIED -> applied && decided;
        };
        if (!valid) {
            throw new IllegalStateException("suggestion " + id + " is " + decision + " with appliedRevisionId "
                    + (applied ? "set" : "null") + " and decidedAt " + (decided ? "set" : "null"));
        }
    }
}
