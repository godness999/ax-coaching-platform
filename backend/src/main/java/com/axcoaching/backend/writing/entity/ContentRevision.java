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
 * ERD 4.10, Flyway V7: one immutable body version of a {@link ContentDocument}. For an onboarding result
 * document one row is one confirmed result version (API {@code ResultVersion}, {@code resultId} = this ID,
 * {@code version} = {@link #revisionNo}).
 *
 * <p>Every column is insert-only: title, body and source are never UPDATEd and a change is a new row, so
 * earlier confirmed versions stay as they were (A → B → A is three rows). There is no version column.
 * {@code revision_no} is {@code MAX(revision_no)+1} computed by the service under the document row lock;
 * {@code (content_document_id, revision_no)} UNIQUE is the last line of defence. {@code ai_job_id} is a
 * plain ID (the ai domain owns the job). Only {@link #composed} exists in this unit; product texts
 * (AI_GENERATED/MANUAL_EDIT/REVIEW_APPLIED, confirmed later) are a later unit and will need
 * {@code confirmed_at} to become updatable once.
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

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "confirmed_at", updatable = false, columnDefinition = "DATETIME(6)")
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
