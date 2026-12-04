package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.dto.StoryAnswerPatchCommand;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.onboarding.repository.StoryAnswerRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import static com.axcoaching.backend.onboarding.entity.StoryQuestionKey.*;
import static com.axcoaching.backend.onboarding.service.OnboardingTestEntities.CREATED;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Mock unit tests: decision order and branches of D-ST-01~03. Real transactions, row locks,
 * {@code @Version} flush, rollback and concurrency are verified in OnboardingServiceMysqlTest.
 */
class StoryAnswerServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-23T09:00:00.123456789Z");
    private static final Instant STORED_NOW = Instant.parse("2026-11-23T09:00:00.123456Z");

    private OnboardingProgressRepository progress;
    private StoryAnswerRepository answers;
    /** The DIRECTION item as the release returns it (approval already cleared). */
    private static final ChoiceItemResponse RELEASED = new ChoiceItemResponse("21", "DIRECTION", "DIRECTION", 0, 1,
            List.of(), "101", "작은 기쁨을 전하는 공방", false, null, true, null, "5", "2026-11-23T09:00:00.123456Z");

    private DirectionApprovalRelease release;
    private StoryAnswerService service;

    @BeforeEach void setUp() {
        progress = mock(OnboardingProgressRepository.class);
        answers = mock(StoryAnswerRepository.class);
        release = mock(DirectionApprovalRelease.class);
        when(release.releaseApproval(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(Optional.empty());
        when(progress.findByProfileIdForUpdate(1L)).thenReturn(Optional.of(OnboardingTestEntities.root()));
        service = new StoryAnswerService(progress, answers, release, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private StoryAnswer stored(StoryQuestionKey key, long version, String answer, String detail, boolean skipped) {
        StoryAnswer row = OnboardingTestEntities.answer(key, version, answer, detail, skipped);
        when(answers.findByProfileAndQuestionKeyForUpdate(1L, key)).thenReturn(Optional.of(row));
        return row;
    }

    private static StoryAnswerPatchCommand patch(StoryQuestionKey key, long version, PatchValue<String> answer,
                                                 PatchValue<String> detail, PatchValue<Boolean> skipped) {
        return new StoryAnswerPatchCommand(key, version, answer, detail, skipped);
    }

    private static <T> PatchValue<T> keep() { return PatchValue.absent(); }
    private static <T> PatchValue<T> set(T value) { return PatchValue.supplied(value); }

    private static ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    // ---- D-ST-01 ----

    @Test void withoutDirectionReleaseTheServiceCannotBeBuiltSoNoPartialSaveIsPossible() {
        assertThatThrownBy(() -> new StoryAnswerService(progress, answers, null, Clock.fixed(NOW, ZoneOffset.UTC)))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("directionRelease");
        verifyNoInteractions(progress, answers);
    }

    @Test void missingRootOrAnswerIs503WithoutRelease() {
        when(progress.findByProfileIdForUpdate(1L)).thenReturn(Optional.empty());
        assertThat(apiError(() -> service.patch(1L, patch(ORIGIN, 0, set("새 답변입니다"), keep(), keep()))).code())
                .isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        verifyNoInteractions(answers);

        when(progress.findByProfileIdForUpdate(1L)).thenReturn(Optional.of(OnboardingTestEntities.root()));
        when(answers.findByProfileAndQuestionKeyForUpdate(1L, ORIGIN)).thenReturn(Optional.empty());
        assertThat(apiError(() -> service.patch(1L, patch(ORIGIN, 0, set("새 답변입니다"), keep(), keep()))).code())
                .isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        verifyNoInteractions(release);
    }

    @Test void rootIsLockedBeforeTheAnswer() {
        stored(ORIGIN, 0, null, null, false);
        service.patch(1L, patch(ORIGIN, 0, set("새 답변입니다"), keep(), keep()));
        InOrder order = inOrder(progress, answers, release);
        order.verify(progress).findByProfileIdForUpdate(1L);
        order.verify(answers).findByProfileAndQuestionKeyForUpdate(1L, ORIGIN);
        order.verify(answers).flush();
        order.verify(release).releaseApproval(1L, NOW);
    }

    @Test void staleVersionIs409WithDetailsEvenForAnOtherwiseNoOp() {
        StoryAnswer row = stored(PRINCIPLE, 3, "같은 답변이에요", null, false);
        var error = apiError(() -> service.patch(1L, patch(PRINCIPLE, 2, set("같은 답변이에요"), keep(), keep())));
        assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(error.details()).containsEntry("resourceType", "STORY_ANSWER")
                .containsEntry("resourceId", "7").containsEntry("currentVersion", "3");
        assertThat(row.getUpdatedAt()).isEqualTo(CREATED);
        verify(answers, never()).flush();
        verifyNoInteractions(release);
    }

    @Test void noOpWritesNothingAndKeepsTheApproval() {
        StoryAnswer row = stored(ORIGIN, 1, "같은 답변이에요", "보충", true);
        var result = service.patch(1L, patch(ORIGIN, 1, set("같은 답변이에요"), set("보충"), set(true)));
        assertThat(result.directionReleased()).isFalse();
        assertThat(result.directionItem()).isNull();
        assertThat(result.storyAnswer().version()).isEqualTo("1");
        assertThat(row.getUpdatedAt()).isEqualTo(CREATED);
        verify(answers, never()).flush();
        verifyNoInteractions(release);
    }

    @Test void skippingPreservesDraftTextAndReleasesDirection() {
        StoryAnswer row = stored(CUSTOMER, 0, "짧음", "보충 설명", false);
        when(release.releaseApproval(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(Optional.of(RELEASED));
        var result = service.patch(1L, patch(CUSTOMER, 0, keep(), keep(), set(true)));
        assertThat(result.directionReleased()).isTrue();
        assertThat(result.directionItem()).isSameAs(RELEASED);
        assertThat(result.toResult().directionItem()).isSameAs(RELEASED);
        assertThat(result.toResult().storyAnswer()).isSameAs(result.storyAnswer());
        assertThat(result.storyAnswer().skipped()).isTrue();
        assertThat(result.storyAnswer().answerText()).isEqualTo("짧음");
        assertThat(result.storyAnswer().detailText()).isEqualTo("보충 설명");
        assertThat(result.storyAnswer().valid()).as("4 chars is a draft").isFalse();
        assertThat(row.getUpdatedAt()).isEqualTo(STORED_NOW);
        verify(release).releaseApproval(1L, NOW);
    }

    @Test void nullClearsOmittedKeepsAndSummaryIsKeptButNoLongerCurrent() {
        StoryAnswer row = stored(ORIGIN, 4, "처음 답변이에요", "보충", false);
        row.recordSummary("처음 답변이에요\n보충", CREATED);
        var result = service.patch(1L, patch(ORIGIN, 4, keep(), set(null), keep()));
        assertThat(result.storyAnswer().answerText()).isEqualTo("처음 답변이에요");
        assertThat(result.storyAnswer().detailText()).isNull();
        assertThat(result.storyAnswer().summaryText()).isEqualTo("처음 답변이에요\n보충");
        assertThat(result.storyAnswer().summaryCurrent()).isFalse();
        verify(release).releaseApproval(1L, NOW);
        assertThat(result.directionItem()).as("nothing was approved").isNull();
        assertThat(result.toResult().directionItem()).isNull();
    }

    @Test void releaseFailurePropagatesSoTheTransactionRollsBack() {
        stored(ORIGIN, 0, null, null, false);
        when(release.releaseApproval(org.mockito.ArgumentMatchers.eq(1L), any())).thenThrow(new IllegalStateException("choice_item lock failed"));
        assertThatThrownBy(() -> service.patch(1L, patch(ORIGIN, 0, set("새 답변입니다"), keep(), keep())))
                .hasMessage("choice_item lock failed");
    }

    @Test void mergedMonthlyGoalMustStayAnInteger() {
        stored(MONTHLY_GOAL, 0, "abc", null, false);  // impossible through the API; final-state guard
        var error = apiError(() -> service.patch(1L, patch(MONTHLY_GOAL, 0, keep(), set("보충"), keep())));
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).extracting(e -> e.field()).containsExactly("answerText");
        verifyNoInteractions(release);
    }

    // ---- D-ST-02 ----

    @Test void summaryChecksVersionBeforeValidity() {
        stored(ORIGIN, 2, "짧음", null, false);
        assertThat(apiError(() -> service.summarize(1L, ORIGIN, 1)).code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        var invalid = apiError(() -> service.summarize(1L, ORIGIN, 2));
        assertThat(invalid.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(invalid.fieldErrors()).extracting(e -> e.field()).containsExactly("answerText");
        verify(answers, never()).flush();
    }

    @Test void summaryIsDeterministicNoOpWhenSameAndNeverTouchesDirection() {
        StoryAnswer row = stored(PRINCIPLE, 0, " 끝까지 손으로 다듬어요 ", "\n마감", true);
        var first = service.summarize(1L, PRINCIPLE, 0);
        assertThat(first.summaryText()).isEqualTo("끝까지 손으로 다듬어요 \n\n마감");
        assertThat(first.summarizedAt()).isEqualTo("2026-11-23T09:00:00.123456Z");
        assertThat(first.summaryCurrent()).isTrue();
        assertThat(first.skipped()).as("skipped answers may still be summarized").isTrue();
        assertThat(row.getAnswerText()).isEqualTo(" 끝까지 손으로 다듬어요 ");

        service.summarize(1L, PRINCIPLE, 0);  // version unchanged in a mock: proves the second call is a no-op
        verify(answers, times(1)).flush();
        verifyNoInteractions(release);
    }

    @Test void monthlyGoalSummaryUsesTheStoredNumber() {
        stored(MONTHLY_GOAL, 0, "30", null, false);
        assertThat(service.summarize(1L, MONTHLY_GOAL, 0).summaryText()).isEqualTo("30");
    }

    // ---- D-ST-03 ----

    @Test void unsupportedFollowupIs422BeforeLocking() {
        var error = apiError(() -> service.recordFollowup(1L, IMPRESSION, 0));
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).extracting(e -> e.field()).containsExactly("questionKey");
        verifyNoInteractions(progress, answers);
    }

    @Test void followupRecordsFixedTextOnceAndKeepsTheAnswer() {
        StoryAnswer row = stored(CUSTOMER, 5, "선물하는 분들이에요", null, false);
        assertThat(apiError(() -> service.recordFollowup(1L, CUSTOMER, 4)).code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        var saved = service.recordFollowup(1L, CUSTOMER, 5);
        assertThat(saved.followupText()).startsWith("아직 고객을 만나기 전이라면");
        assertThat(saved.answerText()).isEqualTo("선물하는 분들이에요");
        assertThat(row.getUpdatedAt()).isEqualTo(STORED_NOW);
        service.recordFollowup(1L, CUSTOMER, 5);
        verify(answers, times(1)).flush();
        verifyNoInteractions(release);
    }
}
