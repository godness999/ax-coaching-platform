package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobAcceptance;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationRequest;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceSelection;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** D-CH-02 acceptance with mocked repositories (decision order, replay, limits). DB: ChoiceFlowMysqlTest. */
class ChoiceGenerationServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-23T10:00:00Z");
    private static final String KEY = "019a52d0-0000-7000-8000-000000000101";

    private OnboardingProgressRepository progress;
    private ChoiceItemRepository items;
    private AiJobRepository jobs;
    private ChoiceInputReader reader;
    private ObjectProvider<OnboardingProductReadiness> products;
    private AiProperties properties;
    private CreatorProfileRepository profiles;
    private AiJobAcceptance acceptance;
    private ChoiceGenerationService service;

    @SuppressWarnings("unchecked")
    @BeforeEach void setUp() {
        progress = mock(OnboardingProgressRepository.class);
        items = mock(ChoiceItemRepository.class);
        jobs = mock(AiJobRepository.class);
        reader = mock(ChoiceInputReader.class);
        products = mock(ObjectProvider.class);
        properties = new AiProperties();
        properties.setProvider("mock");
        profiles = mock(CreatorProfileRepository.class);
        when(jobs.lockAcceptanceGate()).thenReturn(Optional.of(1L));
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        acceptance = new AiJobAcceptance(jobs, properties, transactions);
        when(progress.findByProfileIdForUpdate(1L)).thenReturn(Optional.of(OnboardingTestEntities.root()));
        when(jobs.findByProfileAndIdempotencyKey(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(Optional.empty());
        when(jobs.save(any(AiJob.class))).thenAnswer(call -> {
            AiJob job = call.getArgument(0);
            ReflectionTestUtils.setField(job, "aiJobId", 501L);
            ReflectionTestUtils.setField(job, "version", 0L);
            return job;
        });
        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), true,
                ChoiceTestFixtures.brandSelections(true, "브랜드 문장입니다")));
        service = new ChoiceGenerationService(progress, items, jobs, reader, products, acceptance,
                new ChoiceCandidateProviders(List.of(new MockChoiceProvider(properties)), properties),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private ChoiceItem stored(ChoiceItemKey key, long version) {
        ChoiceItem item = ChoiceTestFixtures.item(key, 12L, version);
        when(items.findByProfileAndItemKeyForUpdate(1L, key)).thenReturn(Optional.of(item));
        return item;
    }

    private static ChoiceGenerationCommand command(ChoiceItemKey key, long version) {
        return new ChoiceGenerationCommand(key, version, KEY, ChoiceGenerationRequest.requestHash(key, version));
    }

    private static ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    private void directionApproved(boolean approved, String text) {
        when(items.findSelectionsByGroup(1L, ChoiceItemGroup.DIRECTION)).thenReturn(List.of(new ChoiceSelection(
                ChoiceItemKey.DIRECTION, 0, approved ? NOW : null, 1L, 1, text, null, 0, "후보")));
    }

    private void designApproved(int approvedCount) {
        List<ChoiceSelection> design = new ArrayList<>();
        for (ChoiceItemKey k : ChoiceItemKey.values()) {
            if (k.getGroup() != ChoiceItemGroup.DESIGN) continue;
            design.add(new ChoiceSelection(k, k.getSortOrder(), k.getSortOrder() < approvedCount ? NOW : null,
                    1L, 1, "디자인", null, 0, "후보"));
        }
        when(items.findSelectionsByGroup(1L, ChoiceItemGroup.DESIGN)).thenReturn(design);
    }

    @Test void acceptsAndRecordsTheSnapshotAndPendingPointerOnly() {
        ChoiceItem item = ChoiceTestFixtures.itemWithBundle(ChoiceItemKey.DIRECTION, 12L, 3L, 1, "a".repeat(64), 77L, true);
        when(items.findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.DIRECTION)).thenReturn(Optional.of(item));

        var response = service.accept(1L, command(ChoiceItemKey.DIRECTION, 3));

        assertThat(response.aiJobId()).isEqualTo("501");
        assertThat(response.status()).isEqualTo("PENDING");
        assertThat(response.replayed()).isFalse();
        assertThat(response.pollAfterMs()).isEqualTo(2000);
        var order = inOrder(progress, jobs, items);
        order.verify(progress).findByProfileIdForUpdate(1L);
        order.verify(jobs).lockAcceptanceGate();               // the shared AI acceptance gate, before any plain read
        order.verify(jobs).findByProfileAndIdempotencyKey(1L, KEY);
        order.verify(items).findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.DIRECTION);
        order.verify(jobs).save(any(AiJob.class));
        order.verify(items).flush();

        var captor = ArgumentCaptor.forClass(AiJob.class);
        verify(jobs).save(captor.capture());
        AiJob job = captor.getValue();
        assertThat(job.getPurpose()).isEqualTo(AiJobPurpose.ONBOARDING_DIRECTION);
        assertThat(job.getProductId()).isNull();
        assertThat(job.getProvider()).isEqualTo("mock");
        assertThat(job.getModelName()).isEqualTo("depth-template-v1");
        assertThat(job.getRequestHash()).isEqualTo(ChoiceGenerationRequest.requestHash(ChoiceItemKey.DIRECTION, 3));
        var snapshot = ChoiceSnapshot.parse(job.getInputSnapshot());
        assertThat(snapshot.choiceItemId()).isEqualTo(12L);
        assertThat(snapshot.expectedItemVersion()).as("version after the pointer write").isEqualTo(4L);
        assertThat(snapshot.inputHash()).isEqualTo(ChoiceTestFixtures.inputs().inputHash(ChoiceItemKey.DIRECTION));

        assertThat(item.getPendingAiJobId()).isEqualTo(501L);
        assertThat(item.getCurrentGenerationNo()).as("bundle untouched").isEqualTo(1);
        assertThat(item.getSelectedCandidateId()).as("selection untouched").isEqualTo(77L);
        assertThat(item.isApproved()).as("approval untouched").isTrue();
    }

    @Test void sameKeyAndHashReplaysTheStoredJobWithoutAnyOtherCheck() {
        AiJob existing = AiJob.accept(1L, AiJobPurpose.BRAND_LAYER, null, KEY,
                ChoiceGenerationRequest.requestHash(ChoiceItemKey.BRAND_STORY, 1), "{}", 1, "v", "mock", "m", NOW);
        ReflectionTestUtils.setField(existing, "aiJobId", 400L);
        existing.start(NOW);
        when(jobs.findByProfileAndIdempotencyKey(1L, KEY)).thenReturn(Optional.of(existing));

        var response = service.accept(1L, command(ChoiceItemKey.BRAND_STORY, 1));
        assertThat(response.aiJobId()).isEqualTo("400");
        assertThat(response.replayed()).isTrue();
        assertThat(response.status()).as("current state").isEqualTo("RUNNING");
        verify(items, never()).findByProfileAndItemKeyForUpdate(any(), any());
        verify(jobs, never()).save(any());

        var other = apiError(() -> service.accept(1L, command(ChoiceItemKey.BRAND_STORY, 2)));
        assertThat(other.code()).as("same key, different request").isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        verify(jobs, never()).save(any());
    }

    @Test void versionAndPendingJobConflicts() {
        stored(ChoiceItemKey.DIRECTION, 5L);
        var stale = apiError(() -> service.accept(1L, command(ChoiceItemKey.DIRECTION, 4)));
        assertThat(stale.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(stale.details()).containsEntry("currentVersion", "5").containsEntry("resourceType", "CHOICE_ITEM");

        ChoiceItem busy = stored(ChoiceItemKey.DIRECTION, 5L);
        busy.acceptGeneration(300L, NOW);
        var inProgress = apiError(() -> service.accept(1L, command(ChoiceItemKey.DIRECTION, 5)));
        assertThat(inProgress.code()).isEqualTo(ErrorCode.AI_JOB_IN_PROGRESS);
        assertThat(inProgress.details()).containsEntry("aiJobId", "300");
        verify(jobs, never()).save(any());

        when(items.findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.BRAND_VOICE)).thenReturn(Optional.empty());
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.BRAND_VOICE, 0))).code())
                .isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
    }

    @Test void directionNeedsAbout() {
        stored(ChoiceItemKey.DIRECTION, 0L);
        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), false,
                ChoiceTestFixtures.brandSelections(false, "")));
        var error = apiError(() -> service.accept(1L, command(ChoiceItemKey.DIRECTION, 0)));
        assertThat(error.code()).isEqualTo(ErrorCode.PREREQUISITE_NOT_READY);
        assertThat(error.details()).containsEntry("stage", "ABOUT");
        verify(jobs, never()).save(any());
    }

    @Test void brandNeedsStartAndEarlierBrandItems() {
        stored(ChoiceItemKey.BRAND_STORY, 0L);
        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), true,
                ChoiceTestFixtures.brandSelections(false, "")));
        directionApproved(false, "첫 방향");
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.BRAND_STORY, 0))).details()).containsEntry("stage", "START");
        directionApproved(true, " \n ");
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.BRAND_STORY, 0))).details()).containsEntry("stage", "START");
        directionApproved(true, "첫 방향");
        var earlier = apiError(() -> service.accept(1L, command(ChoiceItemKey.BRAND_STORY, 0)));
        assertThat(earlier.code()).isEqualTo(ErrorCode.PREREQUISITE_NOT_READY);
        assertThat(earlier.details()).containsEntry("itemKey", "BRAND_MISSION");

        stored(ChoiceItemKey.BRAND_MISSION, 0L);
        assertThat(service.accept(1L, command(ChoiceItemKey.BRAND_MISSION, 0)).purpose()).as("first item needs no earlier one")
                .isEqualTo("BRAND_LAYER");
    }

    @Test void designNeedsBrandProductsAndEarlierDesignItems() {
        stored(ChoiceItemKey.DESIGN_LOGO, 0L);
        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), true,
                ChoiceTestFixtures.brandSelections(true, "짧음")));
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.DESIGN_LOGO, 0))).details()).as("text < 5")
                .containsEntry("stage", "BRAND");

        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), true,
                ChoiceTestFixtures.brandSelections(true, "브랜드 문장입니다")));
        designApproved(1);
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.DESIGN_LOGO, 0))).details())
                .containsEntry("itemKey", "DESIGN_TYPOGRAPHY");

        designApproved(2);
        when(products.getIfAvailable()).thenReturn(null);
        assertThatIllegalStateException().as("product unit not integrated: no guessed readiness")
                .isThrownBy(() -> service.accept(1L, command(ChoiceItemKey.DESIGN_LOGO, 0)));
        when(products.getIfAvailable()).thenReturn(profileId -> false);
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.DESIGN_LOGO, 0))).details()).containsEntry("stage", "PRODUCTS");
        when(products.getIfAvailable()).thenReturn(profileId -> true);
        assertThat(service.accept(1L, command(ChoiceItemKey.DESIGN_LOGO, 0)).purpose()).isEqualTo("DESIGN_ITEM");
        verify(jobs, times(1)).save(any());
    }

    @Test void providerQueueAndRateLimits() {
        stored(ChoiceItemKey.DIRECTION, 0L);
        properties.setProvider(null);
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.DIRECTION, 0))).code()).isEqualTo(ErrorCode.AI_NOT_CONFIGURED);
        properties.setProvider("external");
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.DIRECTION, 0))).code())
                .as("never silently falls back to mock").isEqualTo(ErrorCode.AI_NOT_CONFIGURED);
        properties.setProvider("mock");

        when(jobs.countByStatusIn(List.of(AiJobStatus.PENDING, AiJobStatus.RUNNING))).thenReturn(10L);
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.DIRECTION, 0))).code()).isEqualTo(ErrorCode.AI_QUEUE_FULL);
        when(jobs.countByStatusIn(List.of(AiJobStatus.PENDING, AiJobStatus.RUNNING))).thenReturn(9L);

        when(jobs.countCreatedSince(NOW.minusSeconds(60))).thenReturn(5L);
        when(jobs.findEarliestCreatedSince(NOW.minusSeconds(60))).thenReturn(NOW.minusSeconds(45));
        var limited = apiError(() -> service.accept(1L, command(ChoiceItemKey.DIRECTION, 0)));
        assertThat(limited.code()).isEqualTo(ErrorCode.AI_RATE_LIMITED);
        assertThat(limited.details()).containsEntry("retryAfterSeconds", "15");
        verify(jobs, never()).save(any());

        when(jobs.countCreatedSince(NOW.minusSeconds(60))).thenReturn(4L);
        assertThat(service.accept(1L, command(ChoiceItemKey.DIRECTION, 0)).replayed()).isFalse();
    }

    @Test void oversizedSnapshotIsRejectedBeforeAnyWrite() {
        stored(ChoiceItemKey.DIRECTION, 0L);
        List<String> huge = Collections.nCopies(5, "가".repeat(20_000));
        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(huge, "새벽공방", ""), true,
                ChoiceTestFixtures.brandSelections(true, "브랜드 문장입니다")));
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.DIRECTION, 0))).code()).isEqualTo(ErrorCode.INPUT_TOO_LARGE);
        verify(jobs, never()).save(any());
        verify(items, never()).flush();
    }

    private void useBazeAndMockProviders() {
        service = new ChoiceGenerationService(progress, items, jobs, reader, products, acceptance,
                new ChoiceCandidateProviders(List.of(new MockChoiceProvider(properties),
                        new BazeChoiceProvider(mock(com.axcoaching.backend.ai.service.BazeChatClient.class), properties)),
                        properties),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test void bazeAcceptanceFixesProviderModelAndPromptVersion() {
        useBazeAndMockProviders();
        properties.setProvider("baze");
        properties.getBaze().setApiKey("key-value");
        properties.getBaze().setModel("model-a");
        stored(ChoiceItemKey.DIRECTION, 0L);

        service.accept(1L, command(ChoiceItemKey.DIRECTION, 0));
        properties.getBaze().setModel("model-b");   // a later settings change
        properties.setProvider("mock");

        var captor = ArgumentCaptor.forClass(AiJob.class);
        verify(jobs).save(captor.capture());
        AiJob job = captor.getValue();
        assertThat(job.getProvider()).isEqualTo("baze");
        assertThat(job.getModelName()).isEqualTo("model-a");
        assertThat(job.getPromptVersion()).isEqualTo(BazeChoicePrompts.PROMPT_VERSION);
        assertThat(job.isSimulated()).isFalse();
    }

    @Test void unconfiguredBazeIsNotConfiguredAndNeverMock() {
        useBazeAndMockProviders();
        stored(ChoiceItemKey.DIRECTION, 0L);
        properties.setProvider("baze");
        properties.getBaze().setModel("model-a");
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.DIRECTION, 0))).code())
                .as("no key").isEqualTo(ErrorCode.AI_NOT_CONFIGURED);
        properties.getBaze().setApiKey("key-value");
        properties.getBaze().setModel(" ");
        assertThat(apiError(() -> service.accept(1L, command(ChoiceItemKey.DIRECTION, 0))).code())
                .as("no model").isEqualTo(ErrorCode.AI_NOT_CONFIGURED);
        verify(jobs, never()).save(any());
    }

    @Test void bazeReplayReturnsTheStoredJobWithoutANewOne() {
        useBazeAndMockProviders();
        AiJob existing = AiJob.accept(1L, AiJobPurpose.ONBOARDING_DIRECTION, null, KEY,
                ChoiceGenerationRequest.requestHash(ChoiceItemKey.DIRECTION, 0), "{}", 1,
                BazeChoicePrompts.PROMPT_VERSION, "baze", "model-a", NOW);
        ReflectionTestUtils.setField(existing, "aiJobId", 700L);
        ReflectionTestUtils.setField(existing, "version", 0L);
        when(jobs.findByProfileAndIdempotencyKey(1L, KEY)).thenReturn(Optional.of(existing));
        properties.setProvider(null);   // even with no provider configured now
        var response = service.accept(1L, command(ChoiceItemKey.DIRECTION, 0));
        assertThat(response.replayed()).isTrue();
        assertThat(response.aiJobId()).isEqualTo("700");
        verify(jobs, never()).save(any());
    }
}
