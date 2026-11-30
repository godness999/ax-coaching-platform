package com.axcoaching.backend.coaching.entity;

import static com.axcoaching.backend.coaching.entity.ContentReview.requirePositiveId;
import static com.axcoaching.backend.coaching.entity.ContentReview.requireReviewText;
import static com.axcoaching.backend.coaching.entity.ContentReview.stamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 검토 원문의 한 구간을 대체하자는 제안과 그에 대한 사용자의 결정을 기록한다.
 * 최초 제안의 문구와 위치는 이력으로 보존하고, 보류 여부와 반영 결과만 업무 메서드로 기록한다.
 */
@Entity
@Table(name = "content_review_suggestion",
        uniqueConstraints = @UniqueConstraint(name = "uq_content_review_suggestion_review_no",
                columnNames = {"content_review_id", "sequence_no"}),
        indexes = @Index(name = "ix_content_review_suggestion_applied", columnList = "applied_revision_id"))
public class ContentReviewSuggestion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "content_review_suggestion_id", nullable = false, updatable = false)
    private Long contentReviewSuggestionId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "content_review_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_content_review_suggestion_review"))
    private ContentReview contentReview;

    /** 원문 위치 순으로 매기는 1~3의 순번이며, 검토 안에서 고유하다. */
    @Column(name = "sequence_no", nullable = false, updatable = false)
    private int sequenceNo;

    @Column(name = "original_text", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String originalText;

    @Column(name = "reason", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "replacement_text", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String replacementText;

    /** 서버와 브라우저가 같은 본문 구간을 가리키도록 0 기반 UTF-16 코드 단위로 저장한다. */
    @Column(name = "start_offset", nullable = false, updatable = false)
    private int startOffset;

    /** 대체 범위의 끝은 제외한다. 맞닿은 제안도 같은 본문에서 반영할 수 있다. */
    @Column(name = "end_offset", nullable = false, updatable = false)
    private int endOffset;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @ColumnDefault("'PENDING'")
    @Column(name = "decision", nullable = false, length = 20)
    private SuggestionDecision decision;

    /**
     * 반영한 경우에만 writing 소유의 새 버전 ID를 보관한다. MySQL CHECK는 FK 컬럼을
     * 제외한 결정과 시각의 조합을 검사하고, 이 Entity는 결정과 반영 버전 ID의 조합도 지킨다.
     */
    @Column(name = "applied_revision_id")
    private Long appliedRevisionId;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "decided_at", columnDefinition = "DATETIME(6)")
    private Instant decidedAt;

    /** 동시 변경이 서로를 덮어쓰지 않도록 Hibernate가 삽입 시 0으로 초기화하고 갱신 시 올린다. */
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

    /** JPA가 저장한 제안과 사용자의 결정을 복원할 때 사용한다. */
    protected ContentReviewSuggestion() {
    }

    /**
     * ID가 발급된 검토에 미결정 제안을 추가한다. 원문과 위치의 일치, 서로게이트 경계,
     * 제안 사이의 겹침 및 위치에 따른 순번은 본문을 읽는 결과 검증 단계에서 검사한다.
     */
    public static ContentReviewSuggestion create(ContentReview review, int sequenceNo, String originalText,
                                                 String reason, String replacementText, int startOffset,
                                                 int endOffset, Instant createdAt) {
        Objects.requireNonNull(review, "contentReview");
        requirePositiveId(review.getContentReviewId(), "contentReviewId");
        if (sequenceNo < 1 || sequenceNo > 3) {
            throw new IllegalArgumentException("sequenceNo must be between 1 and 3");
        }
        if (startOffset < 0 || endOffset <= startOffset) {
            throw new IllegalArgumentException("offsets must satisfy 0 <= startOffset < endOffset");
        }
        String original = requireReviewText(originalText, "originalText");
        String replacement = requireReviewText(replacementText, "replacementText");
        if (replacement.equals(original)) {
            throw new IllegalArgumentException("replacementText must differ from originalText");
        }

        ContentReviewSuggestion suggestion = new ContentReviewSuggestion();
        suggestion.contentReview = review;
        suggestion.sequenceNo = sequenceNo;
        suggestion.originalText = original;
        suggestion.reason = requireReviewText(reason, "reason");
        suggestion.replacementText = replacement;
        suggestion.startOffset = startOffset;
        suggestion.endOffset = endOffset;
        suggestion.decision = SuggestionDecision.PENDING;
        suggestion.createdAt = stamp(createdAt);
        suggestion.updatedAt = suggestion.createdAt;
        return suggestion;
    }

    /**
     * 제안을 보류하거나 미결정으로 되돌린다. 이미 같은 결정이면 시각과 영속화 상태를 보존한다.
     * 본문 반영은 새 버전 ID가 필요한 별도 전이이며 반영을 마친 제안의 결정은 변경할 수 없다.
     */
    public void changeDecision(SuggestionDecision decision, Instant now) {
        requireNotApplied();
        Objects.requireNonNull(decision, "decision");
        if (decision == SuggestionDecision.APPLIED) {
            throw new IllegalArgumentException("applying a suggestion requires a revision ID");
        }
        if (this.decision == decision) return;

        Instant at = stamp(now);
        this.decision = decision;
        this.decidedAt = decision == SuggestionDecision.DEFERRED ? at : null;
        this.updatedAt = at;
    }

    /**
     * 미결정이거나 보류한 제안을 새 본문 버전에 반영한 것으로 기록한다. 반영 버전이 같은 문서의
     * REVIEW_APPLIED인지와 여러 제안의 반복 반영 여부는 호출 서비스가 판정한다.
     */
    public void apply(Long appliedRevisionId, Instant now) {
        requireNotApplied();
        Long revisionId = requirePositiveId(appliedRevisionId, "appliedRevisionId");
        Instant at = stamp(now);
        this.decision = SuggestionDecision.APPLIED;
        this.appliedRevisionId = revisionId;
        this.decidedAt = at;
        this.updatedAt = at;
    }

    /** 본문에 기록한 결정과 반영 버전은 이후 요청에서 변경하거나 덮어쓸 수 없다. */
    private void requireNotApplied() {
        if (decision == SuggestionDecision.APPLIED) {
            throw new IllegalStateException("suggestion is already applied");
        }
    }

    /** 결정과 반영 요청이 참조하는 제안 ID를 돌려준다. */
    public Long getContentReviewSuggestionId() { return contentReviewSuggestionId; }

    /** 이 제안의 원문 버전을 식별할 수 있는 소속 검토를 돌려준다. */
    public ContentReview getContentReview() { return contentReview; }

    /** 한 검토 안에서 제안을 표시할 순번을 돌려준다. */
    public int getSequenceNo() { return sequenceNo; }

    /** 당시 본문에서 발췌한 원문 문자열을 돌려준다. */
    public String getOriginalText() { return originalText; }

    /** 사용자가 제안을 판단할 때 읽는 수정 이유를 돌려준다. */
    public String getReason() { return reason; }

    /** 제안을 반영할 때 원문 구간과 바꿀 문구를 돌려준다. */
    public String getReplacementText() { return replacementText; }

    /** 원문 구간의 0 기반 UTF-16 시작 위치를 돌려준다. */
    public int getStartOffset() { return startOffset; }

    /** 원문 구간에 포함되지 않는 UTF-16 끝 위치를 돌려준다. */
    public int getEndOffset() { return endOffset; }

    /** 반영과 보류 가능 여부를 판단할 현재 결정을 돌려준다. */
    public SuggestionDecision getDecision() { return decision; }

    /** 반영한 제안이면 그 결과 버전 ID를 돌려준다. */
    public Long getAppliedRevisionId() { return appliedRevisionId; }

    /** 보류하거나 반영한 결정의 기록 시각을 돌려준다. */
    public Instant getDecidedAt() { return decidedAt; }

    /** 동시 결정을 감지할 때 사용하는 Hibernate 관리 버전을 돌려준다. */
    public Long getVersion() { return version; }

    /** 검토 결과에 제안을 처음 기록한 시각을 돌려준다. */
    public Instant getCreatedAt() { return createdAt; }

    /** 최근 결정 변경 시각을 돌려주며 결정 전에는 생성 시각과 같다. */
    public Instant getUpdatedAt() { return updatedAt; }
}
