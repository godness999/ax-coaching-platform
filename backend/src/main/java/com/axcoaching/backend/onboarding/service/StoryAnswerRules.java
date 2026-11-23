package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;

/**
 * Deterministic story rules shared by D-ST-01~03 responses (and later D-ON-01). No AI, no ai_job,
 * no persistence. Mirrors the frontend rules so server and screen agree:
 * <ul>
 *   <li>validity (API 8.3) = {@code onboardingModel.js isStoryAnswerValid}</li>
 *   <li>summary (D-ST-02) = {@code onboardingMockService.js storySummary}</li>
 *   <li>followup v1 (D-ST-03) = {@code questionContent.js storyQuestions[i].followup}</li>
 * </ul>
 * "trim" is ECMAScript trim ({@link BlankText#trim}); lengths are UTF-16 code units like JS.
 */
public final class StoryAnswerRules {
    /** Server-owned fixed template version (API 8.1 "고정 후속 질문 v1"); bump when texts change. */
    public static final String FOLLOWUP_TEMPLATE_VERSION = "followup-v1";

    private static final Map<StoryQuestionKey, String> FOLLOWUPS_V1 = new EnumMap<>(Map.of(
            StoryQuestionKey.ORIGIN, "처음 작업을 배웠던 때나 첫 작품을 만들었던 장면이 떠오르시나요?",
            StoryQuestionKey.PRINCIPLE, "재료를 고르거나 마무리할 때 특히 신경 쓰는 부분이 있나요?",
            StoryQuestionKey.CUSTOMER, "아직 고객을 만나기 전이라면, 누구에게 선물하고 싶은 작품인지 떠올려보셔도 좋아요."));

    private StoryAnswerRules() {}

    /** API 8.3: MONTHLY_GOAL is a positive integer; others are at least 5 characters after trim. */
    public static boolean valid(StoryQuestionKey key, String answerText) {
        String trimmed = BlankText.trim(answerText == null ? "" : answerText);
        if (key == StoryQuestionKey.MONTHLY_GOAL) {
            return trimmed.matches("[0-9]+") && trimmed.chars().anyMatch(c -> c != '0');
        }
        return trimmed.length() >= 5;
    }

    /** {@code trim(join("\n", non-blank [answer, detail]))}; "" when both are blank. */
    public static String summary(String answerText, String detailText) {
        var joined = new StringJoiner("\n");
        if (!BlankText.isBlank(answerText)) joined.add(answerText);
        if (!BlankText.isBlank(detailText)) joined.add(detailText);
        return BlankText.trim(joined.toString());
    }

    /** Derived: the stored summary equals the summary of the current answer/detail. */
    public static boolean summaryCurrent(StoryAnswer answer) {
        return answer.getSummaryText() != null
                && answer.getSummaryText().equals(summary(answer.getAnswerText(), answer.getDetailText()));
    }

    public static boolean valid(StoryAnswer answer) {
        return valid(answer.getQuestionKey(), answer.getAnswerText());
    }

    /** Fixed followup for ORIGIN/PRINCIPLE/CUSTOMER only; empty for unsupported questions. */
    public static Optional<String> followup(StoryQuestionKey key) {
        return Optional.ofNullable(FOLLOWUPS_V1.get(key));
    }
}
