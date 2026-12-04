package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.dto.ApplySuggestionsCommand;
import com.axcoaching.backend.coaching.dto.ReviewApplyResultResponse;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.coaching.repository.ContentReviewRepository;
import com.axcoaching.backend.coaching.repository.ContentReviewSuggestionRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.writing.dto.DocumentRevisionMutationResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport.LockedTarget;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * API B14.3 EP-RV-05: 사용자가 고른 검토 제안 1~3개를 상품 소개글에 반영해 {@code REVIEW_APPLIED} 새 버전을 현재 글로 만들고,
 * 고른 제안을 {@code APPLIED}로 기록한다. 같은 반영의 반복 요청은 아무것도 쓰지 않고 그때의 결과를 돌려준다(반복 200).
 * HTTP 상태·{@code Location}은 컨트롤러(W2-4-5)가 {@link Application#created()}로 정한다.
 *
 * <p><b>트랜잭션</b>: W1·W2 서비스와 같은 명시적 {@link TransactionTemplate} 두 개(둘 다 {@code REQUIRES_NEW})다. 호출자
 * 트랜잭션에 합류하지 않고, 프록시 자기 호출이 없으며, 각 트랜잭션은 자기 영속성 컨텍스트와 REPEATABLE READ 스냅샷을 가진다.
 * <ol>
 *   <li><b>사전 읽기</b>(읽기 전용, 잠금 없음, B14.3 2번): 검토 존재 → 원문 버전의 문서가 W1 상품 소개글인지 → 고른 제안이 모두
 *       이 검토 소속인지(조회된 ID 집합 = 요청 집합). 아니면 404. 쓰기로 넘기는 것은 바뀌지 않는 ID(검토·문서·작업·원문
 *       버전)뿐이며, 이 트랜잭션에서 읽은 결정·version·포인터·입력은 쓰기 판정에 쓰지 않는다. InnoDB는 조건에 맞지 않는 행이나
 *       없는 ID의 잠금 조회에도 레코드·간격 잠금을 잡으므로 일반 조회로 404를 먼저 가린다(B13.8).</li>
 *   <li><b>쓰기</b>(3번): 첫 SQL부터 잠금 조회만 한다. {@code work_project FOR SHARE} → {@code content_document FOR UPDATE}
 *       ({@link ProductDescriptionReviewSupport#lockForApplication}) → 고른 제안을 ID 숫자 오름차순으로 한 건씩
 *       {@code FOR UPDATE}. 여러 행 조회의 결과 정렬은 잠금 순서를 보장하지 않으므로 쓰지 않는다. 모든 잠금을 얻은 뒤에야 첫 일반
 *       읽기(반복 집합·검토·작업·원문·현재 입력·{@code MAX(revision_no)})가 실행되어 스냅샷이 잠금 대기 중 커밋된 값을 포함한다.
 *       제안의 검토 연관은 LAZY이며 소속 확인은 프록시의 ID만 읽어 추가 조회가 없다. {@code ai_job}·공통 AI 게이트·검토 행·고르지
 *       않은 제안은 잠그지 않는다(B14.7).</li>
 * </ol>
 *
 * <p><b>쓰기 판정 순서</b>(앞에서 실패하면 뒤를 보지 않음):
 * <ol start="4">
 *   <li>고른 제안 중 {@code APPLIED}가 있으면 반복 판정(문서·제안 version보다 먼저): 모두 {@code APPLIED}이고 반영 버전이 모두
 *       같은 X이며, 이 검토에서 {@code applied_revision_id = X}인 제안 집합이 요청 집합과 정확히 같으면 반복 성공(아무것도 쓰지
 *       않음, 오래된 {@code expectedVersion}·바뀐 상품·현재 글·근거와 무관). 아니면 409 {@code SUGGESTION_ALREADY_APPLIED}
 *       ({@code details.suggestionIds}·{@code appliedRevisionIds}, ID 숫자 오름차순·중복 없음).</li>
 *   <li>문서 {@code expectedDocumentVersion} → 409 {@code VERSION_CONFLICT}({@code CONTENT_DOCUMENT}).</li>
 *   <li>제안 {@code expectedVersion} → 409 {@code VERSION_CONFLICT}({@code CONTENT_REVIEW_SUGGESTION}). 여러 개가 어긋나면
 *       <b>요청에 적힌 순서</b>로 첫 불일치를 알린다(잠금 순서와 별개).</li>
 *   <li>작업 상품 ≠ 문서 상품 → 409 {@code WORK_PRODUCT_CHANGED}.</li>
 *   <li>문서 current ≠ 검토 원문 → 409 {@code CURRENT_REVISION_CHANGED}.</li>
 *   <li>스냅샷 무결성(작업 {@code CONTENT_REVIEW}·{@code SUCCEEDED}, 엄격 형식·자기 해시, 대상·원문 사본 일치; 위반은 500) →
 *       스냅샷 {@code inputHash} ≠ 현재 입력 해시 → 409 {@code REVIEW_SOURCE_CHANGED}. 문서 version만 바뀐 것(확정 등)은 막지 않는다.</li>
 *   <li>범위 재검증 → 422 {@code SUGGESTION_RANGE_INVALID}({@link SuggestionPatch}).</li>
 *   <li>뒤쪽부터 치환 → writing 반영 기록(본문 규칙 422 {@code VALIDATION_FAILED} {@code field=body} → {@code REVIEW_APPLIED}
 *       INSERT → current 이동 → 문서 version +1).</li>
 *   <li>고른 제안 {@code APPLIED}(같은 결정 시각, 새 버전 ID, 제안 version +1) → flush → 응답 → 커밋.</li>
 * </ol>
 * 어느 단계에서 실패해도(커밋 실패 포함) 새 버전·포인터·문서 version·제안 결정이 모두 롤백된다. 응답은 커밋된 뒤에만 반환한다.
 * 실제 외부 AI 호출은 없다.
 */
@Service
public class ContentReviewApplicationService {
    private final ContentReviewRepository reviews;
    private final ContentReviewSuggestionRepository suggestions;
    private final AiJobRepository jobs;
    private final ProductDescriptionReviewSupport writing;
    private final Clock clock;
    private final TransactionTemplate read;
    private final TransactionTemplate write;

    /** 저장소·writing 계약·시계를 받고 사전 읽기와 쓰기용 새 트랜잭션 템플릿을 만든다. */
    public ContentReviewApplicationService(ContentReviewRepository reviews, ContentReviewSuggestionRepository suggestions,
                                           AiJobRepository jobs, ProductDescriptionReviewSupport writing, Clock clock,
                                           PlatformTransactionManager transactionManager) {
        this.reviews = reviews;
        this.suggestions = suggestions;
        this.jobs = jobs;
        this.writing = writing;
        this.clock = clock;
        read = new TransactionTemplate(transactionManager);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
        write = new TransactionTemplate(transactionManager);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 반영 결과. {@code created}가 true면 이번 호출이 새 반영 버전을 만들고 제안을 기록했다(201), false면 같은 반영의 반복이라
     * 아무것도 쓰지 않았다(200). 새 반영의 {@code result.revision()}은 현재 글이고, 반복이면 최초 반영 버전 X를 지금 포인터로
     * 표시한다(그 뒤 다른 저장이 있었으면 {@code isCurrent=false}).
     */
    public record Application(ReviewApplyResultResponse result, boolean created) {
        public Application {
            Objects.requireNonNull(result, "result");
        }
    }

    /**
     * 경로의 검토 {@code reviewId}에서 {@code command}의 제안을 반영한다.
     *
     * @throws ApiException 404 소속 불일치, 409 {@code SUGGESTION_ALREADY_APPLIED}·{@code VERSION_CONFLICT}·
     *                      {@code WORK_PRODUCT_CHANGED}·{@code CURRENT_REVISION_CHANGED}·{@code REVIEW_SOURCE_CHANGED},
     *                      422 {@code SUGGESTION_RANGE_INVALID}·{@code VALIDATION_FAILED}({@code body})
     */
    public Application apply(long profileId, long reviewId, ApplySuggestionsCommand command) {
        Objects.requireNonNull(command, "command");
        Target target = requireTarget(profileId, reviewId, command);
        return write.execute(status -> attempt(target, command));
    }

    /** 사전 읽기에서 넘기는 바뀌지 않는 식별자들이다. */
    record Target(long profileId, long reviewId, long documentId, long workProjectId, long sourceRevisionId) {}

    /** B14.3 2번: 읽기 전용 트랜잭션에서 소속만 확인하고 불변 ID만 돌려준다. */
    private Target requireTarget(long profileId, long reviewId, ApplySuggestionsCommand command) {
        Set<Long> requested = requestedIds(command);
        return read.execute(status -> {
            ContentReview review = reviews.findById(reviewId).orElseThrow(ContentReviewApplicationService::notFound);
            long sourceId = review.getContentRevisionId();
            // 검토 → 원문 FK(RESTRICT)가 있으므로 원문 버전이 없으면 데이터 불일치다(404로 숨기지 않음).
            long documentId = writing.documentIdOfRevision(sourceId).orElseThrow(() -> new IllegalStateException(
                    "source version " + sourceId + " of review " + reviewId + " is missing"));
            ContentDocument document = writing.findDocument(profileId, documentId).orElseThrow(ContentReviewApplicationService::notFound);
            Set<Long> found = new HashSet<>();
            for (ContentReviewSuggestion suggestion : suggestions.findAllByReviewIdAndSuggestionIdIn(reviewId, requested)) {
                found.add(suggestion.getContentReviewSuggestionId());
            }
            if (!found.equals(requested)) {
                throw notFound();
            }
            Long workProjectId = Objects.requireNonNull(document.getWorkProjectId(), "work draft of document " + documentId);
            return new Target(profileId, reviewId, documentId, workProjectId, sourceId);
        });
    }

    /** 쓰기 트랜잭션 한 번. 잠금 → 반복 판정 → 최초 반영 판정·기록 순서다. */
    private Application attempt(Target target, ApplySuggestionsCommand command) {
        // 3번: 첫 SQL은 작업 공유 잠금, 다음은 문서 쓰기 잠금, 그다음 제안을 ID 오름차순으로 한 건씩 잠근다.
        LockedTarget locked = writing.lockForApplication(target.profileId(), target.documentId(), target.workProjectId());
        List<ContentReviewSuggestion> selected = lockSuggestions(target.reviewId(), command);

        // 4번: 반복 판정은 version 검사보다 먼저다. 여기서부터 일반 읽기가 시작된다(모든 잠금 뒤).
        List<ContentReviewSuggestion> applied = selected.stream()
                .filter(suggestion -> suggestion.getDecision() == SuggestionDecision.APPLIED)
                .toList();
        if (!applied.isEmpty()) {
            return new Application(replay(target, locked, selected, applied), false);
        }

        // 5~8번
        locked.requireVersion(command.expectedDocumentVersion());
        requireSuggestionVersions(selected, command);
        locked.requireSameProduct();
        ContentDocument document = locked.document();
        if (!Objects.equals(document.getCurrentRevisionId(), target.sourceRevisionId())) {
            throw new ApiException(ErrorCode.CURRENT_REVISION_CHANGED);
        }

        // 9번: 스냅샷 무결성(500) → 근거 해시(409)
        ContentReview review = reviews.findById(target.reviewId()).orElseThrow(() -> new IllegalStateException(
                "review " + target.reviewId() + " disappeared after the pre-read"));
        AiJob job = jobs.findById(review.getAiJobId()).orElseThrow(() -> new IllegalStateException(
                "AI job " + review.getAiJobId() + " of review " + target.reviewId() + " is missing"));
        ContentRevision source = writing.requireRevision(document, target.sourceRevisionId());
        ContentReviewSnapshot snapshot = ContentReviewQueryService.verifiedSnapshot(review, job, document, source);
        if (ContentReviewSnapshot.sourceChanged(snapshot.inputHash(), writing.currentInputHash(document))) {
            throw new ApiException(ErrorCode.REVIEW_SOURCE_CHANGED);
        }

        // 10·11번: 범위 재검증 뒤 뒤쪽부터 치환. 제목은 writing이 원문 버전의 것을 그대로 쓴다.
        String body = SuggestionPatch.apply(source.getBody(), selected);

        // 12번: 반영 버전 기록(본문 422 → INSERT → current 이동 → 문서 version +1)을 정확히 한 번 호출한다.
        DocumentRevisionMutationResponse recorded = writing.recordReviewApplied(locked, target.sourceRevisionId(), body);
        long appliedRevisionId = DecimalStrings.id(recorded.revision().contentRevisionId());
        Instant decidedAt = clock.instant();
        for (ContentReviewSuggestion suggestion : selected) {
            suggestion.apply(appliedRevisionId, decidedAt);
        }
        suggestions.flush();
        return new Application(ReviewApplyResultResponse.of(recorded.document(), recorded.revision(),
                bySequence(selected)), true);
    }

    /**
     * 고른 제안을 ID 숫자 오름차순으로 한 건씩 {@code FOR UPDATE}한다. 잠근 행의 검토 소속을 다시 확인한다(사전 읽기 뒤 바뀔 수
     * 없지만 잠근 최신 행 기준으로 판정). 반환 목록은 잠금 순서(ID 오름차순)다.
     */
    private List<ContentReviewSuggestion> lockSuggestions(long reviewId, ApplySuggestionsCommand command) {
        List<ContentReviewSuggestion> locked = new ArrayList<>();
        for (long id : new TreeSet<>(requestedIds(command))) {
            ContentReviewSuggestion suggestion = suggestions.findByIdForUpdate(id)
                    .orElseThrow(ContentReviewApplicationService::notFound);
            if (!Objects.equals(suggestion.getContentReview().getContentReviewId(), reviewId)) {
                throw notFound();
            }
            locked.add(suggestion);
        }
        return locked;
    }

    /**
     * 4번 반복 판정. 반복 성공이면 지금 문서·반영 버전 X·고른 제안({@code sequenceNo ASC})으로 응답하고 아무것도 쓰지 않는다.
     * X가 이 문서의 {@code REVIEW_APPLIED}가 아니면 writing 계약이 데이터 불일치(500)로 알린다.
     */
    private ReviewApplyResultResponse replay(Target target, LockedTarget locked, List<ContentReviewSuggestion> selected,
                                             List<ContentReviewSuggestion> applied) {
        Set<Long> revisionIds = new TreeSet<>();
        for (ContentReviewSuggestion suggestion : applied) {
            revisionIds.add(suggestion.getAppliedRevisionId());
        }
        if (applied.size() == selected.size() && revisionIds.size() == 1) {
            long revisionId = revisionIds.iterator().next();
            Set<Long> sameRevision = new HashSet<>();
            for (ContentReviewSuggestion suggestion
                    : suggestions.findAllByReviewIdAndAppliedRevisionId(target.reviewId(), revisionId)) {
                sameRevision.add(suggestion.getContentReviewSuggestionId());
            }
            if (sameRevision.equals(idsOf(selected))) {
                return ReviewApplyResultResponse.of(locked.documentResponse(),
                        writing.appliedRevisionResponse(locked, revisionId), bySequence(selected));
            }
        }
        throw alreadyApplied(applied, revisionIds);
    }

    /** 6번: 요청에 적힌 순서로 각 제안의 version을 비교해 첫 불일치를 알린다. */
    private static void requireSuggestionVersions(List<ContentReviewSuggestion> selected, ApplySuggestionsCommand command) {
        Map<Long, ContentReviewSuggestion> byId = new LinkedHashMap<>();
        for (ContentReviewSuggestion suggestion : selected) {
            byId.put(suggestion.getContentReviewSuggestionId(), suggestion);
        }
        for (ApplySuggestionsCommand.Item item : command.suggestions()) {
            ContentReviewSuggestion suggestion = byId.get(item.contentReviewSuggestionId());
            long currentVersion = suggestion.getVersion();
            if (currentVersion != item.expectedVersion()) {
                Map<String, String> details = new LinkedHashMap<>();
                details.put("resourceType", "CONTENT_REVIEW_SUGGESTION");
                details.put("resourceId", DecimalStrings.id(item.contentReviewSuggestionId()));
                details.put("currentVersion", DecimalStrings.version(currentVersion));
                throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), details);
            }
        }
    }

    /** 409 {@code SUGGESTION_ALREADY_APPLIED}: 이미 반영된 고른 제안 ID와 그 반영 버전 ID(중복 없음), 둘 다 숫자 오름차순 문자열. */
    private static ApiException alreadyApplied(List<ContentReviewSuggestion> applied, Set<Long> revisionIds) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("suggestionIds", new TreeSet<>(idsOf(applied)).stream().map(DecimalStrings::id).toList());
        details.put("appliedRevisionIds", revisionIds.stream().map(DecimalStrings::id).toList());
        return new ApiException(ErrorCode.SUGGESTION_ALREADY_APPLIED, List.of(), details);
    }

    private static Set<Long> requestedIds(ApplySuggestionsCommand command) {
        Set<Long> ids = new HashSet<>();
        for (ApplySuggestionsCommand.Item item : command.suggestions()) {
            ids.add(item.contentReviewSuggestionId());
        }
        return ids;
    }

    private static Set<Long> idsOf(List<ContentReviewSuggestion> list) {
        Set<Long> ids = new HashSet<>();
        for (ContentReviewSuggestion suggestion : list) {
            ids.add(suggestion.getContentReviewSuggestionId());
        }
        return ids;
    }

    /** 응답 순서: {@code sequenceNo} 오름차순(잠금 순서·치환 순서와 별개). */
    private static List<ContentReviewSuggestion> bySequence(List<ContentReviewSuggestion> list) {
        List<ContentReviewSuggestion> sorted = new ArrayList<>(list);
        sorted.sort(Comparator.comparingInt(ContentReviewSuggestion::getSequenceNo));
        return sorted;
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.RESOURCE_NOT_FOUND);
    }
}
