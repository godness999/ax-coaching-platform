package com.axcoaching.backend.product.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.global.text.BlankText;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.util.ArrayList;
import java.util.Map;

/** D-IM-05. The service validates selections against the stored requests and applies review transitions. */
public class ImagePatchRequest {
    private String expectedVersion;
    private PatchValue<String> requestPrompt = PatchValue.absent();
    private ReviewChecksPatch reviewChecks;
    private PatchValue<Integer> selectedRequestNo = PatchValue.absent();

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }
    @JsonSetter("requestPrompt") public void setRequestPrompt(String value) { requestPrompt = PatchValue.supplied(value); }
    @JsonSetter(value = "reviewChecks", nulls = Nulls.FAIL)
    public void setReviewChecks(ReviewChecksPatch value) { reviewChecks = value; }
    @JsonSetter("selectedRequestNo")
    public void setSelectedRequestNo(Integer value) { selectedRequestNo = PatchValue.supplied(value); }

    public Command toCommand() {
        long version = ImageVersionRequest.requireVersion(expectedVersion, "expectedVersion");
        String prompt = BlankText.blankToNull(requestPrompt.value());
        Integer selection = selectedRequestNo.value();
        var errors = new ArrayList<ApiError.FieldError>();
        if (prompt != null && (prompt.length() > 1_000 || prompt.codePoints().anyMatch(
                code -> code >= Character.MIN_SURROGATE && code <= Character.MAX_SURROGATE))) {
            errors.add(ProductCreateRequest.fieldError("requestPrompt", "올바른 문자로 1,000자 이하로 입력해 주세요."));
        }
        if (selection != null && (selection < 0 || selection > 2)) {
            errors.add(ProductCreateRequest.fieldError("selectedRequestNo", "0~2 사이의 정수로 입력해 주세요."));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors, Map.of());
        }
        ReviewChecks changes = reviewChecks == null ? null : reviewChecks.toChanges();
        if (!requestPrompt.present() && !selectedRequestNo.present() && changes == null) {
            throw new ApiException(ErrorCode.EMPTY_PATCH);
        }
        return new Command(version, requestPrompt.present() ? PatchValue.supplied(prompt) : PatchValue.absent(),
                changes, selectedRequestNo);
    }

    public record Command(long expectedVersion, PatchValue<String> requestPrompt,
            ReviewChecks reviewChecks, PatchValue<Integer> selectedRequestNo) {}

    /** Null members indicate omitted checks. Supplied values are JSON booleans. */
    public record ReviewChecks(Boolean shape, Boolean pattern, Boolean color, Boolean detail, Boolean lighting) {}

    public static class ReviewChecksPatch {
        private Boolean shape;
        private Boolean pattern;
        private Boolean color;
        private Boolean detail;
        private Boolean lighting;

        @JsonSetter(value = "shape", nulls = Nulls.FAIL) public void setShape(Boolean value) { shape = value; }
        @JsonSetter(value = "pattern", nulls = Nulls.FAIL) public void setPattern(Boolean value) { pattern = value; }
        @JsonSetter(value = "color", nulls = Nulls.FAIL) public void setColor(Boolean value) { color = value; }
        @JsonSetter(value = "detail", nulls = Nulls.FAIL) public void setDetail(Boolean value) { detail = value; }
        @JsonSetter(value = "lighting", nulls = Nulls.FAIL) public void setLighting(Boolean value) { lighting = value; }

        private ReviewChecks toChanges() {
            if (shape == null && pattern == null && color == null && detail == null && lighting == null) {
                return null;
            }
            return new ReviewChecks(shape, pattern, color, detail, lighting);
        }
    }
}
