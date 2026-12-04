package com.axcoaching.backend.coaching.controller;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.auth.security.AuthPrincipal;
import com.axcoaching.backend.coaching.dto.ApplySuggestionsRequest;
import com.axcoaching.backend.coaching.dto.ContentReviewResponse;
import com.axcoaching.backend.coaching.dto.ContentReviewSuggestionResponse;
import com.axcoaching.backend.coaching.dto.ReviewDetailResponse;
import com.axcoaching.backend.coaching.dto.ReviewListQuery;
import com.axcoaching.backend.coaching.dto.ReviewApplyResultResponse;
import com.axcoaching.backend.coaching.dto.ReviewRequest;
import com.axcoaching.backend.coaching.dto.SuggestionDecisionRequest;
import com.axcoaching.backend.coaching.service.ContentReviewAcceptanceService;
import com.axcoaching.backend.coaching.service.ContentReviewApplicationService;
import com.axcoaching.backend.coaching.service.ContentReviewDecisionService;
import com.axcoaching.backend.coaching.service.ContentReviewQueryService;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.global.web.IdempotencyKeys;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.security.Principal;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * API B14.3 EP-RV-01~05: 상품 소개글 AI 검토의 접수, 이력·상세 조회, 제안 보류·미결정 복원, 선택한 제안 반영 HTTP 라우트.
 *
 * <p>책임은 HTTP 경계뿐이다. 경로 ID는 문자열로 받아 {@link DecimalStrings#id}로 검사하고(형식 오류 400, 없는 ID는 서비스의
 * 404), 이력 query는 Spring의 숫자 변환 대신 {@link ReviewListQuery#parse}가 원래 파라미터 맵에서 판정한다(알 수 없는·반복
 * 400 → 형식 400 → 범위 422 → 시작 위치 422; W1 EP-WR-06 컨트롤러와 같은 방식). 그 뒤 {@link ContentReviewQueryService}를
 * 한 번 호출하고 공통 성공 envelope({@link ApiSuccess}, {@code meta.replayed=false})로 감싼다. 문서·버전 소속 404, 정렬·count·
 * 파생값 계산, 스냅샷 검증, 읽기 전용 트랜잭션은 모두 서비스 몫이며 오류는 전역 처리기({@code ApiExceptionHandler})가 공통
 * 오류 envelope로 바꾼다(데이터 불일치 {@code IllegalStateException}은 일반 문구의 500).
 */
@RestController
public class ContentReviewController {
    /** 검토 접수와 이력이 공유하는 문서 하위 경로다. */
    static final String DOCUMENT_REVIEWS_PATH = "/api/documents/{documentId}/reviews";
    static final String REVIEW_PATH = "/api/reviews/{reviewId}";
    static final String SUGGESTION_PATH = REVIEW_PATH + "/suggestions/{suggestionId}";
    /** EP-RV-05 반영 경로다. */
    static final String APPLY_PATH = REVIEW_PATH + "/apply";

    private final ContentReviewQueryService service;
    private final ContentReviewAcceptanceService acceptance;
    private final ContentReviewDecisionService decisions;
    private final ContentReviewApplicationService applications;

    /** HTTP 경계에서 조회·접수·제안 결정·제안 반영을 각각 해당 서비스에 위임한다. */
    public ContentReviewController(ContentReviewQueryService service, ContentReviewAcceptanceService acceptance,
                                   ContentReviewDecisionService decisions, ContentReviewApplicationService applications) {
        this.service = service;
        this.acceptance = acceptance;
        this.decisions = decisions;
        this.applications = applications;
    }

