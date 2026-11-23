package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.onboarding.entity.OnboardingProgress;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import java.time.Instant;
import org.springframework.test.util.ReflectionTestUtils;

/** Detached entities for mock unit tests (the real constructors are JPA-only by design). */
final class OnboardingTestEntities {
    static final Instant CREATED = Instant.parse("2026-11-23T00:00:00Z");

    private OnboardingTestEntities() {}

    static <T> T instance(Class<T> type) {
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static OnboardingProgress root() {
        OnboardingProgress root = instance(OnboardingProgress.class);
        ReflectionTestUtils.setField(root, "onboardingProgressId", 1L);
        ReflectionTestUtils.setField(root, "createdAt", CREATED);
        ReflectionTestUtils.setField(root, "updatedAt", CREATED);
        return root;
    }

    static StoryAnswer answer(StoryQuestionKey key, long version, String answerText, String detailText,
                              boolean skipped) {
        StoryAnswer answer = instance(StoryAnswer.class);
        ReflectionTestUtils.setField(answer, "storyAnswerId", 7L);
        ReflectionTestUtils.setField(answer, "questionKey", key);
        ReflectionTestUtils.setField(answer, "sortOrder", key.getSortOrder());
        ReflectionTestUtils.setField(answer, "answerText", answerText);
        ReflectionTestUtils.setField(answer, "detailText", detailText);
        ReflectionTestUtils.setField(answer, "skipped", skipped);
        ReflectionTestUtils.setField(answer, "version", version);
        ReflectionTestUtils.setField(answer, "createdAt", CREATED);
        ReflectionTestUtils.setField(answer, "updatedAt", CREATED);
        return answer;
    }
}
