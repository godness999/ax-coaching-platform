package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;

/** API 7.1. Derived flags must be calculated by the service, not guessed from DTO defaults. */
public record StoryAnswerResponse(String storyAnswerId, String questionKey, int sortOrder,
        String answerText, String detailText, boolean skipped, String summaryText, String summarizedAt,
        String followupText, boolean valid, boolean summaryCurrent, String version, String updatedAt) {
    public static StoryAnswerResponse from(StoryAnswer answer, boolean valid, boolean summaryCurrent) {
        return new StoryAnswerResponse(DecimalStrings.id(answer.getStoryAnswerId()), answer.getQuestionKey().name(),
                answer.getSortOrder(), answer.getAnswerText(), answer.getDetailText(), answer.isSkipped(),
                answer.getSummaryText(), UtcTimestamps.formatNullable(answer.getSummarizedAt()),
                answer.getFollowupText(), valid, summaryCurrent, DecimalStrings.version(answer.getVersion()),
                UtcTimestamps.format(answer.getUpdatedAt()));
    }
}
