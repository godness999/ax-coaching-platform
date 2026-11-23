package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.web.IdempotencyKeys;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.util.ArrayList;
import java.util.Map;

/**
 * D-CH-02 body {@code ChoiceGenerationRequest {expectedVersion!}} (API 6.4, 7.2). Unknown/read-only
 * fields, duplicate keys and wrong JSON types are rejected by the shared strict JSON configuration.
 *
 * <p>Stateless order: path code 400 → {@code Idempotency-Key} header 400 → {@code expectedVersion} format
 * 400 / missing or null 422. The request hash (API 3.6) is computed from the parsed values, so
 * whitespace or key order of the body does not change it while a different item or expectedVersion
 * does. Replay lookup, version, in-progress, prerequisite, limit and snapshot checks are service rules.
 */
public class ChoiceGenerationRequest {
    private String expectedVersion;

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }

    public ChoiceGenerationCommand toCommand(String itemCode, String idempotencyKeyHeader) {
        ChoiceItemKey key = ChoiceItemCode.parse(itemCode);
        String idempotencyKey = IdempotencyKeys.require(idempotencyKeyHeader);
        var errors = new ArrayList<ApiError.FieldError>();
        long version = OnboardingDtoValidation.version(expectedVersion, errors);
        OnboardingDtoValidation.rejectErrors(errors);
        return new ChoiceGenerationCommand(key, version, idempotencyKey, requestHash(key, version));
    }

    /**
     * API 3.6: SHA-256 of {@code {"body":{"expectedVersion":"<n>"},"method":"POST","path":"/api/onboarding/
     * choice-items/<itemKey>/generations"}} (canonical JSON, version as its decimal string).
     */
    public static String requestHash(ChoiceItemKey key, long expectedVersion) {
        return CanonicalJson.sha256Hex(Map.of(
                "method", "POST",
                "path", "/api/onboarding/choice-items/" + key.name() + "/generations",
                "body", Map.of("expectedVersion", DecimalStrings.version(expectedVersion))));
    }
}
