package com.axcoaching.backend.writing.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * W3-1 EP-WC-02 {@code CompositionSuggestions}(API B15.4): 제작 작업의 가장 최근 후보 묶음. 아직 묶음이 없으면
 * {@code aiJobId}·{@code createdAt}이 null, {@code candidates}가 빈 배열, {@code sourceChanged}가 false다. ID·version은
 * 10진 문자열, 시각은 UTC. {@code selected}는 저장값이 아니라 작업의 현재 concept와 후보 본문이 같은지로 계산한다.
 * {@code workVersion}은 EP-WC-03의 {@code expectedVersion}으로 보낼 현재 작업 version이다.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record WorkCompositionSuggestionsResponse(String workProjectId, String workVersion, String aiJobId,
                                                 boolean simulated, boolean sourceChanged, String createdAt,
                                                 List<Candidate> candidates) {

    /** 후보 한 개. {@code reason}은 null일 수 있다. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Candidate(String candidateId, int candidateNo, String title, String text, String reason,
                            boolean selected) {}
}
