package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobAcceptance;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.work.dto.WorkProjectResponse;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.work.service.WorkStepRules;
import com.axcoaching.backend.writing.dto.WorkCompositionGenerationRequest.WorkCompositionGenerationCommand;
import com.axcoaching.backend.writing.dto.WorkCompositionSelectionRequest;
import com.axcoaching.backend.writing.dto.WorkCompositionSuggestionsResponse;
import com.axcoaching.backend.writing.entity.WorkCompositionCandidate;
import com.axcoaching.backend.writing.repository.WorkCompositionCandidateRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W3-1 제작 3단계 AI 구성 제안(API B15): EP-WC-01 접수, EP-WC-02 최근 후보 조회, EP-WC-03 후보 선택. 작업 상태·취소는 공통
 * D-AI-01·02, 실행·결과 저장은 {@link WorkCompositionJobs}다.
 *
 * <p><b>소유 확인.</b> 세 API 모두 먼저 별도 읽기 전용 트랜잭션에서 세션 프로필 범위의 일반 조회로 작업을 찾는다(없거나 남의
 * 작업이면 잠금 없이 404, AUTH-2-2 규칙). 후보는 그 작업 ID 조건으로만 찾으므로 남의 후보는 없는 후보와 같은 404다.
 *
 * <p><b>접수 순서(EP-WC-01).</b> 쓰기 트랜잭션(공통 {@link AiJobAcceptance})의 첫 문장이 작업 {@code FOR SHARE} → 공통 접수
 * 게이트 → 멱등 키(첫 일반 읽기: 같은 키·같은 해시는 202 재생, 다른 해시는 409) → {@code expectedVersion} 409 → 0~2단계
 * 입력(422 PRODUCT_NOT_READY·WORK_STEP_INCOMPLETE) → 제공자 503 → 대기열 503·속도 429 → 스냅샷 256 KiB(422) → PENDING
 * INSERT → 커밋 → 202. 잠금 순서 작업 → 게이트는 EP-WR-05(작업 → 문서 → 게이트)와 같은 방향이고 게이트를 쥔 경로는 작업 행을
 * 기다리지 않는다. 작업·상품·이전 후보는 바꾸지 않는다.
 *
 * <p><b>선택(EP-WC-03).</b> 작업 {@code FOR UPDATE} → 후보(작업 소속, 404) → version 409 → 최신 묶음이 아니면 409
 * CANDIDATE_NOT_CURRENT → concept를 후보 본문으로 바꾸고 version +1(이미 같으면 무변경 200). 다른 작업 값·단계는 그대로다.
 */
@Service
public class WorkCompositionService {
    private final WorkProjectRepository works;
    private final ProductRepository products;
    private final AiJobRepository jobs;
    private final WorkCompositionCandidateRepository candidates;
    private final ProductDescriptionInputReader reader;
    private final WorkCompositionProviders providers;
    private final WorkCompositionJobs compositionJobs;
    private final AiJobAcceptance acceptance;
    private final Clock clock;
    private final TransactionTemplate read;
    private final TransactionTemplate write;

