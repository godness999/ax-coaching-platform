package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import java.time.Instant;

/**
 * Read-only projection of one item's selection state, loaded for a whole group in one query
 * ({@link ChoiceItemRepository#findSelectionsByGroup}). Used for the D-CH-02/05 prerequisites ("earlier
 * items approved", stage readiness by text length), the DESIGN generation input (approved brand
 * sentences), the D-CH-05 group result bodies and the BRAND/DESIGN stage summaries (API 8.4, 8.5),
 * without loading candidates per item (no N+1). Not an API DTO.
 *
 * @param selectedGenerationNo the selected candidate's bundle number, null when nothing is selected
 * @param editedText           the selected candidate's own edit; {@code ""} is a kept empty edit
 * @param selectedCandidateNo  the selected candidate's position 0~2 in its bundle, null when nothing is
 *                             selected (DESIGN stage signature, API 8.4)
 * @param selectedTitle        the selected candidate's title, null when nothing is selected (DESIGN result
 *                             body and summary, API 8.5)
 */
public record ChoiceSelection(ChoiceItemKey itemKey, Integer sortOrder, Instant approvedAt,
                              Long selectedCandidateId, Integer selectedGenerationNo,
                              String originalText, String editedText,
                              Integer selectedCandidateNo, String selectedTitle) {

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
