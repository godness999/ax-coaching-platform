package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.web.IdempotencyKeys;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * W1 EP-WR-05 body {@code GenerationRequest {expectedVersion!}} (API B13.4, B13.7): the document version the author
 * saw. Nothing else is accepted: {@code expectedCurrentRevisionId}, {@code additionalInstruction}, {@code language},
 * {@code provider}, {@code modelName}, {@code promptVersion} and any other field are 400 through the shared strict
 * JSON configuration (unknown fields, duplicate keys, non-string values), so a request can never choose a model or a
 * prompt.
 *
 * <p>Stateless order, as D-CH-02: path ID 400 (controller) → {@code Idempotency-Key} header 400 →
 * {@code expectedVersion} format 400 / missing or null 422. The request hash (API 3.6, B13.4) is computed from the
 * parsed values, so whitespace or key order of the body does not change it while another document or
 * {@code expectedVersion} does. Replay, version, product, input, provider, limit and snapshot checks are the
 * service's.
 */
public record ProductDescriptionGenerationRequest(String expectedVersion) {

    public ProductDescriptionGenerationCommand toCommand(long documentId, String idempotencyKeyHeader) {
        String idempotencyKey = IdempotencyKeys.require(idempotencyKeyHeader);
        List<ApiError.FieldError> errors = new ArrayList<>();
        long version = WritingDtoValidation.version(expectedVersion, errors);
        WritingDtoValidation.rejectErrors(errors);
        return new ProductDescriptionGenerationCommand(documentId, version, idempotencyKey,
                requestHash(documentId, version));
    }

    /**
     * API B13.4: SHA-256 of {@code {"body":{"expectedVersion":"<n>"},"method":"POST",
     * "path":"/api/documents/<documentId>/generations"}} (canonical JSON; ID and version as decimal strings).
     */
    public static String requestHash(long documentId, long expectedVersion) {
        return CanonicalJson.sha256Hex(Map.of(
                "method", "POST",
                "path", "/api/documents/" + DecimalStrings.id(documentId) + "/generations",
                "body", Map.of("expectedVersion", DecimalStrings.version(expectedVersion))));
    }
}
