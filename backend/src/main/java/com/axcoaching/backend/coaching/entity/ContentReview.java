package com.axcoaching.backend.coaching.entity;

import com.axcoaching.backend.global.text.BlankText;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 글의 특정 버전에 대한 AI 검토 결과다. 현재 글이 바뀐 뒤에도 당시의 검토를 보여 주기 위해
 * 원문 버전, 검토 작업, 결과 문구와 저장 시각을 삽입 시점의 값으로 보존한다.
 */
@Entity
@Table(name = "content_review",
        uniqueConstraints = @UniqueConstraint(name = "uq_content_review_ai_job", columnNames = "ai_job_id"),
        indexes = @Index(name = "ix_content_review_revision_created",
                columnList = "content_revision_id, created_at, content_review_id"))
public class ContentReview {
    private static final int MAX_TEXT_LENGTH = 5_000;
    private static final int MAX_TEXT_UTF8_BYTES = 60_000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "content_review_id", nullable = false, updatable = false)
    private Long contentReviewId;

    /** 문서와 검토 원문은 writing 소유의 버전 ID를 통해 식별한다. */
    @Column(name = "content_revision_id", nullable = false, updatable = false)
    private Long contentRevisionId;

    /** 작업과 스냅샷은 ai 도메인이 소유하므로 여기서는 작업 ID만 보관한다. */
    @Column(name = "ai_job_id", nullable = false, updatable = false)
    private Long aiJobId;

    @Column(name = "summary", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String summary;

    @Column(name = "missing_information", updatable = false, columnDefinition = "TEXT")
    private String missingInformation;

    @Column(name = "facts_to_verify", updatable = false, columnDefinition = "TEXT")
    private String factsToVerify;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "DATETIME(6)")
    private Instant createdAt;

    /** JPA가 저장한 검토 결과를 복원할 때 사용한다. */
    protected ContentReview() {
    }

    /**
     * 검증한 AI 결과로 저장할 검토를 만든다. 참조 행의 존재는 DB FK가 보장한다.
     * 작업 목적과 상태, 원문 버전의 W1 문서 소속, 상품과 스냅샷 일치는 결과 저장 서비스에서 검사한다.
     */
    public static ContentReview create(Long contentRevisionId, Long aiJobId, String summary,
                                       String missingInformation, String factsToVerify, Instant createdAt) {
        ContentReview review = new ContentReview();
        review.contentRevisionId = requirePositiveId(contentRevisionId, "contentRevisionId");
        review.aiJobId = requirePositiveId(aiJobId, "aiJobId");
        review.summary = requireReviewText(summary, "summary");
        review.missingInformation = optionalReviewText(missingInformation, "missingInformation");
        review.factsToVerify = optionalReviewText(factsToVerify, "factsToVerify");
        review.createdAt = stamp(createdAt);
        return review;
    }

    /** 필수 문구의 공백 여부를 검사하고 저장할 문자열 전체에 B14.5.1 상한을 적용한다. */
    static String requireReviewText(String value, String field) {
        if (BlankText.isBlank(value)) throw new IllegalArgumentException(field + " is required");
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw new IllegalArgumentException(field + " contains an unpaired surrogate");
        }
        if (value.getBytes(StandardCharsets.UTF_8).length > MAX_TEXT_UTF8_BYTES) {
            throw new IllegalArgumentException(field + " exceeds " + MAX_TEXT_UTF8_BYTES + " UTF-8 bytes");
        }
        if (value.length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException(field + " exceeds " + MAX_TEXT_LENGTH + " UTF-16 code units");
        }
        return value;
    }

    /** 선택 문구의 빈 값은 null로 기록하고 그 밖의 값은 공백과 줄바꿈을 보존한다. */
    private static String optionalReviewText(String value, String field) {
        return BlankText.isBlank(value) ? null : requireReviewText(value, field);
    }

    /** FK로 저장할 식별자의 기본 범위를 검사한다. */
    static Long requirePositiveId(Long id, String field) {
        Objects.requireNonNull(id, field);
        if (id < 1) throw new IllegalArgumentException(field + " must be positive");
        return id;
    }

    /** 저장 전 UTC 시각을 DATETIME(6)의 마이크로초 정밀도로 맞춘다. */
    static Instant stamp(Instant time) {
        return Objects.requireNonNull(time, "time").truncatedTo(ChronoUnit.MICROS);
    }

    /** 검토 이력과 상세에서 사용하는 검토 ID를 돌려준다. */
    public Long getContentReviewId() { return contentReviewId; }

    /** 검토 당시 원문으로 고정된 버전 ID를 돌려준다. */
    public Long getContentRevisionId() { return contentRevisionId; }

    /** 이 검토를 생성한 작업 ID를 돌려준다. */
    public Long getAiJobId() { return aiJobId; }

    /** 사용자가 검토 결과에서 먼저 읽는 요약을 돌려준다. */
    public String getSummary() { return summary; }

    /** 추가로 필요한 자료가 있으면 그 안내를 돌려준다. */
    public String getMissingInformation() { return missingInformation; }

    /** 사용자가 직접 확인할 사실이 있으면 그 안내를 돌려준다. */
    public String getFactsToVerify() { return factsToVerify; }

    /** 이력 정렬 기준인 검토 결과 저장 시각을 돌려준다. */
    public Instant getCreatedAt() { return createdAt; }
}
