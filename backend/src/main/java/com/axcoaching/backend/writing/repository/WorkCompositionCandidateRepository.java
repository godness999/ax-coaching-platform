package com.axcoaching.backend.writing.repository;

import com.axcoaching.backend.writing.entity.WorkCompositionCandidate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * W3-1 구성 후보(V13). 모두 잠금 없는 일반 조회다. 소유 확인은 호출자가 먼저 제작 작업을 세션 프로필 범위로 찾은 뒤
 * 그 작업 ID로만 조회해 지킨다(후보는 작업 ID 조건 없이 찾지 않는다).
 */
public interface WorkCompositionCandidateRepository extends Repository<WorkCompositionCandidate, Long> {

    /** 작업의 가장 최근 후보 묶음의 AI 작업 ID(없으면 null). 인덱스 {@code (work_project_id, ai_job_id)}. */
    @Query("select max(c.aiJobId) from WorkCompositionCandidate c where c.workProjectId = :workProjectId")
    Long findLatestAiJobId(@Param("workProjectId") long workProjectId);

    /** 한 작업이 만든 후보 묶음(번호 순). */
    List<WorkCompositionCandidate> findByAiJobIdOrderByCandidateNoAsc(Long aiJobId);

    /** 작업 소속을 같은 조건으로 확인한 후보 한 개. */
    Optional<WorkCompositionCandidate> findByWorkCompositionCandidateIdAndWorkProjectId(Long candidateId, Long workProjectId);

    <S extends WorkCompositionCandidate> S save(S candidate);

    void flush();
}
