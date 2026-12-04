package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.dto.AiJobResponse;
import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * D-AI-01 status and D-AI-02 cancellation (API 4.3, 6.10). Neither takes a version or a body.
 *
 * <p>Cancellation stops <em>applying</em> the result: PENDING ends CANCELLED at once; RUNNING records the
 * request and ends CANCELLED when execution returns (the in-flight call is not interrupted and may be
 * billed). In the same transaction, lock order ai_job → (owner) root → item, the owner's pending pointer
 * is cleared when it still points to this job, so a new generation can be accepted right away. A job
 * that is already finished, or already asked to cancel, is a 200 no-op.
 *
 * <p>소유 확인(AUTH-1-2B): 취소는 먼저 별도 읽기 전용 트랜잭션에서 세션 프로필 범위의 일반 조회로 작업을 확인하고, 없거나
 * 다른 계정의 작업이면 잠금 없이 404다. 프로필 조건을 붙인 {@code FOR UPDATE}만으로는 InnoDB가 PK 행 잠금을 먼저 기다린 뒤
 * 조건을 보므로, 다른 계정의 실행·결과 저장이 그 행을 쥔 동안 남의 요청이 기다리게 된다. 작업 소유자는 바뀌지 않으므로
 * 사전 확인은 낡지 않으며, 쓰기 트랜잭션은 같은 조건의 잠금 조회로 다시 확인한다.
 */
@Service
public class AiJobService {
    private final AiJobRepository jobs;
    private final AiJobTargets targets;
    private final Clock clock;
    private final TransactionTemplate ownership;
    private final TransactionTemplate write;

    public AiJobService(AiJobRepository jobs, AiJobTargets targets, Clock clock,
                        PlatformTransactionManager transactionManager) {
        this.jobs = jobs;
        this.targets = targets;
        this.clock = clock;
        ownership = new TransactionTemplate(transactionManager);
        ownership.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        ownership.setReadOnly(true);
        write = new TransactionTemplate(transactionManager);
    }

    /** D-AI-01: 200 for every status; an unknown ID is 404 (never created). */
    @Transactional(readOnly = true)
    public AiJobResponse get(long profileId, long aiJobId) {
        AiJob job = jobs.findByProfileAndId(profileId, aiJobId).orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        return response(job);
    }

    /** D-AI-02: 200 with the job after the cancellation request (or unchanged when already finished). */
    public AiJobResponse cancel(long profileId, long aiJobId) {
        // 1) 잠금 없는 소유 확인(별도 읽기 전용 트랜잭션): 남의 작업·없는 작업은 여기서 404이며 어떤 행도 기다리지 않는다.
        if (!Boolean.TRUE.equals(ownership.execute(status -> jobs.findByProfileAndId(profileId, aiJobId).isPresent()))) {
            throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        // 2) 쓰기 트랜잭션: 첫 SQL이 작업 행 잠금이다(잠금 순서 ai_job → 루트 → 항목 그대로).
        return write.execute(status -> {
            AiJob job = jobs.findByProfileAndIdForUpdate(profileId, aiJobId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
            Instant now = clock.instant();
            AiJob.CancelOutcome outcome = job.requestCancellation(now);
            if (outcome == AiJob.CancelOutcome.CANCELLED || outcome == AiJob.CancelOutcome.CANCEL_REQUESTED) {
                targets.forPurpose(job.getPurpose()).release(job, now);
                jobs.flush();
            }
            return response(job);
        });
    }

    private AiJobResponse response(AiJob job) {
        AiJobTarget<Object> target = targets.forPurpose(job.getPurpose());
        AiJobResultResponse result = job.getStatus() == AiJobStatus.SUCCEEDED ? target.resultOf(job) : null;
        return AiJobResponse.from(job, result, target.sourceChanged(job));
    }
}
