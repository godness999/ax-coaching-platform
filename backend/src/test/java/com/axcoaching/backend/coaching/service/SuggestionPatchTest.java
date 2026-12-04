package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * W2-4-4(API B14.3 EP-RV-05 10·11번): {@link SuggestionPatch}의 범위 재검증과 뒤쪽부터 치환. 앞에서부터 치환하거나
 * {@code String.replace}로 같은 문장을 모두 바꾸거나 위치를 원문 검색으로 다시 계산하는 구현이면 실패하도록 길이가 바뀌는 치환·
 * 반복 문장·요청 순서와 위치 순서가 다른 경우를 포함한다.
 */
class SuggestionPatchTest {
    private static final Instant T0 = Instant.parse("2026-12-04T01:00:00Z");
    private static final String BODY = "첫 문장. 두 번째 문장. 세 번째 문장.";

    @Test void replacesTheFirstAndLastRangesExactly() {
        var first = at(BODY, "첫 문장.", "처음 문장.");
        var last = at(BODY, "세 번째 문장.", "끝.");
        assertThat(BODY.indexOf("첫 문장.")).isZero();
        assertThat(BODY.indexOf("세 번째 문장.") + "세 번째 문장.".length()).isEqualTo(BODY.length());

        assertThat(SuggestionPatch.apply(BODY, List.of(first, last))).isEqualTo("처음 문장. 두 번째 문장. 끝.");
    }

    /** 길이가 늘고 줄어드는 치환을 요청 순서(뒤 → 앞)와 다르게 섞는다. 앞에서부터 바꾸면 뒤 위치가 밀려 결과가 달라진다. */
    @Test void replacesFromTheBackSoGrowingAndShrinkingReplacementsDoNotShiftOtherRanges() {
        var grow = at(BODY, "첫 문장.", "아주 길게 늘어난 첫 문장입니다.");
        var shrink = at(BODY, "두 번째 문장.", "둘.");
        var third = at(BODY, "세 번째 문장.", "셋째 문장.");

        assertThat(SuggestionPatch.apply(BODY, List.of(third, grow, shrink)))
                .isEqualTo("아주 길게 늘어난 첫 문장입니다. 둘. 셋째 문장.");
        assertThat(SuggestionPatch.apply(BODY, List.of(shrink, third, grow)))
                .as("요청 순서와 무관").isEqualTo("아주 길게 늘어난 첫 문장입니다. 둘. 셋째 문장.");
    }

    @Test void touchingRangesAreAllowed() {
        String body = "가나다라";
        var left = suggestion(body, 0, 2, "AB");
        var right = suggestion(body, 2, 4, "CD");
        assertThat(SuggestionPatch.apply(body, List.of(right, left))).isEqualTo("ABCD");
    }

    @Test void identicalContainedAndPartiallyOverlappingRangesAreRejected() {
        String body = "가나다라마바";
        assertInvalid(body, suggestion(body, 1, 3, "X"), suggestion(body, 1, 3, "Y"));       // 같은 범위
        assertInvalid(body, suggestion(body, 0, 5, "X"), suggestion(body, 1, 3, "Y"));       // 포함
        assertInvalid(body, suggestion(body, 1, 3, "X"), suggestion(body, 2, 5, "Y"));       // 일부 겹침
        assertInvalid(body, suggestion(body, 2, 5, "Y"), suggestion(body, 1, 3, "X"));       // 순서만 반대
        assertInvalid(body, suggestion(body, 0, 2, "X"), suggestion(body, 3, 4, "Z"), suggestion(body, 1, 2, "Y"));
    }

    @Test void rangesOutsideTheBodyAreRejectedWithoutIndexErrors() {
        String body = "가나다";
        assertInvalid(body, raw(-1, 1, "가"));
        assertInvalid(body, raw(2, 2, "다"));
        assertInvalid(body, raw(2, 1, "다"));
        assertInvalid(body, raw(2, 4, "다라"));
        assertInvalid(body, raw(3, 5, "라마"));
        assertInvalid(body, raw(Integer.MAX_VALUE - 1, Integer.MAX_VALUE, "x"));
    }

    @Test void aStoredExcerptThatNoLongerMatchesIsRejected() {
        assertInvalid(BODY, raw(0, 5, "첫 문장!"));
        assertInvalid(BODY, raw(0, 5, "첫 문장. "));                                         // 길이 다름
        assertInvalid(BODY, raw(1, 6, "첫 문장."));                                          // 한 칸 밀린 위치
    }

