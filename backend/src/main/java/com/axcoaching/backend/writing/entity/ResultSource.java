package com.axcoaching.backend.writing.entity;

/**
 * ERD 4.9/7, API 7.3 {@code content_document.result_source}: identifies one onboarding result document
 * per creator profile (UNIQUE {@code (creator_profile_id, result_source)}), 1:1 with the current
 * frontend {@code recordResult} sources. Each source has a fixed list category, mirrored by the V7 CHECK
 * {@code ck_content_document_source_type}. Stored as the name.
 */
public enum ResultSource {
    /** {@code brand-first-document}: recorded on DIRECTION approval. */
    BRAND_FIRST_DOCUMENT(DocumentType.BRAND_DOCUMENT),
    /** {@code brand-document}: recorded on every approval that leaves all 7 brand items approved. */
    BRAND_DOCUMENT(DocumentType.BRAND_DOCUMENT),
    /** {@code design-system}: recorded on every approval that leaves all 5 design items approved. */
    DESIGN_SYSTEM(DocumentType.DESIGN_ASSET),
    /** {@code question-checkpoint-about}..{@code -design}: recorded on the stage summary acceptance. */
    CHECKPOINT_ABOUT(DocumentType.STAGE_SUMMARY),
    CHECKPOINT_START(DocumentType.STAGE_SUMMARY),
    CHECKPOINT_BRAND(DocumentType.STAGE_SUMMARY),
    CHECKPOINT_PRODUCTS(DocumentType.STAGE_SUMMARY),
    CHECKPOINT_DESIGN(DocumentType.STAGE_SUMMARY);

    private final DocumentType documentType;

    ResultSource(DocumentType documentType) {
        this.documentType = documentType;
    }

    /** The fixed list category of this source's document. */
    public DocumentType getDocumentType() { return documentType; }
}
