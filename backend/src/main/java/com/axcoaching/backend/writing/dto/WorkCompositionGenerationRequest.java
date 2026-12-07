package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.web.IdempotencyKeys;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * W3-1 EP-WC-01 본문 {@code {expectedVersion!}}(API B15.3): 작가가 본 제작 작업의 version. 그 밖의 필드(제공자·모델·
 * 프롬프트·추가 지시 등)는 공통 엄격 JSON 설정으로 400이다. 순서는 EP-WR-05와 같다: 경로 ID 400 → {@code Idempotency-Key}
 * 400 → {@code expectedVersion} 형식 400 / 누락·null 422. 요청 해시는 파싱한 값으로 만든다.
 */
public record WorkCompositionGenerationRequest(String expectedVersion) {

    public WorkCompositionGenerationCommand toCommand(long workProjectId, String idempotencyKeyHeader) {
        String idempotencyKey = IdempotencyKeys.require(idempotencyKeyHeader);
        List<ApiError.FieldError> errors = new ArrayList<>();
        long version = WritingDtoValidation.version(expectedVersion, errors);
        WritingDtoValidation.rejectErrors(errors);
        return new WorkCompositionGenerationCommand(workProjectId, version, idempotencyKey,
                requestHash(workProjectId, version));
    }

    /** {@code {"body":{"expectedVersion":"<n>"},"method":"POST","path":"/api/work-projects/<id>/composition-generations"}}의 SHA-256. */
    public static String requestHash(long workProjectId, long expectedVersion) {
        return CanonicalJson.sha256Hex(Map.of(
                "method", "POST",
                "path", "/api/work-projects/" + DecimalStrings.id(workProjectId) + "/composition-generations",
                "body", Map.of("expectedVersion", DecimalStrings.version(expectedVersion))));
    }

    /** 검증을 마친 EP-WC-01 입력. */
    public record WorkCompositionGenerationCommand(long workProjectId, long expectedVersion, String idempotencyKey,
                                                   String requestHash) {}
}
