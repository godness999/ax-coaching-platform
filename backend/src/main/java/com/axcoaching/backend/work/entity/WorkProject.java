package com.axcoaching.backend.work.entity;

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
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Work draft owned by Flyway V6 (ERD 4.27): the artist's preparation input, not AI text and not a
 * confirmed result. The product is referenced by ID only (no snapshot). Text normalization (blank → null),
 * length limits, the API step range 0~3, product existence/archive checks and the step-advance validation
 * (API 8.8) are DTO/service rules; the entity stores what it is given and guards only the row invariants.
 */
@Entity
@Table(name = "work_project")
public class WorkProject {

    /** DB CHECK upper bound: the original focus flow has 8 steps (0~7). */
    public static final int MAX_STORED_STEP = 7;

    public enum WorkType {
        DETAIL_PAGE,
        SNS_IMAGE,
        WEB_LAYOUT,
        PRINT
    }

    public enum Status {
        DRAFT
    }

    /** Editable values compared for the D-WK-04 no-op check; the product is compared by ID. */
    public record Draft(String title, Long productId, String context, String concept, int step) {}

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "work_project_id", nullable = false, updatable = false)
    private Long workProjectId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_profile_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_work_project_creator_profile"))
    private CreatorProfile creatorProfile;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "work_type", length = 20, nullable = false, updatable = false)
    private WorkType workType;

    @Column(name = "title", length = 200)
    private String title;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", foreignKey = @ForeignKey(name = "fk_work_project_product"))
    private Product product;

    @Column(name = "context", columnDefinition = "TEXT")
    private String context;

    @Column(name = "concept", columnDefinition = "TEXT")
    private String concept;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", length = 20, nullable = false)
    private Status status = Status.DRAFT;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "step", nullable = false)
    private int step;

    @Column(name = "creation_idempotency_key", length = 64, nullable = false, updatable = false)
    private String creationIdempotencyKey;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "creation_request_hash", length = 64, nullable = false, updatable = false)
    private String creationRequestHash;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", columnDefinition = "DATETIME(6)", nullable = false, updatable = false)
    private Instant createdAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "updated_at", columnDefinition = "DATETIME(6)", nullable = false)
    private Instant updatedAt;

    protected WorkProject() {
        // JPA only.
    }

    /**
     * D-WK-02 initial save: DRAFT at step 0 with empty context/concept. The caller has already checked
     * the creation key, its request hash and that the product (if any) exists and is not archived.
     */
    public WorkProject(CreatorProfile creatorProfile, WorkType workType, Product product, String title,
            String creationIdempotencyKey, String creationRequestHash, Instant createdAt) {
        this.creatorProfile = Objects.requireNonNull(creatorProfile, "creatorProfile");
        this.workType = Objects.requireNonNull(workType, "workType");
        this.product = product;
        this.title = title;
        this.creationIdempotencyKey = Objects.requireNonNull(creationIdempotencyKey, "creationIdempotencyKey");
        this.creationRequestHash = Objects.requireNonNull(creationRequestHash, "creationRequestHash");
        this.createdAt = storagePrecision(createdAt);
        this.updatedAt = this.createdAt;
    }

    public Draft draft() {
        return new Draft(title, getProductId(), context, concept, step);
    }

    /** True when saving {@code requestedStep} moves forward, so the earlier steps must be validated (API 8.8). */
    public boolean isAdvanceTo(int requestedStep) {
        return requestedStep > step;
    }

    /**
     * Applies merged D-WK-04 values. The caller has locked this row, checked the expected version and
     * validated the product reference and any step advance. Returns false (no version bump) when nothing
     * changes.
     */
    public boolean changeDraft(String nextTitle, Product nextProduct, String nextContext, String nextConcept,
            int nextStep, Instant changedAt) {
        if (nextStep < 0 || nextStep > MAX_STORED_STEP) {
            throw new IllegalArgumentException("step must be between 0 and " + MAX_STORED_STEP);
        }
        Long nextProductId = nextProduct == null ? null : Objects.requireNonNull(nextProduct.getProductId(),
                "nextProduct must be persisted");
        if (new Draft(nextTitle, nextProductId, nextContext, nextConcept, nextStep).equals(draft())) {
            return false;
        }
        Instant stamp = storagePrecision(changedAt);
        title = nextTitle;
        if (!Objects.equals(nextProductId, getProductId())) {
            product = nextProduct;
        }
        context = nextContext;
        concept = nextConcept;
        step = nextStep;
        updatedAt = stamp;
        return true;
    }

    private static Instant storagePrecision(Instant instant) {
        return Objects.requireNonNull(instant, "instant").truncatedTo(ChronoUnit.MICROS);
    }

    /** Product ID without loading the product (identifier getter on the lazy proxy). */
    public Long getProductId() {
        return product == null ? null : product.getProductId();
    }

    public Long getWorkProjectId() { return workProjectId; }
    public CreatorProfile getCreatorProfile() { return creatorProfile; }
    public WorkType getWorkType() { return workType; }
    public String getTitle() { return title; }
    /** Lazy product reference, for the derived {@code productAvailable} and step-0 checks. */
    public Product getProduct() { return product; }
    public String getContext() { return context; }
    public String getConcept() { return concept; }
    public Status getStatus() { return status; }
    public int getStep() { return step; }
    public String getCreationIdempotencyKey() { return creationIdempotencyKey; }
    public String getCreationRequestHash() { return creationRequestHash; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
