package com.axcoaching.backend.writing.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * W3-1 {@code work_composition_candidate}(V13, API B15): 성공한 {@code WORK_COMPOSITION} 작업 한 건이 만든 구성 후보.
 * 모든 열은 INSERT 뒤 바뀌지 않는다. 작업 소유자·목적·묶음 3행 규칙은 결과 저장({@code WorkCompositionJobs})이 지키며,
 * 여기서는 DB 제약(NOT NULL·길이·번호 범위)만 미리 확인한다. 제작 작업·AI 작업은 ID로만 참조한다.
 */
@Entity
@Table(name = "work_composition_candidate")
public class WorkCompositionCandidate {
    public static final int TITLE_MAX = 100;
    public static final int REASON_MAX = 300;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "work_composition_candidate_id", nullable = false, updatable = false)
    private Long workCompositionCandidateId;

    @Column(name = "work_project_id", nullable = false, updatable = false)
    private Long workProjectId;

    @Column(name = "ai_job_id", nullable = false, updatable = false)
    private Long aiJobId;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "candidate_no", nullable = false, updatable = false)
    private int candidateNo;

    @Column(name = "title", nullable = false, updatable = false, length = TITLE_MAX)
    private String title;

    @Column(name = "body", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "reason", updatable = false, length = REASON_MAX)
    private String reason;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "DATETIME(6)")
    private Instant createdAt;

    protected WorkCompositionCandidate() {}

    /** 결과 저장 트랜잭션에서만 만든다. {@code reason}은 null일 수 있다. */
    public static WorkCompositionCandidate create(long workProjectId, long aiJobId, int candidateNo, String title,
                                                  String body, String reason, Instant createdAt) {
        if (workProjectId < 1 || aiJobId < 1) throw new IllegalArgumentException("IDs must be >= 1");
        if (candidateNo < 0 || candidateNo > 2) throw new IllegalArgumentException("candidate number must be 0~2");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(body, "body");
        if (title.length() > TITLE_MAX) throw new IllegalArgumentException("title too long");
        if (reason != null && reason.length() > REASON_MAX) throw new IllegalArgumentException("reason too long");
        WorkCompositionCandidate candidate = new WorkCompositionCandidate();
        candidate.workProjectId = workProjectId;
        candidate.aiJobId = aiJobId;
        candidate.candidateNo = candidateNo;
        candidate.title = title;
        candidate.body = body;
        candidate.reason = reason;
        candidate.createdAt = Objects.requireNonNull(createdAt, "createdAt").truncatedTo(ChronoUnit.MICROS);
        return candidate;
    }

    public Long getWorkCompositionCandidateId() { return workCompositionCandidateId; }
    public Long getWorkProjectId() { return workProjectId; }
    public Long getAiJobId() { return aiJobId; }
    public int getCandidateNo() { return candidateNo; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public String getReason() { return reason; }
    public Instant getCreatedAt() { return createdAt; }
}
