package com.axcoaching.backend.coaching.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.web.IdempotencyKeys;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** EP-RV-01의 요청 본문이다. 두 10진 문자열만 받으며 그 밖의 JSON 검사는 공통 API 설정에 따른다. */
public record ReviewRequest(String expectedVersion, String contentRevisionId) {
    /** 공통 헤더 검사 후 본문을 검증하고 정규 요청 해시를 계산한다. */
    public ContentReviewAcceptanceCommand toCommand(long documentId, String idempotencyKeyHeader) {
        String key = IdempotencyKeys.require(idempotencyKeyHeader);
        Validated validated = validate();
        String hash = CanonicalJson.sha256Hex(Map.of(
                "method", "POST",
                "path", "/api/documents/" + DecimalStrings.id(documentId) + "/reviews",
                "body", Map.of("expectedVersion", DecimalStrings.version(validated.expectedVersion()),
                        "contentRevisionId", DecimalStrings.id(validated.contentRevisionId()))));
        return new ContentReviewAcceptanceCommand(documentId, validated.expectedVersion(),
                validated.contentRevisionId(), key, hash);
    }

    /** 형식 오류를 먼저 거절하고, 누락·null은 필드별 오류를 모아 422로 알린다. */
    public Validated validate() {
        List<ApiError.FieldError> errors = new ArrayList<>();
        long version = expectedVersion == null ? missing("expectedVersion", errors) : DecimalStrings.version(expectedVersion);
        long revisionId = contentRevisionId == null ? missing("contentRevisionId", errors) : DecimalStrings.id(contentRevisionId);
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors, Map.of());
        }
        return new Validated(version, revisionId);
    }

    /** 필수 값의 오류를 모은다. 반환한 임시 값은 검증 실패 시 호출자에게 전달되지 않는다. */
    private static long missing(String field, List<ApiError.FieldError> errors) {
        errors.add(new ApiError.FieldError(field, ErrorCode.VALIDATION_FAILED.name(), "필수 항목이에요."));
        return 0;
    }

    /** 형식 검사를 끝낸 문서 version과 원문 버전 ID다. 저장 상태 검증은 접수에서 수행한다. */
    public record Validated(long expectedVersion, long contentRevisionId) {}
}
