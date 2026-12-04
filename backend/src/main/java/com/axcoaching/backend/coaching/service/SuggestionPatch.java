package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * API B14.3 EP-RV-05 10·11번: 사용자가 고른 제안의 저장 위치를 검토 원문 본문에 대해 다시 검사하고, 통과하면 뒤쪽부터 치환한
 * 새 본문을 만든다. 상태가 없는 순수 계산이며 DB·트랜잭션을 모른다.
 *
 * <p><b>범위 재검증(10번)</b>: 위치는 0 기반 UTF-16 코드 단위, 끝 제외다. 각 제안은 {@code 0 ≤ start < end ≤ 본문 길이}, 시작·끝이
 * 서로게이트 쌍의 가운데가 아님, {@code body.substring(start, end)}가 {@code originalText}와 정확히 같음을 만족해야 한다.
 * 고른 제안끼리는 겹치면 안 된다(맞닿음 {@code 앞.end = 뒤.start}는 허용, 같은 범위·포함·일부 겹침은 거절). 하나라도 어기면
 * 422 {@code SUGGESTION_RANGE_INVALID}이며 치환을 시작하지 않는다. 경계를 먼저 확인한 뒤에만 문자열을 잘라 읽으므로 잘못된
 * 위치가 {@link IndexOutOfBoundsException}(500)이 되지 않는다.
 *
 * <p>결과 저장 때의 검사({@link ValidatedContentReview})와 달리 {@code originalText}가 본문에 한 번만 나오는지는 보지 않는다.
 * 반영의 기준은 저장된 위치이고, 같은 문장이 여러 곳에 있어도 그 위치만 바꾼다(원문 검색으로 위치를 다시 계산하지 않음).
 * 서로게이트 경계 판정은 결과 검증과 같은 {@link ValidatedContentReview#splitsPair}를 쓰되 오류 계약은 반영용이다.
 *
 * <p><b>치환(11번)</b>: 모든 검사가 끝난 뒤 {@code startOffset} 내림차순으로 {@link StringBuilder#replace}한다. 뒤에서부터 바꾸므로
 * 앞 제안의 위치가 밀리지 않는다. {@code replacementText}는 그대로 넣고 trim·유니코드 정규화·줄바꿈 변환을 하지 않으며, 고르지
 * 않은 구간은 원문 그대로다. 결과 본문의 길이·빈 값·서로게이트 규칙은 writing의 반영 기록 계약이 검사한다(422 {@code body}).
 */
final class SuggestionPatch {
    private SuggestionPatch() {}

    /**
     * {@code selected}(요청 순서 무관, 1~3개)를 {@code body}에 반영한 새 본문을 돌려준다. 입력 목록과 엔티티는 바꾸지 않는다.
     *
     * @throws ApiException 422 {@code SUGGESTION_RANGE_INVALID}: 범위·서로게이트 경계·발췌 불일치·제안 간 겹침
     */
    static String apply(String body, List<ContentReviewSuggestion> selected) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(selected, "selected");
        if (selected.isEmpty()) {
            throw new IllegalArgumentException("at least one suggestion is required");
        }
        for (ContentReviewSuggestion suggestion : selected) {
            requireRange(body, suggestion);
        }
        List<ContentReviewSuggestion> byStart = new ArrayList<>(selected);
        byStart.sort(Comparator.comparingInt(ContentReviewSuggestion::getStartOffset)
                .thenComparingInt(ContentReviewSuggestion::getEndOffset));
        for (int i = 1; i < byStart.size(); i++) {
            // 시작 위치 오름차순에서 앞 범위의 끝이 다음 시작보다 뒤면 겹친다. 시작이 같으면 end > start이므로 항상 겹친다.
            if (byStart.get(i - 1).getEndOffset() > byStart.get(i).getStartOffset()) {
                throw invalid();
            }
        }
        StringBuilder patched = new StringBuilder(body);
        for (int i = byStart.size() - 1; i >= 0; i--) {
            ContentReviewSuggestion suggestion = byStart.get(i);
            patched.replace(suggestion.getStartOffset(), suggestion.getEndOffset(), suggestion.getReplacementText());
        }
        return patched.toString();
    }

    /** 제안 하나의 위치가 본문 안에 있고 서로게이트 쌍을 가르지 않으며 저장된 발췌와 같은지 확인한다. */
    private static void requireRange(String body, ContentReviewSuggestion suggestion) {
        int start = suggestion.getStartOffset();
        int end = suggestion.getEndOffset();
        if (start < 0 || end <= start || end > body.length()) {
            throw invalid();
        }
        if (ValidatedContentReview.splitsPair(body, start) || ValidatedContentReview.splitsPair(body, end)) {
            throw invalid();
        }
        String original = suggestion.getOriginalText();
        if (original == null || original.length() != end - start || !body.regionMatches(start, original, 0, end - start)) {
            throw invalid();
        }
    }

    private static ApiException invalid() {
        return new ApiException(ErrorCode.SUGGESTION_RANGE_INVALID);
    }
}
