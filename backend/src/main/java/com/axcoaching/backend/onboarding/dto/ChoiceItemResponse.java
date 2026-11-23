package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * API 7.1 {@code ChoiceItem}. Stored fields are copied; {@code text} and {@code approved} are derived here
 * from the given current bundle, {@code candidatesStale} is computed by the service (basis hash of current
 * values ≠ stored basis_hash, API 8.3) and passed in. Only the current bundle is ever shown: earlier
 * bundles and their edits stay in the database (API 6.4).
 *
 * <p>The factory checks the stored invariants it relies on and fails loudly (500) instead of showing a
 * partial bundle: no bundle ⇔ no candidates; a bundle is exactly 3 candidates of the current generation;
 * the selected candidate is one of them.
 */
public record ChoiceItemResponse(String choiceItemId, String itemGroup, String itemKey, int sortOrder,
        Integer generationNo, List<ChoiceCandidateResponse> candidates, String selectedCandidateId,
        String text, boolean approved, String approvedAt, boolean candidatesStale, String pendingAiJobId,
        String version, String updatedAt) {

    public static ChoiceItemResponse from(ChoiceItem item, List<ChoiceCandidate> currentBundle,
                                          boolean candidatesStale) {
        Objects.requireNonNull(currentBundle, "currentBundle");
        Integer generation = item.getCurrentGenerationNo();
        if (generation == null ? !currentBundle.isEmpty() : currentBundle.size() != 3) {
            throw new IllegalStateException("current bundle of " + item.getItemKey() + " is not 3 candidates");
        }
        List<ChoiceCandidate> ordered = currentBundle.stream()
                .sorted(Comparator.comparing(ChoiceCandidate::getCandidateNo)).toList();
        for (ChoiceCandidate candidate : ordered) {
            if (!Objects.equals(candidate.getGenerationNo(), generation)) {
                throw new IllegalStateException("candidate " + candidate.getChoiceCandidateId() + " is not current");
            }
        }
        Long selectedId = item.getSelectedCandidateId();
        String text = "";
        if (selectedId != null) {
            ChoiceCandidate selected = ordered.stream()
                    .filter(c -> selectedId.equals(c.getChoiceCandidateId())).findFirst()
                    .orElseThrow(() -> new IllegalStateException("selected candidate is not in the current bundle"));
            text = selected.effectiveText();
        }
        return new ChoiceItemResponse(DecimalStrings.id(item.getChoiceItemId()), item.getItemGroup().name(),
                item.getItemKey().name(), item.getSortOrder(), generation,
                ordered.stream().map(ChoiceCandidateResponse::from).toList(),
                selectedId == null ? null : DecimalStrings.id(selectedId), text, item.isApproved(),
                UtcTimestamps.formatNullable(item.getApprovedAt()), candidatesStale,
                item.getPendingAiJobId() == null ? null : DecimalStrings.id(item.getPendingAiJobId()),
                DecimalStrings.version(item.getVersion()), UtcTimestamps.format(item.getUpdatedAt()));
    }
}
