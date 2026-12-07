package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.DocumentType;
import java.util.Objects;

/**
 * API 7.1 {@code ResultVersion}: one confirmed version of a result document. {@code resultId} is the
 * content_revision ID, {@code version} the per-document revision number (JSON integer, v1 v2 …;
 * BRAND_FIRST_DOCUMENT v2 and BRAND_DOCUMENT v2 are different documents) and {@code documentId} identifies the
 * document. Title and body are returned exactly as stored (whitespace and line breaks kept) for browser export.
 *
 * <p>Two kinds of document are results (W2-7, WU-03 변경): the onboarding result documents ({@code resultSource}
 * set, list category from the source) and the work draft product descriptions ({@code documentType}
 * PRODUCT_DESCRIPTION, {@code resultSource} null, {@code productId}/{@code workProjectId} set). For onboarding
 * results {@code productId} and {@code workProjectId} are null. {@code sourceType} is the version's own origin
 * (COMPOSED, MANUAL_EDIT, AI_GENERATED, REVIEW_APPLIED), {@code latestConfirmed} whether the document's confirmed
 * pointer names this version (the document's latest confirmation, not the highest number).
 *
 * <p>The factory needs the document (fetched with the version by the repository) and fails loudly (500)
 * for anything that is not a confirmed result version instead of showing it as a result.
 */
public record ResultVersionResponse(String resultId, String documentId, String resultSource, String documentType,
                                    String title, int version, String body, String confirmedAt, String sourceType,
                                    String productId, String workProjectId, boolean latestConfirmed) {

    public static ResultVersionResponse from(ContentRevision revision) {
        Objects.requireNonNull(revision, "revision");
        ContentDocument document = Objects.requireNonNull(revision.getContentDocument(), "document");
        boolean onboarding = document.getResultSource() != null;
        boolean description = document.getDocumentType() == DocumentType.PRODUCT_DESCRIPTION
                && document.getWorkProjectId() != null && document.getProductId() != null;
        if (!onboarding && !description) {
            throw new IllegalStateException("revision " + revision.getContentRevisionId() + " is not a result");
        }
        if (revision.getConfirmedAt() == null) {
            throw new IllegalStateException("revision " + revision.getContentRevisionId() + " is not confirmed");
        }
        return new ResultVersionResponse(DecimalStrings.id(revision.getContentRevisionId()),
                DecimalStrings.id(document.getContentDocumentId()),
                onboarding ? document.getResultSource().name() : null,
                document.getDocumentType().name(), revision.getTitle(), revision.getRevisionNo(), revision.getBody(),
                UtcTimestamps.format(revision.getConfirmedAt()), revision.getSourceType().name(),
                description ? DecimalStrings.id(document.getProductId()) : null,
                description ? DecimalStrings.id(document.getWorkProjectId()) : null,
                revision.getContentRevisionId().equals(document.getConfirmedRevisionId()));
    }
}
