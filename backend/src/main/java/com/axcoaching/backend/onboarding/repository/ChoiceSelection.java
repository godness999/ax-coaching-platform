package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import java.time.Instant;

/**
 * Read-only projection of one item's selection state, loaded for a whole group in one query
 * ({@link ChoiceItemRepository#findSelectionsByGroup}). Used for the D-CH-02 prerequisites ("earlier
 * items approved", stage readiness by text length) and the DESIGN generation input (approved brand
 * sentences), without loading candidates per item (no N+1). Not an API DTO.
 *
 * @param selectedGenerationNo the selected candidate's bundle number, null when nothing is selected
 * @param editedText           the selected candidate's own edit; {@code ""} is a kept empty edit
 */
public record ChoiceSelection(ChoiceItemKey itemKey, Integer sortOrder, Instant approvedAt,
                              Long selectedCandidateId, Integer selectedGenerationNo,
                              String originalText, String editedText) {

    public boolean approved() {
        return approvedAt != null;
    }

    /** API 7.1 {@code ChoiceItem.text}: the selected candidate's edit (even ""), else its original, else "". */
    public String text() {
        if (selectedCandidateId == null) return "";
        if (editedText != null) return editedText;
        return originalText == null ? "" : originalText;
    }
}
