package com.axcoaching.backend.product.entity;

import com.axcoaching.backend.global.text.BlankText;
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
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Product data owned by Flyway V2 (ERD 4.3). */
@Entity
@Table(name = "product")
public class Product {

    public enum VerificationStatus {
        UNCONFIRMED,
        CONFIRMED
    }

    /** Editable fields after request validation and PATCH merging. */
    public record Content(
            String name,
            String material,
            BigDecimal price,
            String sizeDescription,
            String productionMethod,
            String description) {
        public Content {
            name = BlankText.blankToNull(name);
            material = BlankText.blankToNull(material);
            sizeDescription = BlankText.blankToNull(sizeDescription);
            productionMethod = BlankText.blankToNull(productionMethod);
            description = BlankText.blankToNull(description);
            if (price != null) {
                price = price.setScale(0);
                if (price.signum() < 0 || price.precision() > 12) {
                    throw new IllegalArgumentException("Price must be a nonnegative 12-digit integer");
                }
            }
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_profile_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_product_creator_profile"))
    private CreatorProfile creatorProfile;

    @Column(name = "name", length = 200)
    private String name;

    @Column(name = "material", length = 500)
    private String material;

    @Column(name = "size_description", length = 500)
    private String sizeDescription;

    @Column(name = "price", precision = 12, scale = 0)
    private BigDecimal price;

    @Column(name = "production_method", columnDefinition = "TEXT")
    private String productionMethod;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "features", columnDefinition = "TEXT")
    private String features;

    @Column(name = "care_instructions", columnDefinition = "TEXT")
    private String careInstructions;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "verification_status", length = 20, nullable = false)
    private VerificationStatus verificationStatus = VerificationStatus.UNCONFIRMED;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "verified_at", columnDefinition = "DATETIME(6)")
    private Instant verifiedAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "archived_at", columnDefinition = "DATETIME(6)")
    private Instant archivedAt;

    @Column(name = "creation_idempotency_key", length = 64, updatable = false)
    private String creationIdempotencyKey;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "creation_request_hash", length = 64, updatable = false)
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

    protected Product() {
        // JPA only.
    }

    /** Creates a draft with the existing singleton profile and a validated key/hash pair. */
    public Product(CreatorProfile creatorProfile, Content content, String creationIdempotencyKey,
            String creationRequestHash, Instant createdAt) {
        this.creatorProfile = Objects.requireNonNull(creatorProfile, "creatorProfile");
        this.creationIdempotencyKey = Objects.requireNonNull(creationIdempotencyKey, "creationIdempotencyKey");
        this.creationRequestHash = Objects.requireNonNull(creationRequestHash, "creationRequestHash");
        this.createdAt = storagePrecision(createdAt);
        this.updatedAt = this.createdAt;
        assignContent(Objects.requireNonNull(content, "content"));
    }

    public Content content() {
        return new Content(name, material, price, sizeDescription, productionMethod, description);
    }

    /** The caller checks the expected version and archive status before merging and applying edits. */
    public boolean changeContent(Content next, Instant changedAt) {
        if (Objects.requireNonNull(next, "next").equals(content())) {
            return false;
        }
        Instant stamp = storagePrecision(changedAt);
        assignContent(next);
        verificationStatus = VerificationStatus.UNCONFIRMED;
        verifiedAt = null;
        updatedAt = stamp;
        return true;
    }

    private void assignContent(Content content) {
        name = content.name();
        material = content.material();
        price = content.price();
        sizeDescription = content.sizeDescription();
        productionMethod = content.productionMethod();
        description = content.description();
    }

    private static Instant storagePrecision(Instant instant) {
        return Objects.requireNonNull(instant, "instant").truncatedTo(ChronoUnit.MICROS);
    }

    /** A file upload or replacement changes the product's facts even if its text is unchanged. */
    public void photoFileChanged(Instant changedAt) {
        Instant stamp = storagePrecision(changedAt);
        updatedAt = stamp.isAfter(updatedAt) ? stamp : updatedAt.plus(1, ChronoUnit.MICROS);
        verificationStatus = VerificationStatus.UNCONFIRMED;
        verifiedAt = null;
    }

    public boolean isBasicReady() {
        return !BlankText.isBlank(name) && !BlankText.isBlank(material) && price != null && price.signum() > 0;
    }

    public Long getProductId() { return productId; }
    public CreatorProfile getCreatorProfile() { return creatorProfile; }
    public String getFeatures() { return features; }
    public String getCareInstructions() { return careInstructions; }
    public VerificationStatus getVerificationStatus() { return verificationStatus; }
    public Instant getVerifiedAt() { return verifiedAt; }
    public Instant getArchivedAt() { return archivedAt; }
    public String getCreationIdempotencyKey() { return creationIdempotencyKey; }
    public String getCreationRequestHash() { return creationRequestHash; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
