package com.axcoaching.backend.ai.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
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
 * ERD 4.6, Flyway V4: request input, state and failure/cancellation record of one AI job. Result rows
 * are owned by the purpose's table (onboarding candidates: {@code choice_candidate.ai_job_id}).
 *
 * <p>{@code product_id} is mapped as a plain ID (the physical FK to {@code product} is in the migration):
 * the product entity belongs to another domain and is not needed to run a job.
 *
 * <p>The state machine below mirrors the DB CHECKs (finished_at only for terminal states, CANCELLED
 * requires cancel_requested_at) and API 4.2/4.3. It does not decide <em>whether</em> a result may be
 * applied (pending pointer, item version, input hash): that cross-table check and the matching
 * {@code choice_item} change belong to the service, in the same transaction, with the lock order
 * ai_job → onboarding root → choice_item (API 8.9). Hibernate owns the version increment; timestamps
 * are set explicitly (no lifecycle callbacks). Request snapshot, key and hash never change.
 */
@Entity
@Table(name = "ai_job", uniqueConstraints =
        @UniqueConstraint(name = "uq_ai_job_idempotency_key", columnNames = {"creator_profile_id", "idempotency_key"}))
public class AiJob {
    public static final int MAX_ERROR_MESSAGE_LENGTH = 500;
    /** API 4.1: the in-server template provider (no external call, no billing); explicitly configured. */
    public static final String MOCK_PROVIDER = "mock";
    /** BAZE Gateway Chat Completions (external call, billed); {@code model_name} is the gateway model ID. */
    public static final String BAZE_PROVIDER = "baze";
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_-]{16,64}");
    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ai_job_id", nullable = false, updatable = false)
    private Long aiJobId;

    @Column(name = "creator_profile_id", nullable = false, updatable = false)
    private Long creatorProfileId;

    @Column(name = "product_id", updatable = false)
    private Long productId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "purpose", nullable = false, updatable = false, length = 40)
    private AiJobPurpose purpose;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "request_hash", nullable = false, updatable = false, length = 64)
    private String requestHash;

    /** Canonical JSON text; MySQL validates JSON and may normalize spacing/key order on storage. */
    @Column(name = "input_snapshot", nullable = false, updatable = false, columnDefinition = "JSON")
    private String inputSnapshot;

    @ColumnDefault("1")
    @Column(name = "snapshot_schema_version", nullable = false, updatable = false)
    private Integer snapshotSchemaVersion;

    @Column(name = "prompt_version", nullable = false, updatable = false, length = 50)
    private String promptVersion;

    @Column(name = "provider", nullable = false, updatable = false, length = 50)
    private String provider;

    @Column(name = "model_name", nullable = false, updatable = false, length = 100)
    private String modelName;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @ColumnDefault("'PENDING'")
    @Column(name = "status", nullable = false, length = 20)
    private AiJobStatus status;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "error_code", length = 100)
    private AiJobErrorCode errorCode;

    @Column(name = "error_message", length = MAX_ERROR_MESSAGE_LENGTH)
    private String errorMessage;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "cancel_requested_at", columnDefinition = "DATETIME(6)")
    private Instant cancelRequestedAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "started_at", columnDefinition = "DATETIME(6)")
    private Instant startedAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "finished_at", columnDefinition = "DATETIME(6)")
    private Instant finishedAt;

    @Column(name = "input_tokens")
    private Long inputTokens;

    @Column(name = "output_tokens")
    private Long outputTokens;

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

    /** Result of {@link #requestCancellation}; the service maps every outcome to 200 (API 6.10). */
    public enum CancelOutcome {
        /** Already SUCCEEDED/FAILED/CANCELLED: nothing changed (no-op). */
        ALREADY_FINISHED,
        /** Was PENDING: now CANCELLED without any provider call. */
        CANCELLED,
        /** Was RUNNING: cancel_requested_at recorded; the job ends CANCELLED when execution returns. */
        CANCEL_REQUESTED,
        /** Was RUNNING with a cancellation already requested: nothing changed. */
        ALREADY_REQUESTED
    }

    protected AiJob() {
        // JPA only; new jobs are created through accept().
    }

    /**
     * D-CH-02 acceptance (API 4.2): a PENDING job with its fixed request snapshot. Format checks here
     * are a defensive mirror of the DB and API 3.6; the service still validates the request (400/422)
     * and the snapshot size (422 INPUT_TOO_LARGE) before calling this.
     */
    public static AiJob accept(long creatorProfileId, AiJobPurpose purpose, Long productId, String idempotencyKey,
                               String requestHash, String inputSnapshot, int snapshotSchemaVersion, String promptVersion,
                               String provider, String modelName, Instant acceptedAt) {
        if (creatorProfileId <= 0) {
            throw new IllegalArgumentException("creator profile ID must be positive");
        }
        Objects.requireNonNull(purpose, "purpose");
        if (!purpose.acceptsProduct(productId)) {
            throw new IllegalArgumentException("product_id does not match purpose " + purpose);
        }
        if (idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw new IllegalArgumentException("idempotency key must be 16~64 of [A-Za-z0-9_-]");
        }
        if (requestHash == null || !SHA256_HEX.matcher(requestHash).matches()) {
            throw new IllegalArgumentException("request hash must be 64 lowercase hex characters");
        }
        if (snapshotSchemaVersion < 1) {
            throw new IllegalArgumentException("snapshot schema version must be >= 1");
        }
        AiJob job = new AiJob();
        job.creatorProfileId = creatorProfileId;
        job.purpose = purpose;
        job.productId = productId;
        job.idempotencyKey = idempotencyKey;
        job.requestHash = requestHash;
        job.inputSnapshot = requireText(inputSnapshot, "inputSnapshot", Integer.MAX_VALUE);
        job.snapshotSchemaVersion = snapshotSchemaVersion;
        job.promptVersion = requireText(promptVersion, "promptVersion", 50);
        job.provider = requireText(provider, "provider", 50);
        job.modelName = requireText(modelName, "modelName", 100);
        job.status = AiJobStatus.PENDING;
        Instant stamp = stamp(acceptedAt);
        job.createdAt = stamp;
        job.updatedAt = stamp;
        return job;
    }

    /** Executor claim (ERD 8.7 step 2): PENDING → RUNNING in a short transaction before the provider call. */
    public void start(Instant startedAt) {
        requireStatus(AiJobStatus.PENDING, "start");
        Instant stamp = stamp(startedAt);
        status = AiJobStatus.RUNNING;
        this.startedAt = stamp;
        updatedAt = stamp;
    }

    /**
     * D-AI-02 (API 4.3): stop applying the result. PENDING ends CANCELLED at once (no provider call);
     * RUNNING only records the request and ends CANCELLED when execution returns. The provider call
     * already in flight is not interrupted. The caller clears the item's pending pointer when it points
     * to this job, in the same transaction.
     */
    public CancelOutcome requestCancellation(Instant requestedAt) {
        if (status.terminal()) return CancelOutcome.ALREADY_FINISHED;
        if (status == AiJobStatus.RUNNING && cancelRequestedAt != null) return CancelOutcome.ALREADY_REQUESTED;
        Instant stamp = stamp(requestedAt);
        cancelRequestedAt = stamp;
        updatedAt = stamp;
        if (status == AiJobStatus.PENDING) {
            status = AiJobStatus.CANCELLED;
            finishedAt = stamp;
            return CancelOutcome.CANCELLED;
        }
        return CancelOutcome.CANCEL_REQUESTED;
    }

    /**
     * Result applied (ERD 8.7 step 3): RUNNING without a cancellation request → SUCCEEDED. Must be called
     * in the transaction that also stores the candidates; a cancelled job must use
     * {@link #finishWithoutResult} instead.
     */
    public void succeed(Instant succeededAt, Long inputTokens, Long outputTokens) {
        requireStatus(AiJobStatus.RUNNING, "succeed");
        if (cancelRequestedAt != null) {
            throw new IllegalStateException("cancellation was requested; the result must not be applied");
        }
        Instant stamp = stamp(succeededAt);
        this.inputTokens = requireNonNegative(inputTokens, "inputTokens");
        this.outputTokens = requireNonNegative(outputTokens, "outputTokens");
        status = AiJobStatus.SUCCEEDED;
        finishedAt = stamp;
        updatedAt = stamp;
    }

    /**
     * Every non-success end (API 4.2): provider error, INVALID_AI_OUTPUT, SOURCE_CHANGED, recovery
     * (WORKER_INTERRUPTED, QUEUE_EXPIRED), RESULT_SAVE_FAILED. A job whose cancellation was requested
     * ends CANCELLED with no error code (API 4.4); otherwise FAILED with the given code. Nothing is
     * stored as a result. The caller clears the item's pending pointer in the same transaction.
     *
     * @return the terminal status that was recorded
     */
    public AiJobStatus finishWithoutResult(AiJobErrorCode code, String message, Instant finishedAt) {
        if (status.terminal()) {
            throw new IllegalStateException("job already finished: " + status);
        }
        Objects.requireNonNull(code, "code");
        if (message != null && message.length() > MAX_ERROR_MESSAGE_LENGTH) {
            throw new IllegalArgumentException("error message exceeds " + MAX_ERROR_MESSAGE_LENGTH);
        }
        Instant stamp = stamp(finishedAt);
        if (cancelRequestedAt != null) {
            status = AiJobStatus.CANCELLED;
            errorCode = null;
            errorMessage = null;
        } else {
            status = AiJobStatus.FAILED;
            errorCode = code;
            errorMessage = message;
        }
        this.finishedAt = stamp;
        updatedAt = stamp;
        return status;
    }

    public boolean isTerminal() { return status.terminal(); }

    public boolean isCancelRequested() { return cancelRequestedAt != null; }

    /** API 7.1 {@code AiJob.simulated}: produced by the mock provider, shown as '모의 생성'. */
    public boolean isSimulated() { return MOCK_PROVIDER.equals(provider); }

    private void requireStatus(AiJobStatus expected, String action) {
        if (status != expected) {
            throw new IllegalStateException("cannot " + action + " a job in status " + status);
        }
    }

    private static String requireText(String value, String name, int maxLength) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " is required");
        if (value.length() > maxLength) throw new IllegalArgumentException(name + " exceeds " + maxLength);
        return value;
    }

    private static Long requireNonNegative(Long value, String name) {
        if (value != null && value < 0) throw new IllegalArgumentException(name + " must be >= 0");
        return value;
    }

    private static Instant stamp(Instant instant) {
        return Objects.requireNonNull(instant, "time").truncatedTo(ChronoUnit.MICROS);
    }

    public Long getAiJobId() { return aiJobId; }
    public Long getProductId() { return productId; }
    public AiJobPurpose getPurpose() { return purpose; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public String getInputSnapshot() { return inputSnapshot; }
    public Long getCreatorProfileId() { return creatorProfileId; }
    public Integer getSnapshotSchemaVersion() { return snapshotSchemaVersion; }
    public String getPromptVersion() { return promptVersion; }
    public String getProvider() { return provider; }
    public String getModelName() { return modelName; }
    public AiJobStatus getStatus() { return status; }
    public AiJobErrorCode getErrorCode() { return errorCode; }
    public String getErrorMessage() { return errorMessage; }
    public Instant getCancelRequestedAt() { return cancelRequestedAt; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public Long getInputTokens() { return inputTokens; }
    public Long getOutputTokens() { return outputTokens; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
