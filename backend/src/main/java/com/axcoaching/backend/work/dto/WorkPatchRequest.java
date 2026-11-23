package com.axcoaching.backend.work.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.PatchValue;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * API.md 7.2 WorkPatch {@code {expectedVersion!, title?, productId?, context?, concept?, step?}}.
 * Jackson invokes a setter for every supplied key, explicit null included, so omitted (keep) and null
 * (clear) stay distinct. title/productId/context/concept are nullable; step is not (JSON integer 0~3).
 * workType, status and other read-only or unknown keys are rejected by the strict JSON configuration (400).
 */
public class WorkPatchRequest {
    private String expectedVersion;
    private PatchValue<String> title = PatchValue.absent();
    private PatchValue<String> productId = PatchValue.absent();
    private PatchValue<String> context = PatchValue.absent();
    private PatchValue<String> concept = PatchValue.absent();
    private PatchValue<Integer> step = PatchValue.absent();

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }
    @JsonSetter("title") public void setTitle(String value) { title = PatchValue.supplied(value); }
    @JsonSetter("productId") public void setProductId(String value) { productId = PatchValue.supplied(value); }
    @JsonSetter("context") public void setContext(String value) { context = PatchValue.supplied(value); }
    @JsonSetter("concept") public void setConcept(String value) { concept = PatchValue.supplied(value); }
    @JsonSetter("step") public void setStep(Integer value) { step = PatchValue.supplied(value); }

    /**
     * Order: missing expectedVersion 422 → malformed expectedVersion/productId 400 → nothing to change 422
     * EMPTY_PATCH → field rules 422 (all field errors together). Version, product and step-advance checks
     * against the stored row are the service's.
     */
    public WorkPatchCommand toCommand() {
        if (expectedVersion == null) {
            List<ApiError.FieldError> missing = new ArrayList<>();
            WorkDtoValidation.error(missing, "expectedVersion", "필수 항목이에요.");
            WorkDtoValidation.rejectErrors(missing);
        }
        long version = DecimalStrings.version(expectedVersion);
        PatchValue<Long> product = productId.present() && productId.value() != null
                ? PatchValue.supplied(DecimalStrings.id(productId.value()))
                : productId.present() ? PatchValue.supplied(null) : PatchValue.absent();
        if (Stream.of(title, productId, context, concept, step).noneMatch(PatchValue::present)) {
            throw new ApiException(ErrorCode.EMPTY_PATCH);
        }
        List<ApiError.FieldError> errors = new ArrayList<>();
        PatchValue<String> normalizedTitle = text(errors, "title", title, WorkDtoValidation.TITLE_LIMIT);
        PatchValue<String> normalizedContext = text(errors, "context", context, WorkDtoValidation.TEXT_LIMIT);
        PatchValue<String> normalizedConcept = text(errors, "concept", concept, WorkDtoValidation.TEXT_LIMIT);
        if (step.present() && (step.value() == null || step.value() < 0 || step.value() > WorkDtoValidation.MAX_API_STEP)) {
            WorkDtoValidation.error(errors, "step", "0~" + WorkDtoValidation.MAX_API_STEP + " 사이의 단계를 입력해 주세요.");
        }
        WorkDtoValidation.rejectErrors(errors);
        return new WorkPatchCommand(version, normalizedTitle, product, normalizedContext, normalizedConcept, step);
    }

    private static PatchValue<String> text(List<ApiError.FieldError> errors, String field, PatchValue<String> input,
            int maxLength) {
        return input.present()
                ? PatchValue.supplied(WorkDtoValidation.text(errors, field, input.value(), maxLength))
                : PatchValue.absent();
    }
}
