package com.axcoaching.backend.onboarding.service;

/**
 * Narrow read contract for API 8.2 PRODUCTS readiness ("basicReady 상품이 하나 이상": name and material
 * not blank, price > 0), used by the DESIGN generation prerequisite (D-CH-02) and later by checkpoints and
 * D-ON-01. Implemented when the product unit exists (adapter in onboarding over the product domain's read
 * service, keeping the onboarding → product direction, ERD 5).
 *
 * <p><b>No implementation exists yet.</b> Until it is integrated, a DESIGN generation request that passes
 * every other prerequisite fails with an internal error instead of guessing "not ready" or "ready".
 */
public interface OnboardingProductReadiness {
    /** Called under the onboarding root lock; must not lock product rows (API 8.9). */
    boolean anyBasicReadyProduct();
}
