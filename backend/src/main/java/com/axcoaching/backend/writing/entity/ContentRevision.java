package com.axcoaching.backend.writing.entity;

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
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.regex.Pattern;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 문서의 제목과 본문을 보존하는 불변 버전이다(ERD 4.10, Flyway V7). 문답 결과 문서의 한 행은
 * 확정 결과물 한 버전이며, API {@code ResultVersion}의 {@code resultId}는 행 ID, {@code version}은
 * {@link #revisionNo}다.
 *
 * <p>제목·본문·출처를 수정하면 새 행을 추가한다(A → B → A도 세 행). 서비스가 문서 행을 잠근 뒤
 * {@code MAX(revision_no)+1}을 구하며, {@code (content_document_id, revision_no)} UNIQUE가 중복을 막는다.
 * 버전 행 자체에는 낙관적 잠금 컬럼이 없다. 문답 결과는 {@link #composed}에서 생성과 함께 확정된다.
 * 상품 소개글은 {@link #manualEdit}, {@link #aiGenerated}, {@link #reviewApplied}에서 미확정 버전으로
 * 생성된다. {@code ai_job_id}는 ai 도메인이 소유한 생성 작업의 ID이며 AI 초안 작업당 한 버전에만 기록한다.
 *
 * <p>상품 소개글 버전에서 갱신 가능한 값은 {@code confirmed_at}뿐이다. 작가가 처음 확정할 때
 * {@link ContentDocument#confirmCurrent}가 {@link #confirmOnce}로 기록하며, 이후 확정 포인터가 다른
 * 버전으로 옮겨도 각 버전은 최초 확정 시각을 보존한다.
 */
@Entity
@Table(name = "content_revision", uniqueConstraints = {
        @UniqueConstraint(name = "uq_content_revision_document_no", columnNames = {"content_document_id", "revision_no"}),
        @UniqueConstraint(name = "uq_content_revision_document_revision",
                columnNames = {"content_document_id", "content_revision_id"}),
        @UniqueConstraint(name = "uq_content_revision_ai_job", columnNames = "ai_job_id")
})
public class ContentRevision {
    /** VARCHAR(300) {@code title}. */
    public static final int TITLE_MAX_LENGTH = 300;
    /** MEDIUMTEXT capacity in bytes (2^24 − 1). */
    public static final int BODY_MAX_UTF8_BYTES = 16_777_215;
    /** VARCHAR(30) ASCII {@code composition_version}, e.g. {@code result-v1}. */
    private static final Pattern COMPOSITION_VERSION = Pattern.compile("[A-Za-z0-9._-]{1,30}");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "content_revision_id", nullable = false, updatable = false)
    private Long contentRevisionId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "content_document_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_content_revision_document"))
    private ContentDocument contentDocument;

    @Column(name = "revision_no", nullable = false, updatable = false)
    private Integer revisionNo;

    @Column(name = "title", nullable = false, updatable = false, length = TITLE_MAX_LENGTH)
    private String title;

    @Column(name = "body", nullable = false, updatable = false, columnDefinition = "MEDIUMTEXT")
    private String body;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "source_type", nullable = false, updatable = false, length = 30)
    private RevisionSourceType sourceType;

    @Column(name = "composition_version", updatable = false, length = 30)
    private String compositionVersion;

    @Column(name = "ai_job_id", updatable = false)
    private Long aiJobId;

    /** Set at insert for COMPOSED; set once later for product-description versions ({@link #confirmOnce}). */
    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "confirmed_at", columnDefinition = "DATETIME(6)")
    private Instant confirmedAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "DATETIME(6)")
    private Instant createdAt;

    protected ContentRevision() {
        // JPA only
    }

    /**
     * A new confirmed version of an onboarding result document (API 8.5, ERD 8.9): {@code COMPOSED}, the
     * server template version, {@code confirmed_at = created_at = confirmedAt}, no AI job. The caller has
     * already decided that {@code body} differs from the document's previous confirmed version (otherwise
     * that version is reused and nothing is inserted) and computed {@code revisionNo} under the document
     * lock. Leading/trailing whitespace and line breaks of title and body are kept as given.
     */
    public static ContentRevision composed(ContentDocument document, int revisionNo, String title, String body,
                                           String compositionVersion, Instant confirmedAt) {
        Objects.requireNonNull(document, "document");
        if (!document.isResultDocument()) {
            throw new IllegalArgumentException("COMPOSED versions belong to onboarding result documents only");
        }
        if (revisionNo < 1) throw new IllegalArgumentException("revision number must be >= 1");
        Objects.requireNonNull(title, "title");
        if (title.length() > TITLE_MAX_LENGTH) throw new IllegalArgumentException("title exceeds " + TITLE_MAX_LENGTH);
        Objects.requireNonNull(body, "body");
        if (body.getBytes(StandardCharsets.UTF_8).length > BODY_MAX_UTF8_BYTES) {
            throw new IllegalArgumentException("body exceeds MEDIUMTEXT");
        }
        if (compositionVersion == null || !COMPOSITION_VERSION.matcher(compositionVersion).matches()) {
            throw new IllegalArgumentException("composition version must be 1~30 ASCII code characters");
        }
        Instant at = stamp(confirmedAt);
        ContentRevision revision = new ContentRevision();
        revision.contentDocument = document;
        revision.revisionNo = revisionNo;
        revision.title = title;
        revision.body = body;
        revision.sourceType = RevisionSourceType.COMPOSED;
        revision.compositionVersion = compositionVersion;
        revision.confirmedAt = at;
        revision.createdAt = at;
        return revision;
    }

    /**
     * W1 EP-WR-08 (API B13.4): the author's own text as a new version of a work draft's product description:
     * {@code MANUAL_EDIT}, no AI job, no composition version, not confirmed ({@code confirmed_at} NULL until
     * {@link ContentDocument#confirmCurrent}). Allowed on an EMPTY document (the first version). Title and body
     * are stored exactly as given; the contract's trimmed-length and blank rules are request validation (DTO),
     * this checks only non-null and the column capacities, like {@link #composed}. {@code revisionNo} is
     * {@code MAX(revision_no)+1}, computed by the service under the document row lock; the
     * {@code (content_document_id, revision_no)} UNIQUE is the last defence.
     *
     * @throws IllegalArgumentException when the document is not a work draft's product description, or for a
     *                                  revision number below 1 or text over the column capacity
     */
    public static ContentRevision manualEdit(ContentDocument document, int revisionNo, String title, String body,
                                             Instant createdAt) {
        return productText(document, RevisionSourceType.MANUAL_EDIT, revisionNo, title, body, null, createdAt);
    }

    /**
     * W1-3 (API B13.6): the validated result of one {@code PRODUCT_DESCRIPTION} AI job as a new version of a
     * work draft's product description: {@code AI_GENERATED} with that job's ID, no composition version, not
     * confirmed ({@code confirmed_at} NULL until {@link ContentDocument#confirmCurrent}). Whether it becomes the
     * current text or stays in the history only is decided afterwards by the result-apply transaction
     * ({@link ContentDocument#moveCurrent}); this factory moves no pointer.
     *
     * <p>Entity-level guards only, like {@link #manualEdit}: a work draft product description, a revision number
     * of at least 1, non-null title/body within the column capacities (stored exactly as given: no trim, line
     * breaks kept; the 1~100 / 1~3,000 result rules are the AI output validation) and a positive job ID. That the
     * job exists is the {@code fk_content_revision_ai_job} FK, that it has at most one version is the
     * {@code uq_content_revision_ai_job} UNIQUE; that it is RUNNING, has the {@code PRODUCT_DESCRIPTION} purpose
     * and targets this document are checked by the caller under the {@code ai_job} → {@code content_document}
     * locks. {@code revisionNo} is {@code MAX(revision_no)+1} computed by the caller under the document row lock.
     *
     * @throws IllegalArgumentException when the document is not a work draft's product description, or for a
     *                                  revision number below 1, text over the column capacity or a job ID
     *                                  below 1
     * @throws NullPointerException     for a null document, title, body, job ID (an unsaved job) or time
     */
    public static ContentRevision aiGenerated(ContentDocument document, int revisionNo, String title, String body,
                                              Long aiJobId, Instant createdAt) {
        Objects.requireNonNull(aiJobId, "aiJobId");
        if (aiJobId < 1) throw new IllegalArgumentException("AI job ID must be >= 1");
        return productText(document, RevisionSourceType.AI_GENERATED, revisionNo, title, body, aiJobId, createdAt);
    }

    /**
     * 사용자가 선택한 검토 제안을 본문에 반영한 새 미확정 버전을 만든다(API B14.3, ERD 4.10·4.14).
     * {@code ai_job_id}는 AI 초안 생성에 쓰이므로 이 버전에는 null을 저장한다. 검토 작업은
     * {@code content_review_suggestion.applied_revision_id}에서 {@code content_review}를 거쳐
     * {@code ai_job}으로 추적한다. 조합 템플릿과 최초 확정 시각도 생성 시에는 비워 둔다.
     *
     * <p>상품 소개글 버전의 컬럼 제약과 시각 정밀도를 일관되게 적용하기 위해 {@link #productText}를
     * 사용한다. 서비스가 원문과 제안의 자격을 검증하고, 문서 잠금 아래 번호를 정해 원래 제목과
     * 치환한 본문을 전달한다. 이 팩터리는 전달된 텍스트를 그대로 기록하고 두 포인터와 이전 버전을
     * 건드리지 않는다.
     */
    public static ContentRevision reviewApplied(ContentDocument document, int revisionNo, String title, String body,
                                                Instant createdAt) {
        return productText(document, RevisionSourceType.REVIEW_APPLIED, revisionNo, title, body, null, createdAt);
    }

    /** 상품 소개글 버전의 문서 유형, 버전 번호, 컬럼 용량을 검사하고 생성 시각을 마이크로초로 맞춘다. */
    private static ContentRevision productText(ContentDocument document, RevisionSourceType type, int revisionNo,
                                               String title, String body, Long aiJobId, Instant createdAt) {
        Objects.requireNonNull(document, "document");
        if (!document.isWorkProductDescription() || document.isResultDocument()) {
            throw new IllegalArgumentException(type + " versions belong to work draft product descriptions only");
        }
        if (revisionNo < 1) throw new IllegalArgumentException("revision number must be >= 1");
        Objects.requireNonNull(title, "title");
        if (title.length() > TITLE_MAX_LENGTH) throw new IllegalArgumentException("title exceeds " + TITLE_MAX_LENGTH);
        Objects.requireNonNull(body, "body");
        if (body.getBytes(StandardCharsets.UTF_8).length > BODY_MAX_UTF8_BYTES) {
            throw new IllegalArgumentException("body exceeds MEDIUMTEXT");
        }
        ContentRevision revision = new ContentRevision();
        revision.contentDocument = document;
        revision.revisionNo = revisionNo;
        revision.title = title;
        revision.body = body;
        revision.sourceType = type;
        revision.aiJobId = aiJobId;
        revision.createdAt = stamp(createdAt);
        return revision;
    }

    /**
     * Records the author's first confirmation of this product-description version (API B13.4 EP-WR-10: set
     * {@code confirmed_at} to now only if it is null, otherwise keep it). Returns whether it was set now. Only
     * {@link ContentDocument#confirmCurrent} calls it, after checking that this is the document's current
     * version; there is no other way to change {@code confirmed_at}.
     */
    boolean confirmOnce(Instant confirmedNow) {
        if (sourceType == RevisionSourceType.COMPOSED) {
            throw new IllegalStateException("COMPOSED versions are confirmed when they are recorded");
        }
        if (confirmedAt != null) {
            return false;
        }
        confirmedAt = stamp(confirmedNow);
        return true;
    }

    /**
     * The "same result again" test (API 8.5, ERD 4.10): bodies are compared exactly, the title is ignored
     * (a workshop-name change alone adds no version).
     */
    public boolean hasBody(String candidateBody) {
        return body.equals(candidateBody);
    }

    private static Instant stamp(Instant instant) {
        return Objects.requireNonNull(instant, "time").truncatedTo(ChronoUnit.MICROS);
    }

    public Long getContentRevisionId() { return contentRevisionId; }
    public ContentDocument getContentDocument() { return contentDocument; }
    public Integer getRevisionNo() { return revisionNo; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public RevisionSourceType getSourceType() { return sourceType; }
    public String getCompositionVersion() { return compositionVersion; }
    public Long getAiJobId() { return aiJobId; }
    public Instant getConfirmedAt() { return confirmedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
