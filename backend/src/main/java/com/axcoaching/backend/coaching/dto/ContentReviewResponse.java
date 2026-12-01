package com.axcoaching.backend.coaching.dto;

import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;
import java.util.Set;

/**
 * W2-2-2(API B14.4) {@code ContentReview(W2)}: 상품 소개글의 한 버전을 AI가 검토한 결과 하나다. EP-RV-02 목록의 항목이자
 * EP-RV-03 상세의 {@code review}다.
 *
 * <p>직렬화 규칙: 모든 필드를 쓰며 null도 생략하지 않는다({@code missingInformation}·{@code factsToVerify}). ID는 10진 문자열,
 * {@code sourceRevisionNo}·{@code suggestionCount}는 JSON 정수, 시각은 UTC 마이크로초 6자리다. 저장된 요약·부족한 정보·확인할
 * 사실 문구는 공백·줄바꿈을 포함해 저장된 그대로 돌려준다.
 *
 * <p>책임 경계: {@code contentDocumentId}·{@code sourceRevisionNo}는 서비스가 읽어 넘긴 원문 버전에서 옮겨 적을 뿐이고,
 * {@code suggestionCount}·{@code simulated}·{@code isCurrentRevision}·{@code sourceChanged}는 서비스가 한 읽기 스냅샷에서
 * 계산한 {@link Derived}를 그대로 쓴다. 이 DTO는 DB를 조회하거나 파생값을 계산하지 않으며, 넘겨받은 값끼리 맞지 않으면
 * (다른 버전·저장 전 행·상품 소개글이 아닌 원문) {@link IllegalStateException}으로 알려 500이 되게 한다.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ContentReviewResponse(
        String contentReviewId, String contentDocumentId, String contentRevisionId, int sourceRevisionNo,
        String aiJobId, String summary, String missingInformation, String factsToVerify, int suggestionCount,
        boolean simulated, boolean isCurrentRevision, boolean sourceChanged, String createdAt) {

    /** 검토 원문이 될 수 있는 상품 소개글 버전 유형(B14.3 EP-RV-01). 문답 결과용 {@code COMPOSED}는 들어올 수 없다. */
    private static final Set<RevisionSourceType> REVIEWABLE = Set.of(
            RevisionSourceType.MANUAL_EDIT, RevisionSourceType.AI_GENERATED, RevisionSourceType.REVIEW_APPLIED);

    /**
     * 서비스가 계산해 넘기는 파생값 묶음이다(B14.4). 영속 컬럼이 아니므로 요청마다 다시 계산한다.
     *
     * @param suggestionCount   이 검토의 제안 수(0~3). 범위를 벗어나면 저장 데이터 불일치다
     * @param simulated         검토 작업의 제공자가 {@code mock}이면 true
     * @param isCurrentRevision 지금 문서의 현재 글이 이 검토의 원문 버전이면 true
     * @param sourceChanged     검토 작업 스냅샷의 {@code inputHash}가 지금 입력의 해시와 다르면 true
     */
    public record Derived(int suggestionCount, boolean simulated, boolean isCurrentRevision, boolean sourceChanged) {
        /** 제안 수는 V9 순번 CHECK(1~3)와 UNIQUE로 0~3이어야 하며, 벗어나면 숨기지 않고 오류로 알린다. */
        public Derived {
            if (suggestionCount < 0 || suggestionCount > 3) {
                throw new IllegalStateException("review has " + suggestionCount + " suggestions, expected 0~3");
            }
        }
    }

    /**
     * 저장된 검토와 그 원문 버전, 서비스의 파생값으로 응답을 만든다.
     *
     * @param review  저장된 검토(ID 발급됨)
     * @param source  검토가 가리키는 원문 버전. 문서 ID와 버전 번호를 여기서 옮겨 적는다
     * @param derived 서비스가 계산한 파생값
     * @throws IllegalStateException 저장 전 행, 검토가 가리키지 않는 버전, 문서 없는 버전, 상품 소개글이 아닌 유형
     */
    public static ContentReviewResponse from(ContentReview review, ContentRevision source, Derived derived) {
        Objects.requireNonNull(review, "review");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(derived, "derived");
        Long reviewId = review.getContentReviewId();
        if (reviewId == null) {
            throw new IllegalStateException("review is not persisted");
        }
        Long sourceId = source.getContentRevisionId();
        // 검토의 원문 ID와 넘겨받은 버전이 같아야 문서 ID·버전 번호를 그 버전에서 옮겨 적을 수 있다.
        if (sourceId == null || !sourceId.equals(review.getContentRevisionId())) {
            throw new IllegalStateException("review " + reviewId + " does not review version " + sourceId);
        }
        if (!REVIEWABLE.contains(source.getSourceType())) {
            throw new IllegalStateException("review " + reviewId + " source has type " + source.getSourceType()
                    + ", not product description text");
        }
        ContentDocument document = source.getContentDocument();
        if (document == null || document.getContentDocumentId() == null || source.getRevisionNo() == null) {
            throw new IllegalStateException("review " + reviewId + " source version has no document or number");
        }
        return new ContentReviewResponse(
                DecimalStrings.id(reviewId),
                DecimalStrings.id(document.getContentDocumentId()),
                DecimalStrings.id(sourceId),
                source.getRevisionNo(),
                DecimalStrings.id(review.getAiJobId()),
                review.getSummary(),
                review.getMissingInformation(),
                review.getFactsToVerify(),
                derived.suggestionCount(),
                derived.simulated(),
                derived.isCurrentRevision(),
                derived.sourceChanged(),
                UtcTimestamps.format(review.getCreatedAt()));
    }
}
