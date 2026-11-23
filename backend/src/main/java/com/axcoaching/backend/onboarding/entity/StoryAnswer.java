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
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * ERD 4.23, Flyway V2: one persistent answer per question, initialized at server startup.
 * State changes only through the explicit methods below; no initial-row insertion or cross-entity
 * mutation is implemented here.
 *
 * <p>Skipping must preserve answer/detail/summary text. Later services must check expectedVersion
 * before no-op detection and atomically invalidate DIRECTION on answer/detail/skipped changes.
 * Summary/followup changes do not invalidate DIRECTION. Hibernate owns the version increment;
 * no timestamp callback is used, so later explicit no-op handling can preserve timestamps.
 * Validity, summaryCurrent and checkpoint state are derived, never additional columns.
 */
@Entity
@Table(name = "story_answer", uniqueConstraints = {
        @UniqueConstraint(name = "uq_story_answer_profile_question",
                columnNames = {"creator_profile_id", "question_key"}),
        @UniqueConstraint(name = "uq_story_answer_profile_order",
                columnNames = {"creator_profile_id", "sort_order"})
})
public class StoryAnswer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "story_answer_id", nullable = false, updatable = false)
    private Long storyAnswerId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_profile_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_story_answer_profile"))
    private CreatorProfile creatorProfile;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "question_key", nullable = false, updatable = false, length = 20)
    private StoryQuestionKey questionKey;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "sort_order", nullable = false, updatable = false)
    private Integer sortOrder;

    @Column(name = "answer_text", columnDefinition = "TEXT")
    private String answerText;

    @Column(name = "detail_text", columnDefinition = "TEXT")
    private String detailText;

    @JdbcTypeCode(SqlTypes.BOOLEAN)
    @ColumnDefault("FALSE")
    @Column(name = "skipped", nullable = false, columnDefinition = "BOOLEAN")
    private boolean skipped;

    @Column(name = "summary_text", columnDefinition = "TEXT")
    private String summaryText;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "summarized_at", columnDefinition = "DATETIME(6)")
    private Instant summarizedAt;

    @Column(name = "followup_text", length = 500)
    private String followupText;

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

    protected StoryAnswer() {
        // JPA only; startup initialization must preserve all existing rows and input.
    }

    /**
     * D-ST-01: replaces answer/detail/skipped with the already merged, validated state. Skipping never
     * clears text, and summary/followup are kept (summaryCurrent is derived). The caller must compare
     * expectedVersion before this call and release the DIRECTION approval when this returns true.
     *
     * @return false for a no-op (nothing written; version and updatedAt unchanged)
     */
    public boolean changeAnswer(String nextAnswer, String nextDetail, boolean nextSkipped, Instant changedAt) {
        if (Objects.equals(nextAnswer, answerText) && Objects.equals(nextDetail, detailText)
                && nextSkipped == skipped) {
            return false;
        }
        answerText = nextAnswer;
        detailText = nextDetail;
        skipped = nextSkipped;
        updatedAt = stamp(changedAt);
        return true;
    }

    /** D-ST-02: records a deterministic summary; the same text is a no-op (summarizedAt kept). */
    public boolean recordSummary(String summary, Instant changedAt) {
        Objects.requireNonNull(summary, "summary");
        if (summary.equals(summaryText)) return false;
        Instant stamp = stamp(changedAt);
        summaryText = summary;
        summarizedAt = stamp;
        updatedAt = stamp;
        return true;
    }

    /** D-ST-03: records the fixed followup question; the same text is a no-op. */
    public boolean recordFollowup(String followup, Instant changedAt) {
        Objects.requireNonNull(followup, "followup");
        if (followup.equals(followupText)) return false;
        followupText = followup;
        updatedAt = stamp(changedAt);
        return true;
    }

    private static Instant stamp(Instant instant) {
        return Objects.requireNonNull(instant, "changedAt").truncatedTo(ChronoUnit.MICROS);
    }

    public Long getStoryAnswerId() { return storyAnswerId; }
    public CreatorProfile getCreatorProfile() { return creatorProfile; }
    public StoryQuestionKey getQuestionKey() { return questionKey; }
    public Integer getSortOrder() { return sortOrder; }
    public String getAnswerText() { return answerText; }
    public String getDetailText() { return detailText; }
    public boolean isSkipped() { return skipped; }
    public String getSummaryText() { return summaryText; }
    public Instant getSummarizedAt() { return summarizedAt; }
    public String getFollowupText() { return followupText; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
