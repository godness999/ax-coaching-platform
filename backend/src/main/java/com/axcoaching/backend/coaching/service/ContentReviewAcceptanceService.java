package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobAcceptance;
import com.axcoaching.backend.coaching.dto.ContentReviewAcceptanceCommand;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport.LockedTarget;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** EP-RV-01의 검토 원문과 출처를 고정하고 공통 AI 실행기에 넘길 작업 한 건을 접수한다. */
@Service
public class ContentReviewAcceptanceService {
    private final ProductDescriptionReviewSupport writing;
    private final AiJobAcceptance acceptance;
    private final ContentReviewProviders providers;
    private final AiJobRepository jobs;
    private final Clock clock;

    /** writing의 잠금 조회와 공통 AI 접수·저장을 연결한다. */
    ContentReviewAcceptanceService(ProductDescriptionReviewSupport writing, AiJobAcceptance acceptance,
                                   ContentReviewProviders providers, AiJobRepository jobs, Clock clock) {
        this.writing = writing;
        this.acceptance = acceptance;
        this.providers = providers;
        this.jobs = jobs;
        this.clock = clock;
    }

    /** 별도 읽기 전용 트랜잭션으로 대상을 확인하고, 접수 커밋 뒤 신규 또는 재생 응답을 반환한다. */
    public AiJobAcceptedResponse accept(long profileId, ContentReviewAcceptanceCommand command) {
        long workProjectId = writing.writeTarget(profileId, command.documentId());
        return acceptance.accept(profileId, command.idempotencyKey(), command.requestHash(),
                () -> attempt(profileId, command, workProjectId));
    }

    /** 문서 잠금과 게이트 뒤 멱등 키를 첫 일반 읽기로 조회하고 B14.3 순서대로 신규 접수를 판정한다. */
    private AiJobAcceptedResponse attempt(long profileId, ContentReviewAcceptanceCommand command, long workProjectId) {
        LockedTarget locked = writing.lockForAcceptance(profileId, command.documentId(), workProjectId);
        acceptance.lockGate();
        Optional<AiJobAcceptedResponse> replay = acceptance.replay(profileId, command.idempotencyKey(), command.requestHash());
        if (replay.isPresent()) {
            return replay.get();
        }

        ContentDocument document = locked.document();
        ContentRevision source = writing.requireRevision(document, command.contentRevisionId());
        locked.requireVersion(command.expectedVersion());
        Long currentId = document.getCurrentRevisionId();
        if (currentId == null) {
            throw new ApiException(ErrorCode.DOCUMENT_EMPTY);
        }
        if (currentId != command.contentRevisionId()) {
            throw new ApiException(ErrorCode.CURRENT_REVISION_CHANGED);
        }
        locked.requireSameProduct();

        ContentReviewProvider provider = providers.current()
                .orElseThrow(() -> new ApiException(ErrorCode.AI_NOT_CONFIGURED));
        Instant now = clock.instant();
        acceptance.requireCapacity(now);

        ContentReviewSnapshot snapshot = ContentReviewSnapshot.of(document, source, writing.currentInputs(document));
        AiJob job = jobs.save(AiJob.accept(profileId, AiJobPurpose.CONTENT_REVIEW, document.getProductId(),
                command.idempotencyKey(), command.requestHash(), snapshot.canonicalJson(), ContentReviewSnapshot.SCHEMA_VERSION,
                provider.promptVersion(), provider.provider(), provider.currentModelName(), now));
        jobs.flush();
        return AiJobAcceptedResponse.from(job, false);
    }
}
