package com.axcoaching.backend.writing.entity;

/**
 * ERD 4.10/7 {@code content_revision.source_type}: how a version's body was produced. Onboarding result
 * documents only use {@link #COMPOSED}; the other types belong to product texts (later, B part).
 * Stored as the name.
 */
public enum RevisionSourceType {
    AI_GENERATED,
    MANUAL_EDIT,
    REVIEW_APPLIED,
    /** Deterministic server composition of confirmed onboarding inputs (template version required). */
    COMPOSED
}
