package com.axcoaching.backend.writing.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;

/**
 * API B13.7 {@code WorkDocument} (EP-WR-13): {@code {workProjectId, document}}. {@code document} is
 * {@code null} (written, not omitted) while the work draft has no document yet. That is "not in the body
 * step yet" and a normal answer, different from an existing EMPTY document (a {@link DocumentDetailResponse}
 * with null pointers). A failed read is never expressed as null (API 3.3).
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record WorkDocumentResponse(String workProjectId, DocumentDetailResponse document) {
    public WorkDocumentResponse {
        Objects.requireNonNull(workProjectId, "workProjectId");
        if (document != null && !workProjectId.equals(document.document().workProjectId())) {
            throw new IllegalStateException("document belongs to work draft " + document.document().workProjectId()
                    + ", not " + workProjectId);
        }
    }
}
