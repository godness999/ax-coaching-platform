package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Mock unit tests of the D-ST-01 DIRECTION release: what it changes and what it leaves alone. Real row
 * locks, the shared transaction, rollback and concurrency: StoryAnswerApiMysqlTest and
 * OnboardingServiceMysqlTest.
 */
class DirectionApprovalReleaserTest {
    private static final Instant NOW = Instant.parse("2026-11-24T09:00:00.123456789Z");
    private static final Instant STORED_NOW = Instant.parse("2026-11-24T09:00:00.123456Z");

    private ChoiceItemRepository items;
    private ChoiceItemService choices;
    private DirectionApprovalReleaser releaser;

    @BeforeEach void setUp() {
        items = mock(ChoiceItemRepository.class);
        choices = mock(ChoiceItemService.class);
        releaser = new DirectionApprovalReleaser(items, choices);
    }

    private ChoiceItem stored(ChoiceItem item) {
        when(items.findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.DIRECTION)).thenReturn(Optional.of(item));
        return item;
    }

    private static ChoiceItemResponse view(ChoiceItem item) {
        return new ChoiceItemResponse("21", "DIRECTION", "DIRECTION", 0, item.getCurrentGenerationNo(), List.of(),
                String.valueOf(item.getSelectedCandidateId()), "작은 기쁨을 전하는 공방", item.isApproved(), null, true,
                null, "5", "2026-11-24T09:00:00.123456Z");
    }

    @Test void approvedDirectionIsReleasedFlushedAndReturnedAsTheItemView() {
        ChoiceItem item = stored(ChoiceTestFixtures.itemWithBundle(ChoiceItemKey.DIRECTION, 21, 4, 2,
                "e".repeat(64), 101L, true));
        when(choices.view(1L, item)).thenAnswer(call -> view(call.getArgument(1)));

        var released = releaser.releaseApproval(1L, NOW);

        assertThat(released).isPresent();
        assertThat(released.get().approved()).isFalse();
        assertThat(item.getApprovedAt()).isNull();
        assertThat(item.getUpdatedAt()).isEqualTo(STORED_NOW);
        assertThat(item.getSelectedCandidateId()).as("selection kept").isEqualTo(101L);
        assertThat(item.getCurrentGenerationNo()).as("bundle kept").isEqualTo(2);
        assertThat(item.getBasisHash()).isEqualTo("e".repeat(64));
        InOrder order = inOrder(items, choices);
        order.verify(items).findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.DIRECTION);
        order.verify(items).flush();
        order.verify(choices).view(1L, item);
        verifyNoMoreInteractions(items, choices);
    }

    @Test void unapprovedDirectionIsLockedButNotWritten() {
        ChoiceItem item = stored(ChoiceTestFixtures.itemWithBundle(ChoiceItemKey.DIRECTION, 21, 4, 1,
                "e".repeat(64), 101L, false));

        assertThat(releaser.releaseApproval(1L, NOW)).isEmpty();

        assertThat(item.getUpdatedAt()).isEqualTo(ChoiceTestFixtures.UPDATED);
        assertThat(item.getSelectedCandidateId()).isEqualTo(101L);
        verify(items).findByProfileAndItemKeyForUpdate(1L, ChoiceItemKey.DIRECTION);
        verify(items, never()).flush();
        verifyNoInteractions(choices);
    }

    @Test void neverGeneratedDirectionIsAlsoANoOp() {
        stored(ChoiceTestFixtures.item(ChoiceItemKey.DIRECTION, 21, 0));
        assertThat(releaser.releaseApproval(1L, NOW)).isEmpty();
        verify(items, never()).flush();
        verifyNoInteractions(choices);
    }

    @Test void missingDirectionRowIs503SoTheCallerRollsBack() {
        when(items.findByProfileAndItemKeyForUpdate(any(), any())).thenReturn(Optional.empty());
        var thrown = catchThrowable(() -> releaser.releaseApproval(1L, NOW));
        assertThat(thrown).isInstanceOf(ApiException.class);
        assertThat(((ApiException) thrown).code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        verify(items, never()).flush();
        verifyNoInteractions(choices);
    }

    @Test void viewFailurePropagates() {
        ChoiceItem item = stored(ChoiceTestFixtures.itemWithBundle(ChoiceItemKey.DIRECTION, 21, 4, 1,
                "e".repeat(64), 101L, true));
        when(choices.view(1L, item)).thenThrow(new IllegalStateException("current bundle of DIRECTION is not 3 candidates"));
        assertThatThrownBy(() -> releaser.releaseApproval(1L, NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test void onlyJoinsAnExistingTransaction() throws Exception {
        Transactional tx = DirectionApprovalReleaser.class.getMethod("releaseApproval", long.class, Instant.class)
                .getAnnotation(Transactional.class);
        assertThat(tx).isNotNull();
        assertThat(tx.propagation()).isEqualTo(Propagation.MANDATORY);
        assertThat(tx.readOnly()).isFalse();
    }
}
