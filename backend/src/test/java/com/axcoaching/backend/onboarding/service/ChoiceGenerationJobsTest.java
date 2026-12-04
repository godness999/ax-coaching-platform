package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceCandidateRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.JobBundle;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Apply/release/result rules of candidate jobs (API 4.2 conditions) with mocked repositories. */
class ChoiceGenerationJobsTest {
    private static final Instant NOW = Instant.parse("2026-11-23T11:00:00Z");

    private OnboardingProgressRepository progress;
    private ChoiceItemRepository items;
    private ChoiceCandidateRepository candidates;
    private ChoiceInputReader reader;
    private AiProperties properties;
    private ChoiceGenerationJobs jobs;

    @BeforeEach void setUp() {
        progress = mock(OnboardingProgressRepository.class);
        items = mock(ChoiceItemRepository.class);
        candidates = mock(ChoiceCandidateRepository.class);
        reader = mock(ChoiceInputReader.class);
        properties = new AiProperties();
        properties.setProvider("mock");
        when(progress.findByProfileIdForUpdate(1L)).thenReturn(Optional.of(OnboardingTestEntities.root()));
        when(items.existsByChoiceItemIdAndCreatorProfile_CreatorProfileId(12L, 1L)).thenReturn(true);
        currentInputs(ChoiceTestFixtures.inputs());
        jobs = new ChoiceGenerationJobs(progress, items, candidates, reader, new ChoiceCandidateProviders(
                List.of(new MockChoiceProvider(properties)), properties));
    }

