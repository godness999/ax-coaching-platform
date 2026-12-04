package com.axcoaching.backend.coaching.dto;

import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.writing.dto.ContentDocumentResponse;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;

/**
 * W2 EP-RV-05 응답 {@code ReviewApplyResult {document, revision, suggestions}}(API B14.4)이다. 첫 반영 201과 반복 200이
 * 같은 형태를 쓴다. {@code document}·{@code revision}은 W1 {@link ContentDocumentResponse}·{@link ContentRevisionResponse}를
 * 그대로 쓰며(DTO를 새로 정의하지 않음, B14.9), {@code suggestions}는 사용자가 고른 제안({@code sequenceNo ASC}, 1~3개)이다.
 *
 * <p>{@code revision}은 반영으로 만든 {@code REVIEW_APPLIED} 버전이다. 반복 200에서는 최초 반영 버전 X이며 그 뒤 다른 저장으로
 * 현재 글이 아니면 {@code revision.isCurrent=false}, {@code document.currentRevisionId ≠ X}일 수 있다(서버는 X를 현재 글로
 * 되돌리지 않음). 그래서 현재 글 여부는 {@code revision.isCurrent}가 문서 포인터와 맞는지만 확인하고 현재 글이라고 강제하지 않는다.
 *
 * <p>이 레코드는 이미 만든 부분을 묶기만 한다. 서로 맞지 않는 부분(다른 문서의 버전, 반영 버전이 아닌 {@code revision}, 개수 범위
 * 밖이거나 순서가 어긋난 제안, 반영되지 않았거나 다른 버전에 반영된 제안, 서로 다른 검토의 제안, 포인터와 맞지 않는 표시)은
 * {@link IllegalStateException}으로 거절해 틀린 응답 대신 500이 되게 한다.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ReviewApplyResultResponse(ContentDocumentResponse document, ContentRevisionResponse revision,
                                        List<ContentReviewSuggestionResponse> suggestions) {
    private static final String REVIEW_APPLIED = "REVIEW_APPLIED";

    /** 세 부분의 소속 관계를 확인하고, 제안 목록은 변경할 수 없는 복사본으로 고정한다. */
    public ReviewApplyResultResponse {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(revision, "revision");
        suggestions = List.copyOf(Objects.requireNonNull(suggestions, "suggestions"));
        if (!document.contentDocumentId().equals(revision.contentDocumentId())) {
            throw new IllegalStateException("revision belongs to another document");
        }
        if (!REVIEW_APPLIED.equals(revision.sourceType())) {
            throw new IllegalStateException("revision " + revision.contentRevisionId() + " is not a review applied version");
        }
        if (revision.isCurrent() != revision.contentRevisionId().equals(document.currentRevisionId())) {
            throw new IllegalStateException("current flag disagrees with the document pointer");
        }
        if (revision.isLatestConfirmed() != revision.contentRevisionId().equals(document.confirmedRevisionId())) {
            throw new IllegalStateException("confirmed flag disagrees with the document pointer");
        }
        if (suggestions.isEmpty() || suggestions.size() > ApplySuggestionsCommand.MAX_SUGGESTIONS) {
            throw new IllegalStateException("an apply result holds 1~" + ApplySuggestionsCommand.MAX_SUGGESTIONS
                    + " suggestions, got " + suggestions.size());
        }
        String reviewId = suggestions.get(0).contentReviewId();
        int previous = 0;
        for (ContentReviewSuggestionResponse suggestion : suggestions) {
            if (!reviewId.equals(suggestion.contentReviewId())) {
                throw new IllegalStateException("suggestions belong to different reviews");
            }
            if (!SuggestionDecision.APPLIED.name().equals(suggestion.decision())
                    || !revision.contentRevisionId().equals(suggestion.appliedRevisionId())) {
                throw new IllegalStateException("suggestion " + suggestion.contentReviewSuggestionId()
                        + " is not applied to version " + revision.contentRevisionId());
            }
            if (suggestion.sequenceNo() <= previous) {
                throw new IllegalStateException("suggestions are not in ascending sequence order");
            }
            previous = suggestion.sequenceNo();
        }
    }

    /**
     * 서비스가 {@code sequenceNo ASC}로 읽은 제안 엔티티를 응답으로 바꿔 묶는다. 순서를 바꾸지 않으며, 순서가 어긋나면 생성자
     * 검사에서 거절된다.
     */
    public static ReviewApplyResultResponse of(ContentDocumentResponse document, ContentRevisionResponse revision,
                                               List<ContentReviewSuggestion> suggestions) {
        Objects.requireNonNull(suggestions, "suggestions");
        return new ReviewApplyResultResponse(document, revision,
                suggestions.stream().map(ContentReviewSuggestionResponse::from).toList());
    }
}
