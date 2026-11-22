package com.axcoaching.backend.profile.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.global.text.BlankText;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * API.md 7.2 {@code ProfilePatch} for D-PF-02 (wire shape only).
 *
 * <p>Parsing (400 INVALID_REQUEST via the shared strict JSON configuration): unknown and read-only
 * fields ({@code creatorProfileId}, {@code version}, {@code createdAt}, {@code updatedAt}),
 * duplicate keys, non-string text, non-integer {@code activityYears}, numeric {@code expectedVersion}.
 * Each optional field starts absent; its setter marks it supplied, even with null.
 *
 * <p>{@link #toCommand()} applies the stateless rules in this order: expectedVersion format (400),
 * field rules (422 VALIDATION_FAILED, all field errors together), empty patch (422 EMPTY_PATCH).
 * Length limits are checked after blank → null, on the value that would be stored.
 */
public class ProfilePatchRequest {
    static final int TEXT_MAX_UTF16 = 5_000;
    static final int TEXT_MAX_UTF8_BYTES = 60_000;
    /** Current map tiles in frontend/src/app/regionMap.js. DB CHECK stays A~Z (ERD 4.1). */
    static final String REGION_CODES = "ABCDEFGHIJKLMNOPQ";
    private static final String FIELD_ERROR = ErrorCode.VALIDATION_FAILED.name();

    private String expectedVersion;
    private PatchValue<String> creatorName = PatchValue.absent();
    private PatchValue<String> workField = PatchValue.absent();
    private PatchValue<String> representativeWorks = PatchValue.absent();
    private PatchValue<String> productionMethod = PatchValue.absent();
    private PatchValue<String> workshopName = PatchValue.absent();
    private PatchValue<Integer> activityYears = PatchValue.absent();
    private PatchValue<String> region = PatchValue.absent();
    private PatchValue<String> regionCode = PatchValue.absent();
    private PatchValue<String> referenceLink = PatchValue.absent();
    private PatchValue<String> careerDescription = PatchValue.absent();
    private PatchValue<String> introduction = PatchValue.absent();

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }
    @JsonSetter("creatorName") public void setCreatorName(String value) { creatorName = PatchValue.supplied(value); }
    @JsonSetter("workField") public void setWorkField(String value) { workField = PatchValue.supplied(value); }
    @JsonSetter("representativeWorks") public void setRepresentativeWorks(String value) { representativeWorks = PatchValue.supplied(value); }
    @JsonSetter("productionMethod") public void setProductionMethod(String value) { productionMethod = PatchValue.supplied(value); }
    @JsonSetter("workshopName") public void setWorkshopName(String value) { workshopName = PatchValue.supplied(value); }
    @JsonSetter("activityYears") public void setActivityYears(Integer value) { activityYears = PatchValue.supplied(value); }
    @JsonSetter("region") public void setRegion(String value) { region = PatchValue.supplied(value); }
    @JsonSetter("regionCode") public void setRegionCode(String value) { regionCode = PatchValue.supplied(value); }
    @JsonSetter("referenceLink") public void setReferenceLink(String value) { referenceLink = PatchValue.supplied(value); }
    @JsonSetter("careerDescription") public void setCareerDescription(String value) { careerDescription = PatchValue.supplied(value); }
    @JsonSetter("introduction") public void setIntroduction(String value) { introduction = PatchValue.supplied(value); }

    public ProfilePatchCommand toCommand() {
        List<ApiError.FieldError> errors = new ArrayList<>();
        long version = 0;
        if (expectedVersion == null) {
            errors.add(error("expectedVersion", "필수 항목이에요."));
        } else {
            version = DecimalStrings.version(expectedVersion); // malformed → 400 INVALID_REQUEST
        }
        var command = new ProfilePatchCommand(version,
                text(errors, "creatorName", creatorName, 100, false),
                text(errors, "workField", workField, 200, false),
                text(errors, "representativeWorks", representativeWorks, TEXT_MAX_UTF16, true),
                text(errors, "productionMethod", productionMethod, TEXT_MAX_UTF16, true),
                text(errors, "workshopName", workshopName, 150, false),
                activityYears(errors),
                text(errors, "region", region, 150, false),
                regionCode(errors),
                text(errors, "referenceLink", referenceLink, 500, false),
                text(errors, "careerDescription", careerDescription, TEXT_MAX_UTF16, true),
                text(errors, "introduction", introduction, TEXT_MAX_UTF16, true));
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors, Map.of());
        }
        boolean anyField = Stream.of(creatorName, workField, representativeWorks, productionMethod, workshopName,
                activityYears, region, regionCode, referenceLink, careerDescription, introduction)
                .anyMatch(PatchValue::present);
        if (!anyField) {
            throw new ApiException(ErrorCode.EMPTY_PATCH);
        }
        return command;
    }

    private static PatchValue<String> text(List<ApiError.FieldError> errors, String field, PatchValue<String> input,
                                           int maxUtf16, boolean textColumn) {
        if (!input.present()) return input;
        String value = BlankText.blankToNull(input.value());
        if (value != null) {
            if (hasUnpairedSurrogate(value)) {
                errors.add(error(field, "올바르지 않은 문자가 포함되어 있어요."));
            } else if (value.length() > maxUtf16
                    || textColumn && value.getBytes(StandardCharsets.UTF_8).length > TEXT_MAX_UTF8_BYTES) {
                errors.add(error(field, maxUtf16 + "자 이하로 입력해 주세요."));
            }
        }
        return PatchValue.supplied(value);
    }

    private PatchValue<Integer> activityYears(List<ApiError.FieldError> errors) {
        Integer value = activityYears.value();
        if (activityYears.present() && value != null && (value < 1 || value > 99)) {
            errors.add(error("activityYears", "1~99 사이의 정수로 입력해 주세요."));
        }
        return activityYears;
    }

    private PatchValue<String> regionCode(List<ApiError.FieldError> errors) {
        if (!regionCode.present()) return regionCode;
        String value = BlankText.blankToNull(regionCode.value());
        if (value != null && (value.length() != 1 || REGION_CODES.indexOf(value.charAt(0)) < 0)) {
            errors.add(error("regionCode", "지도에 있는 지역 코드가 아니에요."));
        }
        return PatchValue.supplied(value);
    }

    /** Unpaired UTF-16 surrogates cannot be stored as utf8mb4 without silent replacement. */
    private static boolean hasUnpairedSurrogate(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(i + 1))) return true;
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return true;
            }
        }
        return false;
    }

    private static ApiError.FieldError error(String field, String message) {
        return new ApiError.FieldError(field, FIELD_ERROR, message);
    }
}
