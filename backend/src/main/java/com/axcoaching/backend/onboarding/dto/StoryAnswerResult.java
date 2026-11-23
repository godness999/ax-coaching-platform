package com.axcoaching.backend.onboarding.dto;

import java.util.Objects;

/**
 * API 6.3/7.1 D-ST-01 response {@code StoryAnswerResult {storyAnswer, directionItem}}: the DIRECTION item
 * when this save released its approval, otherwise null. Needed to register D-ST-01 once the DIRECTION
 * release is integrated with choice_item (the route stays unregistered until then).
 */
public record StoryAnswerResult(StoryAnswerResponse storyAnswer, ChoiceItemResponse directionItem) {
    public StoryAnswerResult {
        Objects.requireNonNull(storyAnswer, "storyAnswer");
    }
}