    /** 이모지(서로게이트 쌍) 앞뒤의 UTF-16 위치는 정상이고, 쌍의 가운데를 시작·끝으로 쓰면 거절한다. */
    @Test void surrogatePairBoundariesAreChecked() {
        String body = "앞😀뒤";                                                               // 앞(0) 😀(1,2) 뒤(3)
        assertThat(body.length()).isEqualTo(4);
        assertThat(SuggestionPatch.apply(body, List.of(suggestion(body, 1, 3, "🙂🙂")))).isEqualTo("앞🙂🙂뒤");
        assertThat(SuggestionPatch.apply(body, List.of(suggestion(body, 0, 1, "A"), suggestion(body, 3, 4, "B"))))
                .isEqualTo("A😀B");
        assertInvalid(body, raw(2, 4, body.substring(2, 4)));                                 // 시작이 쌍 가운데
        assertInvalid(body, raw(0, 2, body.substring(0, 2)));                                 // 끝이 쌍 가운데
    }

    /** 결합 문자·CRLF·고르지 않은 구간은 그대로 두고, 대체 문장도 trim·정규화하지 않는다. */
    @Test void combiningCharactersLineBreaksAndUnselectedTextArePreserved() {
        String body = "é 첫 줄\r\n둘째 줄\r\n\t셋째  줄 ";
        var middle = at(body, "둘째 줄", "  바뀐　둘째 줄\n");
        String patched = SuggestionPatch.apply(body, List.of(middle));
        assertThat(patched).isEqualTo("é 첫 줄\r\n  바뀐　둘째 줄\n\r\n\t셋째  줄 ");
        assertThat(patched).startsWith("é");                                            // NFC로 합치지 않음
    }

    /** 같은 문장이 여러 곳에 있어도 저장 위치의 것만 바꾼다(String.replace·원문 재검색 금지). */
    @Test void onlyTheStoredOccurrenceOfARepeatedSentenceIsReplaced() {
        String body = "좋은 그릇. 좋은 그릇. 좋은 그릇.";
        int second = body.indexOf("좋은 그릇.", 1);
        var middle = suggestion(body, second, second + "좋은 그릇.".length(), "튼튼한 그릇.");
        assertThat(SuggestionPatch.apply(body, List.of(middle))).isEqualTo("좋은 그릇. 튼튼한 그릇. 좋은 그릇.");
    }

    @Test void inputsAreNotModified() {
        var first = at(BODY, "첫 문장.", "X");
        var list = List.of(first);
        SuggestionPatch.apply(BODY, list);
        assertThat(first.getOriginalText()).isEqualTo("첫 문장.");
        assertThat(first.getStartOffset()).isZero();
    }

    // ---- fixtures ----------------------------------------------------------------------------------------

    private static void assertInvalid(String body, ContentReviewSuggestion... selected) {
        Throwable thrown = catchThrowable(() -> SuggestionPatch.apply(body, List.of(selected)));
        assertThat(thrown).isInstanceOf(ApiException.class);
        assertThat(((ApiException) thrown).code()).isEqualTo(ErrorCode.SUGGESTION_RANGE_INVALID);
    }

    private static ContentReviewSuggestion at(String body, String original, String replacement) {
        int start = body.indexOf(original);
        assertThat(start).isNotNegative();
        return suggestion(body, start, start + original.length(), replacement);
    }

    private static ContentReviewSuggestion suggestion(String body, int start, int end, String replacement) {
        return ContentReviewSuggestion.create(review(), 1, body.substring(start, end), "이유", replacement, start, end, T0);
    }

    /** 엔티티 생성 검사를 지나는 값으로 만든 뒤 저장 행이 어긋난 경우를 흉내 내 위치·발췌를 직접 바꾼다. */
    private static ContentReviewSuggestion raw(int start, int end, String original) {
        ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(review(), 1, "임시", "이유", "대체", 0, 1, T0);
        ReflectionTestUtils.setField(suggestion, "startOffset", start);
        ReflectionTestUtils.setField(suggestion, "endOffset", end);
        ReflectionTestUtils.setField(suggestion, "originalText", original);
        return suggestion;
    }

    private static ContentReview review() {
        ContentReview review = ContentReview.create(101L, 501L, "요약", null, null, T0);
        ReflectionTestUtils.setField(review, "contentReviewId", 71L);
        return review;
    }
}
