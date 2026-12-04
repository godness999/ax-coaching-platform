package com.axcoaching.backend.coaching.dto;

import com.axcoaching.backend.coaching.entity.SuggestionDecision;

/**
 * 검증을 마친 EP-RV-04 입력이다({@link SuggestionDecisionRequest#toCommand()}). 경로의 검토·제안 ID는 컨트롤러가 따로 넘긴다.
 * 결정은 {@code PENDING}·{@code DEFERRED}만 가능하며 {@code APPLIED}는 이 경로로 만들 수 없다.
 */
public record SuggestionDecisionCommand(long expectedVersion, SuggestionDecision decision) {
    public SuggestionDecisionCommand {
        if (expectedVersion < 0) throw new IllegalArgumentException("expectedVersion must be >= 0");
        if (decision != SuggestionDecision.PENDING && decision != SuggestionDecision.DEFERRED) {
            throw new IllegalArgumentException("decision must be PENDING or DEFERRED");
        }
    }
}
