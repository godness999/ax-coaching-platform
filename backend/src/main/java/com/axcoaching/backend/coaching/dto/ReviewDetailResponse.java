package com.axcoaching.backend.coaching.dto;

import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;

/**
 * W2-2-2(API B14.3 EP-RV-03, B14.4) {@code ReviewDetail}: 검토 하나({@code review}), 검토한 원문 버전({@code sourceRevision}),
 * 그 검토의 제안 0~3개({@code suggestions}, {@code sequenceNo ASC})를 한 응답으로 묶는다.
 *
 * <p>{@code sourceRevision}은 W1 {@link ContentRevisionResponse}를 그대로 쓴다(원문 버전 DTO를 따로 만들지 않음, B14.9).
 * 그 파생값({@code isCurrent}·{@code isLatestConfirmed}·생성 초안의 {@code sourceChanged})은 writing 응답 규칙대로 이미 계산된
 * 상태로 들어온다. 검토의 {@code sourceChanged}(검토 작업 스냅샷 기준)와 원문 버전의 {@code sourceChanged}(생성 작업 기준)는
 * 서로 다른 값이므로 비교하지 않는다.
 *
 * <p>이 레코드는 이미 만든 부분을 묶기만 한다. 조회·정렬은 서비스·저장소의 책임이고 여기서 다시 정렬하지 않는다. 대신 서로
 * 맞지 않는 부분(다른 버전·다른 문서, 다른 검토의 제안, 순번 역순·중복, 제안 수 불일치, 현재 글 표시 불일치)을
 * {@link IllegalStateException}으로 거절해 틀린 응답 대신 500이 되게 한다. 제안이 없으면 빈 배열({@code []})이다.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ReviewDetailResponse(ContentReviewResponse review, ContentRevisionResponse sourceRevision,
                                   List<ContentReviewSuggestionResponse> suggestions) {

    /** 세 부분의 소속 관계와 제안 순서를 확인하고, 제안 목록은 변경할 수 없는 복사본으로 고정한다. */
    public ReviewDetailResponse {
        Objects.requireNonNull(review, "review");
        Objects.requireNonNull(sourceRevision, "sourceRevision");
        suggestions = List.copyOf(Objects.requireNonNull(suggestions, "suggestions"));
        if (!review.contentRevisionId().equals(sourceRevision.contentRevisionId())
                || !review.contentDocumentId().equals(sourceRevision.contentDocumentId())
                || review.sourceRevisionNo() != sourceRevision.revisionNo()) {
            throw new IllegalStateException("review " + review.contentReviewId() + " does not review version "
                    + sourceRevision.contentRevisionId());
        }
        // 둘 다 ‘지금 문서의 현재 글 = 원문 버전’에서 나온 값이므로 한 스냅샷에서 계산했다면 같아야 한다.
        if (review.isCurrentRevision() != sourceRevision.isCurrent()) {
            throw new IllegalStateException("review " + review.contentReviewId() + " current flag disagrees with its version");
        }
        if (suggestions.size() != review.suggestionCount()) {
            throw new IllegalStateException("review " + review.contentReviewId() + " counts " + review.suggestionCount()
                    + " suggestions but " + suggestions.size() + " were given");
        }
        int previous = 0;
        for (ContentReviewSuggestionResponse suggestion : suggestions) {
            if (!review.contentReviewId().equals(suggestion.contentReviewId())) {
                throw new IllegalStateException("suggestion " + suggestion.contentReviewSuggestionId()
                        + " belongs to another review");
            }
            if (suggestion.sequenceNo() <= previous) {
                throw new IllegalStateException("suggestions of review " + review.contentReviewId()
                        + " are not in ascending sequence order");
            }
            previous = suggestion.sequenceNo();
        }
    }

    /**
     * 서비스가 {@code sequenceNo ASC}로 읽은 제안 엔티티를 응답으로 바꿔 묶는다. 순서를 바꾸지 않으며, 순서가 어긋나면
     * 생성자 검사에서 거절된다.
     */
    public static ReviewDetailResponse of(ContentReviewResponse review, ContentRevisionResponse sourceRevision,
                                          List<ContentReviewSuggestion> suggestions) {
        Objects.requireNonNull(suggestions, "suggestions");
        return new ReviewDetailResponse(review, sourceRevision,
                suggestions.stream().map(ContentReviewSuggestionResponse::from).toList());
    }
}
