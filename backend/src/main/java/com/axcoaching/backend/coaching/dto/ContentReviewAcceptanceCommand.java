package com.axcoaching.backend.coaching.dto;

import java.util.Objects;

/** EP-RV-01 요청의 검증된 식별자, 멱등 키, 정규 요청 해시를 접수 서비스에 전달한다. */
public record ContentReviewAcceptanceCommand(long documentId, long expectedVersion, long contentRevisionId,
                                             String idempotencyKey, String requestHash) {
    /** 내부 호출에서도 접수에 필요한 값이 빠지거나 범위를 벗어나지 않게 한다. */
    public ContentReviewAcceptanceCommand {
        if (documentId < 1 || contentRevisionId < 1 || expectedVersion < 0) {
            throw new IllegalArgumentException("Invalid review target");
        }
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(requestHash, "requestHash");
    }
}
