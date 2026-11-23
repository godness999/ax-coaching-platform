package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.onboarding.dto.StoryAnswerResponse;

/**
 * Service result of D-ST-01. Deliberately not the API DTO {@code StoryAnswerResult {storyAnswer,
 * directionItem}}: the ChoiceItem DTO does not exist before the candidate structure (unit 4) is
 * integrated, so only whether the DIRECTION approval was released is known here.
 */
public record StoryAnswerPatchResult(StoryAnswerResponse storyAnswer, boolean directionReleased) {}
