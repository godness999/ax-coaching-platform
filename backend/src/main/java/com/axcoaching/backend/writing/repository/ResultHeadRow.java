package com.axcoaching.backend.writing.repository;

import com.axcoaching.backend.writing.entity.DocumentType;
import com.axcoaching.backend.writing.entity.ResultSource;
import java.time.Instant;

/**
 * The latest confirmed version of one onboarding result document (projection, not an API DTO): the version
 * the document's confirmed pointer names, never "the highest revision number" (ERD 8.9).
 *
 * @param revisionId  content_revision ID of the confirmed version (API {@code latestResultId})
 * @param revisionNo  its version number (API {@code latestVersion})
 * @param confirmedAt its confirmation time
 */
public record ResultHeadRow(ResultSource resultSource, DocumentType documentType, Long revisionId,
                            Integer revisionNo, Instant confirmedAt) {}
