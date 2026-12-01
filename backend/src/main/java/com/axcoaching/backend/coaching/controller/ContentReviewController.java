package com.axcoaching.backend.coaching.controller;

import com.axcoaching.backend.coaching.dto.ContentReviewResponse;
import com.axcoaching.backend.coaching.dto.ReviewDetailResponse;
import com.axcoaching.backend.coaching.dto.ReviewListQuery;
import com.axcoaching.backend.coaching.service.ContentReviewQueryService;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.global.response.PageResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * W2-2-4(API B14.3 EP-RV-02·03): AI 상품 소개글 검토의 이력·상세 조회 HTTP 라우트.
 *
 * <p>책임은 HTTP 경계뿐이다. 경로 ID는 문자열로 받아 {@link DecimalStrings#id}로 검사하고(형식 오류 400, 없는 ID는 서비스의
 * 404), 이력 query는 Spring의 숫자 변환 대신 {@link ReviewListQuery#parse}가 원래 파라미터 맵에서 판정한다(알 수 없는·반복
 * 400 → 형식 400 → 범위 422 → 시작 위치 422; W1 EP-WR-06 컨트롤러와 같은 방식). 그 뒤 {@link ContentReviewQueryService}를
 * 한 번 호출하고 공통 성공 envelope({@link ApiSuccess}, {@code meta.replayed=false})로 감싼다. 문서·버전 소속 404, 정렬·count·
 * 파생값 계산, 스냅샷 검증, 읽기 전용 트랜잭션은 모두 서비스 몫이며 오류는 전역 처리기({@code ApiExceptionHandler})가 공통
 * 오류 envelope로 바꾼다(데이터 불일치 {@code IllegalStateException}은 일반 문구의 500).
 *
 * <p>이번 단계는 GET 두 개만 등록한다. 같은 경로의 다른 메서드(EP-RV-01 POST 접수, EP-RV-04·05)는 W2-3·W2-4에서 붙이며
 * 그 전에는 등록되지 않은 메서드로 404다(API 1장).
 */
@RestController
public class ContentReviewController {
    static final String DOCUMENT_REVIEWS_PATH = "/api/documents/{documentId}/reviews";
    static final String REVIEW_PATH = "/api/reviews/{reviewId}";

    private final ContentReviewQueryService service;

    /** 조회 서비스 하나만 받는다(저장소·writing 계약은 서비스 뒤에 둔다). */
    public ContentReviewController(ContentReviewQueryService service) {
        this.service = service;
    }

    /**
     * EP-RV-02 검토 이력: 200 {@code Page<ContentReview>}. 판정 순서는 경로 ID 400 → query(400·422) → 서비스(문서 404 →
     * 필터 버전 404 → 페이지)다. 검토가 없거나 마지막 페이지 너머면 200 {@code items: []}와 그 조건의 실제 합계다.
     */
    @GetMapping(path = DOCUMENT_REVIEWS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<PageResponse<ContentReviewResponse>> reviews(@PathVariable("documentId") String documentId,
                                                                   HttpServletRequest request) {
        long id = DecimalStrings.id(documentId);
        ReviewListQuery query = ReviewListQuery.parse(request.getParameterMap());
        return ApiSuccess.of(service.reviewPage(id, query));
    }

    /**
     * EP-RV-03 검토 상세: 200 {@code ReviewDetail {review, sourceRevision, suggestions}}. 경로 ID 400 → 서비스(검토 없음·W1
     * 문서의 검토가 아님 404). 과거 원문의 검토, 작업 상품이 바뀐 문서의 검토도 그대로 읽는다(서비스 판정). 이 경로는 query를
     * 받지 않으며 붙은 query는 읽지 않는다(W1 단건 조회 EP-WR-03·07과 같음).
     */
    @GetMapping(path = REVIEW_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<ReviewDetailResponse> review(@PathVariable("reviewId") String reviewId) {
        return ApiSuccess.of(service.reviewDetail(DecimalStrings.id(reviewId)));
    }
}
