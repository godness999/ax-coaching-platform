package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.service.AiJobApplyOutcome;
import com.axcoaching.backend.ai.service.AiJobTarget;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.entity.WorkCompositionCandidate;
import com.axcoaching.backend.writing.repository.WorkCompositionCandidateRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * W3-1 {@code WORK_COMPOSITION} 작업을 공통 실행기에 연결한다(API B15.6). 실행은 고정 스냅샷과 기록된 제공자·모델로
 * 트랜잭션 밖에서 하고, 결과 검증을 통과한 후보 3개만 실행기의 완료 트랜잭션({@code ai_job} 잠금 뒤)에서 SUCCEEDED·토큰과
 * 함께 INSERT한다. 접수 뒤 작업 입력이 바뀌어도 후보는 보존하며 {@code sourceChanged}로만 알린다(작업의 concept는 바꾸지
 * 않는다: 선택은 사용자의 EP-WC-03). 진행 중 포인터가 없으므로 실패·취소·복구 때 정리할 업무 데이터도 없다.
 */
@Component
class WorkCompositionJobs implements AiJobTarget<WorkCompositionOutput.Validated> {
    private final WorkCompositionProviders providers;
    private final WorkProjectRepository works;
    private final WorkCompositionCandidateRepository candidates;
    private final ProductDescriptionInputReader reader;

    WorkCompositionJobs(WorkCompositionProviders providers, WorkProjectRepository works,
                        WorkCompositionCandidateRepository candidates, ProductDescriptionInputReader reader) {
        this.providers = providers;
        this.works = works;
        this.candidates = candidates;
        this.reader = reader;
    }

    @Override
    public boolean supports(AiJobPurpose purpose) {
        return purpose == AiJobPurpose.WORK_COMPOSITION;
    }

    @Override
    public WorkCompositionOutput.Validated execute(AiJob job) {
        WorkCompositionSnapshot snapshot = WorkCompositionSnapshot.fromJob(job);
        WorkCompositionProvider provider = providers.forJob(job);
        return WorkCompositionOutput.validate(snapshot.inputs(), provider.compose(snapshot.inputs(), job.getModelName()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public AiJobApplyOutcome apply(AiJob job, WorkCompositionOutput.Validated result, Instant now) {
        WorkCompositionSnapshot snapshot = WorkCompositionSnapshot.fromJob(job);
        // 작업 소유 프로필의 작업인지 일반 조회로 확인한다(삭제 API는 없고 FK가 행을 지키므로 없으면 서버 결함 → 롤백).
        requireWork(job, snapshot);
        int no = 0;
        for (WorkCompositionProvider.Candidate candidate : result.candidates()) {
            candidates.save(WorkCompositionCandidate.create(snapshot.workProjectId(), job.getAiJobId(), no++,
                    candidate.title(), candidate.text(), candidate.reason(), now));
        }
        candidates.flush();
        return AiJobApplyOutcome.applied(AiJobResultResponse.workComposition(snapshot.workProjectId(), job.getAiJobId()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(AiJob job, Instant now) {
        // 진행 중 포인터가 없다. 작업 상태는 공통 실행기가 기록한다.
    }

    @Override
    public AiJobUsage usage(WorkCompositionOutput.Validated result) {
        return result.usage();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public AiJobResultResponse resultOf(AiJob job) {
        if (job.getStatus() != AiJobStatus.SUCCEEDED) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " is not SUCCEEDED");
        }
        WorkCompositionSnapshot snapshot = WorkCompositionSnapshot.fromJob(job);
        List<WorkCompositionCandidate> bundle = candidates.findByAiJobIdOrderByCandidateNoAsc(job.getAiJobId());
        if (bundle.size() != WorkCompositionOutput.COUNT
                || bundle.stream().anyMatch(c -> c.getWorkProjectId() != snapshot.workProjectId())) {
            throw new IllegalStateException("succeeded composition job " + job.getAiJobId() + " has no valid bundle");
        }
        return AiJobResultResponse.workComposition(snapshot.workProjectId(), job.getAiJobId());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean sourceChanged(AiJob job) {
        WorkCompositionSnapshot snapshot = WorkCompositionSnapshot.fromJob(job);
        return sourceChanged(job.getCreatorProfileId(), requireWork(job, snapshot), snapshot);
    }

    /** 스냅샷 해시와 작업의 현재 입력(concept 제외) 해시가 다르면 true. 작업에 상품이 없으면 바뀐 것으로 본다. */
    boolean sourceChanged(long profileId, WorkProject work, WorkCompositionSnapshot snapshot) {
        return reader.readForWork(profileId, work)
                .map(current -> !WorkCompositionSnapshot.currentHash(current).equals(snapshot.inputHash()))
                .orElse(true);
    }

    private WorkProject requireWork(AiJob job, WorkCompositionSnapshot snapshot) {
        return works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(snapshot.workProjectId(), job.getCreatorProfileId())
                .orElseThrow(() -> new IllegalStateException("composition job " + job.getAiJobId()
                        + " has no work draft of its owner"));
    }
}
