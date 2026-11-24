package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceSelection;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import java.util.List;
import java.util.Map;

/**
 * The shared item prerequisites of D-CH-02 (generation) and D-CH-05 (approval) (API 6.4, 8.2; the frontend
 * {@code reachable}), 422 PREREQUISITE_NOT_READY with {@code details.stage} or {@code details.itemKey}:
 * <ul>
 *   <li>DIRECTION: ABOUT ready (creatorName and workField not blank);</li>
 *   <li>BRAND_*: START ready (DIRECTION approved with a non-blank text) and every earlier BRAND item approved;</li>
 *   <li>DESIGN_*: BRAND ready (7 approved, each text ≥ 5 after trim), every earlier DESIGN item approved and
 *   PRODUCTS ready (a basicReady product).</li>
 * </ul>
 * Plain reads; call under the onboarding root lock so they cannot change before commit. Products are never
 * locked (API 8.9).
 */
final class ChoicePrerequisites {
    private ChoicePrerequisites() {}

    static void require(ChoiceItemKey key, ChoiceInputReader.Snapshot current, ChoiceItemRepository items,
                        OnboardingProductReadiness products) {
        switch (key.getGroup()) {
            case DIRECTION -> {
                if (!current.aboutReady()) throw notReady("stage", "ABOUT");
            }
            case BRAND -> {
                List<ChoiceSelection> direction = items.findSelectionsByGroup(CreatorProfile.SINGLETON_ID,
                        ChoiceItemGroup.DIRECTION);
                if (direction.size() != 1) throw new ApiException(ErrorCode.INITIALIZATION_REQUIRED);
                ChoiceSelection d = direction.getFirst();
                if (!d.approved() || BlankText.trim(d.text()).isEmpty()) throw notReady("stage", "START");
                requireEarlierApproved(key, current.brandSelections());
            }
            case DESIGN -> {
                List<ChoiceSelection> brand = current.brandSelections();
                if (!brand.stream().allMatch(s -> s.approved() && BlankText.trim(s.text()).length() >= 5)) {
                    throw notReady("stage", "BRAND");
                }
                List<ChoiceSelection> design = items.findSelectionsByGroup(CreatorProfile.SINGLETON_ID,
                        ChoiceItemGroup.DESIGN);
                if (design.size() != 5) throw new ApiException(ErrorCode.INITIALIZATION_REQUIRED);
                requireEarlierApproved(key, design);
                if (products == null) {
                    throw new IllegalStateException(
                            "DESIGN prerequisite PRODUCTS needs the product unit (OnboardingProductReadiness)");
                }
                if (!products.anyBasicReadyProduct()) throw notReady("stage", "PRODUCTS");
            }
        }
    }

    private static void requireEarlierApproved(ChoiceItemKey key, List<ChoiceSelection> group) {
        for (ChoiceSelection s : group) {
            if (s.sortOrder() < key.getSortOrder() && !s.approved()) throw notReady("itemKey", s.itemKey().name());
        }
    }

    private static ApiException notReady(String detail, String value) {
        return new ApiException(ErrorCode.PREREQUISITE_NOT_READY, List.of(), Map.of(detail, value));
    }
}