    /** EP-RV-01: 경로 ID, 멱등 키, 요청 본문을 확인하고 커밋된 작업의 상태 URL을 202로 응답한다. */
    @PostMapping(path = DOCUMENT_REVIEWS_PATH, consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiSuccess<AiJobAcceptedResponse>> accept(
            Principal principal,
            @PathVariable("documentId") String documentId,
            @RequestHeader(value = IdempotencyKeys.HEADER, required = false) String idempotencyKey,
            @RequestBody ReviewRequest request) {
        long id = DecimalStrings.id(documentId);
        AiJobAcceptedResponse accepted = acceptance.accept(AuthPrincipal.requireProfileId(principal), request.toCommand(id, idempotencyKey));
        return ResponseEntity.accepted().location(URI.create(accepted.statusUrl()))
                .body(ApiSuccess.of(accepted, accepted.replayed()));
    }

    /**
     * EP-RV-02 검토 이력: 200 {@code Page<ContentReview>}. 판정 순서는 경로 ID 400 → query(400·422) → 서비스(문서 404 →
     * 필터 버전 404 → 페이지)다. 검토가 없거나 마지막 페이지 너머면 200 {@code items: []}와 그 조건의 실제 합계다.
     */
    @GetMapping(path = DOCUMENT_REVIEWS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<PageResponse<ContentReviewResponse>> reviews(Principal principal,
                                                                   @PathVariable("documentId") String documentId,
                                                                   HttpServletRequest request) {
        long id = DecimalStrings.id(documentId);
        ReviewListQuery query = ReviewListQuery.parse(request.getParameterMap());
        return ApiSuccess.of(service.reviewPage(AuthPrincipal.requireProfileId(principal), id, query));
    }

    /**
     * EP-RV-03 검토 상세: 200 {@code ReviewDetail {review, sourceRevision, suggestions}}. 경로 ID 400 → 서비스(검토 없음·W1
     * 문서의 검토가 아님 404). 과거 원문의 검토, 작업 상품이 바뀐 문서의 검토도 그대로 읽는다(서비스 판정). 이 경로는 query를
     * 받지 않으며 붙은 query는 읽지 않는다(W1 단건 조회 EP-WR-03·07과 같음).
     */
    @GetMapping(path = REVIEW_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<ReviewDetailResponse> review(Principal principal, @PathVariable("reviewId") String reviewId) {
        return ApiSuccess.of(service.reviewDetail(AuthPrincipal.requireProfileId(principal), DecimalStrings.id(reviewId)));
    }

    /**
     * EP-RV-04 제안 보류·미결정: 200 {@code ContentReviewSuggestion}(no-op도 200). 판정 순서는 경로 ID 400 → 본문 검증(400·422,
     * {@link SuggestionDecisionRequest#toCommand}) → 서비스(소속 404 → 제안 잠금 → 반영됨 409 → version 409 → no-op → 변경)다.
     * 이 컨트롤러는 트랜잭션·업무 판정을 하지 않는다.
     */
    @PatchMapping(path = SUGGESTION_PATH, consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<ContentReviewSuggestionResponse> decide(Principal principal,
                                                              @PathVariable("reviewId") String reviewId,
                                                              @PathVariable("suggestionId") String suggestionId,
                                                              @RequestBody SuggestionDecisionRequest request) {
        long review = DecimalStrings.id(reviewId);
        long suggestion = DecimalStrings.id(suggestionId);
        return ApiSuccess.of(decisions.decide(AuthPrincipal.requireProfileId(principal), review, suggestion, request.toCommand()));
    }

    /**
     * EP-RV-05 선택한 제안 반영: 최초 반영은 201 + {@code Location: /api/documents/{documentId}/revisions/{revisionId}},
     * 최초 반영과 정확히 같은 제안 집합의 반복은 200(Location 없음)이며 둘 다 data는 {@code ReviewApplyResult}다.
     * 판정 순서는 경로 ID 400 → 본문 검증(400·422, {@link ApplySuggestionsRequest#toCommand}) → 서비스(소속 404 → 문서·제안
     * 잠금 → 반복 판정 → version 409 → 상품·원문·근거 409 → 범위 422 → 반영)다.
     *
     * <p>{@code meta.replayed}는 두 경우 모두 false다. 이 API는 멱등 키를 받지 않으며 반복 200은 Idempotency-Key 재생이 아니라
     * ‘끝난 결정의 반복’이다. {@code Location}의 두 ID는 서비스가 커밋한 결과({@code document}·{@code revision})에서 가져오며
     * 요청 값이나 계산으로 만들지 않는다. 반복 응답의 포인터·확정 표시도 서비스가 읽은 현재 값 그대로다. 이 메서드는 서비스가
     * 정상 반환한(= 쓰기 트랜잭션이 커밋된) 뒤에만 응답을 만들며 트랜잭션·잠금·업무 판정을 하지 않는다. 오류는 전역 처리기가
     * 공통 envelope로 바꾼다.
     */
    @PostMapping(path = APPLY_PATH, consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiSuccess<ReviewApplyResultResponse>> apply(Principal principal,
                                                                       @PathVariable("reviewId") String reviewId,
                                                                       @RequestBody ApplySuggestionsRequest request) {
        long review = DecimalStrings.id(reviewId);
        ContentReviewApplicationService.Application applied = applications.apply(AuthPrincipal.requireProfileId(principal), review, request.toCommand());
        ApiSuccess<ReviewApplyResultResponse> body = ApiSuccess.of(applied.result());
        if (!applied.created()) {
            return ResponseEntity.ok(body);
        }
        return ResponseEntity.created(URI.create("/api/documents/" + applied.result().document().contentDocumentId()
                + "/revisions/" + applied.result().revision().contentRevisionId())).body(body);
    }
}
