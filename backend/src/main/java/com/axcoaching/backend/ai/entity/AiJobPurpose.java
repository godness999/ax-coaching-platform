package com.axcoaching.backend.ai.entity;

/**
 * ERD 7 {@code ai_job.purpose} (stored as the name, never the ordinal). The DB CHECK lists all codes;
 * only the three onboarding candidate purposes are used in DEPTH 1st connection (API 4.1, 7.3).
 * The product rule is the ERD 4.6 service invariant (not a DB CHECK).
 */
public enum AiJobPurpose {
    ONBOARDING_DIRECTION(ProductRule.NONE),
    BRAND_LAYER(ProductRule.NONE),
    DESIGN_ITEM(ProductRule.NONE),
    PRODUCT_DESCRIPTION(ProductRule.REQUIRED),
    FUNDING_STORY(ProductRule.REQUIRED),
    DIAGNOSIS(ProductRule.REQUIRED),
    CONTENT_REVIEW(ProductRule.REQUIRED),
    FUNDING_CHECK(ProductRule.REQUIRED),
    SNS_TOPICS(ProductRule.REQUIRED),
    SNS_CAPTION(ProductRule.REQUIRED),
    /** A reaction may or may not name a product (ERD 4.6 "상품 미지정 반응 분류는 NULL"). */
    REACTION_CLASSIFICATION(ProductRule.OPTIONAL),
    /** W3-1 제작 3단계 구성 제안(V13, API B15). 작업의 상품을 고정한다. */
    WORK_COMPOSITION(ProductRule.REQUIRED);

    /** Whether {@code product_id} must be NULL, must be set, or may be either. */
    public enum ProductRule { NONE, REQUIRED, OPTIONAL }

    private final ProductRule productRule;

    AiJobPurpose(ProductRule productRule) {
        this.productRule = productRule;
    }

    public ProductRule productRule() { return productRule; }

    /** Onboarding candidate generation (result rows in choice_candidate, ERD 8.1). */
    public boolean onboardingCandidates() {
        return this == ONBOARDING_DIRECTION || this == BRAND_LAYER || this == DESIGN_ITEM;
    }

    /** True when {@code productId} (null = no product) satisfies this purpose's product rule. */
    public boolean acceptsProduct(Long productId) {
        return switch (productRule) {
            case NONE -> productId == null;
            case REQUIRED -> productId != null;
            case OPTIONAL -> true;
        };
    }
}
