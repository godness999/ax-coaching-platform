package com.axcoaching.backend.onboarding.entity;

/** ERD 4.23: persistent codes and their fixed display order (never enum ordinals). */
public enum StoryQuestionKey {
    ORIGIN(0),
    PRINCIPLE(1),
    CUSTOMER(2),
    IMPRESSION(3),
    MONTHLY_GOAL(4);

    private final int sortOrder;

    StoryQuestionKey(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public int getSortOrder() { return sortOrder; }
}