    private void currentInputs(ChoiceInputs inputs) {
        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(inputs, true,
                ChoiceTestFixtures.brandSelections(true, "브랜드 문장입니다")));
    }

    private static AiJob job(ChoiceItemKey key, String provider) {
        var purpose = ChoiceGenerationService.purpose(key.getGroup());
        String snapshot = ChoiceSnapshot.of(purpose, 12L, key, 6L, ChoiceTestFixtures.inputs())
                .write(3L, List.of(1L, 1L, 1L, 1L, 1L));
        AiJob job = AiJob.accept(1L, purpose, null, "019a52d0-0000-7000-8000-000000000101", "a".repeat(64), snapshot, 1,
                "depth-template-v1", provider, "depth-template-v1", NOW);
        ReflectionTestUtils.setField(job, "aiJobId", 501L);
        job.start(NOW);
        return job;
    }

    private ChoiceItem pendingItem(ChoiceItemKey key, long version) {
        ChoiceItem item = ChoiceTestFixtures.itemWithBundle(key, 12L, version, 1, "c".repeat(64), 77L, true);
        ReflectionTestUtils.setField(item, "pendingAiJobId", 501L);
        when(items.findByPendingAiJobIdForUpdate(1L, 501L)).thenReturn(Optional.of(item));
        return item;
    }

    @Test void executeUsesTheSnapshotAndValidates() {
        AiJob job = job(ChoiceItemKey.BRAND_STORY, "mock");
        var result = jobs.execute(job).candidates();
        assertThat(result).hasSize(3);
        assertThat(result.get(0).text()).endsWith("처음 배운 날의 기억이에요");
        verify(items).existsByChoiceItemIdAndCreatorProfile_CreatorProfileId(12L, 1L);
        verifyNoInteractions(reader, candidates);
        assertThatThrownBy(() -> jobs.execute(job(ChoiceItemKey.BRAND_STORY, "external")))
                .isInstanceOfSatisfying(AiJobFailure.class, f -> assertThat(f.code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE));
    }

    @Test void applyStoresANewCurrentBundleAndResetsSelection() {
        AiJob job = job(ChoiceItemKey.BRAND_STORY, "mock");
        ChoiceItem item = pendingItem(ChoiceItemKey.BRAND_STORY, 6L);
        when(candidates.findMaxGenerationNo(12L)).thenReturn(1);

        var outcome = jobs.apply(job, jobs.execute(job), NOW);

        assertThat(outcome.applied()).isTrue();
        assertThat(outcome.result().resourceIds()).hasFieldOrPropertyWithValue("choiceItemId", "12")
                .hasFieldOrPropertyWithValue("generationNo", 2);
        var saved = ArgumentCaptor.forClass(ChoiceCandidate.class);
        verify(candidates, times(3)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(ChoiceCandidate::getGenerationNo).containsOnly(2);
        assertThat(saved.getAllValues()).extracting(ChoiceCandidate::getCandidateNo).containsExactly(0, 1, 2);
        assertThat(saved.getAllValues()).extracting(ChoiceCandidate::getAiJobId).containsOnly(501L);
        assertThat(saved.getAllValues()).extracting(ChoiceCandidate::getAttributes).containsOnlyNulls();
        assertThat(item.getCurrentGenerationNo()).isEqualTo(2);
        assertThat(item.getBasisHash()).isEqualTo(ChoiceTestFixtures.inputs().basisHash(ChoiceItemKey.BRAND_STORY));
        assertThat(item.getSelectedCandidateId()).isNull();
        assertThat(item.isApproved()).isFalse();
        assertThat(item.getPendingAiJobId()).isNull();
        var order = inOrder(progress, items, candidates);
        order.verify(progress).findByProfileIdForUpdate(1L);
        order.verify(items).findByPendingAiJobIdForUpdate(1L, 501L);
        order.verify(candidates).findMaxGenerationNo(12L);
    }

    @Test void designAttributesAreStoredAsCanonicalJson() {
        AiJob job = job(ChoiceItemKey.DESIGN_PALETTE, "mock");
        pendingItem(ChoiceItemKey.DESIGN_PALETTE, 6L);
        when(candidates.findMaxGenerationNo(12L)).thenReturn(1);
        jobs.apply(job, jobs.execute(job), NOW);
        var saved = ArgumentCaptor.forClass(ChoiceCandidate.class);
        verify(candidates, times(3)).save(saved.capture());
        assertThat(saved.getAllValues().get(0).getAttributes())
                .isEqualTo("{\"swatches\":[\"#818E88\",\"#30302C\",\"#000C00\",\"#FFFFFF\"]}");
        assertThat(saved.getAllValues().get(0).getGenerationNo()).isEqualTo(2);
    }

    @Test void replacedOrCancelledPointerIsNotApplied() {
        AiJob job = job(ChoiceItemKey.BRAND_STORY, "mock");
        when(items.findByPendingAiJobIdForUpdate(1L, 501L)).thenReturn(Optional.empty());
        var outcome = jobs.apply(job, jobs.execute(job), NOW);
        assertThat(outcome.applied()).isFalse();
        assertThat(outcome.errorCode()).isEqualTo(AiJobErrorCode.SOURCE_CHANGED);
        verify(candidates, never()).save(any());
    }

    @Test void itemChangedSinceAcceptanceIsNotApplied() {
        AiJob job = job(ChoiceItemKey.BRAND_STORY, "mock");
        ChoiceItem item = pendingItem(ChoiceItemKey.BRAND_STORY, 7L);
        var outcome = jobs.apply(job, jobs.execute(job), NOW);
        assertThat(outcome.errorCode()).isEqualTo(AiJobErrorCode.SOURCE_CHANGED);
        verify(candidates, never()).save(any());
        assertThat(item.getCurrentGenerationNo()).as("current bundle kept").isEqualTo(1);
        assertThat(item.getSelectedCandidateId()).isEqualTo(77L);
        assertThat(item.isApproved()).isTrue();
    }

    @Test void changedInputsAreNotApplied() {
        AiJob job = job(ChoiceItemKey.BRAND_STORY, "mock");
        pendingItem(ChoiceItemKey.BRAND_STORY, 6L);
        currentInputs(ChoiceTestFixtures.inputs(ChoiceTestFixtures.EVIDENCE, "새벽공방", "다른 작품"));
        var outcome = jobs.apply(job, jobs.execute(job), NOW);
        assertThat(outcome.errorCode()).as("works feed BRAND inputs").isEqualTo(AiJobErrorCode.SOURCE_CHANGED);
        verify(candidates, never()).save(any());
    }

    @Test void releaseClearsOnlyThisJobsPointer() {
        AiJob job = job(ChoiceItemKey.BRAND_STORY, "mock");
        ChoiceItem item = pendingItem(ChoiceItemKey.BRAND_STORY, 6L);
        jobs.release(job, NOW);
        assertThat(item.getPendingAiJobId()).isNull();
        assertThat(item.getCurrentGenerationNo()).isEqualTo(1);
        assertThat(item.isApproved()).isTrue();
        verify(items).flush();

        when(items.findByPendingAiJobIdForUpdate(1L, 501L)).thenReturn(Optional.empty());
        jobs.release(job, NOW);
        verify(items, times(1)).flush();
    }

    @Test void resultLinkAndSourceChanged() {
        AiJob job = job(ChoiceItemKey.BRAND_STORY, "mock");
        when(candidates.findBundlesByAiJobId(1L, 501L)).thenReturn(List.of(new JobBundle(12L, 3)));
        assertThat(jobs.resultOf(job).url()).isEqualTo("/api/onboarding");
        when(candidates.findBundlesByAiJobId(1L, 501L)).thenReturn(List.of());
        assertThatIllegalStateException().isThrownBy(() -> jobs.resultOf(job));

        assertThat(jobs.sourceChanged(job)).isFalse();
        currentInputs(ChoiceTestFixtures.inputs(ChoiceTestFixtures.EVIDENCE, "아침공방", "그릇 · 물레 성형"));
        assertThat(jobs.sourceChanged(job)).isTrue();
        assertThat(jobs.supports(AiJobPurpose.DESIGN_ITEM)).isTrue();
        assertThat(jobs.supports(AiJobPurpose.PRODUCT_DESCRIPTION)).isFalse();
    }
}
