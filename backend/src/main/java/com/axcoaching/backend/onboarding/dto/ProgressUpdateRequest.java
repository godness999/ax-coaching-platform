package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.json.PatchValue;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** D-ON-02 partial PUT. Request fields are optional but not nullable (API 7.2). */
public class ProgressUpdateRequest {
    private static final Pattern PATH = Pattern.compile(
            "^/questions(/[A-Za-z0-9_-]{1,80}){0,5}(\\?[A-Za-z0-9_=&-]{0,200})?$");
    private PatchValue<String> lastQuestionPath = PatchValue.absent();
    private PatchValue<Positions> positions = PatchValue.absent();
    private PatchValue<Boolean> brandIntroSeen = PatchValue.absent();

    @JsonSetter("lastQuestionPath") public void setLastQuestionPath(String value) { lastQuestionPath = PatchValue.supplied(value); }
    @JsonSetter("positions") public void setPositions(Positions value) { positions = PatchValue.supplied(value); }
    @JsonSetter("brandIntroSeen") public void setBrandIntroSeen(Boolean value) { brandIntroSeen = PatchValue.supplied(value); }

    public ProgressUpdateCommand toCommand() {
        var errors = new ArrayList<ApiError.FieldError>();
        String path = lastQuestionPath.value();
        if (lastQuestionPath.present() && (path == null || path.length() > 300
                || !path.startsWith("/questions/") || !PATH.matcher(path).matches()
                || path.split("\\?", 2)[0].equals("/questions/welcome"))) {
            OnboardingDtoValidation.error(errors, "lastQuestionPath", "저장할 수 있는 문답 주소가 아니에요.");
        }
        var values = new LinkedHashMap<String, String>();
        if (positions.present()) {
            if (positions.value() == null) OnboardingDtoValidation.error(errors, "positions", "위치 객체를 입력해 주세요.");
            else positions.value().collect(values, errors);
        }
        if (brandIntroSeen.present() && !Boolean.TRUE.equals(brandIntroSeen.value())) {
            OnboardingDtoValidation.error(errors, "brandIntroSeen", "안내 확인은 true만 저장할 수 있어요.");
        }
        if (!lastQuestionPath.present() && !positions.present() && !brandIntroSeen.present()) {
            OnboardingDtoValidation.error(errors, "request", "저장할 항목을 하나 이상 보내 주세요.");
        }
        OnboardingDtoValidation.rejectErrors(errors);
        return new ProgressUpdateCommand(lastQuestionPath, values, brandIntroSeen);
    }

    /** Explicit setters ensure unknown nested keys are rejected by the shared JSON configuration. */
    public static class Positions {
        private PatchValue<String> about = PatchValue.absent();
        private PatchValue<String> start = PatchValue.absent();
        private PatchValue<String> brand = PatchValue.absent();
        private PatchValue<String> design = PatchValue.absent();

        @JsonSetter("ABOUT") public void setAbout(String value) { about = PatchValue.supplied(value); }
        @JsonSetter("START") public void setStart(String value) { start = PatchValue.supplied(value); }
        @JsonSetter("BRAND") public void setBrand(String value) { brand = PatchValue.supplied(value); }
        @JsonSetter("DESIGN") public void setDesign(String value) { design = PatchValue.supplied(value); }

        private void collect(Map<String, String> result, List<ApiError.FieldError> errors) {
            position("ABOUT", about, result, errors);
            position("START", start, result, errors);
            position("BRAND", brand, result, errors);
            position("DESIGN", design, result, errors);
        }

        private static void position(String key, PatchValue<String> input, Map<String, String> result,
                                     List<ApiError.FieldError> errors) {
            if (!input.present()) return;
            String value = input.value();
            // API specifies prefix and length, not query parameter semantics or a route allow-list.
            if (value == null || !value.startsWith("?") || value.length() > 100
                    || OnboardingDtoValidation.hasUnpairedSurrogate(value)) {
                OnboardingDtoValidation.error(errors, "positions." + key, "?로 시작하는 100자 이하 위치를 입력해 주세요.");
            } else result.put(key, value);
        }
    }
}
