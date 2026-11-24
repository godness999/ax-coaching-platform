package com.axcoaching.backend.onboarding.entity;

import com.axcoaching.backend.profile.entity.CreatorProfile;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.regex.Pattern;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * ERD 4.24, Flyway V4: selection/approval state of one of the 13 fixed items (DIRECTION, BRAND 0~6,
 * DESIGN 0~4) and the original owner of the brand/design criteria. Rows are inserted only by
 * server-start initialization and never deleted.
 *
 * <p>{@code selected_candidate_id} and {@code pending_ai_job_id} are mapped as plain IDs (ERD 6.2
 * allows ID pointers): the physical composite FK guarantees the selected candidate belongs to this
 * item, and the pending job belongs to the ai domain. Whether the selected candidate is in the
 * <em>current</em> bundle, whether a candidate is selected before approval, and the expectedVersion
 * check are service rules checked under the onboarding root and item lock (API 6.4, 8.9).
 *
 * <p>{@code version} guards the item and its candidates' edits. Every state change below sets
 * {@code updated_at}, which makes the row dirty so Hibernate increments the version on flush. A
 * candidate edit changes only the candidate row; {@link #markCandidateEdited} touches the item so its
 * version moves too, and the service should force the increment when the timestamp could be equal.
 * Text, approved and candidatesStale are derived (never columns).
 */
@Entity
@Table(name = "choice_item", uniqueConstraints = {
        @UniqueConstraint(name = "uq_choice_item_profile_key", columnNames = {"creator_profile_id", "item_key"}),
        @UniqueConstraint(name = "uq_choice_item_profile_group_order",
                columnNames = {"creator_profile_id", "item_group", "sort_order"}),
        @UniqueConstraint(name = "uq_choice_item_pending_job", columnNames = "pending_ai_job_id")
})
public class ChoiceItem {
    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "choice_item_id", nullable = false, updatable = false)
    private Long choiceItemId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_profile_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_choice_item_profile"))
    private CreatorProfile creatorProfile;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "item_group", nullable = false, updatable = false, length = 20)
    private ChoiceItemGroup itemGroup;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "item_key", nullable = false, updatable = false, length = 30)
    private ChoiceItemKey itemKey;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "sort_order", nullable = false, updatable = false)
    private Integer sortOrder;

    @Column(name = "current_generation_no")
    private Integer currentGenerationNo;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "basis_hash", length = 64)
    private String basisHash;

    @Column(name = "selected_candidate_id")
    private Long selectedCandidateId;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "approved_at", columnDefinition = "DATETIME(6)")
    private Instant approvedAt;

    @Column(name = "pending_ai_job_id")
    private Long pendingAiJobId;

    @Version
    @ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private Long version;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "DATETIME(6)")
    private Instant createdAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "updated_at", nullable = false, columnDefinition = "DATETIME(6)")
    private Instant updatedAt;

    protected ChoiceItem() {
        // JPA only; the 13 rows are inserted by server-start initialization (repository native insert).
    }

    /**
     * D-CH-03: selects a candidate already verified by the service to belong to this item's current
     * bundle. Releases the approval; per-candidate edits are untouched (they live on the candidates).
     *
     * @return false for a no-op (same candidate: nothing written, version and updatedAt unchanged)
     */
    public boolean select(long candidateId, Instant selectedAt) {
        if (Objects.equals(selectedCandidateId, candidateId)) return false;
        selectedCandidateId = candidateId;
        approvedAt = null;
        updatedAt = stamp(selectedAt);
        return true;
    }

    /**
     * D-CH-04: the selected candidate's edited text actually changed. Releases the approval and touches
     * the item so its version (which guards candidate edits) increments with the edit.
     */
    public void markCandidateEdited(Instant editedAt) {
        approvedAt = null;
        Instant next = stamp(editedAt);
        // The edit itself is on the candidate row; the item must still become dirty so Hibernate bumps the
        // version. A clock that has not advanced (same microsecond, or a step back) must not hide the edit.
        if (updatedAt != null && !next.isAfter(updatedAt)) next = updatedAt.plus(1, ChronoUnit.MICROS);
        updatedAt = next;
    }

    /**
     * D-ST-01 (DIRECTION only, checked by the caller): an answer change releases the approval.
     * Candidates, selection and edits are untouched.
     *
     * @return false when nothing was approved (no-op)
     */
    public boolean releaseApproval(Instant releasedAt) {
        if (approvedAt == null) return false;
        approvedAt = null;
        updatedAt = stamp(releasedAt);
        return true;
    }

    /**
     * D-CH-05 (ERD 8.7 step 7): approves the selected candidate's current text. The service has already
     * checked the expected version, the prerequisites, the text length and that the selection is in the
     * current bundle, and records the result versions in the same transaction. The approved sentence is
     * not stored here (text stays derived); the result version keeps it.
     *
     * @return false when already approved (no-op: nothing written, version unchanged)
     * @throws IllegalStateException without a selected candidate (ERD 4.24 invariant
     *         {@code approved_at IS NULL OR selected_candidate_id IS NOT NULL}); the service answers 422
     *         CHOICE_NOT_SELECTED before calling this
     */
    public boolean approve(Instant approvedAt) {
        if (selectedCandidateId == null) throw new IllegalStateException("no candidate selected");
        if (this.approvedAt != null) return false;
        Instant at = stamp(approvedAt);
        this.approvedAt = at;
        updatedAt = at;
        return true;
    }

    /**
     * D-CH-02 acceptance: records the job awaiting its result. The current bundle, selection, approval
     * and edits do not change. The service answers 409 AI_JOB_IN_PROGRESS before calling this.
     */
    public void acceptGeneration(long aiJobId, Instant acceptedAt) {
        if (pendingAiJobId != null) {
            throw new IllegalStateException("a generation job is already pending: " + pendingAiJobId);
        }
        pendingAiJobId = aiJobId;
        updatedAt = stamp(acceptedAt);
    }

    /**
     * Non-success end or cancellation of a job (API 4.2/4.3): clears the pending pointer only when it
     * still points to that job. Bundle, selection, approval and edits stay as they were.
     *
     * @return false when the pointer was already cleared or replaced (nothing written)
     */
    public boolean clearPendingJob(long aiJobId, Instant clearedAt) {
        if (!Objects.equals(pendingAiJobId, aiJobId)) return false;
        pendingAiJobId = null;
        updatedAt = stamp(clearedAt);
        return true;
    }

    /**
     * Result applied (ERD 8.7 step 3), after the service verified the pending pointer, the expected item
     * version and the input hash, and inserted the three candidates with {@code generationNo}
     * (= MAX(generation_no)+1 of this item). The new bundle becomes current with no selection and no
     * approval; earlier bundles and their edits stay in the database.
     */
    public void applyGeneration(long aiJobId, int generationNo, String basisHash, Instant appliedAt) {
        if (!Objects.equals(pendingAiJobId, aiJobId)) {
            throw new IllegalStateException("job " + aiJobId + " is not the pending job of this item");
        }
        if (generationNo < 1 || (currentGenerationNo != null && generationNo <= currentGenerationNo)) {
            throw new IllegalArgumentException("generation number must increase: " + generationNo);
        }
        if (basisHash == null || !SHA256_HEX.matcher(basisHash).matches()) {
            throw new IllegalArgumentException("basis hash must be 64 lowercase hex characters");
        }
        currentGenerationNo = generationNo;
        this.basisHash = basisHash;
        selectedCandidateId = null;
        approvedAt = null;
        pendingAiJobId = null;
        updatedAt = stamp(appliedAt);
    }

    public boolean isApproved() { return approvedAt != null; }

    /** True when {@code generationNo} is the bundle shown to the user (the only selectable/editable one). */
    public boolean isCurrentGeneration(int generationNo) {
        return currentGenerationNo != null && currentGenerationNo == generationNo;
    }

    private static Instant stamp(Instant instant) {
        return Objects.requireNonNull(instant, "time").truncatedTo(ChronoUnit.MICROS);
    }

    public Long getChoiceItemId() { return choiceItemId; }
    public CreatorProfile getCreatorProfile() { return creatorProfile; }
    public ChoiceItemGroup getItemGroup() { return itemGroup; }
    public ChoiceItemKey getItemKey() { return itemKey; }
    public Integer getSortOrder() { return sortOrder; }
    public Integer getCurrentGenerationNo() { return currentGenerationNo; }
    public String getBasisHash() { return basisHash; }
    public Long getSelectedCandidateId() { return selectedCandidateId; }
    public Instant getApprovedAt() { return approvedAt; }
    public Long getPendingAiJobId() { return pendingAiJobId; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
