package com.axcoaching.backend.onboarding.entity;

/**
 * ERD 4.24 / API 7.3 {@code choice_item.item_key}: the 13 fixed items and their group/sort order
 * (the ERD 4.24 service invariant item_key ↔ item_group/sort_order; not a DB CHECK). Stored as the name.
 */
public enum ChoiceItemKey {
    DIRECTION(ChoiceItemGroup.DIRECTION, 0),
    BRAND_MISSION(ChoiceItemGroup.BRAND, 0),
    BRAND_ESSENCE(ChoiceItemGroup.BRAND, 1),
    BRAND_STORY(ChoiceItemGroup.BRAND, 2),
    BRAND_TARGET(ChoiceItemGroup.BRAND, 3),
    BRAND_POSITIONING(ChoiceItemGroup.BRAND, 4),
    BRAND_VOICE(ChoiceItemGroup.BRAND, 5),
    BRAND_VISUAL(ChoiceItemGroup.BRAND, 6),
    DESIGN_PALETTE(ChoiceItemGroup.DESIGN, 0),
    DESIGN_TYPOGRAPHY(ChoiceItemGroup.DESIGN, 1),
    DESIGN_LOGO(ChoiceItemGroup.DESIGN, 2),
    DESIGN_FORMAT(ChoiceItemGroup.DESIGN, 3),
    DESIGN_STYLE(ChoiceItemGroup.DESIGN, 4);

    private final ChoiceItemGroup group;
    private final int sortOrder;

    ChoiceItemKey(ChoiceItemGroup group, int sortOrder) {
        this.group = group;
        this.sortOrder = sortOrder;
    }

    public ChoiceItemGroup getGroup() { return group; }
    public int getSortOrder() { return sortOrder; }
}
