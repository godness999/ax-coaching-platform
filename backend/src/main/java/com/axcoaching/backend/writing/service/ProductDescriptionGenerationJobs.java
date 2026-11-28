package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.service.AiJobApplyOutcome;
import com.axcoaching.backend.ai.service.AiJobTarget;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionSnapshot.Target;
import java.time.Instant;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * W1-3 (API B13.6): the writing side of {@code PRODUCT_DESCRIPTION} jobs for the ai domain's job runner
 * ({@code AiJobExecution}, the same states, worker, recovery, cancellation and polling as A part, API 4.2~4.4).
 *
 * <p><b>Result apply</b> ({@link #apply}, inside the runner's completion transaction, lock order {@code ai_job} →
 * {@code content_document} → plain reads, B13.8): the runner has locked the job row and checked RUNNING without a
 * cancellation request; then the target document is locked {@code FOR UPDATE} <em>before any plain read</em>, so the
 * InnoDB REPEATABLE READ snapshot of the following reads ({@code MAX(revision_no)}, the work draft, the current
 * inputs) starts after the lock and includes every version a competing writer committed while this one waited. The
 * validated draft is always inserted as an {@code AI_GENERATED} version ({@code MAX(revision_no)+1}, this job's ID;
 * the {@code ai_job_id} and {@code (document, revision_no)} UNIQUEs are the last defence). It becomes the current
 * text, with the document version +1 and the confirmed pointer untouched, only when all four hold:
 * <ol>
 *   <li>the document version equals the snapshot's {@code expectedDocumentVersion};</li>
 *   <li>the current pointer equals the snapshot's {@code currentRevisionId};</li>
 *   <li>the hash of the current inputs equals the snapshot's {@code inputHash};</li>
 *   <li>the work draft's product is the document's product.</li>
 * </ol>
 * Otherwise the draft stays in the history only (current, confirmed, version and every other version unchanged) and
 * the job still SUCCEEDS: a late or stale draft is never discarded (unlike A part's SOURCE_CHANGED), the author picks
 * it later (EP-WR-09) and {@code sourceChanged} marks stale inputs. Version INSERT, pointer move and SUCCEEDED commit
 * together; any exception rolls all of them back and the runner closes the job RESULT_SAVE_FAILED.
 *
 * <p>Only the document row is locked. The work draft, product, profile and brand result are plain reads (B13.6): a
 * value changed between this check and the commit shows up in the next {@code sourceChanged}. Locking the work draft
 * here would also reverse EP-WR-08/10's {@code work_project} → {@code content_document} order. The onboarding root
 * is never locked. The document ID comes from the job's validated snapshot, taken from a W1 document at acceptance
 * (a document's kind never changes and documents are not deleted), so the locking read is not preceded by a plain
 * W1 lookup; if it still finds no W1 document the invariant is broken, and the exception rolls back at once,
 * releasing any record or gap lock the empty locking read took.
 *
 * <p>W1 documents have no pending-job pointer, so {@link #release} writes nothing.
 */
@Component
public class ProductDescriptionGenerationJobs implements AiJobTarget<GeneratedProductDescription> {

    private final ContentDocumentRepository documents;
    private final ContentRevisionRepository revisions;
    private final WorkProjectRepository works;
    private final ProductDescriptionSourceChanges sourceChanges;
    private final ProductDescriptionGenerators generators;

    ProductDescriptionGenerationJobs(ContentDocumentRepository documents, ContentRevisionRepository revisions,
                                     WorkProjectRepository works, ProductDescriptionSourceChanges sourceChanges,
                                     ProductDescriptionGenerators generators) {
        this.documents = documents;
        this.revisions = revisions;
        this.works = works;
        this.sourceChanges = sourceChanges;
        this.generators = generators;
    }

    @Override
    public boolean supports(AiJobPurpose purpose) {
        return purpose == AiJobPurpose.PRODUCT_DESCRIPTION;
    }

    /**
     * The job's recorded generator and model over its fixed snapshot, then the shared result rules
     * ({@link ProductDescriptionGenerators#generate}). Checks ownership before the provider call; writes nothing and runs outside any
     * transaction.
     */
    @Override
    public GeneratedProductDescription execute(AiJob job) {
        Target target = snapshotOf(job).target();
        ContentDocument document = documents.findProductDescriptionById(job.getCreatorProfileId(), target.contentDocumentId())
                .orElseThrow(() -> new IllegalStateException("AI document target does not belong to its job owner"));
        requireTargetDocument(job, document, target);
        return generators.generate(job);
    }

    @Override
    public AiJobUsage usage(GeneratedProductDescription result) {
        return result.usage();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public AiJobApplyOutcome apply(AiJob job, GeneratedProductDescription result, Instant now) {
        Objects.requireNonNull(result, "result");
        ProductDescriptionSnapshot snapshot = snapshotOf(job);
        Target target = snapshot.target();
        long documentId = target.contentDocumentId();
        ContentDocument document = documents.findProductDescriptionByIdForUpdate(job.getCreatorProfileId(), documentId)
                .orElseThrow(() -> new IllegalStateException("AI job " + job.getAiJobId()
                        + " targets document " + documentId + ", which is not a work draft product description"));
        requireTargetDocument(job, document, target);
        if (revisions.findByAiJobId(job.getAiJobId()).isPresent()) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " already has a version");
        }
        int next = Math.addExact(revisions.findMaxRevisionNo(documentId), 1);
        boolean makeCurrent = appliesToCurrentText(document, target, snapshot.inputHash());

        ContentRevision created = revisions.saveAndFlush(ContentRevision.aiGenerated(document, next, result.title(),
                result.body(), job.getAiJobId(), now));
        if (makeCurrent) {
            if (!document.moveCurrent(created, now)) {
                throw new IllegalStateException("new version " + created.getContentRevisionId() + " was already current");
            }
            documents.flush();
        }
        return AiJobApplyOutcome.applied(AiJobResultResponse.contentRevision(documentId, created.getContentRevisionId()));
    }

    /** No pending-job pointer exists for W1 documents (B13.6): nothing to clear, nothing is written. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(AiJob job, Instant now) {
        // intentionally empty
    }

    /**
     * The version this SUCCEEDED job produced, found through the {@code ai_job_id} UNIQUE. A succeeded job without
     * its version (or with a version of another document) is a broken invariant: 500, never a made-up link.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public AiJobResultResponse resultOf(AiJob job) {
        Target target = snapshotOf(job).target();
        ContentRevision revision = revisions.findByAiJobId(job.getAiJobId())
                .orElseThrow(() -> new IllegalStateException("succeeded AI job " + job.getAiJobId() + " has no version"));
        long documentId = revision.getContentDocument().getContentDocumentId();
        if (revision.getSourceType() != RevisionSourceType.AI_GENERATED || documentId != target.contentDocumentId()
                || !Objects.equals(revision.getContentDocument().getCreatorProfile().getCreatorProfileId(), job.getCreatorProfileId())) {
            throw new IllegalStateException("version of AI job " + job.getAiJobId() + " is not its AI draft");
        }
        return AiJobResultResponse.contentRevision(documentId, revision.getContentRevisionId());
    }

    /**
     * API 7.1 / B13.5: the snapshot's {@code inputHash} differs from the hash of the target document's current
     * inputs. Document version, current pointer, work step and whether the work still uses the document's product
     * do not count (the latter is {@code productMatchesWork}). A job of another purpose, an unreadable snapshot or a
     * missing or mismatched target document fails (500) instead of answering false.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean sourceChanged(AiJob job) {
        ProductDescriptionSnapshot snapshot = snapshotOf(job);
        Target target = snapshot.target();
        ContentDocument document = documents.findProductDescriptionById(job.getCreatorProfileId(), target.contentDocumentId())
                .orElseThrow(() -> new IllegalStateException("document " + target.contentDocumentId()
                        + " of AI job " + job.getAiJobId() + " is missing"));
        requireTargetDocument(job, document, target);
        return !sourceChanges.currentInputHash(document).equals(snapshot.inputHash());
    }

    /** Conditions (1)~(4) of the class comment, read after the document lock. */
    private boolean appliesToCurrentText(ContentDocument document, Target target, String snapshotHash) {
        if (document.getVersion() != target.expectedDocumentVersion()) return false;
        if (!Objects.equals(document.getCurrentRevisionId(), target.currentRevisionId())) return false;
        WorkProject work = works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(document.getWorkProjectId(), document.getCreatorProfile().getCreatorProfileId())
                .orElseThrow(() -> new IllegalStateException("work draft of document "
                        + document.getContentDocumentId() + " is missing"));
        if (!Objects.equals(work.getProductId(), document.getProductId())) return false;
        return sourceChanges.currentInputHash(document).equals(snapshotHash);
    }

    /** The validated snapshot of a {@code PRODUCT_DESCRIPTION} job whose {@code product_id} is the snapshot's. */
    private static ProductDescriptionSnapshot snapshotOf(AiJob job) {
        Objects.requireNonNull(job, "job");
        if (job.getPurpose() != AiJobPurpose.PRODUCT_DESCRIPTION) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " is not a product description job");
        }
        ProductDescriptionSnapshot snapshot;
        try {
            snapshot = ProductDescriptionSnapshot.parse(job.getInputSnapshot());
        } catch (IllegalStateException e) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + ": " + e.getMessage());
        }
        if (!Objects.equals(job.getProductId(), snapshot.target().productId())) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " product does not match its snapshot");
        }
        return snapshot;
    }

    /** The document is the snapshot's: same work draft and product (both fixed at creation). */
    private static void requireTargetDocument(AiJob job, ContentDocument document, Target target) {
        if (!Objects.equals(document.getWorkProjectId(), target.workProjectId())
                || !Objects.equals(document.getProductId(), target.productId())) {
            throw new IllegalStateException("document " + document.getContentDocumentId()
                    + " is not the target of AI job " + job.getAiJobId());
        }
    }
}
