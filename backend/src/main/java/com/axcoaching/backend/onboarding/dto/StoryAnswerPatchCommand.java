package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;

/** Preserves omission separately from explicit null; skipped never implicitly clears text. */
public record StoryAnswerPatchCommand(StoryQuestionKey questionKey, long expectedVersion,
        PatchValue<String> answerText, PatchValue<String> detailText, PatchValue<Boolean> skipped) {}
