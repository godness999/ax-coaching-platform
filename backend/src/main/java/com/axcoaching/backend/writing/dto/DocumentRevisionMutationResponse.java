package com.axcoaching.backend.writing.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;

/**
 * API B13.7 {@code DocumentRevisionMutation {document, revision}}: the EP-WR-08 answer (201 for a new
 * {@code MANUAL_EDIT} version, 200 for the no-op). {@code revision} is the document's current version after
 * the save: the new one, or for the no-op the unchanged current one. The confirmed pointer is not part of the
 * save, so {@code document.confirmedRevisionId} may name another (older) version; that version is not
 * repeated here (EP-WR-03 returns it).
 *
 * <p>Composes already mapped parts only. Parts that do not belong together (another document's version, a
 * version that is not the document's current one, flags that disagree with the pointers) are rejected with
 * {@link IllegalStateException}: a server error rather than a wrong answer. Whether the save created a version
 * (201) or was a no-op (200) is the service's decision and not visible here.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record DocumentRevisionMutationResponse(ContentDocumentResponse document, ContentRevisionResponse revision) {
    public DocumentRevisionMutationResponse {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(revision, "revision");
        if (!document.contentDocumentId().equals(revision.contentDocumentId())) {
            throw new IllegalStateException("revision belongs to another document");
        }
        if (!revision.contentRevisionId().equals(document.currentRevisionId()) || !revision.isCurrent()) {
            throw new IllegalStateException("revision " + revision.contentRevisionId() + " is not the current version");
        }
        if (revision.isLatestConfirmed() != revision.contentRevisionId().equals(document.confirmedRevisionId())) {
            throw new IllegalStateException("confirmed flag disagrees with the document pointer");
        }
    }
}
