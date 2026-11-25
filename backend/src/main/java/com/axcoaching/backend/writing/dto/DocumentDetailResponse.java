package com.axcoaching.backend.writing.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;

/**
 * API B13.4/B8 {@code DocumentDetail} (EP-WR-03, EP-WR-12, and the document inside EP-WR-13): the document
 * with the versions its two pointers name. {@code currentRevision} / {@code confirmedRevision} are
 * {@code null} (written, not omitted) exactly when the pointer is null, so an EMPTY document has both null.
 * When both pointers name the same version, the same version appears twice.
 *
 * <p>The record only composes the already mapped parts. It rejects parts that do not belong together
 * (a pointer without its version, a version the pointer does not name, flags that disagree with the
 * pointers) with {@link IllegalStateException}, so a mismatch is a server error rather than a wrong
 * answer. It does not read or decide anything.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record DocumentDetailResponse(ContentDocumentResponse document, ContentRevisionResponse currentRevision,
                                     ContentRevisionResponse confirmedRevision) {
    public DocumentDetailResponse {
        Objects.requireNonNull(document, "document");
        check("current", document.currentRevisionId(), currentRevision, document, true);
        check("confirmed", document.confirmedRevisionId(), confirmedRevision, document, false);
    }

    private static void check(String name, String pointer, ContentRevisionResponse revision,
                              ContentDocumentResponse document, boolean current) {
        if (pointer == null) {
            if (revision != null) {
                throw new IllegalStateException(name + " version given but the document has no " + name + " pointer");
            }
            return;
        }
        if (revision == null) throw new IllegalStateException(name + " pointer " + pointer + " without its version");
        if (!pointer.equals(revision.contentRevisionId())
                || !document.contentDocumentId().equals(revision.contentDocumentId())) {
            throw new IllegalStateException(name + " version is not the one the document points to");
        }
        if (current ? !revision.isCurrent() : !revision.isLatestConfirmed()) {
            throw new IllegalStateException(name + " version flag disagrees with the document pointer");
        }
    }
}
