package com.axcoaching.backend.onboarding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.ApprovalCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceSelection;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.RecordedResult;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * D-CH-05 decision order and result recording with mocked collaborators (API 6.4, 8.5; ERD 8.7 step 7):
 * version 409 → repeat 200 → prerequisites 422 → selection 422 → text 422 → approve and record. The single
 * transaction, the group lock and rollback of the approval together with a failed record are verified by the
 * isolated MySQL tests.
 */
class ChoiceApprovalServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-24T10:00:00Z");
    private static final Instant APPROVED = ChoiceTestFixtures.UPDATED;

    private OnboardingProgressRepository progress;
    private ChoiceItemRepository items;
    private ChoiceInputReader reader;
    private OnboardingProductReadiness products;
    private ChoiceItemService choices;
    private ResultRecorder results;
    private ChoiceApprovalService service;
    private ChoiceItemResponse view;

    @BeforeEach void setUp() {
        progress = mock(OnboardingProgressRepository.class);
        items = mock(ChoiceItemRepository.class);
        reader = mock(ChoiceInputReader.class);
        products = mock(OnboardingProductReadiness.class);
        choices = mock(ChoiceItemService.class);
        results = mock(ResultRecorder.class);
        when(progress.findByProfileIdForUpdate(1L)).thenReturn(Optional.of(OnboardingTestEntities.root()));
        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), true,
                ChoiceTestFixtures.brandSelections(true, "브랜드 문장입니다")));
        view = new ChoiceItemResponse("1", "DIRECTION", "DIRECTION", 0, 1, List.of(), "101", "x", true, null, false, null,
                "6", "2026-11-24T10:00:00.000000Z");
        when(choices.view(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(view);
        when(results.recordComposed(org.mockito.ArgumentMatchers.eq(1L), any(), anyString(), anyString(), anyString(), any()))
                .thenAnswer(call -> recorded(call.getArgument(1), call.getArgument(3), true));
        service = new ChoiceApprovalService(progress, items, reader, products, choices, results,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static RecordedResult recorded(ResultSource source, String body, boolean created) {
        return new RecordedResult(88L, created, new ResultVersionResponse("88", "40", source.name(),
                source.getDocumentType().name(), "t", 1, body, "2026-11-24T10:00:00.000000Z",
            "COMPOSED", null, null, true));
    }

    private static ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    private ChoiceItem direction(Long selected, boolean approved) {
        ChoiceItem item = ChoiceTestFixtures.itemWithBundle(ChoiceItemKey.DIRECTION, 1L, 5L, 1, "d".repeat(64),
                selected, approved);
        when(items.findGroupForUpdate(1L, ChoiceItemGroup.DIRECTION)).thenReturn(List.of(item));
        return item;
    }

    private void directionSelection(Long selected, boolean approved, String text) {
        when(items.findSelectionsByGroup(1L, ChoiceItemGroup.DIRECTION)).thenReturn(List.of(new ChoiceSelection(
                ChoiceItemKey.DIRECTION, 0, approved ? APPROVED : null, selected, selected == null ? null : 1,
                text, null, selected == null ? null : 0, selected == null ? null : "방향")));
    }

    /** BRAND group with BRAND_STORY (version 5, selection 102) as the item to approve. */
    private ChoiceItem brandGroup(boolean othersApproved, String storyText) {
        List<ChoiceItem> group = new ArrayList<>();
        List<ChoiceSelection> selections = new ArrayList<>();
        ChoiceItem story = null;
        for (ChoiceItemKey key : ChoiceTestFixtures.BRAND_KEYS) {
            boolean target = key == ChoiceItemKey.BRAND_STORY;
            boolean approved = !target && (othersApproved || key.getSortOrder() < 2);
            ChoiceItem item = ChoiceTestFixtures.itemWithBundle(key, 10L + key.getSortOrder(), 5L, 1, "b".repeat(64),
                    100L + key.getSortOrder(), approved);
            group.add(item);
            if (target) story = item;
            selections.add(new ChoiceSelection(key, key.getSortOrder(), approved ? APPROVED : null,
                    100L + key.getSortOrder(), 1, target ? storyText : "브랜드 문장 " + key.getSortOrder(), null, 0, "후보"));
        }
        when(items.findGroupForUpdate(1L, ChoiceItemGroup.BRAND)).thenReturn(group);
        when(items.findSelectionsByGroup(1L, ChoiceItemGroup.BRAND)).thenReturn(selections);
        directionSelection(101L, true, "첫 방향 문장");
        return story;
    }

    @Test void versionConflictComesBeforeTheRepeat() {
        ChoiceItem item = direction(101L, true);
        var error = apiError(() -> service.approve(1L, new ApprovalCommand(ChoiceItemKey.DIRECTION, 4)));
        assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(error.details()).containsEntry("resourceType", "CHOICE_ITEM").containsEntry("currentVersion", "5");
        assertThat(item.getUpdatedAt()).isEqualTo(APPROVED);
        verify(results, never()).recordComposed(org.mockito.ArgumentMatchers.eq(1L), any(), any(), any(), any(), any());
    }

    @Test void approvedWithTheSameVersionIsARepeatWithoutResults() {
        ChoiceItem item = direction(101L, true);
        var result = service.approve(1L, new ApprovalCommand(ChoiceItemKey.DIRECTION, 5));
        assertThat(result.results()).isEmpty();
        assertThat(result.choiceItem()).isSameAs(view);
        assertThat(item.getApprovedAt()).as("nothing written").isEqualTo(APPROVED);
        verify(reader, never()).read(1L);
        verify(items, never()).flush();
        verify(results, never()).recordComposed(org.mockito.ArgumentMatchers.eq(1L), any(), any(), any(), any(), any());
    }

    @Test void prerequisitesSelectionAndTextAreCheckedInOrder() {
        direction(null, false);
        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), false, List.of()));
        var about = apiError(() -> service.approve(1L, new ApprovalCommand(ChoiceItemKey.DIRECTION, 5)));
        assertThat(about.code()).isEqualTo(ErrorCode.PREREQUISITE_NOT_READY);
        assertThat(about.details()).containsEntry("stage", "ABOUT");

        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), true, List.of()));
        directionSelection(null, false, "");
        assertThat(apiError(() -> service.approve(1L, new ApprovalCommand(ChoiceItemKey.DIRECTION, 5))).code())
                .isEqualTo(ErrorCode.CHOICE_NOT_SELECTED);

        ChoiceItem item = direction(101L, false);
        directionSelection(101L, false, " \t ");
        var blank = apiError(() -> service.approve(1L, new ApprovalCommand(ChoiceItemKey.DIRECTION, 5)));
        assertThat(blank.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(blank.fieldErrors()).extracting(f -> f.field()).containsExactly("text");
        assertThat(item.isApproved()).isFalse();
        verify(results, never()).recordComposed(org.mockito.ArgumentMatchers.eq(1L), any(), any(), any(), any(), any());
    }

    @Test void directionApprovalRecordsTheFirstBrandDocument() {
        ChoiceItem item = direction(101L, false);
        directionSelection(101L, false, " 작은 기쁨을 전하는 공방 ");
        var result = service.approve(1L, new ApprovalCommand(ChoiceItemKey.DIRECTION, 5));
        assertThat(item.isApproved()).isTrue();
        assertThat(item.getApprovedAt()).isEqualTo(NOW);
        verify(items).flush();
        verify(results).recordComposed(1L, ResultSource.BRAND_FIRST_DOCUMENT, "새벽공방 첫 브랜드 문서", " 작은 기쁨을 전하는 공방 ",
                "result-v1", NOW);
        assertThat(result.results()).extracting(ResultVersionResponse::resultSource).containsExactly("BRAND_FIRST_DOCUMENT");
    }

    @Test void unchangedBodyIsNotReportedAsANewVersion() {
        direction(101L, false);
        directionSelection(101L, false, "같은 문장");
        doAnswer(call -> recorded(call.getArgument(1), call.getArgument(3), false))
                .when(results).recordComposed(org.mockito.ArgumentMatchers.eq(1L), any(), anyString(), anyString(), anyString(), any());
        assertThat(service.approve(1L, new ApprovalCommand(ChoiceItemKey.DIRECTION, 5)).results()).isEmpty();
    }

    @Test void brandApprovalRecordsOnlyWhenTheWholeGroupIsApproved() {
        ChoiceItem partial = brandGroup(false, "고객을 떠올리는 이야기");
        var first = service.approve(1L, new ApprovalCommand(ChoiceItemKey.BRAND_STORY, 5));
        assertThat(partial.isApproved()).isTrue();
        assertThat(first.results()).isEmpty();
        verify(results, never()).recordComposed(org.mockito.ArgumentMatchers.eq(1L), any(), any(), any(), any(), any());

        ChoiceItem last = brandGroup(true, "고객을 떠올리는 이야기");
        var complete = service.approve(1L, new ApprovalCommand(ChoiceItemKey.BRAND_STORY, 5));
        assertThat(last.isApproved()).isTrue();
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(results).recordComposed(org.mockito.ArgumentMatchers.eq(1L), eq(ResultSource.BRAND_DOCUMENT), eq("새벽공방 브랜드 문서"), body.capture(),
                eq("result-v1"), eq(NOW));
        assertThat(body.getValue()).contains("시작한 이야기 (브랜드 스토리)\n고객을 떠올리는 이야기\n\n")
                .startsWith("브랜드의 약속 (미션·비전·가치)\n브랜드 문장 0");
        assertThat(complete.results()).extracting(ResultVersionResponse::resultSource).containsExactly("BRAND_DOCUMENT");
    }

    @Test void brandTextNeedsFiveCharacters() {
        brandGroup(true, " 넷넷넷넷 ");
        var error = apiError(() -> service.approve(1L, new ApprovalCommand(ChoiceItemKey.BRAND_STORY, 5)));
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).extracting(f -> f.field()).containsExactly("text");
    }

    @Test void brandNeedsTheStartStageAndEarlierItems() {
        brandGroup(true, "고객을 떠올리는 이야기");
        directionSelection(101L, false, "첫 방향 문장");
        assertThat(apiError(() -> service.approve(1L, new ApprovalCommand(ChoiceItemKey.BRAND_STORY, 5))).details())
                .containsEntry("stage", "START");
        directionSelection(101L, true, "첫 방향 문장");
        when(reader.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), true,
                ChoiceTestFixtures.brandSelections(false, "브랜드 문장입니다")));
        assertThat(apiError(() -> service.approve(1L, new ApprovalCommand(ChoiceItemKey.BRAND_STORY, 5))).details())
                .containsEntry("itemKey", "BRAND_MISSION");
    }
}
