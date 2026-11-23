package com.axcoaching.backend.product.entity;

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
import java.util.List;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A current photo slot. Its identity and order survive file replacement (ERD 4.4). */
@Entity
@Table(name = "product_image")
public class ProductImage {
    public enum CutCode {
        FRONT, TOP, SIDE, ANGLE_45, DETAIL
    }

    public record CompositionRequest(String title, String text, String reason) {}

    /** Metadata of a file already checked by the storage layer. */
    public record StoredFile(String storageKey, String originalFilename, String contentType, long byteSize) {}

    public record Checks(boolean shape, boolean pattern, boolean color, boolean detail, boolean lighting) {
        public boolean complete() {
            return shape && pattern && color && detail && lighting;
        }
    }

    private static final Checks UNCHECKED = new Checks(false, false, false, false, false);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "product_image_id", nullable = false, updatable = false)
    private Long productImageId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_product_image_product"))
    private Product product;

    @Column(name = "storage_key", length = 512, nullable = false)
    private String storageKey;

    @Column(name = "original_filename", length = 255, nullable = false)
    private String originalFilename;

    @Column(name = "content_type", length = 100, nullable = false)
    private String contentType;

    @Column(name = "byte_size", nullable = false)
    private long byteSize;

    @Column(name = "sort_order", nullable = false, updatable = false)
    private int sortOrder;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "cut_code", length = 20, nullable = false)
    private CutCode cutCode;

    @Column(name = "alt_text", length = 500)
    private String altText;

    @Column(name = "request_prompt", columnDefinition = "TEXT")
    private String requestPrompt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "cutout_requested_at", columnDefinition = "DATETIME(6)")
    private Instant cutoutRequestedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "composition_requests", columnDefinition = "JSON")
    private List<CompositionRequest> compositionRequests;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "selected_request_no")
    private Integer selectedRequestNo;

    @Column(name = "check_shape", nullable = false)
    private boolean checkShape;

    @Column(name = "check_pattern", nullable = false)
    private boolean checkPattern;

    @Column(name = "check_color", nullable = false)
    private boolean checkColor;

    @Column(name = "check_detail", nullable = false)
    private boolean checkDetail;

    @Column(name = "check_lighting", nullable = false)
    private boolean checkLighting;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "review_approved_at", columnDefinition = "DATETIME(6)")
    private Instant reviewApprovedAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "file_replaced_at", columnDefinition = "DATETIME(6)")
    private Instant fileReplacedAt;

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

    protected ProductImage() {
        // JPA only.
    }

    /** Creates a slot after the caller validates the file and allocates its order under the product lock. */
    public ProductImage(Product product, StoredFile file, int sortOrder, CutCode cutCode,
            String creationIdempotencyKey, String creationRequestHash, Instant createdAt) {
        this.product = Objects.requireNonNull(product, "product");
        this.storageKey = Objects.requireNonNull(file.storageKey(), "storageKey");
        this.originalFilename = Objects.requireNonNull(file.originalFilename(), "originalFilename");
        this.contentType = Objects.requireNonNull(file.contentType(), "contentType");
        this.byteSize = file.byteSize();
        this.sortOrder = sortOrder;
        this.cutCode = Objects.requireNonNull(cutCode, "cutCode");
        this.creationIdempotencyKey = Objects.requireNonNull(creationIdempotencyKey, "creationIdempotencyKey");
        this.creationRequestHash = Objects.requireNonNull(creationRequestHash, "creationRequestHash");
        this.createdAt = storagePrecision(createdAt);
        this.updatedAt = this.createdAt;
    }

    static Instant storagePrecision(Instant instant) {
        return Objects.requireNonNull(instant, "instant").truncatedTo(ChronoUnit.MICROS);
    }

    public StoredFile storedFile() {
        return new StoredFile(storageKey, originalFilename, contentType, byteSize);
    }

    public Instant currentFileUploadedAt() {
        return fileReplacedAt == null ? createdAt : fileReplacedAt;
    }

    public void replaceFile(StoredFile file, Instant now) {
        storageKey = file.storageKey();
        originalFilename = file.originalFilename();
        contentType = file.contentType();
        byteSize = file.byteSize();
        fileReplacedAt = storagePrecision(now);
        cutoutRequestedAt = null;
        compositionRequests = null;
        selectedRequestNo = null;
        setChecks(UNCHECKED);
        reviewApprovedAt = null;
        updatedAt = fileReplacedAt;
    }

    public boolean changePreparation(String prompt, Checks checks, Integer selection, Instant now) {
        boolean selectionChanged = !Objects.equals(selectedRequestNo, selection);
        Checks nextChecks = selectionChanged ? UNCHECKED : checks;
        boolean checksChanged = !checks().equals(nextChecks);
        if (!selectionChanged && !checksChanged && Objects.equals(requestPrompt, prompt)) {
            return false;
        }
        if (selectionChanged || checksChanged) {
            reviewApprovedAt = null;
        }
        requestPrompt = prompt;
        selectedRequestNo = selection;
        setChecks(nextChecks);
        updatedAt = storagePrecision(now);
        return true;
    }

    public void requestCutout(Instant now) {
        Instant stamp = storagePrecision(now);
        cutoutRequestedAt = cutoutRequestedAt == null || stamp.isAfter(cutoutRequestedAt)
                ? stamp : cutoutRequestedAt.plus(1, ChronoUnit.MICROS);
        updatedAt = cutoutRequestedAt;
    }

    public boolean changeCompositionRequests(List<CompositionRequest> requests, Instant now) {
        if (selectedRequestNo == null && requests.equals(compositionRequests)) {
            return false;
        }
        compositionRequests = List.copyOf(requests);
        selectedRequestNo = null;
        updatedAt = storagePrecision(now);
        return true;
    }

    public void approveReview(Instant now) {
        reviewApprovedAt = storagePrecision(now);
        updatedAt = reviewApprovedAt;
    }

    public Checks checks() {
        return new Checks(checkShape, checkPattern, checkColor, checkDetail, checkLighting);
    }

    private void setChecks(Checks checks) {
        checkShape = checks.shape();
        checkPattern = checks.pattern();
        checkColor = checks.color();
        checkDetail = checks.detail();
        checkLighting = checks.lighting();
    }

    public Long getProductImageId() { return productImageId; }
    public Product getProduct() { return product; }
    public int getSortOrder() { return sortOrder; }
    public CutCode getCutCode() { return cutCode; }
    public String getAltText() { return altText; }
    public String getRequestPrompt() { return requestPrompt; }
    public Instant getCutoutRequestedAt() { return cutoutRequestedAt; }
    public List<CompositionRequest> getCompositionRequests() {
        return compositionRequests == null ? null : List.copyOf(compositionRequests);
    }
    public Integer getSelectedRequestNo() { return selectedRequestNo; }
    public Instant getReviewApprovedAt() { return reviewApprovedAt; }
    public Instant getFileReplacedAt() { return fileReplacedAt; }
    public String getCreationRequestHash() { return creationRequestHash; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
