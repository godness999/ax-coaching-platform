
package com.axcoaching.backend.global.error;

public enum ErrorCode {
    AUTHENTICATION_REQUIRED(401, "로그인이 필요해요."),
    INVALID_CREDENTIALS(401, "아이디 또는 비밀번호를 확인해 주세요."),
    CSRF_INVALID(403, "보안 토큰을 다시 받아 주세요."),
    OWNERSHIP_CHECK_REQUIRED(403, "이 기능은 계정별 데이터 분리를 준비하고 있어요."),
    LOGIN_ID_TAKEN(409, "이미 사용 중인 아이디예요."),
    ALREADY_AUTHENTICATED(409, "먼저 로그아웃해 주세요."),
    SESSION_CONTEXT_CHANGED(409, "로그인 상태가 바뀌었어요. 다시 확인해 주세요."),
    AUTH_RATE_LIMITED(429, "요청이 많아요. 잠시 후 다시 시도해 주세요."),
    INVALID_REQUEST(400, "요청 형식을 확인해 주세요."),
    RESOURCE_NOT_FOUND(404, "요청한 자료를 찾을 수 없어요."),
    VERSION_CONFLICT(409, "다른 곳에서 먼저 저장했어요. 최신 내용을 확인해 주세요."),
    IDEMPOTENCY_KEY_REUSED(409, "같은 요청 키로 다른 요청을 보냈어요. 새로 시도해 주세요."),
    RESOURCE_ARCHIVED(409, "숨긴 상품은 수정할 수 없어요."),
    AI_JOB_IN_PROGRESS(409, "이 항목의 후보를 준비하고 있어요. 끝난 뒤 다시 시도해 주세요."),
    CANDIDATE_NOT_CURRENT(409, "지금 보이는 후보가 아니에요. 최신 후보를 확인해 주세요."),
    CHECKPOINT_INPUT_CHANGED(409, "정리를 만든 뒤 내용이 바뀌었어요. 정리를 다시 확인해 주세요."),
    CHECKPOINT_NOT_BUILT(409, "아직 정리가 준비되지 않았어요. 정리를 먼저 만들어 주세요."),
    /** W1 (API B13.3): the work draft's current product is not the product its description was written for. */
    WORK_PRODUCT_CHANGED(409, "작업의 상품이 바뀌어 이 글을 이어 쓸 수 없어요. 작업의 상품을 확인해 주세요."),
    /** W1 EP-WR-10 (API B13.7): the document has no current text to confirm. */
    DOCUMENT_EMPTY(409, "확정할 글이 아직 없어요. 본문을 먼저 저장해 주세요."),
    /** W1 EP-WR-10 (API B13.7): the version on screen is no longer the document's current text. */
    CURRENT_REVISION_CHANGED(409, "현재 글이 바뀌었어요. 최신 글을 확인한 뒤 다시 확정해 주세요."),
    /** W2 EP-RV-05 (API B14.4): the product, workshop or brand inputs changed after the review was made. */
    REVIEW_SOURCE_CHANGED(409, "검토한 뒤 상품·공방 정보가 바뀌었어요. 다시 검토를 받아 주세요."),
    /** W2 EP-RV-04·05 (API B14.4): a suggestion is already applied, or the request differs from the one that applied it. */
    SUGGESTION_ALREADY_APPLIED(409, "이미 반영한 제안이 있어요. 검토 내용을 다시 확인해 주세요."),
    REQUEST_TOO_LARGE(413, "요청 내용이 너무 커요."),
    FILE_TOO_LARGE(413, "사진 파일이 너무 커요."),
    UNSUPPORTED_MEDIA_TYPE(415, "지원하지 않는 요청 형식이에요."),
    VALIDATION_FAILED(422, "입력 내용을 확인해 주세요."),
    EMPTY_PATCH(422, "변경할 항목을 보내 주세요."),
    INVALID_IMAGE(422, "사진 파일을 열 수 없거나 해상도 제한을 넘었어요."),
    IMAGE_LIMIT_EXCEEDED(422, "상품 사진은 최대 10장까지 올릴 수 있어요."),
    PHOTO_REVIEW_INCOMPLETE(422, "사진 검수 항목을 모두 확인해 주세요."),
    PREREQUISITE_NOT_READY(422, "앞 단계를 먼저 마쳐 주세요."),
    STAGE_NOT_READY(422, "이 단계의 내용을 먼저 채워 주세요."),
    PRODUCT_NOT_READY(422, "소개할 상품을 고르고 상품의 소재와 가격을 먼저 보완해 주세요."),
    WORK_STEP_INCOMPLETE(422, "앞 단계의 필수 항목을 먼저 채워 주세요."),
    CANDIDATE_NOT_SELECTED(422, "선택한 후보만 고칠 수 있어요."),
    CHOICE_NOT_SELECTED(422, "확정할 후보를 먼저 골라 주세요."),
    INPUT_TOO_LARGE(422, "생성에 쓸 입력이 너무 길어요."),
    /** W1 EP-WR-05 (API B13.4, B2.3): the stored product lacks its name or every descriptive field. */
    INSUFFICIENT_INPUT(422, "소개글을 만들 상품 정보가 부족해요. 상품 정보를 먼저 보완해 주세요."),
    /** W1 EP-WR-09 (API B13.7): only an AI draft from the history can be selected as the current text. */
    REVISION_NOT_AI_GENERATED(422, "AI 초안만 현재 글로 고를 수 있어요."),
    /** W2 EP-RV-05 (API B14.3 step 10, B14.4): a stored suggestion range no longer matches the review's source text. */
    SUGGESTION_RANGE_INVALID(422, "제안이 원문과 맞지 않아 반영하지 못했어요."),
    AI_RATE_LIMITED(429, "요청이 많아요. 잠시 후 다시 시도해 주세요."),
    /** Purpose-neutral (onboarding candidates and W1 product descriptions share it). */
    AI_NOT_CONFIGURED(503, "AI 생성 기능이 설정되지 않았어요."),
    AI_QUEUE_FULL(503, "준비 중인 작업이 많아요. 잠시 후 다시 시도해 주세요."),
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
