package com.axcoaching.backend.onboarding.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * DB-free rules of onboarding_checkpoint (ERD 4.26, 8.8; API 6.5, 7.1). Signature hashing, the
 * checkpoint-v1 sections, root locking, the three-hash comparison of D-CP-02, result recording and the
 * DB CHECKs need the service and isolated MySQL tests (later layers).
 */
class CheckpointEntityTest {
    private static final Instant T0 = Instant.parse("2026-11-24T02:00:00Z");
    private static final Instant T1 = Instant.parse("2026-11-24T02:00:01.000000999Z");
    private static final Instant T2 = Instant.parse("2026-11-24T02:00:02Z");
    private static final String H1 = "1".repeat(64);
    private static final String H2 = "2".repeat(64);
    private static final String SECTIONS = "[{\"heading\":\"작가님과 작업\",\"body\":\"작가님: 예시\"}]";

    /** Same-package access to the JPA constructor: a fresh initialized row (not built). */
    private static OnboardingCheckpoint checkpoint() {
        return new OnboardingCheckpoint();
    }

    @Test void freshRowIsNotBuilt() {
        OnboardingCheckpoint checkpoint = checkpoint();
        assertThat(checkpoint.isBuilt()).isFalse();
        assertThat(checkpoint.isAccepted()).isFalse();
        assertThat(checkpoint.status(H1)).isEqualTo(CheckpointStatus.NOT_BUILT);
    }

    @Test void buildingTheSameInputsAgainIsANoOpThatKeepsTheAcceptance() {
        OnboardingCheckpoint checkpoint = checkpoint();
        assertThat(checkpoint.build(SECTIONS, H1, 1, T1)).isTrue();
        assertThat(checkpoint.getBuiltAt()).isEqualTo(Instant.parse("2026-11-24T02:00:01Z")).isEqualTo(checkpoint.getUpdatedAt());
        checkpoint.accept(41L, T2);

        assertThat(checkpoint.build("[]", H1, 1, T2)).as("same hash and signature version").isFalse();
        assertThat(checkpoint.getSections()).isEqualTo(SECTIONS);
        assertThat(checkpoint.getAcceptedRevisionId()).isEqualTo(41L);
        assertThat(checkpoint.status(H1)).isEqualTo(CheckpointStatus.ACCEPTED);
    }

    /** Input change re-check: accepted + other hash → NEEDS_RECHECK; rebuilding clears the acceptance. */
    @Test void changedInputsNeedARebuildAndANewAcceptance() {
        OnboardingCheckpoint checkpoint = checkpoint();
        checkpoint.build(SECTIONS, H1, 1, T0);
        assertThat(checkpoint.status(H1)).isEqualTo(CheckpointStatus.READY);
        assertThat(checkpoint.status(H2)).isEqualTo(CheckpointStatus.STALE);
        checkpoint.accept(41L, T1);
        assertThat(checkpoint.status(H2)).as("row is not touched by the input change").isEqualTo(CheckpointStatus.NEEDS_RECHECK);
        assertThat(checkpoint.getInputHash()).isEqualTo(H1);

        assertThat(checkpoint.build(SECTIONS, H2, 1, T2)).isTrue();
        assertThat(checkpoint.getInputHash()).isEqualTo(H2);
        assertThat(checkpoint.isAccepted()).isFalse();
        assertThat(checkpoint.getAcceptedRevisionId()).as("accepted revision unlinked, the revision row itself is kept").isNull();
        assertThat(checkpoint.status(H2)).isEqualTo(CheckpointStatus.READY);
        checkpoint.accept(42L, T2);
        assertThat(checkpoint.status(H2)).isEqualTo(CheckpointStatus.ACCEPTED);
    }

    @Test void aNewSignatureVersionRebuildsEvenWithAnEqualHash() {
        OnboardingCheckpoint checkpoint = checkpoint();
        checkpoint.build(SECTIONS, H1, 1, T0);
        checkpoint.accept(41L, T1);
        assertThat(checkpoint.build(SECTIONS, H1, 2, T2)).isTrue();
        assertThat(checkpoint.getSignatureVersion()).isEqualTo(2);
        assertThat(checkpoint.isAccepted()).isFalse();
    }

    @Test void acceptanceNeedsABuiltUnacceptedSummary() {
        OnboardingCheckpoint checkpoint = checkpoint();
        assertThatIllegalStateException().isThrownBy(() -> checkpoint.accept(41L, T0));
        checkpoint.build(SECTIONS, H1, 1, T0);
        assertThatIllegalArgumentException().isThrownBy(() -> checkpoint.accept(0L, T1));
        checkpoint.accept(41L, T1);
        assertThat(checkpoint.getAcceptedAt()).isEqualTo(Instant.parse("2026-11-24T02:00:01Z"));
        assertThatIllegalStateException().as("repeat is decided by the service").isThrownBy(() -> checkpoint.accept(42L, T2));
        assertThat(checkpoint.getAcceptedRevisionId()).isEqualTo(41L);
    }

    @Test void guardsMirrorTheDatabase() {
        OnboardingCheckpoint checkpoint = checkpoint();
        assertThatIllegalArgumentException().isThrownBy(() -> checkpoint.build(SECTIONS, "A".repeat(64), 1, T0));
        assertThatIllegalArgumentException().isThrownBy(() -> checkpoint.build(SECTIONS, "1".repeat(63), 1, T0));
        assertThatIllegalArgumentException().isThrownBy(() -> checkpoint.build(" ", H1, 1, T0));
        assertThatIllegalArgumentException().isThrownBy(() -> checkpoint.build(SECTIONS, H1, 0, T0));
        assertThatIllegalArgumentException().isThrownBy(() -> checkpoint.status(null));
        assertThat(checkpoint.isBuilt()).isFalse();
    }
}