    WorkCompositionService(WorkProjectRepository works, ProductRepository products, AiJobRepository jobs,
                           WorkCompositionCandidateRepository candidates, ProductDescriptionInputReader reader,
                           WorkCompositionProviders providers, WorkCompositionJobs compositionJobs,
                           AiJobAcceptance acceptance, Clock clock, PlatformTransactionManager transactionManager) {
        this.works = works;
        this.products = products;
        this.jobs = jobs;
        this.candidates = candidates;
        this.reader = reader;
        this.providers = providers;
        this.compositionJobs = compositionJobs;
        this.acceptance = acceptance;
        this.clock = clock;
        read = new TransactionTemplate(transactionManager);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
        write = new TransactionTemplate(transactionManager);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** EP-WC-01: 새 작업 또는 같은 요청의 재생. 커밋 뒤에만 돌려준다. */
    public AiJobAcceptedResponse accept(long profileId, WorkCompositionGenerationCommand command) {
        Objects.requireNonNull(command, "command");
        requireOwnedWork(profileId, command.workProjectId());
        return acceptance.accept(profileId, command.idempotencyKey(), command.requestHash(), () -> attempt(profileId, command));
    }

    private AiJobAcceptedResponse attempt(long profileId, WorkCompositionGenerationCommand command) {
        WorkProject work = works.findByIdAndCreatorProfileIdForShare(command.workProjectId(), profileId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        acceptance.lockGate();
        Optional<AiJobAcceptedResponse> replay = acceptance.replay(profileId, command.idempotencyKey(), command.requestHash());
        if (replay.isPresent()) {
            return replay.get();
        }
        requireVersion(work, command.expectedVersion());
        Product product = work.getProductId() == null ? null
                : products.findByProductIdAndCreatorProfile_CreatorProfileId(work.getProductId(), profileId).orElse(null);
        WorkStepRules.requireReadyForComposition(work.draft(), product);

        WorkCompositionProvider provider = providers.current()
                .orElseThrow(() -> new ApiException(ErrorCode.AI_NOT_CONFIGURED));
        Instant now = clock.instant();
        acceptance.requireCapacity(now);

        ProductDescriptionInputs inputs = reader.readForWork(profileId, work)
                .orElseThrow(() -> new IllegalStateException("work draft " + work.getWorkProjectId() + " lost its product"));
        WorkCompositionSnapshot snapshot = WorkCompositionSnapshot.of(work, inputs);
        String json = snapshot.write();
        if (WorkCompositionSnapshot.utf8Length(json) > WorkCompositionSnapshot.MAX_BYTES) {
            throw new ApiException(ErrorCode.INPUT_TOO_LARGE);
        }
        AiJob job = jobs.save(AiJob.accept(profileId, AiJobPurpose.WORK_COMPOSITION, snapshot.productId(),
                command.idempotencyKey(), command.requestHash(), json, WorkCompositionSnapshot.SCHEMA_VERSION,
                provider.promptVersion(), provider.provider(), provider.currentModelName(), now));
        jobs.flush();
        return AiJobAcceptedResponse.from(job, false);
    }

    /** EP-WC-02: 작업의 가장 최근 후보 묶음(없으면 빈 묶음). 아무것도 쓰지 않는다. */
    public WorkCompositionSuggestionsResponse suggestions(long profileId, long workProjectId) {
        return read.execute(status -> {
            WorkProject work = works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(workProjectId, profileId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
            String workId = DecimalStrings.id(workProjectId);
            String workVersion = DecimalStrings.version(work.getVersion());
            Long latest = candidates.findLatestAiJobId(workProjectId);
            if (latest == null) {
                return new WorkCompositionSuggestionsResponse(workId, workVersion, null, false, false, null, List.of());
            }
            AiJob job = jobs.findByProfileAndId(profileId, latest).orElseThrow(() ->
                    new IllegalStateException("composition bundle of job " + latest + " belongs to another profile"));
            WorkCompositionSnapshot snapshot = WorkCompositionSnapshot.fromJob(job);
            if (snapshot.workProjectId() != workProjectId) {
                throw new IllegalStateException("composition job " + latest + " targets another work draft");
            }
            List<WorkCompositionCandidate> bundle = candidates.findByAiJobIdOrderByCandidateNoAsc(latest);
            String concept = work.getConcept();
            List<WorkCompositionSuggestionsResponse.Candidate> items = bundle.stream()
                    .map(c -> new WorkCompositionSuggestionsResponse.Candidate(
                            DecimalStrings.id(c.getWorkCompositionCandidateId()), c.getCandidateNo(), c.getTitle(),
                            c.getBody(), c.getReason(), c.getBody().equals(concept)))
                    .toList();
            return new WorkCompositionSuggestionsResponse(workId, workVersion, DecimalStrings.id(latest), job.isSimulated(),
                    compositionJobs.sourceChanged(profileId, work, snapshot),
                    UtcTimestamps.format(bundle.getFirst().getCreatedAt()), items);
        });
    }

    /** EP-WC-03: 고른 후보 본문을 작업의 구성 방향으로 저장한 뒤의 작업(무변경도 200). */
    public WorkProjectResponse select(long profileId, long workProjectId, WorkCompositionSelectionRequest.Command command) {
        requireOwnedWork(profileId, workProjectId);
        return write.execute(status -> {
            WorkProject work = works.findByIdAndCreatorProfileIdForUpdate(workProjectId, profileId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
            WorkCompositionCandidate candidate = candidates
                    .findByWorkCompositionCandidateIdAndWorkProjectId(command.candidateId(), workProjectId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
            requireVersion(work, command.expectedVersion());
            if (!candidate.getAiJobId().equals(candidates.findLatestAiJobId(workProjectId))) {
                throw new ApiException(ErrorCode.CANDIDATE_NOT_CURRENT);
            }
            WorkProject.Draft draft = work.draft();
            if (work.changeDraft(draft.title(), work.getProduct(), draft.context(), candidate.getBody(), draft.step(),
                    clock.instant())) {
                works.flush();
            }
            return WorkProjectResponse.from(work);
        });
    }

    private void requireOwnedWork(long profileId, long workProjectId) {
        read.executeWithoutResult(status -> works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(workProjectId, profileId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND)));
    }

    private static void requireVersion(WorkProject work, long expectedVersion) {
        long current = work.getVersion();
        if (current != expectedVersion) {
            throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of(
                    "resourceType", "WORK_PROJECT",
                    "resourceId", DecimalStrings.id(work.getWorkProjectId()),
                    "currentVersion", DecimalStrings.version(current)));
        }
    }
}
