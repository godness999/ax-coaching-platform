package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.service.AiJobUsage;
import java.util.List;
import java.util.Objects;

/**
 * W3-1 구성 제안 제공자(API B15.5): 서버 안 모의 템플릿 또는 BAZE Gateway. 접수 때 {@link #provider()}·
 * {@link #currentModelName()}·{@link #promptVersion()}를 작업에 기록하고, 실행은 기록된 값으로 고른다
 * ({@link WorkCompositionProviders}). 공통 결과 규칙은 {@link WorkCompositionOutput#validate}가 모든 제공자에 똑같이 적용한다.
 */
interface WorkCompositionProvider {

    String provider();

    String promptVersion();

    String currentModelName();

    /** 고정 스냅샷 값만으로 후보를 만든다. 트랜잭션 밖, 외부 호출 최대 1회, 재시도 없음. */
    Result compose(ProductDescriptionInputs inputs, String modelName);

    /** 후보 한 개. {@code reason}은 null일 수 있다(검증 전 원본 값). */
    record Candidate(String title, String text, String reason) {}

    /** 제공자 결과와 보고된 토큰 수. */
    record Result(List<Candidate> candidates, AiJobUsage usage) {
        public Result {
            candidates = candidates == null ? null : List.copyOf(candidates);
            usage = Objects.requireNonNullElse(usage, AiJobUsage.NONE);
        }
    }
}
