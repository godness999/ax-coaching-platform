package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import org.junit.jupiter.api.Test;
import static com.axcoaching.backend.onboarding.entity.StoryQuestionKey.*;
import static org.assertj.core.api.Assertions.*;

/** Pure rules mirrored from the frontend (isStoryAnswerValid, storySummary, followup v1). */
class StoryAnswerRulesTest {
    private static final String NBSP = " ";
    private static final String BOM = "﻿";
    private static final String ZWSP = "​";
    private static final String EMOJI = "😀";

    @Test void textAnswersNeedFiveUtf16UnitsAfterJsTrim() {
        assertThat(StoryAnswerRules.valid(ORIGIN, null)).isFalse();
        assertThat(StoryAnswerRules.valid(ORIGIN, "1234")).isFalse();
        assertThat(StoryAnswerRules.valid(ORIGIN, "12345")).isTrue();
        assertThat(StoryAnswerRules.valid(PRINCIPLE, "  1234 \n")).isFalse();
        assertThat(StoryAnswerRules.valid(CUSTOMER, NBSP + "1234" + BOM)).as("NBSP/FEFF trimmed like JS").isFalse();
        assertThat(StoryAnswerRules.valid(IMPRESSION, ZWSP + "1234")).as("ZWSP is content").isTrue();
        assertThat(StoryAnswerRules.valid(IMPRESSION, EMOJI + EMOJI + EMOJI)).as("6 UTF-16 units like JS").isTrue();
        assertThat(StoryAnswerRules.valid(IMPRESSION, "가나다라")).isFalse();
    }

    @Test void monthlyGoalIsAPositiveAsciiInteger() {
        for (String ok : new String[]{"1", "999999", "007", " 12 "}) {
            assertThat(StoryAnswerRules.valid(MONTHLY_GOAL, ok)).as(ok).isTrue();
        }
        for (String bad : new String[]{null, "", "0", "000", "1.5", "-1", "1e3", "١٢", "12a"}) {
            assertThat(StoryAnswerRules.valid(MONTHLY_GOAL, bad)).as(String.valueOf(bad)).isFalse();
        }
    }

    @Test void summaryJoinsNonBlankPartsWithNewlineAndTrimsOuterWhitespaceOnly() {
        assertThat(StoryAnswerRules.summary("답변입니다요", null)).isEqualTo("답변입니다요");
        assertThat(StoryAnswerRules.summary(" 답 ", " 보충 ")).isEqualTo("답 \n 보충");
        assertThat(StoryAnswerRules.summary(null, "\t보충\n")).isEqualTo("보충");
        assertThat(StoryAnswerRules.summary("   ", "x")).isEqualTo("x");
        assertThat(StoryAnswerRules.summary(null, null)).isEmpty();
    }

    @Test void followupV1MatchesFrontendTextsForThreeQuestionsOnly() {
        assertThat(StoryAnswerRules.followup(ORIGIN))
                .contains("처음 작업을 배웠던 때나 첫 작품을 만들었던 장면이 떠오르시나요?");
        assertThat(StoryAnswerRules.followup(PRINCIPLE))
                .contains("재료를 고르거나 마무리할 때 특히 신경 쓰는 부분이 있나요?");
        assertThat(StoryAnswerRules.followup(CUSTOMER))
                .contains("아직 고객을 만나기 전이라면, 누구에게 선물하고 싶은 작품인지 떠올려보셔도 좋아요.");
        assertThat(StoryAnswerRules.followup(IMPRESSION)).isEmpty();
        assertThat(StoryAnswerRules.followup(MONTHLY_GOAL)).isEmpty();
        for (StoryQuestionKey key : StoryQuestionKey.values()) {
            StoryAnswerRules.followup(key).ifPresent(text -> assertThat(text.length()).isLessThanOrEqualTo(500));
        }
    }

    @Test void blankTextTrimMatchesEcmaScriptTrim() {
        assertThat(BlankText.trim(null)).isNull();
        assertThat(BlankText.trim("")).isEmpty();
        assertThat(BlankText.trim(" \t\n\r\u000B\f" + NBSP + BOM + "　   ")).isEmpty();
        assertThat(BlankText.trim("  가 나\n")).isEqualTo("가 나");
        assertThat(BlankText.trim(ZWSP + "x" + ZWSP)).as("ZWSP is not whitespace").isEqualTo(ZWSP + "x" + ZWSP);
    }
}
