package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.coaching.dto.ContentReviewSuggestionResponse;
import com.axcoaching.backend.coaching.dto.SuggestionDecisionCommand;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.coaching.repository.ContentReviewRepository;
import com.axcoaching.backend.coaching.repository.ContentReviewSuggestionRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * API B14.3 EP-RV-04: 검토 제안을 보류({@code DEFERRED})하거나 미결정({@code PENDING})으로 되돌린다.
 *
 * <p>이 경로는 본문·문서·검토 행을 바꾸지 않는 <b>기록 변경</b>이다. 그래서 {@code work_project}·{@code content_document}·
 * {@code ai_job}·공통 AI 게이트를 잠그지 않고 제안 행 하나만 잠근다(B14.7). 오래된 검토(원문이 현재 글이 아님)·근거가 바뀐
 * 검토·작업 상품이 바뀐 문서의 제안도 같은 규칙으로 바꿀 수 있다. 반영 가능 조건은 EP-RV-05의 것이며 여기서 검사하지 않는다.
 *
 * <p>트랜잭션은 W1·W2 서비스와 같이 명시적인 {@link TransactionTemplate} 두 개다(둘 다 {@code REQUIRES_NEW}). 프록시된
 * {@code @Transactional} 메서드의 자기 호출이 없고, 호출자의 트랜잭션에 합류하지 않으며, 각 트랜잭션은 자기 영속성 컨텍스트와
 * (REPEATABLE READ) 스냅샷을 가진다.
 * <ol>
 *   <li><b>사전 읽기</b>(읽기 전용, 잠금 없음): 검토 존재 → 원문 버전의 문서가 W1 상품 소개글인지 → 제안이 이 검토 소속인지.
 *       하나라도 아니면 404 {@code RESOURCE_NOT_FOUND}. 이 트랜잭션은 끝나고 아무 상태도 쓰기 판정으로 넘기지 않는다
 *       (넘기는 것은 호출자가 가진 ID뿐).</li>
 *   <li><b>쓰기</b>: 첫 문장이 제안 {@code FOR UPDATE}다. 잠금을 얻은 <b>새 트랜잭션의 최신 행</b>으로 판정한다. 잠금을 기다리는
 *       동안 다른 요청이 커밋한 version·결정을 읽으므로 같은 {@code expectedVersion}의 경쟁 요청 중 하나만 변경에 성공한다.</li>
 * </ol>
 *
 * <p>쓰기 판정 순서: 반영됨({@code APPLIED})이면 409 {@code SUGGESTION_ALREADY_APPLIED}(반영은 되돌리지 않고, 반복해도 같은
 * 결과이므로 version 검사보다 먼저) → {@code expectedVersion} 불일치면 409 {@code VERSION_CONFLICT}
 * ({@code resourceType=CONTENT_REVIEW_SUGGESTION}, {@code resourceId}, {@code currentVersion}) → 같은 결정이면 no-op(아무것도
 * 쓰지 않아 version·{@code decidedAt}·{@code updatedAt} 불변) → 전이(DEFERRED는 {@code decidedAt}=지금, PENDING은
 * {@code decidedAt}=null, version +1). 응답은 flush 뒤 같은 트랜잭션에서 만들고 커밋된 뒤에만 반환한다.
 *
 * <p>알려진 한계(W2-4-2A 몫): {@code SUGGESTION_ALREADY_APPLIED}의 {@code details.suggestionIds·appliedRevisionIds}는 EP-RV-05
 * 전용이며 EP-RV-04는 details가 없다. 공통 details 타입(문자열 값만)은 이 작업에서 바꾸지 않았다.
 */
@Service
public class ContentReviewDecisionService {
    private final ContentReviewRepository reviews;
    private final ContentReviewSuggestionRepository suggestions;
    private final ProductDescriptionReviewSupport writing;
    private final Clock clock;
    private final TransactionTemplate read;
    private final TransactionTemplate write;

