package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.error.ApiError;
import java.util.ArrayList;
import java.util.List;

/**
 * W1 EP-WR-09 body {@code SelectGeneratedRevision {expectedVersion!, contentRevisionId!}} (API B13.4, B13.7): the
 * document version the author saw and the AI draft to make current. Both are decimal strings: malformed → 400,
 * missing or null → 422 with every missing field reported. Unknown fields and duplicate keys are 400 (shared strict
 * JSON).
 *
 * <p>Everything else is the service's, in the contract order: the version belongs to the document (404),
 * {@code expectedVersion} (409), the product check (409), {@code AI_GENERATED} (422 REVISION_NOT_AI_GENERATED),
 * already current (no-op 200).
 */
public record SelectGeneratedRevisionRequest(String expectedVersion, String contentRevisionId) {

    public SelectGeneratedRevisionCommand toCommand() {
        List<ApiError.FieldError> errors = new ArrayList<>();
        long version = WritingDtoValidation.version(expectedVersion, errors);
        long revisionId = WritingDtoValidation.id("contentRevisionId", contentRevisionId, errors);
        WritingDtoValidation.rejectErrors(errors);
        return new SelectGeneratedRevisionCommand(version, revisionId);
    }
}
