package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.writing.dto.ResultVersionResponse;

/**
 * Outcome of one result record (ERD 8.9).
 *
 * @param revisionId the version now confirmed for the source (new, or the previous one for an equal body)
 * @param created    true when this record inserted a new version; false when the previous confirmed version
 *                   had the same body and was reused (nothing written)
 * @param version    API {@code ResultVersion} of {@code revisionId}
 */
public record RecordedResult(long revisionId, boolean created, ResultVersionResponse version) {}
