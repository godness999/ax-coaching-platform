package com.axcoaching.backend.onboarding.entity;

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
import java.util.regex.Pattern;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * ERD 4.26, Flyway V7: one of the five stage summaries — the last built {@code sections}, the input
 * signature hash they were built from, and the acceptance. Rows are inserted only by server-start
 * initialization (5 rows) and never deleted.
 *
 * <p>Status and completion are derived ({@link #status}) and never stored, so a changed input does not
 * touch this row: an accepted summary whose inputs changed reads as NEEDS_RECHECK until it is rebuilt.
 * {@code sections} is the checkpoint-v1 JSON text; its shape (1~5 {@code {heading, body}}) is validated by
 * the service, MySQL only checks it is valid JSON. {@code accepted_revision_id} is a plain ID of the
 * writing domain's version row (ERD 6.2/6.4 FK); that it belongs to this stage's CHECKPOINT_* document and
 * that {@code accepted_at ⇔ accepted_revision_id} hold are service invariants kept by {@link #accept}.
 * Every change sets {@code updated_at}, so Hibernate increments {@code version} on flush.
 */
@Entity
@Table(name = "onboarding_checkpoint", uniqueConstraints = {
        @UniqueConstraint(name = "uq_onboarding_checkpoint_profile_stage", columnNames = {"creator_profile_id", "stage_key"}),
        @UniqueConstraint(name = "uq_onboarding_checkpoint_profile_order", columnNames = {"creator_profile_id", "sort_order"})
})
public class OnboardingCheckpoint {
    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "onboarding_checkpoint_id", nullable = false, updatable = false)
    private Long onboardingCheckpointId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_profile_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_onboarding_checkpoint_profile"))
    private CreatorProfile creatorProfile;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "stage_key", nullable = false, updatable = false, length = 20)
    private CheckpointStage stageKey;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "sort_order", nullable = false, updatable = false)
    private Integer sortOrder;

    /** checkpoint-v1 {@code [{heading, body}]} as JSON text; NULL until built. */
    @Column(name = "sections", columnDefinition = "JSON")
    private String sections;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "input_hash", length = 64)
    private String inputHash;

    @ColumnDefault("1")
    @Column(name = "signature_version", nullable = false)
    private Integer signatureVersion;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "built_at", columnDefinition = "DATETIME(6)")
    private Instant builtAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "accepted_at", columnDefinition = "DATETIME(6)")
    private Instant acceptedAt;

    @Column(name = "accepted_revision_id")
    private Long acceptedRevisionId;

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

    protected OnboardingCheckpoint() {
        // JPA only; the 5 rows are inserted by server-start initialization (repository native insert).
    }

    /**
     * D-CP-01 (ERD 8.8): stores a summary built from inputs whose signature hash is {@code inputHash}.
     * Built already from the same hash and signature version is a no-op (the existing summary and its
     * acceptance stay). Otherwise sections/hash/built time are replaced and the acceptance is cleared
     * (a rebuilt summary must be accepted again); earlier accepted result versions are untouched.
     *
     * @return false for a no-op (nothing written, version unchanged)
     */
    public boolean build(String sectionsJson, String inputHash, int signatureVersion, Instant builtAt) {
        Objects.requireNonNull(sectionsJson, "sectionsJson");
        if (sectionsJson.isBlank()) throw new IllegalArgumentException("sections must be JSON text");
        requireHash(inputHash);
        if (signatureVersion < 1) throw new IllegalArgumentException("signature version must be >= 1");
        if (isBuilt() && inputHash.equals(this.inputHash) && this.signatureVersion == signatureVersion) {
            return false;
        }
        Instant at = stamp(builtAt);
        this.sections = sectionsJson;
        this.inputHash = inputHash;
        this.signatureVersion = signatureVersion;
        this.builtAt = at;
        this.acceptedAt = null;
        this.acceptedRevisionId = null;
        this.updatedAt = at;
        return true;
    }

    /**
     * D-CP-02 (ERD 8.8): marks the built summary accepted and links the result version recorded for it
     * (a new one, or the previous confirmed one when the body is unchanged) in the same transaction. The
     * service has already checked request hash = stored hash = current hash and handled a repeated
     * acceptance without calling this.
     */
    public void accept(long acceptedRevisionId, Instant acceptedAt) {
        if (!isBuilt()) throw new IllegalStateException("checkpoint is not built");
        if (isAccepted()) throw new IllegalStateException("checkpoint is already accepted");
        if (acceptedRevisionId < 1) throw new IllegalArgumentException("revision ID must be positive");
        Instant at = stamp(acceptedAt);
        this.acceptedAt = at;
        this.acceptedRevisionId = acceptedRevisionId;
        this.updatedAt = at;
    }

    /** API 7.1 {@code Checkpoint.status} for the current inputs' signature hash (ERD 8.8). */
    public CheckpointStatus status(String currentInputHash) {
        requireHash(currentInputHash);
        if (!isBuilt()) return CheckpointStatus.NOT_BUILT;
        boolean current = currentInputHash.equals(inputHash);
        if (current) return isAccepted() ? CheckpointStatus.ACCEPTED : CheckpointStatus.READY;
        return isAccepted() ? CheckpointStatus.NEEDS_RECHECK : CheckpointStatus.STALE;
    }

    public boolean isBuilt() { return sections != null; }

    public boolean isAccepted() { return acceptedAt != null; }

    private static void requireHash(String hash) {
        if (hash == null || !SHA256_HEX.matcher(hash).matches()) {
            throw new IllegalArgumentException("hash must be 64 lowercase hex characters");
        }
    }

    private static Instant stamp(Instant instant) {
        return Objects.requireNonNull(instant, "time").truncatedTo(ChronoUnit.MICROS);
    }

    public Long getOnboardingCheckpointId() { return onboardingCheckpointId; }
    public CreatorProfile getCreatorProfile() { return creatorProfile; }
    public CheckpointStage getStageKey() { return stageKey; }
    public Integer getSortOrder() { return sortOrder; }
    public String getSections() { return sections; }
    public String getInputHash() { return inputHash; }
    public Integer getSignatureVersion() { return signatureVersion; }
    public Instant getBuiltAt() { return builtAt; }
    public Instant getAcceptedAt() { return acceptedAt; }
    public Long getAcceptedRevisionId() { return acceptedRevisionId; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
