package com.axcoaching.backend.writing.entity;

/**
 * ERD 4.9/7, API 7.3 {@code content_document.document_type}: the result <em>list</em> category. It does
 * not identify a document (two result documents share BRAND_DOCUMENT); onboarding result documents are
 * identified by {@link ResultSource}. Stored as the name.
 */
public enum DocumentType {
    /** Product description text (later, B part). */
    PRODUCT_DESCRIPTION,
    /** Funding story text (later, B part). */
    FUNDING_STORY,
    /** ‘브랜드 문서’: BRAND_FIRST_DOCUMENT and BRAND_DOCUMENT. */
    BRAND_DOCUMENT,
    /** ‘디자인 자산’: DESIGN_SYSTEM. */
    DESIGN_ASSET,
    /** ‘단계 정리’: the five CHECKPOINT_* sources. */
    STAGE_SUMMARY
}
