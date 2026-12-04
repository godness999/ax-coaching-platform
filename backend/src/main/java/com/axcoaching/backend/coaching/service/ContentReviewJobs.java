package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.service.AiJobApplyOutcome;
import com.axcoaching.backend.ai.service.AiJobTarget;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.repository.ContentReviewRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * API B14.6의 검토 작업을 공통 실행기에 연결한다. 실행기는 제공자 호출 뒤 작업을 잠그고,
 * 같은 트랜잭션에서 검토·제안 INSERT와 SUCCEEDED·토큰 기록을 커밋한다.
 */
@Component
public class ContentReviewJobs implements AiJobTarget<ContentReviewProvider.Result> {
    private final ContentReviewProviders providers;
    private final ProductDescriptionReviewSupport writing;
    private final ContentReviewRepository reviews;
    private final EntityManager entityManager;

    /** 기록된 제공자 선택, W1 일반 조회, 검토 조회 및 INSERT에 필요한 의존성만 받는다. */
    ContentReviewJobs(ContentReviewProviders providers, ProductDescriptionReviewSupport writing,
                      ContentReviewRepository reviews, EntityManager entityManager) {
        this.providers = providers;
        this.writing = writing;
        this.reviews = reviews;
        this.entityManager = entityManager;
    }

    /** 상품 소개글 검토 목적만 소유한다. */
    @Override
    public boolean supports(AiJobPurpose purpose) {
        return purpose == AiJobPurpose.CONTENT_REVIEW;
    }

    /** 실행기가 트랜잭션 밖에서 호출하며 접수 시 저장한 스냅샷·제공자·프롬프트·모델을 사용한다. */
    @Override
    public ContentReviewProvider.Result execute(AiJob job) {
        ContentReviewSnapshot snapshot = ContentReviewSnapshot.fromJob(job);
        return providers.forJob(job.getProvider(), job.getPromptVersion()).review(snapshot, job.getModelName());
    }

    /**
     * 실행기가 잠근 RUNNING 작업의 완료 트랜잭션에서 원문을 일반 조회하고 검토와 제안을 INSERT한다.
     * 현재 글이나 출처가 바뀐 경우에도 해당 원문에 검토를 보존한다.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public AiJobApplyOutcome apply(AiJob job, ContentReviewProvider.Result result, Instant now) {
        ContentReviewSnapshot snapshot = ContentReviewSnapshot.fromJob(job);
        requireStoredSource(job.getCreatorProfileId(), snapshot, snapshot.target().contentRevisionId());
        ValidatedContentReview output = result.review();
        ContentReview review = ContentReview.create(snapshot.target().contentRevisionId(), job.getAiJobId(),
                output.summary(), output.missingInformation(), output.factsToVerify(), now);
        // IDENTITY INSERT로 받은 검토 ID를 제안이 참조한다. 두 INSERT와 상태 기록은 같은 트랜잭션에 있다.
        entityManager.persist(review);
        for (ValidatedContentReview.Suggestion suggestion : output.suggestions()) {
            entityManager.persist(ContentReviewSuggestion.create(review, suggestion.sequenceNo(), suggestion.originalText(),
                    suggestion.reason(), suggestion.replacementText(), suggestion.startOffset(), suggestion.endOffset(), now));
        }
        return AiJobApplyOutcome.applied(link(review, snapshot));
    }

    /** 진행 중 검토 포인터가 없어 실패·취소·복구 때 정리할 업무 데이터가 없다. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(AiJob job, Instant now) {
        // 공통 실행기가 작업 상태를 기록한다.
    }

    /** 제공자가 보고한 사용량을 성공 상태와 함께 기록하도록 실행기에 전달한다. */
    @Override
    public AiJobUsage usage(ContentReviewProvider.Result result) {
        return result.usage();
    }

    /** 성공 작업의 유일한 검토를 찾고, 저장 원문과 스냅샷이 일치할 때 상세 링크를 반환한다. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public AiJobResultResponse resultOf(AiJob job) {
        if (job.getStatus() != AiJobStatus.SUCCEEDED) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " is not SUCCEEDED");
        }
        ContentReviewSnapshot snapshot = ContentReviewSnapshot.fromJob(job);
        ContentReview review = reviews.findByAiJobId(job.getAiJobId()).orElseThrow(() ->
                new IllegalStateException("succeeded AI job " + job.getAiJobId() + " has no review"));
        if (!Objects.equals(review.getAiJobId(), job.getAiJobId())) {
            throw new IllegalStateException("review " + review.getContentReviewId() + " belongs to another AI job");
        }
        requireStoredSource(job.getCreatorProfileId(), snapshot, review.getContentRevisionId());
        return link(review, snapshot);
    }

    /** 어느 작업 상태에서도 EP-RV-02·03과 같은 W1 출처 해시를 사용한다. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean sourceChanged(AiJob job) {
        ContentReviewSnapshot snapshot = ContentReviewSnapshot.fromJob(job);
        return ContentReviewSnapshot.sourceChanged(snapshot.inputHash(),
                writing.currentInputHash(requireDocument(job.getCreatorProfileId(), snapshot)));
    }

    /** 작업 소유 프로필의 지정 문서 소속 원문을 일반 조회해 스냅샷 원문 사본과 대조한다. */
    private void requireStoredSource(long profileId, ContentReviewSnapshot snapshot, long revisionId) {
        ContentDocument document = requireDocument(profileId, snapshot);
        ContentRevision source = writing.revisionsOf(document, List.of(revisionId)).get(revisionId);
        if (source == null) {
            throw new IllegalStateException("version " + revisionId + " is not in review target document "
                    + snapshot.target().contentDocumentId());
        }
        snapshot.requireSource(source);
    }

    /** 작업 소유 프로필 문서의 W1 자격과 접수 시 고정된 상품·작업 참조를 확인한다. */
    private ContentDocument requireDocument(long profileId, ContentReviewSnapshot snapshot) {
        long documentId = snapshot.target().contentDocumentId();
        ContentDocument document = writing.findDocument(profileId, documentId).orElseThrow(() ->
                new IllegalStateException("review target document " + documentId + " is not a W1 document"));
        snapshot.requireDocument(document);
        return document;
    }

    /** 검토와 원문의 ID를 담은 같은 서버의 상세 링크를 만든다. */
    private static AiJobResultResponse link(ContentReview review, ContentReviewSnapshot snapshot) {
        return AiJobResultResponse.contentReview(review.getContentReviewId(), snapshot.target().contentDocumentId(),
                review.getContentRevisionId());
    }
}
