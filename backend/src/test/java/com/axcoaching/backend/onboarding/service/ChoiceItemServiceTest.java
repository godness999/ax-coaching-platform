package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.CandidateEditCommand;
import com.axcoaching.backend.onboarding.dto.SelectionCommand;
import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceCandidateRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** D-CH-03/04 with mocked repositories: relation 404, version/current 409, selected 422, edit preservation. */
class ChoiceItemServiceTest {
    private static final Instant NOW = ChoiceTestFixtures.UPDATED;  // same instant as the stored updatedAt

    private OnboardingProgressRepository progress;
    private ChoiceItemRepository items;
    private ChoiceCandidateRepository candidates;
    private ChoiceInputReader reader;
    private ChoiceItemService service;
    private ChoiceItem item;
    private ChoiceCandidate c101;
    private ChoiceCandidate c102;
    private ChoiceCandidate c103;
    private ChoiceCandidate past;

    @BeforeEach void setUp() {
        progress = mock(OnboardingProgressRepository.class);
        items = mock(ChoiceItemRepository.class);
        candidates = mock(ChoiceCandidateRepository.class);
        reader = mock(ChoiceInputReader.class);
        when(progress.findByProfileIdForUpdate(1L)).thenReturn(Optional.of(OnboardingTestEntities.root()));
        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), true,
                ChoiceTestFixtures.brandSelections(true, "브랜드 문장입니다")));
        String basis = ChoiceTestFixtures.inputs().basisHash(ChoiceItemKey.BRAND_STORY);
        item = ChoiceTestFixtures.itemWithBundle(ChoiceItemKey.BRAND_STORY, 12L, 5L, 2, basis, 102L, true);
        past = ChoiceTestFixtures.candidate(item, 1, 0, 91L);
        c101 = ChoiceTestFixtures.candidate(item, 2, 0, 101L);
        c102 = ChoiceTestFixtures.candidate(item, 2, 1, 102L);
        c103 = ChoiceTestFixtures.candidate(item, 2, 2, 103L);
        when(items.findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.BRAND_STORY)).thenReturn(Optional.of(item));
        when(candidates.findByItemAndIdForUpdate(eq(12L), anyLong())).thenReturn(Optional.empty());
        for (ChoiceCandidate c : List.of(past, c101, c102, c103)) {
            when(candidates.findByItemAndIdForUpdate(12L, c.getChoiceCandidateId())).thenReturn(Optional.of(c));
            // AUTH-2-2: 잠금 전 소유 확인(프로필 1의 BRAND_STORY 소속 후보만 true, 나머지는 mock 기본값 false)
            when(candidates.existsByChoiceCandidateIdAndChoiceItem_CreatorProfile_CreatorProfileIdAndChoiceItem_ItemKey(
                    c.getChoiceCandidateId(), 1L, ChoiceItemKey.BRAND_STORY)).thenReturn(true);
        }
        when(items.existsByCreatorProfile_CreatorProfileIdAndItemKey(1L, ChoiceItemKey.BRAND_STORY)).thenReturn(true);
        when(candidates.findBundle(12L, 2)).thenReturn(List.of(c101, c102, c103));
        service = new ChoiceItemService(progress, items, candidates, reader, Clock.fixed(NOW, ZoneOffset.UTC),
                mock(org.springframework.transaction.PlatformTransactionManager.class));
    }

    /** AUTH-2-2: 남의(이 프로필 항목 소속이 아닌) 후보는 루트·항목·후보 잠금 전에 기존과 같은 404로 거절된다. */
    @Test void foreignCandidateIsRefusedBeforeAnyLock() {
        when(items.existsByCreatorProfile_CreatorProfileIdAndItemKey(2L, ChoiceItemKey.BRAND_STORY)).thenReturn(true);
        for (Runnable call : List.<Runnable>of(() -> service.select(1L, select(999L)),
                () -> service.edit(1L, edit(999L, "남의 후보")), () -> service.select(2L, select(102L)))) {
            ApiException error = apiError(call);
            assertThat(error.code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
            assertThat(error.details()).containsEntry("resourceType", "CHOICE_CANDIDATE");
        }
        verify(progress, never()).findByProfileIdForUpdate(anyLong());
        verify(items, never()).findByProfileAndItemKeyForUpdate(anyLong(), any());
        verify(candidates, never()).findByItemAndIdForUpdate(anyLong(), anyLong());
    }

    private static ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    private SelectionCommand select(long candidate) {
        return new SelectionCommand(ChoiceItemKey.BRAND_STORY, 5, candidate);
    }

    private CandidateEditCommand edit(long candidate, String text) {
        return new CandidateEditCommand(ChoiceItemKey.BRAND_STORY, candidate, 5, text);
    }

    @Test void selectingAnotherCurrentCandidateReleasesTheApproval() {
        var result = service.select(1L, select(103));
        assertThat(item.getSelectedCandidateId()).isEqualTo(103L);
        assertThat(item.isApproved()).isFalse();
        verify(items).flush();
        assertThat(result.results()).isEmpty();
        assertThat(result.choiceItem().selectedCandidateId()).isEqualTo("103");
        assertThat(result.choiceItem().text()).isEqualTo("원문 103");
        assertThat(result.choiceItem().candidates()).hasSize(3);
        assertThat(result.choiceItem().candidatesStale()).isFalse();
        var order = inOrder(progress, items, candidates);
        order.verify(progress).findByProfileIdForUpdate(1L);
        order.verify(items).findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.BRAND_STORY);
        order.verify(candidates).findByItemAndIdForUpdate(12L, 103L);
    }

    @Test void selectingTheSameCandidateIsANoOp() {
        var result = service.select(1L, select(102));
        assertThat(item.isApproved()).as("approval kept").isTrue();
        verify(items, never()).flush();
        assertThat(result.choiceItem().approved()).isTrue();
    }

    @Test void relationVersionAndBundleChecksInOrder() {
        var otherItem = apiError(() -> service.select(1L, new SelectionCommand(ChoiceItemKey.BRAND_STORY, 1, 999)));
        assertThat(otherItem.code()).as("404 before the version check").isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        var stale = apiError(() -> service.select(1L, new SelectionCommand(ChoiceItemKey.BRAND_STORY, 4, 103)));
        assertThat(stale.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(stale.details()).containsEntry("currentVersion", "5");
        assertThat(apiError(() -> service.select(1L, select(91))).code()).isEqualTo(ErrorCode.CANDIDATE_NOT_CURRENT);
        assertThat(apiError(() -> service.edit(1L, edit(91, "x"))).code()).as("past bundle before not-selected")
                .isEqualTo(ErrorCode.CANDIDATE_NOT_CURRENT);
        assertThat(item.getSelectedCandidateId()).isEqualTo(102L);
        verify(items, never()).flush();

        when(items.findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.BRAND_VOICE)).thenReturn(Optional.empty());
        assertThat(apiError(() -> service.select(1L, new SelectionCommand(ChoiceItemKey.BRAND_VOICE, 0, 1))).code())
                .isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
    }

    @Test void editingTheSelectedCandidateReleasesApprovalAndTouchesTheItem() {
        var result = service.edit(1L, edit(102, "고친 문장"));
        assertThat(c102.getEditedText()).isEqualTo("고친 문장");
        assertThat(item.isApproved()).isFalse();
        assertThat(item.getUpdatedAt()).as("advanced even when the clock did not move").isAfter(ChoiceTestFixtures.UPDATED);
        verify(candidates).flush();
        verify(items).flush();
        assertThat(result.choiceItem().text()).isEqualTo("고친 문장");
        assertThat(c101.getEditedText()).isNull();
    }

    @Test void editingAnUnselectedCandidateIs422() {
        assertThat(apiError(() -> service.edit(1L, edit(101, "x"))).code()).isEqualTo(ErrorCode.CANDIDATE_NOT_SELECTED);
        assertThat(c101.getEditedText()).isNull();
        verify(items, never()).flush();
    }

    @Test void emptyEditIsKeptAndTheSameEditIsANoOp() {
        assertThat(service.edit(1L, edit(102, "")).choiceItem().text()).isEmpty();
        clearInvocations(items, candidates);
        ReflectionApprove.approve(item);
        assertThat(service.edit(1L, edit(102, "")).choiceItem().approved()).as("no-op keeps approval").isTrue();
        verify(items, never()).flush();
        verify(candidates, never()).flush();
    }

    @Test void editsStayWithTheirCandidateAcrossReselection() {
        service.select(1L, select(101));
        service.edit(1L, edit(101, "A의 편집"));
        service.select(1L, select(102));
        assertThat(service.select(1L, select(101)).choiceItem().text()).isEqualTo("A의 편집");
        assertThat(c102.getEditedText()).isNull();
    }

    @Test void staleCandidatesWhenTheBasisChanged() {
        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(
                ChoiceTestFixtures.inputs(List.of("다른 계기를 적었어요", "", "", "", ""), "새벽공방", ""), true,
                ChoiceTestFixtures.brandSelections(true, "브랜드 문장입니다")));
        assertThat(service.select(1L, select(102)).choiceItem().candidatesStale()).isTrue();
        verify(candidates, never()).save(any());
    }

    /** Test-only: puts the approval back without going through D-CH-05 (not part of this unit). */
    private static final class ReflectionApprove {
        static void approve(ChoiceItem item) {
            org.springframework.test.util.ReflectionTestUtils.setField(item, "approvedAt", NOW);
        }
    }
}
