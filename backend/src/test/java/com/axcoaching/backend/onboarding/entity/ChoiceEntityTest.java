package com.axcoaching.backend.onboarding.entity;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/**
 * DB-free rules of choice_item / choice_candidate (ERD 4.24, 4.25, 8.7). Root/item locking, expected
 * version, current-bundle and parent checks, composite FK and CHECK constraints need the service and
 * isolated MySQL tests.
 */
class ChoiceEntityTest {
    private static final Instant T0 = Instant.parse("2026-11-23T02:00:00Z");
    private static final Instant T1 = Instant.parse("2026-11-23T02:00:01.000000999Z");
    private static final Instant T2 = Instant.parse("2026-11-23T02:00:02Z");
    private static final String BASIS = "b".repeat(64);

    /** Same-package access to the JPA constructor: a fresh initialized row (no bundle, no selection). */
    private static ChoiceItem item() {
        return new ChoiceItem();
    }

    private static ChoiceCandidate candidate(ChoiceItem item, int generationNo, int no) {
        return ChoiceCandidate.generated(item, generationNo, no, "후보 " + no, null, "원문 " + no,
                "이유", "근거", null, 7L, T0);
    }

    @Test void acceptedGenerationDoesNotTouchBundleSelectionOrApproval() {
        ChoiceItem item = item();
        item.acceptGeneration(7L, T0);
        item.applyGeneration(7L, 1, BASIS, T0);
        item.select(101L, T0);

        item.acceptGeneration(8L, T1);
        assertThat(item.getPendingAiJobId()).isEqualTo(8L);
        assertThat(item.getCurrentGenerationNo()).isEqualTo(1);
        assertThat(item.getSelectedCandidateId()).isEqualTo(101L);
        assertThat(item.getUpdatedAt()).isEqualTo(Instant.parse("2026-11-23T02:00:01Z"));
        assertThatIllegalStateException().as("409 AI_JOB_IN_PROGRESS is decided before this")
                .isThrownBy(() -> item.acceptGeneration(9L, T2));
    }

    @Test void applyingANewBundleResetsSelectionAndApprovalOnlyForThePendingJob() {
        ChoiceItem item = item();
        item.acceptGeneration(7L, T0);
        assertThatIllegalStateException().as("a replaced/cancelled job's late result is not applied")
                .isThrownBy(() -> item.applyGeneration(6L, 1, BASIS, T1));
        assertThatIllegalArgumentException().isThrownBy(() -> item.applyGeneration(7L, 1, "B".repeat(64), T1));

        item.applyGeneration(7L, 1, BASIS, T1);
        assertThat(item.getCurrentGenerationNo()).isEqualTo(1);
        assertThat(item.getBasisHash()).isEqualTo(BASIS);
        assertThat(item.getPendingAiJobId()).isNull();
        assertThat(item.isCurrentGeneration(1)).isTrue();

        item.select(101L, T1);
        item.acceptGeneration(8L, T2);
        assertThatIllegalArgumentException().as("generation numbers only increase")
                .isThrownBy(() -> item.applyGeneration(8L, 1, BASIS, T2));
        item.applyGeneration(8L, 2, BASIS, T2);
        assertThat(item.getSelectedCandidateId()).isNull();
        assertThat(item.isApproved()).isFalse();
        assertThat(item.isCurrentGeneration(1)).as("the earlier bundle is no longer current").isFalse();
    }

    @Test void failedOrCancelledJobOnlyClearsItsOwnPendingPointer() {
        ChoiceItem item = item();
        item.acceptGeneration(7L, T0);
        assertThat(item.clearPendingJob(6L, T1)).isFalse();
        assertThat(item.getPendingAiJobId()).isEqualTo(7L);
        assertThat(item.getUpdatedAt()).isEqualTo(T0);
        assertThat(item.clearPendingJob(7L, T2)).isTrue();
        assertThat(item.getPendingAiJobId()).isNull();
        assertThat(item.getCurrentGenerationNo()).as("no bundle was created").isNull();
        assertThat(item.clearPendingJob(7L, T2)).isFalse();
        item.acceptGeneration(9L, T2);
        assertThat(item.getPendingAiJobId()).as("a new request is accepted after failure/cancel").isEqualTo(9L);
    }

