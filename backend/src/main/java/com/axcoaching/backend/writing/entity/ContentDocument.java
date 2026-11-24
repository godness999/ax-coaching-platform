package com.axcoaching.backend.writing.entity;

import com.axcoaching.backend.product.entity.Product;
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
 * ERD 4.9, Flyway V7: a text document and its current/confirmed version pointers. This unit uses only
 * <b>onboarding result documents</b> ({@code result_source} not null, no product, no funding plan), one per
 * {@code (creator_profile_id, result_source)}; product texts (later) keep {@code result_source} NULL.
 *
 * <p>Pointers are plain revision IDs (ERD 6.2 allows ID mapping so {@code content_document_id} is not
 * written twice); the physical composite FKs {@code (content_document_id, current_revision_id)} /
 * {@code (content_document_id, confirmed_revision_id)} guarantee they point to this document's own
 * versions. {@code funding_plan_id} is a plain column whose FK arrives with the funding unit.
 *
 * <p>A result document is created on its source's first record in one transaction: INSERT with NULL
 * pointers → INSERT the first {@link ContentRevision} → {@link #recordComposed} moves both pointers. Every
 * later record moves both pointers together, so for a result document the confirmed pointer is always that
 * source's previous confirmed version (the comparison base for "same body again"). {@code version} is the
 * optimistic lock of the row; moving the pointers increments it (the first record ends at version 1).
 * Result documents are never archived.
 */
@Entity
@Table(name = "content_document", uniqueConstraints = {
        @UniqueConstraint(name = "uq_content_document_profile_source", columnNames = {"creator_profile_id", "result_source"})
})
public class ContentDocument {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "content_document_id", nullable = false, updatable = false)
    private Long contentDocumentId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_profile_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_content_document_profile"))
    private CreatorProfile creatorProfile;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", updatable = false, foreignKey = @ForeignKey(name = "fk_content_document_product"))
    private Product product;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "document_type", nullable = false, updatable = false, length = 30)
    private DocumentType documentType;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "result_source", updatable = false, length = 40)
    private ResultSource resultSource;

    @Column(name = "funding_plan_id", updatable = false)
    private Long fundingPlanId;

    @Column(name = "current_revision_id")
    private Long currentRevisionId;

    @Column(name = "confirmed_revision_id")
    private Long confirmedRevisionId;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "archived_at", columnDefinition = "DATETIME(6)")
    private Instant archivedAt;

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

    protected ContentDocument() {
        // JPA only
    }

    /**
     * The not-yet-recorded onboarding result document of {@code source} (pointers NULL). The caller inserts
     * it only inside the transaction that also inserts its first version and calls {@link #recordComposed},
     * so a committed result document is never empty. The list category follows the source.
     */
    public static ContentDocument forResult(CreatorProfile profile, ResultSource source, Instant createdAt) {
        ContentDocument document = new ContentDocument();
        document.creatorProfile = Objects.requireNonNull(profile, "profile");
        document.resultSource = Objects.requireNonNull(source, "source");
        document.documentType = source.getDocumentType();
        Instant at = stamp(createdAt);
        document.createdAt = at;
        document.updatedAt = at;
        return document;
    }

    /**
     * Records a new confirmed version (ERD 8.9): moves the current and confirmed pointers together to
     * {@code revision}, which must be a persisted (ID assigned) COMPOSED version of this document. Earlier
     * versions are not touched. Reusing an existing version for an equal body is the caller's decision and
     * does not call this method.
     */
    public void recordComposed(ContentRevision revision, Instant recordedAt) {
        if (!isResultDocument()) throw new IllegalStateException("not an onboarding result document");
        Objects.requireNonNull(revision, "revision");
        if (!belongsHere(revision)) throw new IllegalArgumentException("revision belongs to another document");
        if (revision.getSourceType() != RevisionSourceType.COMPOSED || revision.getConfirmedAt() == null) {
            throw new IllegalArgumentException("only confirmed COMPOSED versions are recorded");
        }
        Long revisionId = revision.getContentRevisionId();
        if (revisionId == null) throw new IllegalStateException("revision must be inserted (flushed) first");
        if (revisionId.equals(confirmedRevisionId)) {
            throw new IllegalStateException("revision " + revisionId + " is already the confirmed version");
        }
        currentRevisionId = revisionId;
        confirmedRevisionId = revisionId;
        updatedAt = stamp(recordedAt);
    }

    /** An onboarding result document ({@code result_source} not null, API 8.5). */
    public boolean isResultDocument() {
        return resultSource != null;
    }

    /** Same instance, or (for a loaded LAZY proxy) the same assigned document ID. */
    private boolean belongsHere(ContentRevision revision) {
        ContentDocument owner = revision.getContentDocument();
        if (owner == this) return true;
        return owner != null && contentDocumentId != null && contentDocumentId.equals(owner.getContentDocumentId());
    }

    private static Instant stamp(Instant instant) {
        return Objects.requireNonNull(instant, "time").truncatedTo(ChronoUnit.MICROS);
    }

    public Long getContentDocumentId() { return contentDocumentId; }
    public CreatorProfile getCreatorProfile() { return creatorProfile; }
    public Product getProduct() { return product; }
    public DocumentType getDocumentType() { return documentType; }
    public ResultSource getResultSource() { return resultSource; }
    public Long getFundingPlanId() { return fundingPlanId; }
    public Long getCurrentRevisionId() { return currentRevisionId; }
    public Long getConfirmedRevisionId() { return confirmedRevisionId; }
    public Instant getArchivedAt() { return archivedAt; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
