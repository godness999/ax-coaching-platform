package com.axcoaching.backend.work.service;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.work.entity.WorkProject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * API 6.8 / 8.8 step-advance check, the server copy of the frontend {@code workStepError}. Called only when
 * the requested step is larger than the stored one ("다음으로"); same-step and backward saves are temporary
 * saves without required values. Every step before {@code targetStep} is checked on the merged state.
 */
final class WorkStepRules {
    private WorkStepRules() {}

    /**
     * Step 0 first: a selected, not archived product with a material and a positive price (the product name is
     * not required here, unlike {@code basicReady}) → 422 PRODUCT_NOT_READY. Then the later required values
     * together → 422 WORK_STEP_INCOMPLETE with fieldErrors: step 1 title, step 2 context, step 3 concept
     * (only reachable once step 4 exists; the API accepts 0~3).
     */
    static void requireStepsBefore(int targetStep, WorkProject.Draft merged, Product product) {
        if (targetStep > 0 && !productReady(merged, product)) {
            throw new ApiException(ErrorCode.PRODUCT_NOT_READY);
        }
        List<ApiError.FieldError> missing = new ArrayList<>();
        if (targetStep > 1 && BlankText.isBlank(merged.title())) {
            missing.add(missing("title", "작업 이름을 적어 주세요."));
        }
        if (targetStep > 2 && BlankText.isBlank(merged.context())) {
            missing.add(missing("context", "가장 전하고 싶은 이야기를 한 문장만 알려주세요."));
        }
        if (targetStep > 3 && BlankText.isBlank(merged.concept())) {
            missing.add(missing("concept", "구성을 하나 고르거나 직접 적어 주세요."));
        }
        if (!missing.isEmpty()) {
            throw new ApiException(ErrorCode.WORK_STEP_INCOMPLETE, missing, Map.of());
        }
    }

    private static boolean productReady(WorkProject.Draft merged, Product product) {
        return merged.productId() != null && product != null && product.getArchivedAt() == null
                && !BlankText.isBlank(product.content().material())
                && product.content().price() != null && product.content().price().signum() > 0;
    }

    private static ApiError.FieldError missing(String field, String message) {
        return new ApiError.FieldError(field, ErrorCode.WORK_STEP_INCOMPLETE.name(), message);
    }
}
