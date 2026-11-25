package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.DocumentType;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;

/**
 * API B13.7 {@code ContentDocument(W1)}: the product description of one work draft. Every field is written,
 * nulls included (an EMPTY document has {@code null} pointers; {@code fundingPlanId} and {@code archivedAt}
 * are null in W1). IDs and {@code version} are decimal strings, timestamps UTC with six fractional digits.
 * {@code resultSource} (onboarding results only) and the JPA entity are never exposed.
 *
 * <p>{@code state} is derived from the pointers ({@link DocumentState}). {@code productMatchesWork} compares
 * the document's product with the work draft's current product, which the service reads and passes in
 * ({@code null} when the work has no product, which never matches); this mapper performs no persistence
 * reads. Product and work draft are lazy references on the entity: only their IDs are read, which needs no
 * query, so mapping is safe after the transaction ended.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ContentDocumentResponse(
        String contentDocumentId, String productId, String workProjectId, String documentType,
        String fundingPlanId, String currentRevisionId, String confirmedRevisionId, String archivedAt,
        String state, boolean productMatchesWork, String version, String createdAt, String updatedAt) {

    /**
     * @param workProductId the work draft's current product ID (may be null), read by the service
     * @throws IllegalStateException for anything that is not a W1 product description (result document,
     *                               no work draft or product, another type, a funding plan) or whose
     *                               pointers are inconsistent: shown as a server error, never as a document
     */
    public static ContentDocumentResponse from(ContentDocument document, Long workProductId) {
        Objects.requireNonNull(document, "document");
        Long id = document.getContentDocumentId();
        if (document.getResultSource() != null || !document.isWorkProductDescription()
                || document.getDocumentType() != DocumentType.PRODUCT_DESCRIPTION
                || document.getProductId() == null || document.getFundingPlanId() != null) {
            throw new IllegalStateException("document " + id + " is not a work draft product description");
        }
        DocumentState state = DocumentState.of(document.getCurrentRevisionId(), document.getConfirmedRevisionId());
        Long productId = document.getProductId();
        return new ContentDocumentResponse(
                DecimalStrings.id(id),
                DecimalStrings.id(productId),
                DecimalStrings.id(document.getWorkProjectId()),
                document.getDocumentType().name(),
                null,
                nullableId(document.getCurrentRevisionId()),
                nullableId(document.getConfirmedRevisionId()),
                UtcTimestamps.formatNullable(document.getArchivedAt()),
                state.name(),
                productId.equals(workProductId),
                DecimalStrings.version(document.getVersion()),
                UtcTimestamps.format(document.getCreatedAt()),
                UtcTimestamps.format(document.getUpdatedAt()));
    }

    private static String nullableId(Long id) {
        return id == null ? null : DecimalStrings.id(id);
    }
}
