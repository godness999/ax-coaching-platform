package com.axcoaching.backend.writing.entity;

import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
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
 * ERD 4.9, Flyway V7 + V8: a text document and its current/confirmed version pointers. Two kinds exist,
 * each with its own factory and never converted into the other:
 * <ul>
 *   <li><b>onboarding result documents</b> ({@link #forResult}): {@code result_source} not null, no product,
 *   no funding plan, no work draft, one per {@code (creator_profile_id, result_source)};</li>
 *   <li><b>work draft product descriptions</b> (W1, API B13.3, {@link #forProductDescription}):
 *   {@code PRODUCT_DESCRIPTION}, {@code result_source} NULL, the work draft's product, one per work draft
 *   ({@code work_project_id} UNIQUE, V8). Created empty; the author's versions are added with
 *   {@link ContentRevision#manualEdit} + {@link #moveCurrent}, and the current text is confirmed with
 *   {@link #confirmCurrent} (W1-2). Here the two pointers move independently.</li>
 * </ul>
 * The rules that involve FK columns (type ⇔ product / work draft / source) are service invariants, not DB
 * CHECKs (ERD 2.2, 4.9); the factories are the entity-level guard.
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
        @UniqueConstraint(name = "uq_content_document_profile_source", columnNames = {"creator_profile_id", "result_source"}),
        @UniqueConstraint(name = "uq_content_document_work_project", columnNames = "work_project_id")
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

    /** V8: the work draft a product description belongs to; NULL for result documents. Never changed. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "work_project_id", updatable = false,
            foreignKey = @ForeignKey(name = "fk_content_document_work_project"))
    private WorkProject workProject;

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
     * W1 (API B13.3, EP-WR-12): the empty product description of a work draft. {@code PRODUCT_DESCRIPTION}
     * with no result source, no funding plan and no pointers (EMPTY); the owning profile is the work
     * draft's, the product is fixed to the work draft's product and neither link changes later.
     *
     * <p>Entity-level guards only: both rows must already exist (IDs assigned), {@code product} must be the
     * product the work draft points to, and both must belong to the same creator profile. Whether the
     * product is ready (not archived, material, positive price), the work draft's type and step, and the
     * "one document per work draft" lookup are service rules (EP-WR-12); the UNIQUE index is the last
     * defence against a second document.
     *
     * @throws IllegalStateException    when the work draft or product has no ID yet
     * @throws IllegalArgumentException when the product is not the work draft's product or the profiles differ
     */
    public static ContentDocument forProductDescription(WorkProject workProject, Product product, Instant createdAt) {
        Objects.requireNonNull(workProject, "workProject");
        Objects.requireNonNull(product, "product");
        if (workProject.getWorkProjectId() == null) throw new IllegalStateException("work draft must be persisted first");
        Long productId = product.getProductId();
        if (productId == null) throw new IllegalStateException("product must be persisted first");
        if (!productId.equals(workProject.getProductId())) {
            throw new IllegalArgumentException("product " + productId + " is not the work draft's product");
        }
        CreatorProfile profile = Objects.requireNonNull(workProject.getCreatorProfile(), "work draft profile");
        CreatorProfile productProfile = product.getCreatorProfile();
        Long profileId = profile.getCreatorProfileId();
        if (profileId == null || productProfile == null || !profileId.equals(productProfile.getCreatorProfileId())) {
            throw new IllegalArgumentException("work draft and product belong to different creator profiles");
        }
        ContentDocument document = new ContentDocument();
        document.creatorProfile = profile;
        document.product = product;
        document.workProject = workProject;
        document.documentType = DocumentType.PRODUCT_DESCRIPTION;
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

    /**
     * W1 EP-WR-08 (and EP-WR-09 in W1-3): makes {@code revision}, a persisted version of this work draft's
     * product description, the current text. The confirmed pointer is not touched, so a confirmed version stays
     * confirmed while the author edits (state DRAFT_WITH_CONFIRMED_VERSION). Returns false and changes nothing
     * when it already is the current version (the caller's no-op); otherwise the pointer and {@code updatedAt}
     * change and the next flush increments {@code version} (the row's optimistic lock). Version checks, the
     * "same product" rule and the row lock are the caller's (API B13.4).
     *
     * @throws IllegalStateException    on an onboarding result document (those move both pointers through
     *                                  {@link #recordComposed}) or for a version without an ID
     * @throws IllegalArgumentException for a version of another document or a source type W1 does not use as
     *                                  text ({@code COMPOSED}, {@code REVIEW_APPLIED})
     */
    public boolean moveCurrent(ContentRevision revision, Instant movedAt) {
        Long revisionId = requireOwnProductTextVersion(revision);
        if (revisionId.equals(currentRevisionId)) {
            return false;
        }
        currentRevisionId = revisionId;
        updatedAt = stamp(movedAt);
        return true;
    }

    /**
     * W1 EP-WR-10: confirms the current text. {@code revision} must be the version the current pointer names.
     * Its {@code confirmed_at} is set only if it has none yet (an earlier confirmation of the same version is
     * kept) and the confirmed pointer moves to it; earlier confirmed versions keep their {@code confirmed_at}.
     * Returns false and changes nothing when this version already is the confirmed one and has its
     * confirmation time (the repeated confirmation); otherwise the next flush increments {@code version}.
     * {@code expectedVersion}, error codes and the "repeat first" decision order are the caller's (API B13.4).
     *
     * @throws IllegalStateException    on an onboarding result document, an EMPTY document (no current
     *                                  version), or a version without an ID
     * @throws IllegalArgumentException for a version of another document, a version that is not the current
     *                                  one, or a source type W1 does not confirm
     */
    public boolean confirmCurrent(ContentRevision revision, Instant confirmedNow) {
        requireProductDescription();
        if (currentRevisionId == null) throw new IllegalStateException("document has no current version");
        Long revisionId = requireOwnProductTextVersion(revision);
        if (!revisionId.equals(currentRevisionId)) {
            throw new IllegalArgumentException("revision " + revisionId + " is not the current version " + currentRevisionId);
        }
        boolean stamped = revision.confirmOnce(confirmedNow);
        if (!stamped && revisionId.equals(confirmedRevisionId)) {
            return false;
        }
        confirmedRevisionId = revisionId;
        updatedAt = stamp(confirmedNow);
        return true;
    }

    private void requireProductDescription() {
        if (!isWorkProductDescription() || isResultDocument()) {
            throw new IllegalStateException("not a work draft product description");
        }
    }

    private Long requireOwnProductTextVersion(ContentRevision revision) {
        requireProductDescription();
        Objects.requireNonNull(revision, "revision");
        if (!belongsHere(revision)) throw new IllegalArgumentException("revision belongs to another document");
        RevisionSourceType type = revision.getSourceType();
        if (type != RevisionSourceType.MANUAL_EDIT && type != RevisionSourceType.AI_GENERATED) {
            throw new IllegalArgumentException(type + " versions are not product description text");
        }
        Long revisionId = revision.getContentRevisionId();
        if (revisionId == null) throw new IllegalStateException("revision must be inserted (flushed) first");
        return revisionId;
    }

    /** An onboarding result document ({@code result_source} not null, API 8.5). */
    public boolean isResultDocument() {
        return resultSource != null;
    }

    /** A work draft's product description (W1, API B13.3): linked to a work draft, never a result document. */
    public boolean isWorkProductDescription() {
        return workProject != null;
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
    /** Lazy work draft reference (null for result documents). */
    public WorkProject getWorkProject() { return workProject; }
    /** Work draft ID without loading the work draft (identifier getter on the lazy proxy). */
    public Long getWorkProjectId() { return workProject == null ? null : workProject.getWorkProjectId(); }
    /** Product ID without loading the product (identifier getter on the lazy proxy). */
    public Long getProductId() { return product == null ? null : product.getProductId(); }
    public Long getCurrentRevisionId() { return currentRevisionId; }
    public Long getConfirmedRevisionId() { return confirmedRevisionId; }
    public Instant getArchivedAt() { return archivedAt; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
