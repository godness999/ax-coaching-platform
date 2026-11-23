package com.axcoaching.backend.product.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Insert-only metadata of a file displaced from a photo slot (ERD 4.28). */
@Entity
@Immutable
@Table(name = "product_image_original")
public class ProductImageOriginal {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "product_image_original_id", nullable = false, updatable = false)
    private Long productImageOriginalId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_image_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_product_image_original_image"))
    private ProductImage productImage;

    @Column(name = "storage_key", length = 512, nullable = false)
    private String storageKey;

    @Column(name = "original_filename", length = 255, nullable = false)
    private String originalFilename;

    @Column(name = "content_type", length = 100, nullable = false)
    private String contentType;

    @Column(name = "byte_size", nullable = false)
    private long byteSize;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "uploaded_at", columnDefinition = "DATETIME(6)", nullable = false)
    private Instant uploadedAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", columnDefinition = "DATETIME(6)", nullable = false)
    private Instant createdAt;

    protected ProductImageOriginal() {
        // JPA only.
    }

    /** Captures the current file before its slot is updated in the replacement transaction. */
    public ProductImageOriginal(ProductImage productImage, Instant replacedAt) {
        this.productImage = Objects.requireNonNull(productImage, "productImage");
        var file = productImage.storedFile();
        this.storageKey = file.storageKey();
        this.originalFilename = file.originalFilename();
        this.contentType = file.contentType();
        this.byteSize = file.byteSize();
        this.uploadedAt = productImage.currentFileUploadedAt();
        this.createdAt = ProductImage.storagePrecision(replacedAt);
    }
}
