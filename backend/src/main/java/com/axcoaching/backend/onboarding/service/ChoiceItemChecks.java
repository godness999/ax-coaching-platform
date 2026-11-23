package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import java.util.List;
import java.util.Map;

/** Shared choice_item checks (API 3.5): expectedVersion is compared before any no-op decision. */
final class ChoiceItemChecks {
    private ChoiceItemChecks() {}

    static void requireVersion(ChoiceItem item, long expectedVersion) {
        long current = item.getVersion();
        if (current != expectedVersion) {
            throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of(
                    "resourceType", "CHOICE_ITEM",
                    "resourceId", DecimalStrings.id(item.getChoiceItemId()),
                    "currentVersion", DecimalStrings.version(current)));
        }
    }
}
