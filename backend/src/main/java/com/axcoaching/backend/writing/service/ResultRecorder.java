package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import java.time.Instant;
import java.util.Objects;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The writing domain's narrow "record an onboarding result version" contract (ERD 5, 8.9; API 8.5). The
 * onboarding domain calls it from its approval/acceptance transaction; writing never calls onboarding.
 *
 * <p>Both methods require the caller's transaction ({@link Propagation#MANDATORY}), so the approval or
 * acceptance and the result version commit or roll back together. The caller already holds the onboarding
 * root lock (all records are serialized); this class then locks the source's document row, compares with the
 * previous confirmed version (the document's confirmed pointer) and only inserts {@code MAX(revision_no)+1}
 * for a different body. Earlier versions are never modified. A UNIQUE violation (duplicate first document or
 * version number, only possible if the root lock were bypassed) rolls the whole transaction back as a
 * retryable 503 SERVICE_UNAVAILABLE, never a second version with the same number.
 */
@Service
public class ResultRecorder {
    private final ContentDocumentRepository documents;
    private final ContentRevisionRepository revisions;
    private final CreatorProfileRepository profiles;

    public ResultRecorder(ContentDocumentRepository documents, ContentRevisionRepository revisions,
                          CreatorProfileRepository profiles) {
        this.documents = documents;
        this.revisions = revisions;
        this.profiles = profiles;
    }

    /**
     * Records {@code body} as the next confirmed version of {@code source}'s document, or reuses the previous
     * confirmed version when its body is exactly equal (title ignored). A → B → A therefore yields three
     * versions. The document is created with its first version when the source has no record yet.
     *
     * @param compositionVersion the server template version that composed title and body (e.g. result-v1)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public RecordedResult recordComposed(ResultSource source, String title, String body, String compositionVersion,
                                         Instant recordedAt) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(body, "body");
        try {
            ContentDocument document = documents.findResultDocumentForUpdate(CreatorProfile.SINGLETON_ID, source)
                    .orElse(null);
            if (document != null) {
                Long confirmedId = document.getConfirmedRevisionId();
                if (confirmedId == null) throw new IllegalStateException("result document " + source + " has no version");
                ContentRevision confirmed = revisions.findByIdAndDocumentId(confirmedId, document.getContentDocumentId())
                        .orElseThrow(() -> new IllegalStateException("confirmed version of " + source + " is missing"));
                if (confirmed.hasBody(body)) {
                    return new RecordedResult(confirmedId, false, ResultVersionResponse.from(confirmed));
                }
            } else {
                CreatorProfile profile = profiles.findById(CreatorProfile.SINGLETON_ID)
                        .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
                document = documents.saveAndFlush(ContentDocument.forResult(profile, source, recordedAt));
            }
            int next = revisions.findMaxRevisionNo(document.getContentDocumentId()) + 1;
            ContentRevision revision = revisions.saveAndFlush(
                    ContentRevision.composed(document, next, title, body, compositionVersion, recordedAt));
            document.recordComposed(revision, recordedAt);
            documents.flush();
            return new RecordedResult(revision.getContentRevisionId(), true, ResultVersionResponse.from(revision));
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }

    /** The confirmed onboarding result version {@code revisionId} (e.g. an accepted summary's version). */
    @Transactional(propagation = Propagation.MANDATORY)
    public ResultVersionResponse confirmedVersion(long revisionId) {
        return revisions.findResultById(CreatorProfile.SINGLETON_ID, revisionId).map(ResultVersionResponse::from)
                .orElseThrow(() -> new IllegalStateException("result version " + revisionId + " is missing"));
    }
}
