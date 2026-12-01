package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.dto.ContentReviewResponse;
import com.axcoaching.backend.coaching.dto.ReviewDetailResponse;
import com.axcoaching.backend.coaching.dto.ReviewListQuery;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.repository.ContentReviewRepository;
import com.axcoaching.backend.coaching.repository.ContentReviewSuggestionCount;
import com.axcoaching.backend.coaching.repository.ContentReviewSuggestionRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W2-2-3(API B14.3 EP-RV-02·03): AI 검토 이력과 상세를 읽는 조회 서비스. 컨트롤러·라우트는 W2-2-4에서 붙인다.
 *
 * <p>트랜잭션: 공개 메서드마다 새 <b>읽기 전용</b> 트랜잭션 하나(W1 {@code ProductDescriptionService}의 읽기와 같은 방식,
 * {@code REQUIRES_NEW}·read-only, MySQL 기본 REPEATABLE READ)에서 문서 확인·목록·count·원문·작업·제안 수·현재 입력을 모두 읽는다.
 * 그래서 {@code isCurrentRevision}·{@code sourceChanged}·{@code suggestionCount}와 페이지 합계가 같은 커밋 상태를 설명한다.
 * 쓰기·잠금 조회·외부 AI 호출은 없다. writing 자료는 {@link ProductDescriptionReviewSupport}(좁은 읽기 계약)로만 읽고
 * writing 저장소를 직접 쓰지 않는다(B14.8). 작업 행은 ai의 {@link AiJobRepository}로 읽는다(coaching → ai 허용).
 *
 * <p>데이터 무결성: 검토마다 그 작업이 {@code CONTENT_REVIEW}·{@code SUCCEEDED}인지, 스냅샷({@link ContentReviewSnapshot})이
 * 엄격 형식·자기 해시와 맞는지, 스냅샷 대상(문서·작업·상품·원문)과 원문 사본이 지금의 검토·문서·원문 버전·작업 상품과 맞는지
 * 확인한다. 어긋나면 {@link IllegalStateException}(일반 문구의 500)이며 그 검토를 빼거나 빈 목록으로 숨기지 않는다.
 */
@Service
public class ContentReviewQueryService {
    private final ContentReviewRepository reviews;
    private final ContentReviewSuggestionRepository suggestions;
    private final AiJobRepository jobs;
    private final ProductDescriptionReviewSupport writing;
    private final TransactionTemplate read;

    /** 저장소와 writing 읽기 계약을 받고, 공개 메서드가 쓸 새 읽기 전용 트랜잭션 템플릿을 만든다. */
    public ContentReviewQueryService(ContentReviewRepository reviews, ContentReviewSuggestionRepository suggestions,
                                     AiJobRepository jobs, ProductDescriptionReviewSupport writing,
                                     PlatformTransactionManager transactionManager) {
        this.reviews = reviews;
        this.suggestions = suggestions;
        this.jobs = jobs;
        this.writing = writing;
        read = new TransactionTemplate(transactionManager);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
    }

