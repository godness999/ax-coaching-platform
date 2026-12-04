package com.axcoaching.backend.global.error;

import java.util.List;
import java.util.Map;

/**
 * Only client-safe, contract-defined details belong here; never pass exception messages. Detail keys keep
 * the given order and must not be null; a detail value may be null where the contract names a nullable
 * value (e.g. {@code WORK_PRODUCT_CHANGED.details.workProductId} of a work draft without a product).
 *
 * <p>W2-4-2A: 값은 문자열, null, 문자열 배열({@code List<String>}, 예: {@code SUGGESTION_ALREADY_APPLIED}의
 * {@code suggestionIds})만 허용한다(그 밖의 타입은 {@link IllegalArgumentException}). 생성자는 {@code Map<String,?>}를
 * 받아 기존 {@code Map<String,String>} 호출부를 그대로 받고, {@link #details()}는 값 검사·방어적 복사를 마친
 * 변경 불가 {@code Map<String,Object>}를 돌려준다(규칙은 {@link ErrorDetails}).
 */
public final class ApiException extends RuntimeException {
    private final ErrorCode code;
    private final List<ApiError.FieldError> fieldErrors;
    private final Map<String, Object> details;

    public ApiException(ErrorCode code) {
        this(code, List.of(), Map.of());
    }

    /**
     * @param details 오류 details. 값은 문자열·null·문자열 배열만 가능하며 전달한 Map·List는 복사된다
     * @throws IllegalArgumentException 허용하지 않는 값 타입
     */
    public ApiException(ErrorCode code, List<ApiError.FieldError> fieldErrors, Map<String, ?> details) {
        super(code.message);
        this.code = code;
        this.fieldErrors = List.copyOf(fieldErrors);
        this.details = ErrorDetails.copyOf(details);
    }

    public ErrorCode code() { return code; }
    public List<ApiError.FieldError> fieldErrors() { return fieldErrors; }
    public Map<String, Object> details() { return details; }
}
