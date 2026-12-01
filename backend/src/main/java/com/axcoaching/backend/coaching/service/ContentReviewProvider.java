package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.ai.service.AiJobUsage;
import java.util.Objects;

/** 상품 소개글 검토 제공자 계약. 접수에 필요한 메타데이터와 고정된 스냅샷의 실행 결과를 제공한다. */
public interface ContentReviewProvider {
    /** 접수 시 기록할 제공자 이름. 응답의 simulated는 기존 AiJob이 이 이름에서 파생한다. */
    String provider();

    /** 접수 시 기록할 검토 템플릿 또는 프롬프트 버전. */
    String promptVersion();

    /** 새 검토 작업에 기록할 모델 이름. */
    String currentModelName();

    /**
     * 접수 때 고정한 스냅샷과 모델 이름으로 실행한다. 이후 출처를 조회하거나 결과를 저장하지 않는다.
     * 실행 구조에서 기록된 제공자와 프롬프트 버전을 확인한 뒤 호출하며, 출력 검증 실패는
     * {@link com.axcoaching.backend.ai.service.AiJobFailure}의 INVALID_AI_OUTPUT으로 전파한다.
     */
    Result review(ContentReviewSnapshot snapshot, String modelName);

    /** 공통 검증을 거친 업무 결과와 제공자가 보고한 실행 사용량. 사용량 미보고는 {@link AiJobUsage#NONE}이다. */
    record Result(ValidatedContentReview review, AiJobUsage usage) {
        /** 두 값의 존재를 확인해 검증 결과와 사용량을 각각 전달할 수 있게 한다. */
        public Result {
            Objects.requireNonNull(review, "review");
            Objects.requireNonNull(usage, "usage");
        }
    }
}
