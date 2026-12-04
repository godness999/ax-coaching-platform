package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.dto.StoryAnswerPatchCommand;
import com.axcoaching.backend.onboarding.dto.StoryAnswerResponse;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.onboarding.repository.StoryAnswerRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-ST-01~03 (API 6.3; ERD 4.23). Every method runs in one write transaction with the lock order
 * onboarding root → story_answer (→ DIRECTION choice_item for D-ST-01) and the decision order
 * root lock (503) → answer lock (503 if the initial row is missing) → expectedVersion (409) →
 * business rule (422) → no-op check → write + flush → response. Responses are built before commit
 * and must be sent only after the method returns; any exception rolls everything back.
 *
 * <p>No idempotency key: these are versioned writes, so a resent request after success carries a
 * stale expectedVersion and gets 409 (API 3.6 last bullet). D-ST-02/03 are deterministic and never
 * create an ai_job (API 4.1).
 */
@Service
public class StoryAnswerService {
    private final OnboardingProgressRepository progress;
    private final StoryAnswerRepository answers;
    private final DirectionApprovalRelease directionRelease;
    private final Clock clock;

    /** The DIRECTION release is required: D-ST-01 must never save an answer without it (no partial save). */
    public StoryAnswerService(OnboardingProgressRepository progress, StoryAnswerRepository answers,
                              DirectionApprovalRelease directionRelease, Clock clock) {
        this.progress = progress;
        this.answers = answers;
        this.directionRelease = Objects.requireNonNull(directionRelease, "directionRelease");
        this.clock = clock;
    }

    /**
     * D-ST-01 temporary save (5-character drafts allowed). Omitted fields keep stored values, null
     * clears answer/detail, skipping preserves the text. When answer/detail/skipped actually change,
     * the DIRECTION approval is released in the same transaction (root → story_answer → DIRECTION
     * choice_item); summary/followup are kept. A no-op writes nothing and never touches DIRECTION.
     *
     * @return the answer and the released DIRECTION item (null when nothing was approved or nothing changed)
     */
    @Transactional
    public StoryAnswerPatchResult patch(long profileId, StoryAnswerPatchCommand command) {
        StoryAnswer answer = lockAnswer(profileId, command.questionKey());
        requireVersion(answer, command.expectedVersion());
        String nextAnswer = command.answerText().orExisting(answer.getAnswerText());
        String nextDetail = command.detailText().orExisting(answer.getDetailText());
        boolean nextSkipped = command.skipped().present() ? command.skipped().value() : answer.isSkipped();
        requireMergedAnswer(command.questionKey(), nextAnswer);
        Instant now = clock.instant();
        ChoiceItemResponse directionItem = null;
        if (answer.changeAnswer(nextAnswer, nextDetail, nextSkipped, now)) {
            answers.flush();
            directionItem = directionRelease.releaseApproval(profileId, now).orElse(null);
        }
        return new StoryAnswerPatchResult(response(answer), directionItem);
    }

    /** D-ST-02: deterministic summary of a valid answer (skipped does not matter); approval untouched. */
    @Transactional
    public StoryAnswerResponse summarize(long profileId, StoryQuestionKey key, long expectedVersion) {
        StoryAnswer answer = lockAnswer(profileId, key);
        requireVersion(answer, expectedVersion);
        if (!StoryAnswerRules.valid(answer)) {
            throw validation("answerText", "정리하려면 답을 먼저 적어 주세요.");
        }
        if (answer.recordSummary(StoryAnswerRules.summary(answer.getAnswerText(), answer.getDetailText()),
                clock.instant())) {
            answers.flush();
        }
        return response(answer);
    }

    /** D-ST-03: records the fixed followup v1 (ORIGIN/PRINCIPLE/CUSTOMER only); answer/approval untouched. */
    @Transactional
    public StoryAnswerResponse recordFollowup(long profileId, StoryQuestionKey key, long expectedVersion) {
        // The DTO already rejects unsupported keys; checked again before locking as a service rule.
        String followup = StoryAnswerRules.followup(key)
                .orElseThrow(() -> validation("questionKey", "추가 질문을 지원하지 않는 문항이에요."));
        StoryAnswer answer = lockAnswer(profileId, key);
        requireVersion(answer, expectedVersion);
        if (answer.recordFollowup(followup, clock.instant())) {
            answers.flush();
        }
        return response(answer);
    }

    private StoryAnswer lockAnswer(long profileId, StoryQuestionKey key) {
        OnboardingRoot.lock(profileId, progress);
        return answers.findByProfileAndQuestionKeyForUpdate(profileId, key)
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
    }

    private static void requireVersion(StoryAnswer answer, long expectedVersion) {
        long current = answer.getVersion();
        if (current != expectedVersion) {
            throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of(
                    "resourceType", "STORY_ANSWER",
                    "resourceId", DecimalStrings.id(answer.getStoryAnswerId()),
                    "currentVersion", DecimalStrings.version(current)));
        }
    }

    /** Final merged state (API 3.1): MONTHLY_GOAL stays null or 1~999,999 even if only detail changes. */
    private static void requireMergedAnswer(StoryQuestionKey key, String answerText) {
        if (key == StoryQuestionKey.MONTHLY_GOAL && answerText != null && !answerText.matches("[1-9][0-9]{0,5}")) {
            throw validation("answerText", "1~999,999의 정수 문자열을 입력해 주세요.");
        }
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED,
                List.of(new ApiError.FieldError(field, ErrorCode.VALIDATION_FAILED.name(), message)), Map.of());
    }

    private static StoryAnswerResponse response(StoryAnswer answer) {
        return StoryAnswerResponse.from(answer, StoryAnswerRules.valid(answer), StoryAnswerRules.summaryCurrent(answer));
    }
}
