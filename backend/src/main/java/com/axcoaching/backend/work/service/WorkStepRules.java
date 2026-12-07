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
 * {@link #requireReadyForProductDescription} applies the same rules to the stored draft for W1 EP-WR-12.
 */
public final class WorkStepRules {
    /** The last stored step of the preparation (구성 방향); the product description starts after it. */
    static final int LAST_PREPARATION_STEP = 3;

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

    /**
     * W1 EP-WR-12 (API B13.4) creation conditions after the work type, on the <b>stored</b> draft (no merge):
     * the step 0 product rule first (422 PRODUCT_NOT_READY; {@code product} is the work's product read with a
     * shared lock, null when the work has none), then the stored {@code step} must be 3 and title, context
     * and concept must not be blank, every missing one reported together (422 WORK_STEP_INCOMPLETE with
     * {@code step}/{@code title}/{@code context}/{@code concept} field errors). The D-WK-04 step range is not
     * widened: the document is the body step itself.
     */
    public static void requireReadyForProductDescription(WorkProject.Draft stored, Product product) {
        if (!productReady(stored, product)) {
            throw new ApiException(ErrorCode.PRODUCT_NOT_READY);
        }
        List<ApiError.FieldError> missing = new ArrayList<>();
        if (stored.step() != LAST_PREPARATION_STEP) {
            missing.add(missing("step", "구성 방향까지 저장한 뒤 본문을 시작해 주세요."));
        }
        if (BlankText.isBlank(stored.title())) {
            missing.add(missing("title", "작업 이름을 적어 주세요."));
        }
        if (BlankText.isBlank(stored.context())) {
            missing.add(missing("context", "가장 전하고 싶은 이야기를 한 문장만 알려주세요."));
        }
        if (BlankText.isBlank(stored.concept())) {
            missing.add(missing("concept", "구성을 하나 고르거나 직접 적어 주세요."));
        }
        if (!missing.isEmpty()) {
            throw new ApiException(ErrorCode.WORK_STEP_INCOMPLETE, missing, Map.of());
        }
    }

    /**
     * W3-1 EP-WC-01(API B15.3): 구성 제안은 3단계(구성 방향)의 입력이므로 저장된 작업이 0~2단계를 마쳤어야 한다.
     * 상품 규칙(422 PRODUCT_NOT_READY) 뒤 작업 이름·전하고 싶은 이야기를 함께 확인한다(422 WORK_STEP_INCOMPLETE).
     * 저장된 {@code step}·{@code concept}는 보지 않는다(구성 방향을 비운 채 제안을 받는 것이 기본 흐름).
     */
    public static void requireReadyForComposition(WorkProject.Draft stored, Product product) {
        requireStepsBefore(LAST_PREPARATION_STEP, stored, product);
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
