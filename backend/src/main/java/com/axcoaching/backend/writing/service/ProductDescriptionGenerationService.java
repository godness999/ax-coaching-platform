package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobAcceptance;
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
 *   <li>write transaction (run by the shared {@link AiJobAcceptance}, also D-CH-02's), first statements: work draft
 *   {@code FOR SHARE} → document {@code FOR UPDATE} ({@link ProductDescriptionService#lockForWrite}, the
 *   EP-WR-08/09/10 order) → the shared AI acceptance gate ({@code creator_profile} row lock);</li>
 *   <li>idempotency key (the first plain read, after the gate): same key and hash → the stored job's
 *   <em>current</em> state, 202 {@code replayed=true}, and no further check; same key, other hash → 409
 *   IDEMPOTENCY_KEY_REUSED;</li>
 *   <li>{@code expectedVersion} 409 VERSION_CONFLICT → same product 409 WORK_PRODUCT_CHANGED;</li>
 *   <li>stored inputs (product, profile, work draft, latest confirmed brand result, one snapshot) → minimum input
 *   422 INSUFFICIENT_INPUT ({@code productName}, {@code productDetail});</li>
 *   <li>provider 503 AI_NOT_CONFIGURED (no fallback) → queue 503 AI_QUEUE_FULL → rate 429 AI_RATE_LIMITED
 *   (under the gate, the same global counts as D-CH-02: never exceeded by concurrent acceptances);</li>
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
 * <p><b>Same key elsewhere.</b> The same key for another document or another endpoint (D-CH-02) is serialized by the
 * gate, so the key lookup sees the other request's committed job (409, or a replay of the same request). An INSERT
 * that still meets MySQL 1062 on {@code uq_ai_job_idempotency_key} (a writer outside the gate) is rolled back and
 * resolved by {@link AiJobAcceptance} in a new read-only transaction the same way; any other error is rethrown.
 */
@Service
public class ProductDescriptionGenerationService {
    private final ContentDocumentRepository documents;
    private final WorkProjectRepository works;
    private final AiJobRepository jobs;
    private final ProductDescriptionInputReader reader;
    private final ProductDescriptionGenerators generators;
    private final AiJobAcceptance acceptance;
    private final Clock clock;
    private final TransactionTemplate read;

    ProductDescriptionGenerationService(ContentDocumentRepository documents, WorkProjectRepository works,
                                        AiJobRepository jobs, ProductDescriptionInputReader reader,
                                        ProductDescriptionGenerators generators, AiJobAcceptance acceptance, Clock clock,
                                        PlatformTransactionManager transactionManager) {
        this.documents = documents;
        this.works = works;
        this.jobs = jobs;
        this.reader = reader;
        this.generators = generators;
        this.acceptance = acceptance;
        this.clock = clock;
        read = new TransactionTemplate(transactionManager);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
    }

    /** EP-WR-05: the new or replayed job (see the class comment); returned only after the commit. */
    public AiJobAcceptedResponse accept(long profileId, ProductDescriptionGenerationCommand command) {
        Objects.requireNonNull(command, "command");
        long documentId = command.documentId();
        long workProjectId = ProductDescriptionService.writeTarget(profileId, read, documents, documentId);
        return acceptance.accept(profileId, command.idempotencyKey(), command.requestHash(), () -> attempt(profileId, command, workProjectId));
    }

    private AiJobAcceptedResponse attempt(long profileId, ProductDescriptionGenerationCommand command, long workProjectId) {
        LockedDocument locked = ProductDescriptionService.lockForWrite(profileId, works, documents, command.documentId(), workProjectId);
        acceptance.lockGate();
        Optional<AiJobAcceptedResponse> replay = acceptance.replay(profileId, command.idempotencyKey(), command.requestHash());
        if (replay.isPresent()) {
            return replay.get();
        }
        ContentDocument document = locked.document();
        ProductDescriptionService.requireVersion(document, command.expectedVersion());
        ProductDescriptionService.requireSameProduct(document, locked.work());

        ProductDescriptionInputs inputs = reader.read(document);
        requireMinimumInput(inputs);
        ProductDescriptionGenerator generator = generators.current()
                .orElseThrow(() -> new ApiException(ErrorCode.AI_NOT_CONFIGURED));
        Instant now = clock.instant();
        acceptance.requireCapacity(now);

        String snapshot = ProductDescriptionSnapshot.of(document, inputs).write();
        if (ProductDescriptionSnapshot.utf8Length(snapshot) > ProductDescriptionSnapshot.MAX_BYTES) {
            throw new ApiException(ErrorCode.INPUT_TOO_LARGE);
        }
        AiJob job = jobs.save(AiJob.accept(profileId, AiJobPurpose.PRODUCT_DESCRIPTION, document.getProductId(),
                command.idempotencyKey(), command.requestHash(), snapshot, ProductDescriptionSnapshot.SCHEMA_VERSION,
                generator.promptVersion(), generator.provider(), generator.currentModelName(), now));
        jobs.flush();
        return AiJobAcceptedResponse.from(job, false);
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
