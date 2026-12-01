package com.axcoaching.backend.coaching.repository;

import com.axcoaching.backend.coaching.entity.ContentReview;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * ERD 4.13의 검토 결과 조회를 담당한다. 검토 원문과 AI 작업은 저장된 참조 ID로 식별한다.
 */
public interface ContentReviewRepository extends Repository<ContentReview, Long> {

    /**
     * EP-RV-03 상세 및 EP-RV-04·05 사전 검증에서 검토를 기본키로 읽는다.
     * 원문 버전의 W1 문서 소속과 검토가 없을 때의 응답은 호출자가 판정한다.
     */
    Optional<ContentReview> findById(Long reviewId);

    /**
     * API B14.6의 작업 결과 링크(resultOf)에 쓰인다. V9의 ai_job_id UNIQUE로 작업당 한 건을 찾고,
     * 결과 행이 없으면 빈 Optional을 반환한다.
     */
    @Query("select r from ContentReview r where r.aiJobId = :aiJobId")
    Optional<ContentReview> findByAiJobId(@Param("aiJobId") Long aiJobId);

    /**
     * EP-RV-02 이력. 원문 버전을 통해 문서 소속을 확인하고, revisionId가 null이면 그 문서의 모든 원문 버전을 포함한다.
     * 목록과 count는 동일한 문서·버전 조건을 사용한다. 최신 저장 결과부터 보여 주며 같은 시각은 검토 ID 내림차순으로
     * 순서를 확정한다. 정렬은 쿼리에 고정되어 있으므로 호출자는 정렬 없는 Pageable을 전달한다.
     * W1 문서 자격과 선택한 버전의 소속은 호출자가 먼저 확인하고, 한 페이지의 AI 작업은 aiJobId로 일괄 조회한다.
     */
    @Query(value = """
            select r from ContentReview r
            join ContentRevision v on v.contentRevisionId = r.contentRevisionId
            where v.contentDocument.contentDocumentId = :documentId
              and (:revisionId is null or r.contentRevisionId = :revisionId)
            order by r.createdAt desc, r.contentReviewId desc
            """,
            countQuery = """
            select count(r) from ContentReview r
            join ContentRevision v on v.contentRevisionId = r.contentRevisionId
            where v.contentDocument.contentDocumentId = :documentId
              and (:revisionId is null or r.contentRevisionId = :revisionId)
            """)
    Page<ContentReview> findPageByDocumentId(@Param("documentId") Long documentId,
                                            @Param("revisionId") Long revisionId, Pageable pageable);
}
