package com.axcoaching.backend.coaching.dto;

import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.PatchValue;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.util.ArrayList;
import java.util.List;

/**
 * W2 EP-RV-04 본문 {@code SuggestionDecision {expectedVersion!, decision}}(API B14.3·B14.4)이다. 같은 이름의 enum
 * {@link SuggestionDecision}(저장 상태)과 구분하려고 요청 DTO는 {@code ...Request}로 부른다(다른 요청 DTO와 같은 규칙).
 *
 * <p>PATCH 성격이라 {@code decision}의 <b>생략</b>과 <b>명시적 null</b>을 구분한다. Jackson은 키가 있으면 null이어도 setter를
 * 부르므로 {@link PatchValue}로 둘을 나눈다. 알 수 없는 필드·중복 키·문자열이 아닌 JSON 값은 공통 엄격 JSON 설정이 400으로
 * 거절한다.
 *
 * <p>판정 순서: {@code expectedVersion} 형식 오류 400 → 필드 규칙 422 {@code VALIDATION_FAILED}({@code expectedVersion}
 * 누락·null, {@code decision} null·허용되지 않은 값을 함께 모음) → {@code decision} 생략 422 {@code EMPTY_PATCH}.
 * 프로필·작업 PATCH와 같은 순서이며 그래서 {@code expectedVersion}이 없으면 {@code decision} 생략보다 이 오류가 먼저다.
 * {@code APPLIED}는 본문 반영(EP-RV-05)으로만 생기므로 이 경로에서는 허용하지 않는다. 대소문자는 구분한다. 제안의
 * version 비교·반영 여부·no-op은 서비스의 몫이다.
 */
public class SuggestionDecisionRequest {
    private String expectedVersion;
    private PatchValue<String> decision = PatchValue.absent();

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }
    @JsonSetter("decision") public void setDecision(String value) { decision = PatchValue.supplied(value); }

    /** 위 순서대로 검사하고, 통과하면 서비스에 넘길 명령을 만든다. */
    public SuggestionDecisionCommand toCommand() {
        List<ApiError.FieldError> errors = new ArrayList<>();
        long version = 0;
        if (expectedVersion == null) {
            ReviewDtoValidation.error(errors, "expectedVersion", "필수 항목이에요.");
        } else {
            version = DecimalStrings.version(expectedVersion);
        }
        SuggestionDecision parsed = null;
        if (decision.present()) {
            parsed = parseDecision(decision.value(), errors);
        }
        ReviewDtoValidation.rejectErrors(errors);
        if (!decision.present()) {
            throw new ApiException(ErrorCode.EMPTY_PATCH);
        }
        return new SuggestionDecisionCommand(version, parsed);
    }

    /** null과 {@code PENDING}·{@code DEFERRED}가 아닌 문자열(APPLIED 포함)은 오류로 모으고 null을 돌려준다. */
    private static SuggestionDecision parseDecision(String value, List<ApiError.FieldError> errors) {
        if (value == null) {
            ReviewDtoValidation.error(errors, "decision", "null일 수 없어요.");
            return null;
        }
        return switch (value) {
            case "PENDING" -> SuggestionDecision.PENDING;
            case "DEFERRED" -> SuggestionDecision.DEFERRED;
            default -> {
                ReviewDtoValidation.error(errors, "decision", "PENDING 또는 DEFERRED만 보낼 수 있어요.");
                yield null;
            }
        };
    }
}
