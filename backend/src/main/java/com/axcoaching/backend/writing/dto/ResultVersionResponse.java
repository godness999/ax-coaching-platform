package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import java.util.Objects;

/**
 * API 7.1 {@code ResultVersion}: one confirmed version of an onboarding result document. {@code resultId}
 * is the content_revision ID, {@code version} the per-source revision number (JSON integer, v1 v2 …;
 * BRAND_FIRST_DOCUMENT v2 and BRAND_DOCUMENT v2 are different documents), {@code resultSource} identifies
 * the document and {@code documentType} is only its list category. Title and body are returned exactly as
 * stored (whitespace and line breaks kept) for browser export.
 *
 * <p>The factory needs the document (fetched with the version by the repository) and fails loudly (500)
 * for anything that is not a confirmed result version instead of showing it as a result.
 */
public record ResultVersionResponse(String resultId, String documentId, String resultSource, String documentType,
                                    String title, int version, String body, String confirmedAt) {

    public static ResultVersionResponse from(ContentRevision revision) {
        Objects.requireNonNull(revision, "revision");
        ContentDocument document = Objects.requireNonNull(revision.getContentDocument(), "document");
        if (document.getResultSource() == null) {
            throw new IllegalStateException("revision " + revision.getContentRevisionId() + " is not an onboarding result");
        }
        if (revision.getConfirmedAt() == null) {
            throw new IllegalStateException("revision " + revision.getContentRevisionId() + " is not confirmed");
        }
        return new ResultVersionResponse(DecimalStrings.id(revision.getContentRevisionId()),
                DecimalStrings.id(document.getContentDocumentId()), document.getResultSource().name(),
                document.getDocumentType().name(), revision.getTitle(), revision.getRevisionNo(), revision.getBody(),
                UtcTimestamps.format(revision.getConfirmedAt()));
    }
}
