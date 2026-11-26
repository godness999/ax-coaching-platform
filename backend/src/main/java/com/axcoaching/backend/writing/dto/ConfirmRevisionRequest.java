package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.error.ApiError;
import java.util.ArrayList;
import java.util.List;

/**
 * W1 EP-WR-10 body {@code ConfirmRevision {expectedVersion!, contentRevisionId!}} (API B13.4, B13.7): the
 * document version and the current version the author saw on screen. Both are decimal strings: malformed
 * → 400, missing or null → 422 with every missing field reported. Unknown fields and duplicate keys are 400
 * (shared strict JSON). The onboarding {@code VersionRequest} has no version ID and belongs to onboarding
 * (writing does not import onboarding, ERD 5), hence this type.
 *
 * <p>Everything else is the service's, in the contract order: the version belongs to the document (404),
 * the repeated confirmation (200 regardless of {@code expectedVersion}), {@code expectedVersion} (409),
 * an empty document (409), the version is still the current one (409), the product check (409).
 */
public record ConfirmRevisionRequest(String expectedVersion, String contentRevisionId) {

    public ConfirmRevisionCommand toCommand() {
        List<ApiError.FieldError> errors = new ArrayList<>();
        long version = WritingDtoValidation.version(expectedVersion, errors);
        long revisionId = WritingDtoValidation.id("contentRevisionId", contentRevisionId, errors);
        WritingDtoValidation.rejectErrors(errors);
        return new ConfirmRevisionCommand(version, revisionId);
    }
}
