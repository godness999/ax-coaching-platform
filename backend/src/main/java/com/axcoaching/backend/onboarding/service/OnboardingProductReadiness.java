package com.axcoaching.backend.onboarding.service;

/**
 * Narrow read contract for API 8.2 PRODUCTS readiness ("basicReady 상품이 하나 이상": name and material
 * not blank, price > 0), used by the DESIGN prerequisite of D-CH-02/D-CH-05 and by the PRODUCTS summary
 * (D-CP-01/02). Implemented by {@link OnboardingProducts}, the onboarding adapter over the product domain's
 * reads (direction onboarding → product, ERD 5).
 */
public interface OnboardingProductReadiness {
    /** Called under the onboarding root lock; must not lock product rows (API 8.9). */
    boolean anyBasicReadyProduct(long profileId);
}
