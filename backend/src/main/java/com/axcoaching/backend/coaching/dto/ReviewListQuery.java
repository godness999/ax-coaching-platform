package com.axcoaching.backend.coaching.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.web.ListQueryParameters;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * W2-2-2(API B14.3 EP-RV-02, 3.3절 목록 query 공통 규칙) 검토 이력 query: {@code page}(기본 0, 0 이상), {@code size}(기본 20,
 * 1~100), {@code contentRevisionId}(선택, 그 버전을 검토한 것만). 정렬은 저장소 쿼리가
 * {@code createdAt DESC, contentReviewId DESC}로 고정하며 정렬 파라미터는 받지 않는다.
 *
 * <p>판정 순서는 EP-WR-06({@code RevisionListQuery})·D-WK-01·D-RS-01과 같다: 알 수 없는·반복 파라미터 400 →
 * {@code contentRevisionId} 형식 400(경로 ID와 같은 {@link DecimalStrings#id(String)} 규칙: {@code 0}·선행 0·부호·공백·빈 값·
 * 숫자 아님·Long 범위 초과) → page·size 형식 400 → 범위 422(벗어난 필드 모두) → 시작 위치 {@code page × size} 상한 422
 * ({@link ListQueryParameters}, 64비트 계산이라 곱셈 오버플로 없음). 앞 단계에서 실패하면 뒤 단계는 판정하지 않는다.
 *
 * <p>{@code contentRevisionId}가 경로 문서의 버전인지(아니면 404)는 DB를 읽어야 하므로 W2-2-3 서비스가 판정한다. 이 레코드는
 * {@code HttpServletRequest#getParameterMap()}만 읽고 DB에 접근하지 않는다.
 *
 * @param contentRevisionId 필터할 원문 버전 ID, 없으면 null(문서의 모든 검토)
 */
public record ReviewListQuery(int page, int size, Long contentRevisionId) {
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;
    private static final Set<String> ALLOWED = Set.of("page", "size", "contentRevisionId");

    /** 위 판정 순서대로 query 문자열 맵을 검사해 값을 돌려준다. 실패는 {@code ApiException}(400·422)이다. */
    public static ReviewListQuery parse(Map<String, String[]> parameters) {
        ListQueryParameters.requireOnly(parameters, ALLOWED);
        String revisionText = ListQueryParameters.single(parameters, "contentRevisionId");
        Long contentRevisionId = revisionText == null ? null : DecimalStrings.id(revisionText);
        ListQueryParameters.PageSlice slice = ListQueryParameters.page(parameters, DEFAULT_SIZE, MAX_SIZE);
        return new ReviewListQuery(slice.page(), slice.size(), contentRevisionId);
    }

    /** 정렬 없는 페이지 요청이다. 계약 정렬은 저장소 쿼리가 정한다(W1 {@code RevisionListQuery}와 같음). */
    public Pageable pageable() {
        return PageRequest.of(page, size);
    }
}
