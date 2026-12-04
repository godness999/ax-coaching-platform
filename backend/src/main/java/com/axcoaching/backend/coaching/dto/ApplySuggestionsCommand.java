package com.axcoaching.backend.coaching.dto;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 검증을 마친 EP-RV-05 입력이다({@link ApplySuggestionsRequest#toCommand()}). 제안은 요청에 적힌 순서 그대로이며 1~3개,
 * ID 중복이 없다. 서비스가 잠금 순서(ID 오름차순)에 맞게 정렬한다. 경로의 검토 ID는 컨트롤러가 따로 넘긴다.
 */
public record ApplySuggestionsCommand(long expectedDocumentVersion, List<Item> suggestions) {
    public static final int MAX_SUGGESTIONS = 3;

    public ApplySuggestionsCommand {
        if (expectedDocumentVersion < 0) throw new IllegalArgumentException("expectedDocumentVersion must be >= 0");
        suggestions = List.copyOf(suggestions);
        if (suggestions.isEmpty() || suggestions.size() > MAX_SUGGESTIONS) {
            throw new IllegalArgumentException("suggestions must hold 1~" + MAX_SUGGESTIONS + " items");
        }
        Set<Long> ids = new HashSet<>();
        for (Item item : suggestions) {
            if (!ids.add(item.contentReviewSuggestionId())) {
                throw new IllegalArgumentException("duplicate suggestion " + item.contentReviewSuggestionId());
            }
        }
    }

    /** 고른 제안 하나와 화면이 본 그 제안의 version이다. */
    public record Item(long contentReviewSuggestionId, long expectedVersion) {
        public Item {
            if (contentReviewSuggestionId < 1) throw new IllegalArgumentException("contentReviewSuggestionId must be >= 1");
            if (expectedVersion < 0) throw new IllegalArgumentException("expectedVersion must be >= 0");
        }
    }
}