    @Test void selectingTheSameCandidateIsANoOp() {
        ChoiceItem item = item();
        assertThat(item.select(101L, T0)).isTrue();
        assertThat(item.select(101L, T1)).isFalse();
        assertThat(item.getUpdatedAt()).isEqualTo(T0);
        assertThat(item.select(102L, T2)).isTrue();
        assertThat(item.getSelectedCandidateId()).isEqualTo(102L);
    }

    @Test void editsStayPerCandidateAcrossReselection() {
        ChoiceItem item = item();
        ChoiceCandidate a = candidate(item, 1, 0);
        ChoiceCandidate b = candidate(item, 1, 1);
        item.select(1L, T0);
        assertThat(a.edit("고친 문장", T1)).isTrue();
        item.markCandidateEdited(T1);
        item.select(2L, T2);
        item.select(1L, T2);
        assertThat(a.getEditedText()).isEqualTo("고친 문장");
        assertThat(a.effectiveText()).isEqualTo("고친 문장");
        assertThat(b.getEditedText()).isNull();
        assertThat(b.effectiveText()).isEqualTo("원문 1");
        assertThat(a.getOriginalText()).as("original never changes").isEqualTo("원문 0");
    }

    @Test void emptyEditIsKeptAndNullIsRejected() {
        ChoiceCandidate c = candidate(item(), 1, 0);
        assertThat(c.edit("", T1)).isTrue();
        assertThat(c.effectiveText()).as("\"\" is an edit, not 'no edit'").isEmpty();
        assertThat(c.getEditedAt()).isEqualTo(Instant.parse("2026-11-23T02:00:01Z"));
        assertThat(c.edit("", T2)).isFalse();
        assertThat(c.getEditedAt()).isEqualTo(Instant.parse("2026-11-23T02:00:01Z"));
        assertThatNullPointerException().isThrownBy(() -> c.edit(null, T2));
    }

    @Test void editingReleasesTheApprovalAndTouchesTheItem() {
        ChoiceItem item = item();
        item.markCandidateEdited(T1);
        assertThat(item.getUpdatedAt()).isEqualTo(Instant.parse("2026-11-23T02:00:01Z"));
        assertThat(item.isApproved()).isFalse();
        assertThat(item.releaseApproval(T2)).as("nothing approved: no-op").isFalse();
    }

    @Test void approvalNeedsASelectionAndRepeatingItIsANoOp() {
        ChoiceItem item = item();
        assertThatIllegalStateException().as("approved_at IS NULL OR selected_candidate_id IS NOT NULL")
                .isThrownBy(() -> item.approve(T0));
        assertThat(item.isApproved()).isFalse();

        item.select(5L, T0);
        assertThat(item.approve(T1)).isTrue();
        assertThat(item.getApprovedAt()).isEqualTo(Instant.parse("2026-11-23T02:00:01Z")).isEqualTo(item.getUpdatedAt());
        assertThat(item.approve(T2)).as("already approved: nothing written").isFalse();
        assertThat(item.getApprovedAt()).isEqualTo(Instant.parse("2026-11-23T02:00:01Z"));
        assertThat(item.getUpdatedAt()).isEqualTo(Instant.parse("2026-11-23T02:00:01Z"));
    }

    @Test void selectingOrEditingAfterApprovalReleasesItAndKeepsTheSelectionState() {
        ChoiceItem item = item();
        item.select(5L, T0);
        item.approve(T0);
        item.select(6L, T1);
        assertThat(item.isApproved()).isFalse();
        item.approve(T1);
        item.markCandidateEdited(T2);
        assertThat(item.isApproved()).isFalse();
        assertThat(item.getSelectedCandidateId()).isEqualTo(6L);
        assertThat(item.approve(T2)).as("re-approval after an edit").isTrue();
    }

    @Test void candidateGuardsMirrorTheDatabase() {
        ChoiceItem item = item();
        assertThatIllegalArgumentException().isThrownBy(() -> candidate(item, 0, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> candidate(item, 1, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> ChoiceCandidate.generated(item, 1, 0,
                "t".repeat(101), null, "원문", null, null, null, 7L, T0));
        assertThatIllegalArgumentException().isThrownBy(() -> ChoiceCandidate.generated(item, 1, 0,
                "제목", null, "원문", null, "e".repeat(501), null, 7L, T0));
        assertThatNullPointerException().isThrownBy(() -> ChoiceCandidate.generated(item, 1, 0,
                "제목", null, null, null, null, null, 7L, T0));
    }
}