    /** 저장소·writing 읽기 계약·시계를 받고 사전 읽기와 쓰기용 새 트랜잭션 템플릿을 만든다. */
    public ContentReviewDecisionService(ContentReviewRepository reviews, ContentReviewSuggestionRepository suggestions,
                                        ProductDescriptionReviewSupport writing, Clock clock,
                                        PlatformTransactionManager transactionManager) {
        this.reviews = reviews;
        this.suggestions = suggestions;
        this.writing = writing;
        this.clock = clock;
        read = new TransactionTemplate(transactionManager);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
        write = new TransactionTemplate(transactionManager);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 제안의 결정을 바꾸고 커밋된 제안을 돌려준다. 같은 결정이면 아무것도 쓰지 않고 현재 제안을 그대로 돌려준다(no-op 200).
     *
     * @throws ApiException 404 소속 불일치, 409 {@code SUGGESTION_ALREADY_APPLIED}·{@code VERSION_CONFLICT}
     */
    public ContentReviewSuggestionResponse decide(long profileId, long reviewId, long suggestionId,
                                                  SuggestionDecisionCommand command) {
        Objects.requireNonNull(command, "command");
        requireMembership(profileId, reviewId, suggestionId);
        return write.execute(status -> {
            // 첫 SQL이 제안 행 잠금이다. 이전 트랜잭션의 영속성 컨텍스트를 쓰지 않으므로 항상 잠금 뒤 최신 행이다.
            ContentReviewSuggestion suggestion = suggestions.findByIdForUpdate(suggestionId)
                    .orElseThrow(ContentReviewDecisionService::notFound);
            requireBelongsTo(suggestion, reviewId);
            if (suggestion.getDecision() == SuggestionDecision.APPLIED) {
                throw new ApiException(ErrorCode.SUGGESTION_ALREADY_APPLIED);
            }
            long currentVersion = suggestion.getVersion();
            if (currentVersion != command.expectedVersion()) {
                throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of(
                        "resourceType", "CONTENT_REVIEW_SUGGESTION",
                        "resourceId", DecimalStrings.id(suggestionId),
                        "currentVersion", DecimalStrings.version(currentVersion)));
            }
            if (suggestion.getDecision() != command.decision()) {
                suggestion.changeDecision(command.decision(), clock.instant());
                suggestions.flush();
            }
            return ContentReviewSuggestionResponse.from(suggestion);
        });
    }

    /**
     * 사전 읽기: 검토가 있고, 그 원문 버전의 문서가 W1 상품 소개글이며, 제안이 이 검토 소속인지 일반 조회로 확인한다.
     * 확인만 하고 읽은 행은 버린다. 원문 버전은 검토의 FK(RESTRICT)로 존재가 보장되므로 없으면 데이터 불일치(500)다.
     */
    private void requireMembership(long profileId, long reviewId, long suggestionId) {
        read.executeWithoutResult(status -> {
            ContentReview review = reviews.findById(reviewId).orElseThrow(ContentReviewDecisionService::notFound);
            long sourceId = review.getContentRevisionId();
            long documentId = writing.documentIdOfRevision(sourceId).orElseThrow(() -> new IllegalStateException(
                    "source version " + sourceId + " of review " + reviewId + " is missing"));
            writing.findDocument(profileId, documentId).orElseThrow(ContentReviewDecisionService::notFound);
            suggestions.findByReviewIdAndSuggestionId(reviewId, suggestionId)
                    .orElseThrow(ContentReviewDecisionService::notFound);
        });
    }

    /** 잠근 행이 경로의 검토 소속인지 다시 확인한다(소속 FK는 바뀌지 않으며 ID만 읽어 추가 조회가 없다). */
    private static void requireBelongsTo(ContentReviewSuggestion suggestion, long reviewId) {
        if (!Objects.equals(suggestion.getContentReview().getContentReviewId(), reviewId)) {
            throw notFound();
        }
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.RESOURCE_NOT_FOUND);
    }
}
