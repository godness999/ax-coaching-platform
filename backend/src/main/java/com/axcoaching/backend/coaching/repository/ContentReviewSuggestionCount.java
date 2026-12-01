package com.axcoaching.backend.coaching.repository;

/**
 * EP-RV-02의 검토 목록에서 제안 수를 한 번에 읽기 위한 집계 결과다. 제안이 없는 검토는 결과에서 빠진다.
 *
 * @param contentReviewId 제안이 소속된 검토의 ID
 * @param suggestionCount 해당 검토의 제안 수
 */
public record ContentReviewSuggestionCount(Long contentReviewId, long suggestionCount) {}
