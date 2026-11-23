package com.axcoaching.backend.product.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import java.util.List;
import java.util.Map;

/** API.md VersionRequest for D-IM-06, D-IM-07 and D-IM-08. */
public record ImageVersionRequest(String expectedVersion) {
    public long toExpectedVersion() {
        return requireVersion(expectedVersion, "expectedVersion");
    }

    static long requireVersion(String value, String field) {
        if (value == null) {
            throw invalidField(field, "필수 항목이에요.");
        }
        return DecimalStrings.version(value);
    }

    static ApiException invalidField(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED,
                List.of(ProductCreateRequest.fieldError(field, message)), Map.of());
    }
}
