package com.axcoaching.backend.global.error;

public enum ErrorCode {
    INVALID_REQUEST(400, "요청 형식을 확인해 주세요."),
    RESOURCE_NOT_FOUND(404, "요청한 자료를 찾을 수 없어요."),
    VERSION_CONFLICT(409, "다른 곳에서 먼저 저장했어요. 최신 내용을 확인해 주세요."),
    IDEMPOTENCY_KEY_REUSED(409, "이미 다른 요청에 사용한 키예요."),
    RESOURCE_ARCHIVED(409, "숨긴 상품은 수정할 수 없어요."),
    REQUEST_TOO_LARGE(413, "요청 내용이 너무 커요."),
    UNSUPPORTED_MEDIA_TYPE(415, "지원하지 않는 요청 형식이에요."),
    VALIDATION_FAILED(422, "입력 내용을 확인해 주세요."),
    EMPTY_PATCH(422, "변경할 항목을 보내 주세요."),
    INITIALIZATION_REQUIRED(503, "초기 자료 준비가 필요해요."),
    SERVICE_UNAVAILABLE(503, "잠시 후 다시 시도해 주세요."),
    INTERNAL_ERROR(500, "처리 중 오류가 발생했어요.");

    public final int status;
    public final String message;

    ErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
