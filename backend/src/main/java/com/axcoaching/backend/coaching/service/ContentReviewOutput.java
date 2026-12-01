package com.axcoaching.backend.coaching.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * W2-3-2(API B14.5 "AI 출력"): 검토 제공자가 돌려준 <b>검증 전</b> 출력
 * {@code {summary, missingInformation, factsToVerify, suggestions:[{originalText, replacementText, reason}]}}.
 *
 * <p>BAZE 경로는 {@link ContentReviewOutputParser#parse}가 모델 응답 JSON을 이 형태로 읽고, mock 경로(W2-3-3)는 결정적 규칙으로
 * 이 레코드를 직접 만든다. 어느 쪽이든 값은 제공자가 준 그대로이며(자르기·trim·정규화 없음) 아직 아무 규칙도 통과하지 않은
 * 상태다. 저장과 결과 적용에는 이 레코드가 아니라 {@link ValidatedContentReview#validate}를 통과한 결과만 쓴다. 그래서 필드에
 * null·빈 값·잘못된 제안이 있어도 이 레코드는 받아 두고, 거절은 검증 단계가 {@code INVALID_AI_OUTPUT}으로 한다.
 *
 * <p>모델은 위치({@code startOffset}·{@code endOffset})·순번·결정·version을 주지 않는다(B14.2 #5). 그런 필드를 담을 자리가
 * 없으므로 mock도 위치를 미리 정할 수 없고, 서버가 검증 단계에서 원문으로 계산한다.
 *
 * @param summary 검토 요약(필수, 검증 전)
 * @param missingInformation 알려 주면 좋은 정보(null 허용, 검증 전)
 * @param factsToVerify 작가가 확인할 사실(null 허용, 검증 전)
 * @param suggestions 치환 제안 목록(검증 전). null은 그대로 두고, 목록이면 변경 불가 복사본으로 고정한다(null 원소 허용)
 */
public record ContentReviewOutput(String summary, String missingInformation, String factsToVerify,
                                  List<Suggestion> suggestions) {

    /** 제안 목록을 호출자가 나중에 바꾸지 못하게 복사한다. null 원소도 검증 단계가 거절하도록 그대로 담는다. */
    public ContentReviewOutput {
        suggestions = suggestions == null ? null : Collections.unmodifiableList(new ArrayList<>(suggestions));
    }

    /**
     * 검증 전 치환 제안 하나: 원문에서 바꿀 부분, 바꿀 문장, 이유. 값은 제공자가 준 그대로다.
     *
     * @param originalText 스냅샷 본문에 그대로 있어야 하는 원문 부분
     * @param replacementText 대체 문장
     * @param reason 바꾸는 이유
     */
    public record Suggestion(String originalText, String replacementText, String reason) {
        /** 로그·예외에 원문과 AI 문장이 남지 않도록 내용을 싣지 않는다. */
        @Override
        public String toString() {
            return "ContentReviewOutput.Suggestion[text omitted]";
        }
    }

    /** 로그·예외에 AI 출력 문구가 남지 않도록 제안 수만 싣는다. */
    @Override
    public String toString() {
        return "ContentReviewOutput[suggestions=" + (suggestions == null ? "null" : suggestions.size()) + ", text omitted]";
    }
}
