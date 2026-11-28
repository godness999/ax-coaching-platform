package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * W1-3 (API B13.6, B13.7): {@code ContentRevision.sourceChanged}, derived and never stored. {@code MANUAL_EDIT}
 * versions answer null. An {@code AI_GENERATED} version answers whether the {@code inputHash} recorded in its
 * job's fixed snapshot differs from the hash of the document's current inputs ({@link ProductDescriptionInputs}).
 * Neither the snapshot nor any source row is changed.
 *
 * <p>Per call ({@link #of}) the current inputs are read at most once, and only when an AI version is among the
 * given versions; the jobs are loaded in one query. A job that is missing, of another purpose, has an unreadable
 * or inconsistent snapshot, or targets another document fails with {@link IllegalStateException} (500 with the
 * generic message): a guessed {@code false} would hide that the draft's origin is unknown.
 *
 * <p>Runs in the caller's transaction ({@code MANDATORY}) so the versions, the jobs and the current inputs come
 * from one snapshot (see {@link ProductDescriptionInputReader}).
 */
@Component
public class ProductDescriptionSourceChanges {
    private final ProductDescriptionInputReader reader;
    private final AiJobRepository jobs;

    public ProductDescriptionSourceChanges(ProductDescriptionInputReader reader, AiJobRepository jobs) {
        this.reader = reader;
        this.jobs = jobs;
    }

    /** {@code sourceChanged} per version of one document. */
    public interface Changes {
        /**
         * Null for {@code MANUAL_EDIT}, the computed value for {@code AI_GENERATED}.
         *
         * @throws IllegalStateException for an AI version that was not evaluated by this call, or a source type
         *                               W1 does not use
         */
        Boolean of(ContentRevision revision);
    }

    /**
     * Evaluates every given version of {@code document} (versions of other documents are rejected). Without AI
     * versions nothing is read.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Changes of(ContentDocument document, Collection<ContentRevision> revisions) {
        Objects.requireNonNull(document, "document");
        Long documentId = Objects.requireNonNull(document.getContentDocumentId(), "document must be persisted");
        Set<Long> jobIds = new LinkedHashSet<>();
        for (ContentRevision revision : revisions) {
            if (revision == null) continue;
            if (!documentId.equals(revision.getContentDocument().getContentDocumentId())) {
                throw new IllegalArgumentException("version " + revision.getContentRevisionId()
                        + " belongs to another document");
            }
            if (revision.getSourceType() == RevisionSourceType.AI_GENERATED) {
                jobIds.add(Objects.requireNonNull(revision.getAiJobId(),
                        "AI version " + revision.getContentRevisionId() + " has no job"));
            }
        }
        if (jobIds.isEmpty()) {
            return ProductDescriptionSourceChanges::manualOnly;
        }
        Map<Long, String> snapshotHashes = new HashMap<>();
        for (AiJob job : jobs.findAllByProfileAndAiJobIdIn(document.getCreatorProfile().getCreatorProfileId(), jobIds)) {
            snapshotHashes.put(job.getAiJobId(), snapshotHash(job, documentId));
        }
        for (Long jobId : jobIds) {
            if (!snapshotHashes.containsKey(jobId)) {
                throw new IllegalStateException("AI job " + jobId + " of document " + documentId + " is missing");
            }
        }
        String current = currentInputHash(document);   // once, after every job snapshot was validated
        Map<Long, Boolean> changedByJob = new HashMap<>();
        for (Long jobId : jobIds) {
            changedByJob.put(jobId, !snapshotHashes.get(jobId).equals(current));
        }
        return revision -> {
            if (revision.getSourceType() != RevisionSourceType.AI_GENERATED) {
                return manualOnly(revision);
            }
            Boolean changed = changedByJob.get(revision.getAiJobId());
            if (changed == null) {
                throw new IllegalStateException("AI version " + revision.getContentRevisionId() + " was not evaluated");
            }
            return changed;
        };
    }

    /** Single-version form of {@link #of}. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Boolean of(ContentDocument document, ContentRevision revision) {
        return of(document, List.of(revision)).of(revision);
    }

    /**
     * The hash of {@code document}'s current inputs (B13.5), the value a job snapshot's {@code inputHash} is
     * compared with. Also the base for W1-3's {@code AiJob.sourceChanged} and result-apply check.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String currentInputHash(ContentDocument document) {
        return reader.read(document).inputHash();
    }

    /** The validated snapshot {@code inputHash} of a {@code PRODUCT_DESCRIPTION} job targeting this document. */
    private static String snapshotHash(AiJob job, long documentId) {
        if (job.getPurpose() != AiJobPurpose.PRODUCT_DESCRIPTION) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " is not a product description job");
        }
        ProductDescriptionSnapshot snapshot;
        try {
            snapshot = ProductDescriptionSnapshot.parse(job.getInputSnapshot());
        } catch (IllegalStateException e) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + ": " + e.getMessage());
        }
        if (snapshot.target().contentDocumentId() != documentId) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " targets another document");
        }
        return snapshot.inputHash();
    }

    private static Boolean manualOnly(ContentRevision revision) {
        RevisionSourceType type = revision.getSourceType();
        if (type == RevisionSourceType.MANUAL_EDIT) return null;
        if (type == RevisionSourceType.AI_GENERATED) {
            throw new IllegalStateException("AI version " + revision.getContentRevisionId() + " was not evaluated");
        }
        throw new IllegalStateException(type + " version " + revision.getContentRevisionId()
                + " is not product description text");
    }
}
