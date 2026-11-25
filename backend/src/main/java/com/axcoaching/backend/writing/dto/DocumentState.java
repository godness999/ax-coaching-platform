package com.axcoaching.backend.writing.dto;

/**
 * API B8.1 {@code ContentDocument.state}: derived from the two version pointers on every read, never stored
 * (no column, no separate status). The wire value is the constant name.
 */
public enum DocumentState {
    /** No current version yet. */
    EMPTY,
    /** A current version, none confirmed. */
    DRAFT,
    /** The current version is the confirmed one. */
    CONFIRMED,
    /** Both exist and differ (edited after confirming, or an older confirmed version stays confirmed). */
    DRAFT_WITH_CONFIRMED_VERSION;

    /**
     * @throws IllegalStateException for a confirmed pointer without a current one (B8.1: EMPTY must not
     *                               have a confirmed pointer); the composite FKs and the services keep this
     *                               from happening, so it is a server error, not a document state.
     */
    public static DocumentState of(Long currentRevisionId, Long confirmedRevisionId) {
        if (currentRevisionId == null) {
            if (confirmedRevisionId != null) {
                throw new IllegalStateException("confirmed version " + confirmedRevisionId + " without a current version");
            }
            return EMPTY;
        }
        if (confirmedRevisionId == null) return DRAFT;
        return currentRevisionId.equals(confirmedRevisionId) ? CONFIRMED : DRAFT_WITH_CONFIRMED_VERSION;
    }
}
