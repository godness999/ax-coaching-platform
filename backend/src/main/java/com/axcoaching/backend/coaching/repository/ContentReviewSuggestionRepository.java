package com.axcoaching.backend.coaching.repository;

import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * ERD 4.14의 개선 제안 조회를 담당한다. 검토 소속을 확인하는 일반 조회와 제안 행의 잠금 조회를 제공한다.
 */
public interface ContentReviewSuggestionRepository extends Repository<ContentReviewSuggestion, Long> {

    /**
     * EP-RV-03 상세. 해당 검토의 제안만 원문 위치에 따라 매긴 순번 오름차순으로 읽는다.
     * V9의 순번 범위와 검토·순번 UNIQUE가 검토당 최대 세 건을 보장한다.
     */
    @Query("""
            select s from ContentReviewSuggestion s
            where s.contentReview.contentReviewId = :reviewId
            order by s.sequenceNo asc
            """)
    List<ContentReviewSuggestion> findAllByReviewIdInSequenceOrder(@Param("reviewId") Long reviewId);

    /** EP-RV-04 사전 검증. 기본키가 일치하고 지정한 검토에 소속된 제안만 일반 조회로 반환한다. */
    @Query("""
            select s from ContentReviewSuggestion s
            where s.contentReview.contentReviewId = :reviewId and s.contentReviewSuggestionId = :suggestionId
            """)
    Optional<ContentReviewSuggestion> findByReviewIdAndSuggestionId(@Param("reviewId") Long reviewId,
                                                                    @Param("suggestionId") Long suggestionId);

    /**
     * EP-RV-05 사전 검증. 같은 검토에 속하는 선택 제안만 일반 조회로 반환한다.
     * 호출자는 비어 있지 않고 중복 없는 ID 목록을 전달하며, 반환된 ID 집합과 요청 집합이 정확히 같은지 확인한다.
     * 결과 순서는 잠금 순서로 사용하지 않는다.
     */
    @Query("""
            select s from ContentReviewSuggestion s
            where s.contentReview.contentReviewId = :reviewId and s.contentReviewSuggestionId in :suggestionIds
            """)
    List<ContentReviewSuggestion> findAllByReviewIdAndSuggestionIdIn(@Param("reviewId") Long reviewId,
                                                                    @Param("suggestionIds") Collection<Long> suggestionIds);

    /** EP-RV-03 단건의 suggestionCount에 사용할 검토별 제안 수. 제안이 없으면 0을 반환한다. */
    @Query("select count(s) from ContentReviewSuggestion s where s.contentReview.contentReviewId = :reviewId")
    long countByReviewId(@Param("reviewId") Long reviewId);

    /**
     * EP-RV-02 한 페이지의 suggestionCount를 검토 ID별로 한 번에 집계한다.
     * 호출자는 비어 있지 않고 중복 없는 검토 ID 목록을 전달하며, 결과에 없는 검토의 제안 수를 0으로 채운다.
     */
    @Query("""
            select new com.axcoaching.backend.coaching.repository.ContentReviewSuggestionCount(
                s.contentReview.contentReviewId, count(s))
            from ContentReviewSuggestion s
            where s.contentReview.contentReviewId in :reviewIds
            group by s.contentReview.contentReviewId
            """)
    List<ContentReviewSuggestionCount> countByReviewIds(@Param("reviewIds") Collection<Long> reviewIds);

    /**
     * EP-RV-05 반복 반영 판정에 사용할 집합이다. 지정한 검토에서 같은 반영 버전에 연결된 제안만 읽는다.
     * 요청 집합과의 비교 및 반복 응답 판정은 호출자가 담당한다.
     */
    @Query("""
            select s from ContentReviewSuggestion s
            where s.contentReview.contentReviewId = :reviewId and s.appliedRevisionId = :appliedRevisionId
            """)
    List<ContentReviewSuggestion> findAllByReviewIdAndAppliedRevisionId(@Param("reviewId") Long reviewId,
                                                                     @Param("appliedRevisionId") Long appliedRevisionId);

    /**
     * API B14.7, EP-RV-04·05. 기본키에 해당하는 제안 한 행만 비관적 쓰기 잠금으로 읽는다.
     * 연관 검토는 지연 로딩을 유지한다. 호출자는 별도 읽기 전용 트랜잭션에서 W1 검토와 제안 소속을 일반 조회로
     * 먼저 확인하고, 새 쓰기 트랜잭션에서 일반 읽기 전에 잠금을 획득한다.
     * EP-RV-04는 제안만 잠그고, EP-RV-05는 작업 공유 잠금과 문서 쓰기 잠금 뒤 제안 ID 오름차순으로
     * 이 메서드를 한 건씩 호출한다. 여러 행의 쿼리 결과 정렬은 잠금 획득 순서를 보장하지 않는다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ContentReviewSuggestion s where s.contentReviewSuggestionId = :suggestionId")
    Optional<ContentReviewSuggestion> findByIdForUpdate(@Param("suggestionId") Long suggestionId);

    /**
     * 보류·미결정 변경(EP-RV-04)을 트랜잭션 안에서 즉시 반영한다. 제약 위반과 {@code @Version} 증가가 커밋 전에
     * 일어나므로, 응답은 이 호출 뒤의 version으로 만든다(커밋이 실패하면 응답 없이 예외다).
     */
    void flush();
}
