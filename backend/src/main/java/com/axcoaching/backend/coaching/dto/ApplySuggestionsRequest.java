package com.axcoaching.backend.coaching.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.json.DecimalStrings;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * W2 EP-RV-05 본문 {@code ApplySuggestions {expectedDocumentVersion!, suggestions!: [{contentReviewSuggestionId!,
 * expectedVersion!}]}}(API B14.3·B14.4)이다. 경로 자원이 검토이므로 문서 version은 {@code expectedDocumentVersion}으로
 * 받는다. 멱등 키는 받지 않는다(반복 규칙과 버전 검사가 중복 반영을 막음).
 *
 * <p>알 수 없는 필드(제안 항목 안 포함)·중복 키·문자열이 아닌 ID·version·배열이 아닌 {@code suggestions}는 공통 엄격 JSON
 * 설정이 400으로 거절한다. 이 클래스의 판정 순서는 (1) 모든 ID·version의 10진 형식 오류 400(첫 오류에서 바로) → (2) 누락·null·개수·
 * 중복 규칙 422 {@code VALIDATION_FAILED}(모든 오류를 {@code fieldErrors}로 함께). 그래서 400이 언제나 422보다 먼저다. 개수와
 * 중복 오류의 {@code field}는 {@code suggestions}, 항목 안 오류는 {@code suggestions[i].필드}다.
 *
 * <p>제안 개수는 1~3개이고 같은 ID를 두 번 보낼 수 없다. 제안이 이 검토 소속인지·검토가 W1 문서의 것인지·version 일치는
 * 저장된 행을 봐야 하므로 서비스의 판정이다.
 */
public record ApplySuggestionsRequest(String expectedDocumentVersion, List<Item> suggestions) {

    /** 형식 검사 뒤 규칙을 검사해 서비스에 넘길 명령을 만든다. */
    public ApplySuggestionsCommand toCommand() {
        List<ApiError.FieldError> errors = new ArrayList<>();
        long documentVersion = 0;
        if (expectedDocumentVersion == null) {
            ReviewDtoValidation.error(errors, "expectedDocumentVersion", "필수 항목이에요.");
        } else {
            documentVersion = DecimalStrings.version(expectedDocumentVersion);
        }
        List<ApplySuggestionsCommand.Item> items = new ArrayList<>();
        if (suggestions == null) {
            ReviewDtoValidation.error(errors, "suggestions", "필수 항목이에요.");
        } else {
            readItems(items, errors);
            if (suggestions.isEmpty() || suggestions.size() > ApplySuggestionsCommand.MAX_SUGGESTIONS) {
                ReviewDtoValidation.error(errors, "suggestions",
                        "반영할 제안은 1개 이상 " + ApplySuggestionsCommand.MAX_SUGGESTIONS + "개 이하로 골라 주세요.");
            }
        }
        ReviewDtoValidation.rejectErrors(errors);
        return new ApplySuggestionsCommand(documentVersion, items);
    }

    /** 항목마다 형식(400)을 확인하고 누락(422)과 같은 ID 반복(422)을 모은다. 오류가 있으면 {@code items}는 쓰이지 않는다. */
    private void readItems(List<ApplySuggestionsCommand.Item> items, List<ApiError.FieldError> errors) {
        Set<Long> seen = new HashSet<>();
        boolean duplicated = false;
        for (int index = 0; index < suggestions.size(); index++) {
            Item item = suggestions.get(index);
            String prefix = "suggestions[" + index + "]";
            if (item == null) {
                ReviewDtoValidation.error(errors, prefix, "필수 항목이에요.");
                continue;
            }
            Long id = item.contentReviewSuggestionId() == null ? null
                    : DecimalStrings.id(item.contentReviewSuggestionId());
            Long version = item.expectedVersion() == null ? null : DecimalStrings.version(item.expectedVersion());
            if (id == null) {
                ReviewDtoValidation.error(errors, prefix + ".contentReviewSuggestionId", "필수 항목이에요.");
            }
            if (version == null) {
                ReviewDtoValidation.error(errors, prefix + ".expectedVersion", "필수 항목이에요.");
            }
            if (id != null && !seen.add(id)) {
                duplicated = true;
            }
            if (id != null && version != null) {
                items.add(new ApplySuggestionsCommand.Item(id, version));
            }
        }
        if (duplicated) {
            ReviewDtoValidation.error(errors, "suggestions", "같은 제안을 두 번 고를 수 없어요.");
        }
    }

    /** 고른 제안 하나: 제안 ID와 화면이 본 그 제안의 version(둘 다 10진 문자열)이다. */
    public record Item(String contentReviewSuggestionId, String expectedVersion) {}
}
