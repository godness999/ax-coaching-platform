package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;

/**
 * API B13.7 {@code ContentRevision(W1)}: one version of a product description, an AI draft or the author's
 * own edit. Every field is written, nulls included. {@code title} and {@code body} are returned exactly as
 * stored (whitespace and line breaks kept). {@code revisionNo} is a JSON integer, IDs are decimal strings,
 * timestamps UTC with six fractional digits. {@code confirmedAt} is set once a version has been confirmed and
 * stays on older versions after the confirmed pointer moved on.
 *
 * <p>{@code isCurrent} and {@code isLatestConfirmed} compare this version's ID with the document's pointers
 * ({@code isLatestConfirmed} means "is the confirmed pointer", not "has {@code confirmedAt}").
 * {@code sourceChanged} is computed by the service (it compares the job's input hash with the current input,
 * API B13.6) and only exists for {@code AI_GENERATED} versions, which require a boolean; every other version
 * has {@code null}. This is a separate type from the onboarding {@link ResultVersionResponse}, whose contract
 * it does not touch.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ContentRevisionResponse(
        String contentRevisionId, String contentDocumentId, int revisionNo, String title, String body,
        String sourceType, String aiJobId, String confirmedAt, String createdAt, boolean isCurrent,
        boolean isLatestConfirmed, Boolean sourceChanged) {

    /**
     * @param document      the document that owns the version (the service has it; its pointers decide the flags)
     * @param sourceChanged for {@code AI_GENERATED} the computed boolean, for {@code MANUAL_EDIT} null
     * @throws IllegalStateException for a version of another document, a source type W1 does not create
     *                               ({@code COMPOSED}, {@code REVIEW_APPLIED}), an {@code aiJobId} /
     *                               {@code sourceChanged} that does not fit the source type, or the document's
     *                               confirmed version without {@code confirmedAt} (a version that has
     *                               {@code confirmedAt} but is no longer the confirmed one is normal)
     */
    public static ContentRevisionResponse from(ContentRevision revision, ContentDocument document,
                                               Boolean sourceChanged) {
        Objects.requireNonNull(revision, "revision");
        Objects.requireNonNull(document, "document");
        Long revisionId = revision.getContentRevisionId();
        ContentDocument owner = Objects.requireNonNull(revision.getContentDocument(), "revision document");
        if (document.getContentDocumentId() == null
                || !document.getContentDocumentId().equals(owner.getContentDocumentId())) {
            throw new IllegalStateException("revision " + revisionId + " belongs to another document");
        }
        RevisionSourceType type = revision.getSourceType();
        boolean ai = type == RevisionSourceType.AI_GENERATED;
        if (!ai && type != RevisionSourceType.MANUAL_EDIT) {
            throw new IllegalStateException("revision " + revisionId + " has source type " + type + ", not a W1 version");
        }
        if (ai != (revision.getAiJobId() != null)) {
            throw new IllegalStateException("revision " + revisionId + ": AI job ID does not fit " + type);
        }
        if (ai != (sourceChanged != null)) {
            throw new IllegalStateException("revision " + revisionId + ": sourceChanged does not fit " + type);
        }
        boolean latestConfirmed = revisionId.equals(document.getConfirmedRevisionId());
        if (latestConfirmed && revision.getConfirmedAt() == null) {
            // The confirmed pointer only ever names a version whose confirmation time is set (confirmCurrent).
            throw new IllegalStateException("revision " + revisionId + " is the confirmed version without confirmedAt");
        }
        return new ContentRevisionResponse(
                DecimalStrings.id(revisionId),
                DecimalStrings.id(owner.getContentDocumentId()),
                revision.getRevisionNo(),
                revision.getTitle(),
                revision.getBody(),
                type.name(),
                ai ? DecimalStrings.id(revision.getAiJobId()) : null,
                UtcTimestamps.formatNullable(revision.getConfirmedAt()),
                UtcTimestamps.format(revision.getCreatedAt()),
                revisionId.equals(document.getCurrentRevisionId()),
                latestConfirmed,
                sourceChanged);
    }
}
