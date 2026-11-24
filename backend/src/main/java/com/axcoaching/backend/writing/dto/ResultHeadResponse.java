package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.writing.repository.ResultHeadRow;
import java.util.Objects;

/**
 * API 7.1 {@code ResultHead}: the latest confirmed version of one onboarding result document, one per source
 * that has a record (D-ON-01 {@code resultHeads}). {@code latestResultId} is the content_revision ID named by the
 * document's confirmed pointer (the same ID D-RS-01 lists as {@code resultId}), {@code latestVersion} its
 * revision number as a JSON integer.
 *
 * <p>The factory fails loudly (500) for a row that is not a confirmed onboarding result or whose category does
 * not belong to its source (both prevented by V7 CHECKs), instead of showing it as a result.
 */
public record ResultHeadResponse(String resultSource, String documentType, String latestResultId,
                                 int latestVersion, String confirmedAt) {

    public static ResultHeadResponse from(ResultHeadRow row) {
        Objects.requireNonNull(row, "row");
        if (row.resultSource() == null) throw new IllegalStateException("head is not an onboarding result");
        if (row.documentType() != row.resultSource().getDocumentType()) {
            throw new IllegalStateException("category of " + row.resultSource() + " is " + row.documentType());
        }
        if (row.revisionId() == null || row.revisionNo() == null || row.revisionNo() < 1 || row.confirmedAt() == null) {
            throw new IllegalStateException("head of " + row.resultSource() + " is not a confirmed version");
        }
        return new ResultHeadResponse(row.resultSource().name(), row.documentType().name(),
                DecimalStrings.id(row.revisionId()), row.revisionNo(), UtcTimestamps.format(row.confirmedAt()));
    }
}