    /**
     * EP-RV-02 검토 이력. 순서: W1 문서(아니면 404) → {@code contentRevisionId} 필터가 이 문서의 버전인지(아니면 404) → 저장소
     * 페이지({@code createdAt DESC, contentReviewId DESC}, 목록과 같은 조건의 count) → 빈 페이지면 여기서 끝(작업·원문·제안·현재
     * 입력을 읽지 않음) → 원문 버전 일괄 조회 → 작업 일괄 조회 → 제안 수 일괄 집계(결과에 없으면 0) → 모든 스냅샷 검증 → 현재
     * 입력 해시 한 번 → 검토별 파생값 → DTO. 검토 수와 관계없이 쿼리 수가 일정하다.
     */
    public PageResponse<ContentReviewResponse> reviewPage(long documentId, ReviewListQuery query) {
        Objects.requireNonNull(query, "query");
        return read.execute(status -> {
            ContentDocument document = writing.requireDocument(documentId);
            if (query.contentRevisionId() != null) {
                writing.requireRevision(document, query.contentRevisionId());
            }
            Page<ContentReview> page = reviews.findPageByDocumentId(documentId, query.contentRevisionId(), query.pageable());
            List<ContentReview> items = page.getContent();
            if (items.isEmpty()) {
                return PageResponse.from(page, review -> {
                    throw new IllegalStateException("empty page has no reviews to map");
                });
            }
            Set<Long> revisionIds = new LinkedHashSet<>();
            Set<Long> jobIds = new LinkedHashSet<>();
            Set<Long> reviewIds = new LinkedHashSet<>();
            for (ContentReview review : items) {
                revisionIds.add(review.getContentRevisionId());
                jobIds.add(review.getAiJobId());
                reviewIds.add(review.getContentReviewId());
            }
            Map<Long, ContentRevision> sources = writing.revisionsOf(document, revisionIds);
            Map<Long, AiJob> jobsById = new HashMap<>();
            for (AiJob job : jobs.findAllByAiJobIdIn(jobIds)) {
                jobsById.put(job.getAiJobId(), job);
            }
            Map<Long, Long> counts = new HashMap<>();
            for (ContentReviewSuggestionCount count : suggestions.countByReviewIds(reviewIds)) {
                counts.put(count.contentReviewId(), count.suggestionCount());
            }
            // 모든 검토의 스냅샷을 먼저 검증한 뒤에만 현재 입력을 읽는다(W1 sourceChanged 계산과 같은 순서).
            Map<Long, String> snapshotHashes = new HashMap<>();
            for (ContentReview review : items) {
                ContentRevision source = present(sources.get(review.getContentRevisionId()),
                        "source version " + review.getContentRevisionId() + " of review " + review.getContentReviewId());
                AiJob job = present(jobsById.get(review.getAiJobId()),
                        "AI job " + review.getAiJobId() + " of review " + review.getContentReviewId());
                snapshotHashes.put(review.getContentReviewId(), verifiedSnapshot(review, job, document, source).inputHash());
            }
            String currentHash = writing.currentInputHash(document);
            return PageResponse.from(page, review -> {
                ContentRevision source = sources.get(review.getContentRevisionId());
                AiJob job = jobsById.get(review.getAiJobId());
                long count = counts.getOrDefault(review.getContentReviewId(), 0L);
                return ContentReviewResponse.from(review, source, derived(count, job, document, source,
                        snapshotHashes.get(review.getContentReviewId()), currentHash));
            });
        });
    }

    /**
     * EP-RV-03 검토 상세. 순서: 검토(없으면 404) → 원문 버전의 문서 ID → 그 문서가 W1 문서인지(아니면 404; 문답 결과 문서 등) →
     * 원문 버전 → 작업 → 스냅샷 검증 → 제안({@code sequenceNo ASC}, 그 목록 크기가 {@code suggestionCount}라 count 쿼리 없음) →
     * 현재 입력 해시 한 번 → 원문 버전 W1 응답(AI 초안이면 그 생성 작업 기준 {@code sourceChanged}를 같은 현재 해시로 계산) →
     * 조립. 원문이 지금 현재 글이 아니어도, 작업의 상품이 바뀌었어도 읽을 수 있다.
     */
    public ReviewDetailResponse reviewDetail(long reviewId) {
        return read.execute(status -> {
            ContentReview review = reviews.findById(reviewId).orElseThrow(ContentReviewQueryService::notFound);
            long sourceId = review.getContentRevisionId();
            // 검토 → 원문 FK(RESTRICT)가 있으므로 원문 버전이 없으면 데이터 불일치다(404로 숨기지 않음).
            long documentId = writing.documentIdOfRevision(sourceId)
                    .orElseThrow(() -> new IllegalStateException("source version " + sourceId + " of review "
                            + reviewId + " is missing"));
            ContentDocument document = writing.findDocument(documentId).orElseThrow(ContentReviewQueryService::notFound);
            ContentRevision source = present(writing.revisionsOf(document, List.of(sourceId)).get(sourceId),
                    "source version " + sourceId + " of review " + reviewId);
            AiJob job = jobs.findById(review.getAiJobId()).orElseThrow(() -> new IllegalStateException(
                    "AI job " + review.getAiJobId() + " of review " + reviewId + " is missing"));
            String snapshotHash = verifiedSnapshot(review, job, document, source).inputHash();
            List<ContentReviewSuggestion> list = suggestions.findAllByReviewIdInSequenceOrder(reviewId);
            String currentHash = writing.currentInputHash(document);
            ContentRevisionResponse sourceRevision = writing.revisionResponse(document, source, currentHash);
            ContentReviewResponse mapped = ContentReviewResponse.from(review, source,
                    derived(list.size(), job, document, source, snapshotHash, currentHash));
            return ReviewDetailResponse.of(mapped, sourceRevision, list);
        });
    }

