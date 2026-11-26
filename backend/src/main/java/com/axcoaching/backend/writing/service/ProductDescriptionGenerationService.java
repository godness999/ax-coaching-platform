package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobLimits;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationCommand;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionService.LockedDocument;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W1-3 EP-WR-05 (API B13.4~B13.6, 3.6, 4.1~4.2): accepts an AI draft of a work draft's product description as a
 * PENDING {@code PRODUCT_DESCRIPTION} job. Nothing else is written: the document's pointers and version, its
 * versions, the work draft and the product stay as they are, and no provider is called (the worker runs the job
 * after commit, {@code ProductDescriptionGenerationJobs}).
 *
 * <p>Decision order, the B13.4 one with W1-2's lookup and lock steps in front:
 * <ol>
 *   <li>the W1 document by a plain read in its own read-only transaction (404 without any lock; only the
 *   immutable work draft ID is carried over, {@link ProductDescriptionService#writeTarget});</li>
 *   <li>write transaction, first statements: work draft {@code FOR SHARE} → document {@code FOR UPDATE}
 *   ({@link ProductDescriptionService#lockForWrite}, the EP-WR-08/09/10 order);</li>
 *   <li>idempotency key (plain read after the locks): same key and hash → the stored job's <em>current</em> state,
 *   202 {@code replayed=true}, and no further check; same key, other hash → 409 IDEMPOTENCY_KEY_REUSED;</li>
 *   <li>{@code expectedVersion} 409 VERSION_CONFLICT → same product 409 WORK_PRODUCT_CHANGED;</li>
 *   <li>stored inputs (product, profile, work draft, latest confirmed brand result, one snapshot) → minimum input
 *   422 INSUFFICIENT_INPUT ({@code productName}, {@code productDetail});</li>
 *   <li>provider 503 AI_NOT_CONFIGURED (no fallback) → queue 503 AI_QUEUE_FULL → rate 429 AI_RATE_LIMITED
 *   ({@link AiJobLimits}, the same global counts as D-CH-02);</li>
 *   <li>snapshot ≤ 256 KiB (422 INPUT_TOO_LARGE) → INSERT PENDING job with the provider, its current model and
 *   prompt version fixed → commit → 202.</li>
 * </ol>
 *
 * <p><b>Locks.</b> The shared work lock keeps D-WK-04 from changing the work's product between the product check and
 * the commit (it waits, or this request waits for its commit and then sees the new product); the document lock
 * serializes acceptances of one document with each other and with EP-WR-08/09/10, so a same-key resend of the same
 * document always finds the first one's committed job. Because both locking reads are the first statements of the
 * new transaction, the REPEATABLE READ snapshot of every later plain read (key lookup, inputs, counts) starts after
 * the locks. The result apply locks {@code ai_job} → {@code content_document} and an acceptance never locks an
 * existing {@code ai_job} row (it only reads and inserts a new one, whose INSERT does not wait for record locks on
 * other jobs), so the apply may wait for an acceptance's document lock but never the other way round: no cycle.
 * The onboarding root is not locked; product, profile and brand result are plain reads (B13.8).
 *
 * <p><b>Lost INSERT race.</b> The same key for another document (or another endpoint) is not serialized by the
 * document lock: the later INSERT waits on the first one's uncommitted {@code uq_ai_job_idempotency_key} entry and,
 * once that commits, fails with MySQL 1062. That transaction has rolled back; the committed job is read in a new
 * read-only transaction and compared like any stored job (same hash → replay, other hash → 409). Any other error,
 * and a missing job after the violation, is rethrown (never reported as success). If the first transaction rolls
 * back instead, the waiting INSERT simply succeeds.
 */
@Service
public class ProductDescriptionGenerationService {
    /** V4 {@code ai_job.idempotency_key} UNIQUE (API 3.6: the whole table is the key's scope). */
    static final String IDEMPOTENCY_KEY_UNIQUE = "uq_ai_job_idempotency_key";

    private final ContentDocumentRepository documents;
    private final WorkProjectRepository works;
    private final AiJobRepository jobs;
    private final ProductDescriptionInputReader reader;
    private final ProductDescriptionGenerators generators;
    private final AiJobLimits limits;
    private final Clock clock;
    private final TransactionTemplate write;
    private final TransactionTemplate read;

    ProductDescriptionGenerationService(ContentDocumentRepository documents, WorkProjectRepository works,
                                        AiJobRepository jobs, ProductDescriptionInputReader reader,
                                        ProductDescriptionGenerators generators, AiJobLimits limits, Clock clock,
                                        PlatformTransactionManager transactionManager) {
        this.documents = documents;
        this.works = works;
        this.jobs = jobs;
        this.reader = reader;
        this.generators = generators;
        this.limits = limits;
        this.clock = clock;
        write = new TransactionTemplate(transactionManager);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read = new TransactionTemplate(transactionManager);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
    }

    /** EP-WR-05: the new or replayed job (see the class comment); returned only after the commit. */
    public AiJobAcceptedResponse accept(ProductDescriptionGenerationCommand command) {
        Objects.requireNonNull(command, "command");
        long documentId = command.documentId();
        long workProjectId = ProductDescriptionService.writeTarget(read, documents, documentId);
        try {
            return write.execute(status -> attempt(command, workProjectId));
        } catch (RuntimeException exception) {
            if (!ProductDescriptionService.isDuplicate(exception, IDEMPOTENCY_KEY_UNIQUE)) {
                throw exception;
            }
            return read.execute(status -> stored(command, jobs.findByIdempotencyKey(command.idempotencyKey())
                    .orElseThrow(() -> new IllegalStateException(
                            "idempotency key lost the INSERT race but no committed job has it", exception))));
        }
    }

    private AiJobAcceptedResponse attempt(ProductDescriptionGenerationCommand command, long workProjectId) {
        LockedDocument locked = ProductDescriptionService.lockForWrite(works, documents, command.documentId(), workProjectId);
        Optional<AiJob> existing = jobs.findByIdempotencyKey(command.idempotencyKey());
        if (existing.isPresent()) {
            return stored(command, existing.get());
        }
        ContentDocument document = locked.document();
        ProductDescriptionService.requireVersion(document, command.expectedVersion());
        ProductDescriptionService.requireSameProduct(document, locked.work());

        ProductDescriptionInputs inputs = reader.read(document);
        requireMinimumInput(inputs);
        ProductDescriptionGenerator generator = generators.current()
                .orElseThrow(() -> new ApiException(ErrorCode.AI_NOT_CONFIGURED));
        Instant now = clock.instant();
        limits.require(now);

        String snapshot = ProductDescriptionSnapshot.of(document, inputs).write();
        if (ProductDescriptionSnapshot.utf8Length(snapshot) > ProductDescriptionSnapshot.MAX_BYTES) {
            throw new ApiException(ErrorCode.INPUT_TOO_LARGE);
        }
        AiJob job = jobs.save(AiJob.accept(AiJobPurpose.PRODUCT_DESCRIPTION, document.getProductId(),
                command.idempotencyKey(), command.requestHash(), snapshot, ProductDescriptionSnapshot.SCHEMA_VERSION,
                generator.promptVersion(), generator.provider(), generator.currentModelName(), now));
        jobs.flush();
        return AiJobAcceptedResponse.from(job, false);
    }

    /** A committed job with the request's key: its current state as a replay, or 409 for another request. */
    private static AiJobAcceptedResponse stored(ProductDescriptionGenerationCommand command, AiJob job) {
        if (!job.getRequestHash().equals(command.requestHash())) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
        return AiJobAcceptedResponse.from(job, true);
    }

    /**
     * B13.5 minimum input, from the stored values (blank text is already null): the product name, and one of
     * material, production method and description. Both missing parts are reported together.
     */
    static void requireMinimumInput(ProductDescriptionInputs inputs) {
        Map<String, Object> product = inputs.product().values();
        List<ApiError.FieldError> errors = new ArrayList<>(2);
        if (product.get("name") == null) {
            errors.add(new ApiError.FieldError("productName", ErrorCode.INSUFFICIENT_INPUT.name(),
                    "상품 이름을 먼저 입력해 주세요."));
        }
        if (product.get("material") == null && product.get("productionMethod") == null
                && product.get("description") == null) {
            errors.add(new ApiError.FieldError("productDetail", ErrorCode.INSUFFICIENT_INPUT.name(),
                    "소재, 제작 방식, 상품 설명 중 하나를 먼저 입력해 주세요."));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.INSUFFICIENT_INPUT, errors, Map.of());
        }
    }
}
