package com.axcoaching.backend.coaching.entity;

/** 사용자가 검토 제안에 내린 결정이다. DB에는 enum 이름을 문자열로 저장한다. */
public enum SuggestionDecision {
    /** 아직 반영하거나 보류하지 않은 초기 상태다. */
    PENDING,

    /** 사용자가 보류했으며 보류를 풀거나 직접 반영할 수 있다. */
    DEFERRED,

    /** 본문에 반영된 최종 상태로, 연결된 반영 버전과 결정 시각을 보존한다. */
    APPLIED
}