    /**
     * 한 검토의 파생값(B14.4). 제안 수는 넘겨받은 값(0~3 확인은 {@code Derived}), {@code simulated}는 작업 제공자가 mock인지,
     * {@code isCurrentRevision}은 지금 문서의 current 포인터가 원문인지, {@code sourceChanged}는 검토 스냅샷 해시가 지금 입력
     * 해시와 다른지다. 원문 생성 작업의 {@code sourceChanged}와는 다른 값이다.
     */
    private static ContentReviewResponse.Derived derived(long count, AiJob job, ContentDocument document,
                                                         ContentRevision source, String snapshotHash, String currentHash) {
        if (count > Integer.MAX_VALUE) {
            throw new IllegalStateException("review has " + count + " suggestions");
        }
        return new ContentReviewResponse.Derived((int) count, job.isSimulated(),
                source.getContentRevisionId().equals(document.getCurrentRevisionId()),
                !snapshotHash.equals(currentHash));
    }

    /**
     * 검토 작업과 스냅샷이 이 검토·문서·원문 버전의 것인지 확인한다(B14.6 결과 저장 때의 검사와 같은 관계). 작업 목적·상태,
     * 스냅샷 스키마 버전 기록, 스냅샷 대상의 원문·문서·작업·상품, 작업 행의 상품, 스냅샷 원문 사본(번호·유형·제목·본문)이
     * 지금의 원문 버전과 같은지 본다. 오류 문구에는 ID만 넣는다.
     */
    private static ContentReviewSnapshot verifiedSnapshot(ContentReview review, AiJob job, ContentDocument document,
                                                          ContentRevision source) {
        long reviewId = review.getContentReviewId();
        if (job.getPurpose() != AiJobPurpose.CONTENT_REVIEW) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " of review " + reviewId
                    + " is not a content review job");
        }
        if (job.getStatus() != AiJobStatus.SUCCEEDED) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " of review " + reviewId + " is "
                    + job.getStatus() + ", not SUCCEEDED");
        }
        if (!Objects.equals(job.getSnapshotSchemaVersion(), ContentReviewSnapshot.SCHEMA_VERSION)) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " records snapshot schema "
                    + job.getSnapshotSchemaVersion());
        }
        ContentReviewSnapshot snapshot;
        try {
            snapshot = ContentReviewSnapshot.parse(job.getInputSnapshot());
        } catch (IllegalStateException e) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " of review " + reviewId + ": " + e.getMessage());
        }
        ContentReviewSnapshot.Target target = snapshot.target();
        if (target.contentRevisionId() != review.getContentRevisionId()
                || target.contentDocumentId() != document.getContentDocumentId()
                || target.workProjectId() != document.getWorkProjectId()
                || target.productId() != document.getProductId()
                || !Objects.equals(job.getProductId(), target.productId())) {
            throw new IllegalStateException("snapshot of AI job " + job.getAiJobId() + " targets another document,"
                    + " version or product than review " + reviewId);
        }
        ContentReviewSnapshot.Text text = snapshot.text();
        if (text.revisionNo() != source.getRevisionNo() || text.sourceType() != source.getSourceType()
                || !text.title().equals(source.getTitle()) || !source.hasBody(text.body())) {
            throw new IllegalStateException("snapshot text of AI job " + job.getAiJobId()
                    + " differs from source version " + source.getContentRevisionId());
        }
        return snapshot;
    }

    /** 일괄 조회 결과에 있어야 하는 행이 없으면 FK가 막는 데이터 불일치이므로 500으로 알린다. */
    private static <T> T present(T value, String what) {
        if (value == null) throw new IllegalStateException(what + " is missing");
        return value;
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.RESOURCE_NOT_FOUND);
    }
}
