package com.axcoaching.backend.coaching.service;

import static com.axcoaching.backend.coaching.service.ContentReviewOutputFixtures.assertInvalid;
import static com.axcoaching.backend.coaching.service.ContentReviewOutputFixtures.inputs;
import static com.axcoaching.backend.coaching.service.ContentReviewOutputFixtures.output;
import static com.axcoaching.backend.coaching.service.ContentReviewOutputFixtures.snapshot;
import static com.axcoaching.backend.coaching.service.ContentReviewOutputFixtures.suggestion;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.coaching.service.ValidatedContentReview.Suggestion;
import com.axcoaching.backend.writing.service.ProductDescriptionOutputRules;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * W2-3-2(API B14.5 결과 검증 2~7번·B14.5.1): {@link ValidatedContentReview#validate}가 mock·BAZE 공통으로 필드·길이·
 * 서로게이트·원문 위치·겹침·순번·금지 표현을 판정하고, 하나라도 어기면 결과 전체를 {@code INVALID_AI_OUTPUT}으로 거절하는지
 * DB 없이 검증한다. 통과한 결과는 저장 문자열 그대로이고 서버가 위치와 순번을 계산한다.
 */
class ValidatedContentReviewTest {
    /** 세 문장의 기본 원문. 줄바꿈과 앞뒤 공백을 그대로 둔다. */
    private static final String BODY = "첫 문장입니다.\n둘째 문장입니다.\n셋째 문장입니다.";
    private static final ContentReviewSnapshot SNAPSHOT = snapshot(BODY);

    // ── 정상 결과와 저장 값 ─────────────────────────────────────────

    /** 제안 0개: 요약·부족한 정보·확인할 사실만 있는 결과도 성공이며 제안 목록은 빈 목록이다(RV-S09). */
    @Test void zeroSuggestionsIsAValidReview() {
        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT,
                new ContentReviewOutput("요약", "가격을 알려 주세요.", "공방 연혁을 확인해 주세요.", List.of()));

        assertThat(review.summary()).isEqualTo("요약");
        assertThat(review.missingInformation()).isEqualTo("가격을 알려 주세요.");
        assertThat(review.factsToVerify()).isEqualTo("공방 연혁을 확인해 주세요.");
        assertThat(review.suggestions()).isEmpty();
    }

    /** 제안 1개: 위치는 서버가 원문에서 계산하고 문구는 그대로 옮긴다. */
    @Test void oneSuggestionGetsServerComputedOffsets() {
        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT,
                output(suggestion("둘째 문장입니다.", "두 번째 문장이에요.", "말투를 맞춰요.")));

        assertThat(review.suggestions()).containsExactly(
                new Suggestion(1, "둘째 문장입니다.", "두 번째 문장이에요.", "말투를 맞춰요.", 9, 18));
        Suggestion only = review.suggestions().get(0);
        assertThat(BODY.substring(only.startOffset(), only.endOffset())).isEqualTo(only.originalText());
    }

    /** 제안 3개(상한): 원문 시작·중간·끝 위치를 모두 계산한다. */
    @Test void threeSuggestionsAtTheStartMiddleAndEnd() {
        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT, output(
                suggestion("첫 문장", "처음 문장"), suggestion("둘째", "두 번째"), suggestion("셋째 문장입니다.", "마지막 문장이에요.")));

        assertThat(review.suggestions()).extracting(Suggestion::sequenceNo, Suggestion::startOffset, Suggestion::endOffset)
                .containsExactly(tuple(1, 0, 4), tuple(2, 9, 11), tuple(3, 19, BODY.length()));
    }

    /** 원문 전체를 바꾸는 제안도 범위 [0, 길이)로 받는다. */
    @Test void aSuggestionMayCoverTheWholeBody() {
        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT, output(suggestion(BODY, "새 본문")));

        assertThat(review.suggestions().get(0).startOffset()).isZero();
        assertThat(review.suggestions().get(0).endOffset()).isEqualTo(BODY.length());
    }

    /** 유효한 문자열의 앞뒤 공백·줄바꿈은 자르지 않고 저장 값 그대로 둔다. */
    @Test void validTextsKeepTheirSurroundingWhitespace() {
        String body = "앞  \n 원문 조각 \n뒤";
        ValidatedContentReview review = ValidatedContentReview.validate(snapshot(body), new ContentReviewOutput(
                "  요약\n", "\n 부족 ", " 확인 \n", List.of(suggestion("  \n 원문 조각 \n", " 바꾼 조각\n", "\t이유 "))));

        assertThat(review.summary()).isEqualTo("  요약\n");
        assertThat(review.missingInformation()).isEqualTo("\n 부족 ");
        assertThat(review.factsToVerify()).isEqualTo(" 확인 \n");
        Suggestion only = review.suggestions().get(0);
        assertThat(only.originalText()).isEqualTo("  \n 원문 조각 \n");
        assertThat(only.replacementText()).isEqualTo(" 바꾼 조각\n");
        assertThat(only.reason()).isEqualTo("\t이유 ");
        assertThat(only.startOffset()).isEqualTo(1);
    }

    // ── 필드 검증 ─────────────────────────────────────────────────

    /** 필수 문구 네 개는 null·빈 문자열·공백만(NBSP·U+FEFF·줄바꿈 포함)을 모두 거절한다. */
    @Test void requiredTextsCannotBeNullEmptyOrBlank() {
        for (String blank : new String[] {"", " ", "\n\t ", " ﻿　"}) {
            assertInvalid("요약 " + blank.length(), ValidatedContentReview.BLANK, () -> ValidatedContentReview.validate(SNAPSHOT,
                    new ContentReviewOutput(blank, null, null, List.of())));
            assertInvalid("원문 " + blank.length(), ValidatedContentReview.BLANK,
                    () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion(blank, "바꿈"))));
            assertInvalid("대체 " + blank.length(), ValidatedContentReview.BLANK,
                    () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째", blank))));
            assertInvalid("이유 " + blank.length(), ValidatedContentReview.BLANK,
                    () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째", "두 번째", blank))));
        }
        assertInvalid("요약 null", ValidatedContentReview.FORMAT,
                () -> ValidatedContentReview.validate(SNAPSHOT, new ContentReviewOutput(null, null, null, List.of())));
        assertInvalid("원문 null", ValidatedContentReview.FORMAT,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion(null, "바꿈"))));
        assertInvalid("대체 null", ValidatedContentReview.FORMAT,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째", null))));
        assertInvalid("이유 null", ValidatedContentReview.FORMAT,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째", "두 번째", null))));
    }

    /** 폭 없는 공백(U+200B)은 내용으로 본다(API 3.7, 프론트 trim과 같음). */
    @Test void zeroWidthSpaceIsContentNotBlank() {
        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT,
                new ContentReviewOutput("​", "​", null, List.of()));
        assertThat(review.summary()).isEqualTo("​");
        assertThat(review.missingInformation()).isEqualTo("​");
    }

    /** 선택 문구는 null을 받고, 공백만이면 null로 정규화한다. */
    @Test void optionalTextsAcceptNullAndNormalizeBlankToNull() {
        for (String blank : new String[] {"", "  ", "\r\n", " "}) {
            ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT,
                    new ContentReviewOutput("요약", blank, blank, List.of()));
            assertThat(review.missingInformation()).as("공백 %d", blank.length()).isNull();
            assertThat(review.factsToVerify()).as("공백 %d", blank.length()).isNull();
        }
        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT, new ContentReviewOutput("요약", null, null, List.of()));
        assertThat(review.missingInformation()).isNull();
        assertThat(review.factsToVerify()).isNull();
    }

    /** 공백만인 선택 문구는 길이와 관계없이 null이 된다(빈 값 판정이 상한 검사보다 먼저, B14.5.1). */
    @Test void blankOptionalTextIsNullEvenWhenItIsLongerThanTheLimit() {
        String longBlank = " ".repeat(ValidatedContentReview.TEXT_MAX_LENGTH + 1);
        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT,
                new ContentReviewOutput("요약", longBlank, longBlank, List.of()));
        assertThat(review.missingInformation()).isNull();
        assertThat(review.factsToVerify()).isNull();
    }

    /** 여섯 문구 모두 trim하지 않은 원래 문자열로 5,000 UTF-16 코드 단위까지 받고 5,001은 거절한다. */
    @Test void everyTextIsLimitedToFiveThousandUtf16UnitsMeasuredUntrimmed() {
        String max = " " + "가".repeat(4_999);
        String over = " " + "가".repeat(5_000);
        assertThat(max).hasSize(5_000);

        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT,
                new ContentReviewOutput(max, max, max, List.of(suggestion("둘째", max, max))));
        assertThat(review.summary()).isEqualTo(max);
        assertThat(review.suggestions().get(0).replacementText()).isEqualTo(max);

        assertInvalid("요약", ValidatedContentReview.TOO_LONG, () -> ValidatedContentReview.validate(SNAPSHOT,
                new ContentReviewOutput(over, null, null, List.of())));
        assertInvalid("부족한 정보", ValidatedContentReview.TOO_LONG, () -> ValidatedContentReview.validate(SNAPSHOT,
                new ContentReviewOutput("요약", over, null, List.of())));
        assertInvalid("확인할 사실", ValidatedContentReview.TOO_LONG, () -> ValidatedContentReview.validate(SNAPSHOT,
                new ContentReviewOutput("요약", null, over, List.of())));
        assertInvalid("대체 문장", ValidatedContentReview.TOO_LONG,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째", over))));
        assertInvalid("이유", ValidatedContentReview.TOO_LONG,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째", "두 번째", over))));
    }

    /** 원문 부분도 5,000까지(원문 전체가 5,000인 본문), 5,001은 원문에 있어도 길이로 거절한다. */
    @Test void originalTextIsLimitedToFiveThousandUtf16Units() {
        String max = "가".repeat(5_000);
        ValidatedContentReview review = ValidatedContentReview.validate(snapshot(max), output(suggestion(max, "짧게")));
        assertThat(review.suggestions().get(0).endOffset()).isEqualTo(5_000);

        String over = "가".repeat(5_001);
        assertInvalid("원문 5,001", ValidatedContentReview.TOO_LONG,
                () -> ValidatedContentReview.validate(snapshot(over), output(suggestion(over, "짧게"))));
    }

    /**
     * UTF-8 바이트 상한: UTF-16 코드 단위 하나는 UTF-8 최대 3바이트(서로게이트 쌍 두 단위는 4바이트)이므로 5,000 단위 안의
     * 문자열은 최대 15,000바이트다. 60,000바이트 상한은 계약대로 검사하지만 길이 상한 안에서는 먼저 걸리지 않는다.
     */
    @Test void utf8ByteLimitHoldsForTheLargestCharactersWithinTheLengthLimit() {
        String hangul = "한".repeat(5_000);
        String emoji = "😀".repeat(2_500);
        assertThat(hangul.getBytes(StandardCharsets.UTF_8)).hasSize(15_000);
        assertThat(emoji).hasSize(5_000);
        assertThat(emoji.getBytes(StandardCharsets.UTF_8)).hasSize(10_000);

        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT,
                new ContentReviewOutput(hangul, emoji, hangul, List.of(suggestion("둘째", emoji, hangul))));
        assertThat(review.summary()).isEqualTo(hangul);

        assertInvalid("이모지 2,501개 = 5,002 단위", ValidatedContentReview.TOO_LONG, () -> ValidatedContentReview.validate(SNAPSHOT,
                new ContentReviewOutput(emoji + "😀", null, null, List.of())));
    }

    /** 짝 없는 상위·하위 서로게이트와 뒤바뀐 쌍은 모든 문구에서 형식 오류다. */
    @Test void unpairedSurrogatesAreRejectedInEveryText() {
        for (String broken : new String[] {"앞\uD83D", "\uDE00뒤", "가\uDE00\uD83D나"}) {
            assertInvalid("요약", ValidatedContentReview.FORMAT, () -> ValidatedContentReview.validate(SNAPSHOT,
                    new ContentReviewOutput(broken, null, null, List.of())));
            assertInvalid("부족한 정보", ValidatedContentReview.FORMAT, () -> ValidatedContentReview.validate(SNAPSHOT,
                    new ContentReviewOutput("요약", broken, null, List.of())));
            assertInvalid("확인할 사실", ValidatedContentReview.FORMAT, () -> ValidatedContentReview.validate(SNAPSHOT,
                    new ContentReviewOutput("요약", null, broken, List.of())));
            assertInvalid("원문", ValidatedContentReview.FORMAT,
                    () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion(broken, "바꿈"))));
            assertInvalid("대체", ValidatedContentReview.FORMAT,
                    () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째", broken))));
            assertInvalid("이유", ValidatedContentReview.FORMAT,
                    () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째", "두 번째", broken))));
        }
    }

    /** 원문과 정확히 같은 대체 문장은 거절하고, 공백 하나라도 다르면 바꾸는 제안으로 받는다. */
    @Test void replacementMustDifferFromTheOriginalExactly() {
        assertInvalid("같은 문장", ValidatedContentReview.UNCHANGED,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째 문장입니다.", "둘째 문장입니다."))));
        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT,
                output(suggestion("둘째 문장입니다.", "둘째 문장입니다. ")));
        assertThat(review.suggestions().get(0).replacementText()).isEqualTo("둘째 문장입니다. ");
    }

    /** 빈 대체 문장(삭제 제안)은 받지 않는다(RU-03). */
    @Test void emptyReplacementIsNotADeletion() {
        assertInvalid("삭제 제안", ValidatedContentReview.BLANK,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째 문장입니다.", ""))));
    }

    /** 제안 4개는 각 제안이 올바라도 거절한다(RV-S10). */
    @Test void fourSuggestionsAreRejected() {
        assertInvalid("제안 4개", ValidatedContentReview.TOO_MANY, () -> ValidatedContentReview.validate(SNAPSHOT, output(
                suggestion("첫", "처음"), suggestion("둘째", "두 번째"), suggestion("셋째", "세 번째"), suggestion("입니다.\n둘", "이에요.\n둘"))));
    }

    /** 제안 목록이 없거나 null 원소가 있으면 형식 오류, 출력 자체가 없으면 빈 응답이다. */
    @Test void missingListNullElementAndMissingOutputAreRejected() {
        assertInvalid("목록 null", ValidatedContentReview.FORMAT,
                () -> ValidatedContentReview.validate(SNAPSHOT, new ContentReviewOutput("요약", null, null, null)));
        assertInvalid("원소 null", ValidatedContentReview.FORMAT, () -> ValidatedContentReview.validate(SNAPSHOT,
                new ContentReviewOutput("요약", null, null, Arrays.asList(suggestion("둘째", "두 번째"), null))));
        assertInvalid("출력 없음", ValidatedContentReview.EMPTY_RESPONSE, () -> ValidatedContentReview.validate(SNAPSHOT, null));
    }

    // ── 원문 위치 ─────────────────────────────────────────────────

    /** 원문에 없는 문장은 위치를 정할 수 없어 거절한다(RV-S11). */
    @Test void textThatIsNotInTheBodyIsRejected() {
        assertInvalid("없는 문장", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("넷째 문장입니다.", "바꿈"))), "넷째 문장입니다.");
    }

    /** 두 번 이상 나오는 문장은 어느 쪽인지 정할 수 없어 거절한다(RV-S11). */
    @Test void repeatedTextIsRejected() {
        String body = "좋은 그릇입니다. 매일 씁니다. 좋은 그릇입니다.";
        assertInvalid("반복 문장", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(snapshot(body), output(suggestion("좋은 그릇입니다.", "고운 그릇이에요."))));
        // 더 긴 구절로 인용하면 한 번만 나오므로 받는다(B14.5 4번의 프롬프트 요구).
        ValidatedContentReview review = ValidatedContentReview.validate(snapshot(body),
                output(suggestion("매일 씁니다. 좋은 그릇입니다.", "매일 쓰는 고운 그릇이에요.")));
        assertThat(review.suggestions().get(0).startOffset()).isEqualTo(10);
    }

    /** 겹치는 출현도 센다: "aaaa"의 "aa"는 3번, "aaa"의 "aa"는 2번이라 모두 거절한다. */
    @Test void overlappingOccurrencesAreCounted() {
        assertInvalid("aaaa/aa", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(snapshot("aaaa"), output(suggestion("aa", "b"))));
        assertInvalid("aaa/aa", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(snapshot("aaa"), output(suggestion("aa", "b"))));
        assertInvalid("ababa/aba", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(snapshot("ababa"), output(suggestion("aba", "x"))));
        assertThat(ValidatedContentReview.validate(snapshot("aab"), output(suggestion("aa", "b"))).suggestions().get(0).startOffset())
                .isZero();
    }

    /** CRLF와 LF는 다른 문자열이다: 정규화하지 않고, CR도 위치에 센다. */
    @Test void crlfAndLfAreNotNormalized() {
        String body = "첫 줄\r\n둘째 줄";
        assertInvalid("LF로 인용", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(snapshot(body), output(suggestion("첫 줄\n둘째", "바꿈"))));
        Suggestion found = ValidatedContentReview.validate(snapshot(body), output(suggestion("\r\n둘째 줄", "\n둘째 줄"))).suggestions().get(0);
        assertThat(found.startOffset()).isEqualTo(3);
        assertThat(found.endOffset()).isEqualTo(body.length());
    }

    /** NFC로 정규화해야만 일치하는 원문(분해형 한글 본문에 조합형 인용, 그 반대)은 거절한다. */
    @Test void textThatMatchesOnlyAfterNfcIsRejected() {
        String decomposed = Normalizer.normalize("유기 그릇", Normalizer.Form.NFD);
        assertThat(decomposed).isNotEqualTo("유기 그릇");
        assertInvalid("분해형 본문", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(snapshot("고운 " + decomposed), output(suggestion("유기 그릇", "놋그릇"))));
        assertInvalid("분해형 인용", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(snapshot("고운 유기 그릇"), output(suggestion(decomposed, "놋그릇"))));
        // 저장된 분해형 그대로 인용하면 위치는 분해형 코드 단위로 센다.
        Suggestion exact = ValidatedContentReview.validate(snapshot("고운 " + decomposed), output(suggestion(decomposed, "놋그릇")))
                .suggestions().get(0);
        assertThat(exact.endOffset() - exact.startOffset()).isEqualTo(decomposed.length());
    }

    /** trim·대소문자 변환을 하지 않는다. */
    @Test void caseAndSurroundingSpaceMustMatchExactly() {
        assertInvalid("대소문자", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(snapshot("Brass bowl"), output(suggestion("brass", "Bronze"))));
        assertInvalid("본문에 없는 뒤 공백", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(snapshot("Brass bowl"), output(suggestion("bowl ", "cup"))));
    }

    /** 한글·이모지·결합 문자가 섞인 본문의 위치는 UTF-16 코드 단위이고 서로게이트 쌍을 가르지 않는다. */
    @Test void offsetsAreUtf16CodeUnitsAndKeepSurrogatePairsWhole() {
        String body = "🪴 유기 그릇 😀 café 끝";
        ValidatedContentReview review = ValidatedContentReview.validate(snapshot(body), output(
                suggestion("유기 그릇", "놋그릇"), suggestion("😀", "🙂"), suggestion("café", "카페")));

        assertThat(review.suggestions()).extracting(Suggestion::startOffset, Suggestion::endOffset)
                .containsExactly(tuple(3, 8), tuple(9, 11), tuple(12, 17));
        for (Suggestion s : review.suggestions()) {
            assertThat(body.substring(s.startOffset(), s.endOffset())).isEqualTo(s.originalText());
            assertThat(Character.isLowSurrogate(body.charAt(s.startOffset()))).isFalse();
            assertThat(Character.isHighSurrogate(body.charAt(s.endOffset() - 1))).isFalse();
        }
    }

    /** 결합 문자만 따로 인용하면 기본 문자와 떨어진 범위가 되지만 원문에 한 번 있으므로 계약상 받는다(UTF-16 그대로 비교). */
    @Test void combiningMarkAloneIsLocatedAsStored() {
        Suggestion mark = ValidatedContentReview.validate(snapshot("café"), output(suggestion("́", "̀")))
                .suggestions().get(0);
        assertThat(mark.startOffset()).isEqualTo(4);
        assertThat(mark.endOffset()).isEqualTo(5);
    }

    // ── 제안 사이의 겹침과 순번 ─────────────────────────────────────

    /** 같은 범위를 두 번 제안하면 거절한다(같은 원문 두 번 포함). */
    @Test void identicalRangesAreRejected() {
        assertInvalid("같은 범위", ValidatedContentReview.OVERLAP, () -> ValidatedContentReview.validate(SNAPSHOT,
                output(suggestion("둘째", "두 번째"), suggestion("둘째", "2번째"))));
    }

    /** 일부만 겹쳐도 거절한다. */
    @Test void partiallyOverlappingRangesAreRejected() {
        assertInvalid("일부 겹침", ValidatedContentReview.OVERLAP, () -> ValidatedContentReview.validate(SNAPSHOT,
                output(suggestion("첫 문장입니다.\n둘째", "처음"), suggestion("둘째 문장", "두 번째 문장"))));
    }

    /** 한 범위가 다른 범위를 포함해도 거절한다(포함하는 쪽이 앞이든 뒤든). */
    @Test void containedRangesAreRejected() {
        assertInvalid("뒤가 포함", ValidatedContentReview.OVERLAP, () -> ValidatedContentReview.validate(SNAPSHOT,
                output(suggestion("둘째", "두 번째"), suggestion("둘째 문장입니다.", "두 번째 문장이에요."))));
        assertInvalid("끝이 같은 포함", ValidatedContentReview.OVERLAP, () -> ValidatedContentReview.validate(SNAPSHOT,
                output(suggestion("문장입니다.\n셋째", "문장\n셋째"), suggestion("셋째", "세 번째"))));
        assertInvalid("안쪽 포함", ValidatedContentReview.OVERLAP, () -> ValidatedContentReview.validate(SNAPSHOT,
                output(suggestion("\n둘째", "\n두 번째"), suggestion("첫 문장입니다.\n둘째 문장", "처음 문장이에요.\n두 번째 문장"))));
    }

    /** 맞닿은 범위(앞 끝 = 뒤 시작)와 떨어진 범위는 함께 받는다(RV-S13). */
    @Test void adjacentAndSeparateRangesAreAllowed() {
        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT, output(
                suggestion("첫 문장입니다.", "처음 문장이에요."), suggestion("\n둘째", "\n두 번째"), suggestion("셋째", "세 번째")));

        List<Suggestion> s = review.suggestions();
        assertThat(s.get(0).endOffset()).as("맞닿음").isEqualTo(s.get(1).startOffset());
        assertThat(s.get(1).endOffset()).as("떨어짐").isLessThan(s.get(2).startOffset());
    }

    /** 순번은 모델 출력 순서가 아니라 원문 위치 순으로 1부터 다시 매긴다. */
    @Test void sequenceNumbersFollowTheBodyNotTheModelOrder() {
        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT, output(
                suggestion("셋째", "세 번째", "셋"), suggestion("첫", "처음", "하나"), suggestion("둘째", "두 번째", "둘")));

        assertThat(review.suggestions()).extracting(Suggestion::sequenceNo, Suggestion::reason)
                .containsExactly(tuple(1, "하나"), tuple(2, "둘"), tuple(3, "셋"));
        assertThat(review.suggestions()).isSortedAccordingTo((a, b) -> Integer.compare(a.startOffset(), b.startOffset()));
    }

    // ── 금지 표현과 근거 ────────────────────────────────────────────

    /** 원문·출처 어디에도 없는 금지 표현을 대체 문장에 새로 넣으면 결과 전체를 거절한다(목록 7개 각각). */
    @Test void ungroundedGuardedTermsAreRejected() {
        for (String term : ProductDescriptionOutputRules.GUARDED_TERMS) {
            assertInvalid(term, ValidatedContentReview.UNGROUNDED,
                    () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째 문장입니다.", "둘째 " + term + " 문장"))));
        }
    }

    /** 그 제안의 원문 부분에 이미 있는 표현은 다시 표현해도 된다. */
    @Test void termInTheSameOriginalTextIsGrounded() {
        String body = "명장이 만든 그릇입니다. 매일 씁니다.";
        ValidatedContentReview review = ValidatedContentReview.validate(snapshot(body),
                output(suggestion("명장이 만든 그릇입니다.", "명장의 손으로 만든 그릇이에요.")));
        assertThat(review.suggestions()).hasSize(1);
    }

    /** 상품 값·공방(프로필) 값·브랜드 확정 본문 가운데 하나에 있는 표현은 근거가 있다. */
    @Test void termInProductProfileOrBrandSourcesIsGrounded() {
        ContentReviewSnapshot productGround = snapshot(" 제목 ", BODY, inputs("특허 받은 합금", "놋 공방", "브랜드 본문"));
        ContentReviewSnapshot profileGround = snapshot(" 제목 ", BODY, inputs("놋쇠", "수상 공방", "브랜드 본문"));
        ContentReviewSnapshot brandGround = snapshot(" 제목 ", BODY, inputs("놋쇠", "놋 공방", "인증을 받은 공방"));

        assertThat(ValidatedContentReview.validate(productGround, output(suggestion("둘째", "특허 합금")))).isNotNull();
        assertThat(ValidatedContentReview.validate(profileGround, output(suggestion("둘째", "수상 공방")))).isNotNull();
        assertThat(ValidatedContentReview.validate(brandGround, output(suggestion("둘째", "인증 공방")))).isNotNull();
        assertInvalid("브랜드 결과 없음", ValidatedContentReview.UNGROUNDED, () -> ValidatedContentReview.validate(
                snapshot(" 제목 ", BODY, inputs("놋쇠", "놋 공방", null)), output(suggestion("둘째", "인증 공방"))));
    }

    /** 같은 본문의 다른 문장·검토 원문 제목에만 있는 표현은 이 제안의 근거가 아니다. */
    @Test void otherSentencesAndTheTitleAreNotGrounds() {
        String body = "효능이 좋다는 말은 쓰지 않습니다. 매일 쓰는 그릇입니다.";
        ContentReviewSnapshot snapshot = snapshot("명장 그릇", body, inputs("놋쇠", "놋 공방", "브랜드 본문"));
        assertInvalid("다른 문장의 효능", ValidatedContentReview.UNGROUNDED, () -> ValidatedContentReview.validate(snapshot,
                output(suggestion("매일 쓰는 그릇입니다.", "효능 있는 그릇이에요."))));
        assertInvalid("제목의 명장", ValidatedContentReview.UNGROUNDED, () -> ValidatedContentReview.validate(snapshot,
                output(suggestion("매일 쓰는 그릇입니다.", "명장 그릇이에요."))));
    }

    /**
     * 출처의 기술 메타데이터(JSON 키·ID·version·결과 ID·해시)와 정수 값은 근거가 아니다. 근거 목록은 문자열 값과 브랜드 본문뿐이며,
     * 값 하나 안에서만 찾는다(값 둘을 이어 붙여 표현을 만들지 않음).
     */
    @Test void technicalMetadataIsNotAGround() {
        ContentReviewSnapshot snapshot = snapshot(" 제목 ", BODY, inputs("효", "능 공방", "브랜드 본문"));
        assertThat(ProductDescriptionOutputRules.sources(snapshot.inputs())).containsExactly(
                "유기 그릇", "효", "38000", "방짜", "능 공방", "김유기", "유기", "DETAIL_PAGE", "유기 그릇 상세페이지", "선물용", "단정함",
                "브랜드 본문");
        assertInvalid("값 경계를 넘는 효능", ValidatedContentReview.UNGROUNDED,
                () -> ValidatedContentReview.validate(snapshot, output(suggestion("둘째", "효능"))));
        assertThat(snapshot.canonicalJson()).as("메타데이터 문자열에도 금지 표현 없음").doesNotContain("%", "인증");
        assertInvalid("버전·ID 숫자로 % 근거 없음", ValidatedContentReview.UNGROUNDED,
                () -> ValidatedContentReview.validate(snapshot, output(suggestion("둘째", "30% 둘째"))));
    }

    /** 금지 표현은 NFC로 비교한다: 분해형으로 써도 빠져나가지 못하고, 분해형 근거도 근거로 센다. */
    @Test void guardedTermsAreComparedInNfc() {
        String nfdMasterTitle = Normalizer.normalize("명장", Normalizer.Form.NFD);
        assertInvalid("분해형 대체 문장", ValidatedContentReview.UNGROUNDED,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("둘째", nfdMasterTitle + " 둘째"))));

        String body = nfdMasterTitle + "의 그릇입니다.";
        assertThat(ValidatedContentReview.validate(snapshot(body), output(suggestion(nfdMasterTitle + "의 그릇", "명장이 만든 그릇"))))
                .isNotNull();
        ContentReviewSnapshot nfdSource = snapshot(" 제목 ", BODY, inputs("놋쇠", nfdMasterTitle + " 공방", "브랜드 본문"));
        assertThat(ValidatedContentReview.validate(nfdSource, output(suggestion("둘째", "명장 둘째")))).isNotNull();
        // NFC 비교는 금지 표현 판정에만 쓰고 저장 문자열은 그대로다.
        assertThat(ValidatedContentReview.validate(snapshot(body), output(suggestion(nfdMasterTitle + "의 그릇", "그릇"))).suggestions()
                .get(0).originalText()).isEqualTo(nfdMasterTitle + "의 그릇");
    }

    /** 요약·부족한 정보·확인할 사실·이유는 사실 확인을 요청하는 문장이므로 금지 표현 검사를 하지 않는다. */
    @Test void reviewCommentsMayMentionGuardedTermsToAskForVerification() {
        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT, new ContentReviewOutput(
                "명장·무형문화재 표현은 근거를 확인해 주세요.", "수상·특허 기록이 있으면 알려 주세요.", "인증·효능·소재 100% 문장을 확인해 주세요.",
                List.of(suggestion("둘째", "두 번째", "인증 표현이 없어 그대로 두었어요."))));
        assertThat(review.factsToVerify()).contains("%");
        assertThat(review.suggestions().get(0).reason()).contains("인증");
    }

    // ── 전체 결과의 무결성 ──────────────────────────────────────────

    /** 제안 3개 가운데 1개만 잘못돼도(어느 규칙이든) 결과 전체를 거절하고 나머지를 살리지 않는다(RU-02). */
    @Test void oneBadSuggestionRejectsTheWholeResult() {
        ContentReviewOutput.Suggestion good1 = suggestion("첫 문장", "처음 문장");
        ContentReviewOutput.Suggestion good2 = suggestion("둘째", "두 번째");
        assertInvalid("위치", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(good1, good2, suggestion("없는 문장", "바꿈"))));
        assertInvalid("금지 표현", ValidatedContentReview.UNGROUNDED,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(good1, suggestion("셋째", "특허 셋째"), good2)));
        assertInvalid("빈 이유", ValidatedContentReview.BLANK,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(suggestion("셋째", "세 번째", " "), good1, good2)));
        assertInvalid("겹침", ValidatedContentReview.OVERLAP,
                () -> ValidatedContentReview.validate(SNAPSHOT, output(good1, good2, suggestion("둘째 문", "두 번째 문"))));
    }

    /** 검증 결과와 그 제안 목록은 바꿀 수 없고, 검증 전 출력의 목록을 나중에 바꿔도 영향이 없다. */
    @Test void validatedResultIsImmutable() {
        List<ContentReviewOutput.Suggestion> source = new ArrayList<>(List.of(suggestion("둘째", "두 번째")));
        ContentReviewOutput output = new ContentReviewOutput("요약", null, null, source);
        source.add(suggestion("셋째", "세 번째"));
        assertThat(output.suggestions()).as("검증 전 출력도 만든 때의 목록으로 고정").hasSize(1);
        assertThatThrownBy(() -> output.suggestions().add(null)).isInstanceOf(UnsupportedOperationException.class);

        ValidatedContentReview review = ValidatedContentReview.validate(SNAPSHOT, output);
        assertThatThrownBy(() -> review.suggestions().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> review.suggestions().set(0, null)).isInstanceOf(UnsupportedOperationException.class);
        assertThat(review).isEqualTo(ValidatedContentReview.validate(SNAPSHOT, output));
    }

    /** 서버 계산 위치·순번의 불변조건을 어긴 제안 값은 만들 수 없다(서버 결함, 출력 오류가 아님). */
    @Test void suggestionRecordGuardsItsOffsetsAndSequence() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Suggestion(0, "가", "나", "이유", 0, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Suggestion(4, "가", "나", "이유", 0, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Suggestion(1, "가", "나", "이유", -1, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new Suggestion(1, "가", "나", "이유", 1, 1));
        assertThatIllegalArgumentException().as("범위 길이 ≠ 원문 길이").isThrownBy(() -> new Suggestion(1, "가나", "다", "이유", 0, 1));
    }

    /** 스냅샷이 없는 호출은 서버 결함이므로 INVALID_AI_OUTPUT으로 바꾸지 않는다. */
    @Test void missingSnapshotIsAServerDefectNotAnOutputError() {
        assertThatNullPointerException().isThrownBy(() -> ValidatedContentReview.validate(null, output()));
        assertThatNullPointerException().isThrownBy(() -> ValidatedContentReview.validateJson(null, "{}"));
    }

    /** 실패 문구와 toString에는 원문·AI 문장·작가 값이 없다. */
    @Test void failuresAndToStringNeverCarryTheTexts() {
        String secret = "비밀 문장입니다.";
        ContentReviewSnapshot snapshot = snapshot(" 제목 ", "앞 " + secret + " 뒤", inputs("숨은 소재", "놋 공방", "브랜드 본문"));
        assertInvalid("위치", ValidatedContentReview.NOT_LOCATED,
                () -> ValidatedContentReview.validate(snapshot, output(suggestion(secret + "x", "AI 문장"))), secret, "AI 문장", "숨은 소재");
        assertInvalid("금지 표현", ValidatedContentReview.UNGROUNDED,
                () -> ValidatedContentReview.validate(snapshot, output(suggestion(secret, "명장 AI 문장"))), secret, "AI 문장", "숨은 소재");

        ValidatedContentReview review = ValidatedContentReview.validate(snapshot, output(suggestion(secret, "AI 문장")));
        assertThat(review.toString()).doesNotContain(secret, "AI 문장", "요약입니다.");
        assertThat(review.suggestions().get(0).toString()).doesNotContain(secret, "AI 문장");
        assertThat(output(suggestion(secret, "AI 문장")).toString()).doesNotContain(secret, "AI 문장", "요약입니다.");
        assertThat(suggestion(secret, "AI 문장").toString()).doesNotContain(secret, "AI 문장");
    }

    private static org.assertj.core.groups.Tuple tuple(Object... values) {
        return org.assertj.core.groups.Tuple.tuple(values);
    }
}
