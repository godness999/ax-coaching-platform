package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiJobTargets;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.ai.service.BazeChatClient;
import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceCandidateRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * BAZE candidate jobs through the real job runner ({@link AiJobExecution}) and onboarding target with mocked
 * repositories and a mocked gateway client (no network): success with token counts, the accepted model, every
 * failure keeping the current bundle/selection/edits/approval, cancellation and SOURCE_CHANGED.
 */
class BazeChoiceJobsTest {
    private static final Instant NOW = Instant.parse("2026-11-25T03:00:00Z");
    private static final long JOB_ID = 601L;

    private AiJobRepository aiJobs;
    private ChoiceItemRepository items;
    private ChoiceCandidateRepository candidates;
    private ChoiceInputReader reader;
    private BazeChatClient client;
    private AiProperties properties;
    private AiJobExecution execution;

    @BeforeEach void setUp() {
        aiJobs = mock(AiJobRepository.class);
        var progress = mock(OnboardingProgressRepository.class);
        items = mock(ChoiceItemRepository.class);
        candidates = mock(ChoiceCandidateRepository.class);
        reader = mock(ChoiceInputReader.class);
        client = mock(BazeChatClient.class);
        properties = new AiProperties();
        properties.setProvider("mock");  // configuration changed after the BAZE job was accepted
        properties.getBaze().setModel("model-configured-now");
        when(progress.findSingletonForUpdate()).thenReturn(Optional.of(OnboardingTestEntities.root()));
        when(reader.read()).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), true,
                ChoiceTestFixtures.brandSelections(true, "브랜드 문장입니다")));
        var providers = new ChoiceCandidateProviders(List.of(new MockChoiceProvider(properties),
                new BazeChoiceProvider(client, properties)), properties);
        var target = new ChoiceGenerationJobs(progress, items, candidates, reader, providers);
        execution = new AiJobExecution(aiJobs, new AiJobTargets(List.of(target)),
                new TransactionTemplate(mock(PlatformTransactionManager.class)), properties,
                Clock.fixed(NOW, ZoneOffset.UTC), openGate());
    }

    /** The executor claim's gate row exists (no RUNNING job is counted by the mock repository). */
    private static CreatorProfileRepository openGate() {
        CreatorProfileRepository gate = mock(CreatorProfileRepository.class);
        when(gate.lockRowById(CreatorProfile.SINGLETON_ID)).thenReturn(Optional.of(CreatorProfile.SINGLETON_ID));
        return gate;
    }

    private AiJob stored(ChoiceItemKey key, String provider, String promptVersion, String model) {
        var purpose = ChoiceGenerationService.purpose(key.getGroup());
        String snapshot = ChoiceSnapshot.of(purpose, 12L, key, 6L, ChoiceTestFixtures.inputs())
                .write(3L, List.of(1L, 1L, 1L, 1L, 1L));
        AiJob job = AiJob.accept(purpose, null, "019a52d0-0000-7000-8000-000000000601", "a".repeat(64), snapshot, 1,
                promptVersion, provider, model, NOW.minusSeconds(5));
        ReflectionTestUtils.setField(job, "aiJobId", JOB_ID);
        when(aiJobs.findByIdForUpdate(JOB_ID)).thenReturn(Optional.of(job));
        return job;
    }

    private AiJob bazeJob(ChoiceItemKey key) {
        return stored(key, "baze", BazeChoicePrompts.PROMPT_VERSION, "model-accepted");
    }

    /** The item as the author left it: bundle 1 shown, candidate 77 selected and approved. */
    private ChoiceItem pendingItem(ChoiceItemKey key, long version) {
        ChoiceItem item = ChoiceTestFixtures.itemWithBundle(key, 12L, version, 1, "c".repeat(64), 77L, true);
        ReflectionTestUtils.setField(item, "pendingAiJobId", JOB_ID);
        when(items.findByPendingAiJobIdForUpdate(JOB_ID)).thenAnswer(call ->
                JOB_ID == (item.getPendingAiJobId() == null ? -1 : item.getPendingAiJobId()) ? Optional.of(item) : Optional.empty());
        return item;
    }

    private void answers(String content) {
        when(client.complete(any())).thenReturn(new BazeChatClient.Response(content, new AiJobUsage(900L, 300L)));
    }

    private void assertAuthorStateKept(ChoiceItem item) {
        verify(candidates, never()).save(any());
        assertThat(item.getCurrentGenerationNo()).isEqualTo(1);
        assertThat(item.getSelectedCandidateId()).isEqualTo(77L);
        assertThat(item.isApproved()).isTrue();
        assertThat(item.getPendingAiJobId()).as("released, so '다시 준비' is not blocked").isNull();
    }

    @Test void validAnswerIsStoredWithTokensUsingTheAcceptedModel() {
        AiJob job = bazeJob(ChoiceItemKey.DIRECTION);
        ChoiceItem item = pendingItem(ChoiceItemKey.DIRECTION, 6L);
        when(candidates.findMaxGenerationNo(12L)).thenReturn(1);
        answers(BazeChoiceOutputTest.directionAnswer());

        assertThat(execution.run(JOB_ID)).isTrue();

        assertThat(job.getStatus()).isEqualTo(AiJobStatus.SUCCEEDED);
        assertThat(job.getInputTokens()).isEqualTo(900L);
        assertThat(job.getOutputTokens()).isEqualTo(300L);
        assertThat(job.isSimulated()).isFalse();
        var request = ArgumentCaptor.forClass(BazeChatClient.Request.class);
        verify(client, times(1)).complete(request.capture());
        assertThat(request.getValue().model()).isEqualTo("model-accepted");
        assertThat(request.getValue().userPrompt()).contains("처음 배운 날의 기억이에요");
        var saved = ArgumentCaptor.forClass(ChoiceCandidate.class);
        verify(candidates, times(3)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(ChoiceCandidate::getOriginalText)
                .allSatisfy(text -> assertThat(text).endsWith("방향으로 소개하는 문장입니다."));
        assertThat(item.getCurrentGenerationNo()).isEqualTo(2);
        assertThat(item.getSelectedCandidateId()).isNull();
    }

    @Test void invalidAnswersFailAndKeepTheAuthorsState() {
        for (String content : List.of("not json", BazeChoiceOutputTest.answer(List.of(
                BazeChoiceOutputTest.candidate("가", "", null), BazeChoiceOutputTest.candidate("나", "", null))))) {
            setUp();
            AiJob job = bazeJob(ChoiceItemKey.DIRECTION);
            ChoiceItem item = pendingItem(ChoiceItemKey.DIRECTION, 6L);
            answers(content);
            execution.run(JOB_ID);
            assertThat(job.getStatus()).isEqualTo(AiJobStatus.FAILED);
            assertThat(job.getErrorCode()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
            assertThat(job.getInputTokens()).isNull();
            assertAuthorStateKept(item);
        }
    }

    @Test void wrongDesignAttributesFailAndKeepTheAuthorsState() {
        AiJob job = bazeJob(ChoiceItemKey.DESIGN_FORMAT);
        ChoiceItem item = pendingItem(ChoiceItemKey.DESIGN_FORMAT, 6L);
        answers(BazeChoiceOutputTest.designAnswer(ChoiceItemKey.DESIGN_FORMAT,
                java.util.Map.of("ratioPreview", "피드", "layout", 5), java.util.Map.of("ratioPreview", "상세", "layout", 1),
                java.util.Map.of("ratioPreview", "인쇄", "layout", 2)));
        execution.run(JOB_ID);
        assertThat(job.getErrorCode()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        assertAuthorStateKept(item);
    }

    @Test void providerErrorsKeepTheirCodeAndTheAuthorsState() {
        for (AiJobErrorCode code : List.of(AiJobErrorCode.PROVIDER_TIMEOUT, AiJobErrorCode.PROVIDER_RATE_LIMITED,
                AiJobErrorCode.PROVIDER_UNAVAILABLE)) {
            setUp();
            AiJob job = bazeJob(ChoiceItemKey.BRAND_STORY);
            ChoiceItem item = pendingItem(ChoiceItemKey.BRAND_STORY, 6L);
            when(client.complete(any())).thenThrow(new AiJobFailure(code, "AI 서비스 오류"));
            execution.run(JOB_ID);
            assertThat(job.getStatus()).isEqualTo(AiJobStatus.FAILED);
            assertThat(job.getErrorCode()).isEqualTo(code);
            assertAuthorStateKept(item);
            verify(client, times(1)).complete(any());
        }
    }

    @Test void cancellationDuringTheCallDiscardsTheAnswer() {
        AiJob job = bazeJob(ChoiceItemKey.DIRECTION);
        ChoiceItem item = pendingItem(ChoiceItemKey.DIRECTION, 6L);
        when(client.complete(any())).thenAnswer(call -> {
            job.requestCancellation(NOW);          // D-AI-02 while RUNNING
            item.clearPendingJob(JOB_ID, NOW);     // the cancel transaction releases the pointer
            return new BazeChatClient.Response(BazeChoiceOutputTest.directionAnswer(), AiJobUsage.NONE);
        });
        execution.run(JOB_ID);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.CANCELLED);
        assertThat(job.getErrorCode()).isNull();
        verify(candidates, never()).save(any());
        assertThat(item.getCurrentGenerationNo()).isEqualTo(1);
    }

    @Test void answersChangedMeanwhileAreSourceChanged() {
        AiJob job = bazeJob(ChoiceItemKey.DIRECTION);
        ChoiceItem item = pendingItem(ChoiceItemKey.DIRECTION, 6L);
        answers(BazeChoiceOutputTest.directionAnswer());
        when(client.complete(any())).thenAnswer(call -> {
            when(reader.read()).thenReturn(ChoiceTestFixtures.snapshot(
                    ChoiceTestFixtures.inputs(ChoiceTestFixtures.EVIDENCE, "다른 공방", "그릇 · 물레 성형"), true,
                    ChoiceTestFixtures.brandSelections(true, "브랜드 문장입니다")));
            return new BazeChatClient.Response(BazeChoiceOutputTest.directionAnswer(), AiJobUsage.NONE);
        });
        execution.run(JOB_ID);
        assertThat(job.getErrorCode()).isEqualTo(AiJobErrorCode.SOURCE_CHANGED);
        assertAuthorStateKept(item);
    }

    @Test void mockJobsNeverCallTheGateway() {
        AiJob job = stored(ChoiceItemKey.DIRECTION, "mock", MockChoiceCandidates.PROMPT_VERSION,
                MockChoiceCandidates.MODEL_NAME);
        pendingItem(ChoiceItemKey.DIRECTION, 6L);
        when(candidates.findMaxGenerationNo(12L)).thenReturn(1);
        properties.setProvider("baze");
        execution.run(JOB_ID);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.SUCCEEDED);
        assertThat(job.isSimulated()).isTrue();
        assertThat(job.getInputTokens()).isNull();
        verifyNoInteractions(client);
    }

    @Test void jobFromAnOlderPromptIsNotRunWithTheNewOne() {
        AiJob job = stored(ChoiceItemKey.DIRECTION, "baze", "depth-choice-baze-v0", "model-accepted");
        ChoiceItem item = pendingItem(ChoiceItemKey.DIRECTION, 6L);
        execution.run(JOB_ID);
        assertThat(job.getErrorCode()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        verifyNoInteractions(client);
        assertAuthorStateKept(item);
    }
}
