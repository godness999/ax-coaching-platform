package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The user inputs a candidate generation may use (API 8.3, 4.2), already reduced to plain values:
 * <ul>
 *   <li>{@code evidence[0..4]}: per story answer "" when skipped or not valid, otherwise
 *   {@code trim(answer + "\n" + detail)} of the non-blank parts;</li>
 *   <li>{@code workshopName}: trimmed, "" when missing;</li>
 *   <li>{@code works}: non-blank trimmed {@code representativeWorks} and {@code productionMethod} joined
 *   with " · ";</li>
 *   <li>{@code brand}: the 7 brand items' current text and approval (DESIGN input).</li>
 * </ul>
 * Hashes are SHA-256 of canonical JSON, so equal values always give equal hashes:
 * <ul>
 *   <li>{@link #basis}: API 8.3 — DIRECTION {@code [evidence[0..4], workshopName]} (nested like the
 *   frontend), BRAND i {@code [e1, e3, e0, e2, works, "", e3][i]}, DESIGN_LOGO {@code workshopName}, other
 *   DESIGN "". Stored as {@code basis_hash}; differs from current → {@code candidatesStale}.</li>
 *   <li>{@link #inputHash}: everything the generation may use, so a result is applied only when none of it
 *   changed (API 4.2 condition 3) — evidence + workshopName for every item, plus works for BRAND and the 7
 *   brand {@code [text, approved]} for DESIGN. It covers the basis inputs, so applying never stores a
 *   basis that is already stale.</li>
 * </ul>
 */
public record ChoiceInputs(List<String> evidence, String workshopName, String works, List<BrandLine> brand) {

    /** One brand item's current text (selected candidate's edit or original, "" without selection). */
    public record BrandLine(ChoiceItemKey itemKey, String text, boolean approved) {}

    public ChoiceInputs {
        evidence = List.copyOf(evidence);
        if (evidence.size() != 5) throw new IllegalArgumentException("evidence must have 5 entries");
        Objects.requireNonNull(workshopName, "workshopName");
        Objects.requireNonNull(works, "works");
        brand = List.copyOf(brand);
    }

    public Object basis(ChoiceItemKey key) {
        return switch (key.getGroup()) {
            case DIRECTION -> List.of(evidence, workshopName);
            case BRAND -> brief(key.getSortOrder());
            case DESIGN -> key == ChoiceItemKey.DESIGN_LOGO ? workshopName : "";
        };
    }

    /** Brand area i's basis text (frontend {@code brandBrief}). */
    public String brief(int brandIndex) {
        List<String> e = evidence;
        return BlankText.trim(List.of(e.get(1), e.get(3), e.get(0), e.get(2), works, "", e.get(3)).get(brandIndex));
    }

    public String basisHash(ChoiceItemKey key) {
        return CanonicalJson.sha256Hex(basis(key));
    }

    /**
     * API 7.1/8.3 {@code ChoiceItem.candidatesStale}: the item shows a bundle and the current basis differs from
     * the basis it was generated from (stored {@code basis_hash}). An item without a bundle is never stale. The one
     * rule for every response that shows an item (D-CH-* writes and D-ON-01).
     */
    public boolean candidatesStale(ChoiceItem item) {
        return item.getCurrentGenerationNo() != null && !basisHash(item.getItemKey()).equals(item.getBasisHash());
    }

    public String inputHash(ChoiceItemKey key) {
        return CanonicalJson.sha256Hex(hashInput(key));
    }

    /** The canonical inputs of {@link #inputHash}; also written into the job snapshot. */
    public Map<String, Object> hashInput(ChoiceItemKey key) {
        var input = new LinkedHashMap<String, Object>();
        input.put("itemKey", key.name());
        input.put("evidence", evidence);
        input.put("workshopName", workshopName);
        if (key.getGroup() == ChoiceItemGroup.BRAND) input.put("works", works);
        if (key.getGroup() == ChoiceItemGroup.DESIGN) {
            input.put("brand", brand.stream().map(line -> Map.<String, Object>of(
                    "itemKey", line.itemKey().name(), "text", line.text(), "approved", line.approved())).toList());
        }
        return input;
    }
}
