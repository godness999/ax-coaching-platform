package com.axcoaching.backend.onboarding.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * ERD 4.25, Flyway V4: one of the three candidates of a generation bundle, with its original text and
 * its own edited text. Rows are never deleted, and a new bundle keeps the earlier bundles and edits.
 *
 * <p>Generated fields (title … attributes, ai_job_id) never change after insert; only
 * {@code edited_text}/{@code edited_at} do. There is no version column: edits are guarded by
 * {@code choice_item.version} (the service checks expectedVersion and touches the item).
 * {@code ai_job_id} is a plain ID (FK to the ai domain's table in the migration).
 *
 * <p>The guards below mirror the DB (NOT NULL, lengths, CHECK ranges) for fail-fast errors. Result
 * validation that decides INVALID_AI_OUTPUT (exactly 3 candidates per bundle, title 1~100, original
 * 1~2,000, DESIGN attribute schema, one job per bundle) is the service's (API 4.2, ERD 4.25).
 */
@Entity
@Table(name = "choice_candidate", uniqueConstraints = {
        @UniqueConstraint(name = "uq_choice_candidate_item_generation_no",
                columnNames = {"choice_item_id", "generation_no", "candidate_no"}),
        @UniqueConstraint(name = "uq_choice_candidate_item_candidate",
                columnNames = {"choice_item_id", "choice_candidate_id"})
})
public class ChoiceCandidate {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "choice_candidate_id", nullable = false, updatable = false)
    private Long choiceCandidateId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "choice_item_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_choice_candidate_item"))
    private ChoiceItem choiceItem;

    @Column(name = "generation_no", nullable = false, updatable = false)
    private Integer generationNo;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "candidate_no", nullable = false, updatable = false)
    private Integer candidateNo;

    @Column(name = "title", nullable = false, updatable = false, length = 100)
    private String title;

    @Column(name = "summary", updatable = false, length = 300)
    private String summary;

    @Column(name = "original_text", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String originalText;

    @Column(name = "edited_text", columnDefinition = "TEXT")
    private String editedText;

    @Column(name = "reason", updatable = false, length = 300)
    private String reason;

    @Column(name = "evidence_text", updatable = false, length = 500)
    private String evidenceText;

    /** DESIGN display attributes as JSON text (schema validated by the service), otherwise NULL. */
    @Column(name = "attributes", updatable = false, columnDefinition = "JSON")
    private String attributes;

    @Column(name = "ai_job_id", nullable = false, updatable = false)
    private Long aiJobId;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "edited_at", columnDefinition = "DATETIME(6)")
    private Instant editedAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "DATETIME(6)")
    private Instant createdAt;

    protected ChoiceCandidate() {
        // JPA only; candidates are created through generated() when a job result is applied.
    }

    /**
     * One validated candidate of a new bundle (ERD 8.7 step 3). The caller inserts exactly three with the
     * same item, {@code generationNo} and {@code aiJobId}, then calls {@link ChoiceItem#applyGeneration}.
     */
    public static ChoiceCandidate generated(ChoiceItem item, int generationNo, int candidateNo, String title,
                                            String summary, String originalText, String reason,
                                            String evidenceText, String attributes, long aiJobId,
                                            Instant createdAt) {
        if (generationNo < 1) throw new IllegalArgumentException("generation number must be >= 1");
        if (candidateNo < 0 || candidateNo > 2) throw new IllegalArgumentException("candidate number must be 0~2");
        ChoiceCandidate candidate = new ChoiceCandidate();
        candidate.choiceItem = Objects.requireNonNull(item, "item");
        candidate.generationNo = generationNo;
        candidate.candidateNo = candidateNo;
        candidate.title = requireLength(Objects.requireNonNull(title, "title"), "title", 100);
        candidate.summary = requireLength(summary, "summary", 300);
        candidate.originalText = Objects.requireNonNull(originalText, "originalText");
        candidate.reason = requireLength(reason, "reason", 300);
        candidate.evidenceText = requireLength(evidenceText, "evidenceText", 500);
        candidate.attributes = attributes;
        candidate.aiJobId = aiJobId;
        candidate.createdAt = stamp(createdAt);
        return candidate;
    }

    /**
     * D-CH-04: stores this candidate's own edit. {@code ""} is a kept "everything deleted" edit (API 3.7),
     * not "no edit"; null is not accepted (an edit cannot be removed through the API). Other candidates'
     * edits are untouched. The caller has verified the candidate is the selected one of the current
     * bundle and then calls {@link ChoiceItem#markCandidateEdited}.
     *
     * @return false for a no-op (same text: nothing written, edited_at unchanged)
     */
    public boolean edit(String text, Instant at) {
        Objects.requireNonNull(text, "text");
        if (text.equals(editedText)) return false;
        editedText = text;
        editedAt = stamp(at);
        return true;
    }

    /** The text shown and approved for this candidate: its edit when one exists (even ""), else the original. */
    public String effectiveText() {
        return editedText != null ? editedText : originalText;
    }

    private static String requireLength(String value, String name, int maxLength) {
        if (value != null && value.length() > maxLength) {
            throw new IllegalArgumentException(name + " exceeds " + maxLength);
        }
        return value;
    }

    private static Instant stamp(Instant instant) {
        return Objects.requireNonNull(instant, "time").truncatedTo(ChronoUnit.MICROS);
    }

    public Long getChoiceCandidateId() { return choiceCandidateId; }
    public ChoiceItem getChoiceItem() { return choiceItem; }
    public Integer getGenerationNo() { return generationNo; }
    public Integer getCandidateNo() { return candidateNo; }
    public String getTitle() { return title; }
    public String getSummary() { return summary; }
    public String getOriginalText() { return originalText; }
    public String getEditedText() { return editedText; }
    public String getReason() { return reason; }
    public String getEvidenceText() { return evidenceText; }
    public String getAttributes() { return attributes; }
    public Long getAiJobId() { return aiJobId; }
    public Instant getEditedAt() { return editedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
