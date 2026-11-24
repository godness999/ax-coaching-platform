package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.dto.StoryAnswerResponse;
import com.axcoaching.backend.onboarding.dto.StoryAnswerResult;
import java.util.Objects;

/**
 * Service result of D-ST-01: the saved answer and the DIRECTION item when this save released its approval
 * (null otherwise, including for a no-op). {@link #toResult()} is the API 7.1 response
 * {@code StoryAnswerResult {storyAnswer, directionItem}} with the same values.
 */
public record StoryAnswerPatchResult(StoryAnswerResponse storyAnswer, ChoiceItemResponse directionItem) {
    public StoryAnswerPatchResult {
        Objects.requireNonNull(storyAnswer, "storyAnswer");
    }

    public boolean directionReleased() {
        return directionItem != null;
    }

    public StoryAnswerResult toResult() {
        return new StoryAnswerResult(storyAnswer, directionItem);
    }
}
