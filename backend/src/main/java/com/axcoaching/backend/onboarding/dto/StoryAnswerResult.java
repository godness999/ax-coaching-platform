package com.axcoaching.backend.onboarding.dto;

import java.util.Objects;

/**
 * API 6.3/7.1 D-ST-01 response {@code StoryAnswerResult {storyAnswer, directionItem}}: the DIRECTION item
 * when this save released its approval, otherwise null.
 */
public record StoryAnswerResult(StoryAnswerResponse storyAnswer, ChoiceItemResponse directionItem) {
    public StoryAnswerResult {
        Objects.requireNonNull(storyAnswer, "storyAnswer");
    }
}
