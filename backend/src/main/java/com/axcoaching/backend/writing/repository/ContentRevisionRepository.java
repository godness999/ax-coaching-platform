package com.axcoaching.backend.writing.repository;

import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.DocumentType;
import com.axcoaching.backend.writing.entity.ResultSource;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * content_revision persistence (ERD 4.10, 8.9). Insert-only: no update/delete methods, so earlier
 * versions are never changed through this repository (a changed result body is a new row).
 *
 * <p>Writes run after the caller locked the document row ({@link ContentDocumentRepository}); the
 * previous confirmed version and {@code MAX(revision_no)} are then plain reads that cannot change before
 * commit, and {@code (content_document_id, revision_no)} UNIQUE is the last defence.
 */
public interface ContentRevisionRepository extends Repository<ContentRevision, Long> {

    /**
     * A version of the given document by ID (document ownership in the same predicate): the document's
     * confirmed pointer target, compared with the new body ("same body again", API 8.5). Empty only if the
     * pointer were inconsistent, which the composite FK prevents.
     */
    @Query("""
            select r from ContentRevision r
            where r.contentRevisionId = :revisionId and r.contentDocument.contentDocumentId = :documentId
            """)
    Optional<ContentRevision> findByIdAndDocumentId(
            @Param("revisionId") Long revisionId, @Param("documentId") Long documentId);

    /**
     * W2-2-3(API B14.3 EP-RV-02): 한 문서에 속한 여러 버전을 한 번의 일반 조회로 읽는다(잠금 없음, 순서 없음). 검토 이력 한
     * 페이지의 원문 버전을 검토마다 따로 읽지 않기 위한 것이다. 문서 소속을 같은 조건에 넣으므로 다른 문서의 ID는 결과에서
     * 빠지며, 빠진 ID의 처리는 호출자가 정한다. 호출자는 비어 있지 않은 ID 목록을 넘긴다.
     */
    @Query("""
            select r from ContentRevision r
            where r.contentRevisionId in :revisionIds and r.contentDocument.contentDocumentId = :documentId
            """)
    List<ContentRevision> findAllByIdInAndDocumentId(
            @Param("revisionIds") Collection<Long> revisionIds, @Param("documentId") Long documentId);

    /**
     * W2-2-3(API B14.3 EP-RV-03): 버전 ID로 그 버전이 속한 문서 ID만 읽는다(일반 조회, 잠금·조인 없음). 검토 상세는 검토 원문
     * 버전에서 문서를 찾은 뒤 그 문서가 W1 상품 소개글인지 {@code ContentDocumentRepository.findProductDescriptionById}로 따로
     * 확인한다. 버전이 없으면 빈 값이다.
     */
    @Query("select r.contentDocument.contentDocumentId from ContentRevision r where r.contentRevisionId = :revisionId")
    Optional<Long> findDocumentIdById(@Param("revisionId") Long revisionId);

    /**
     * W1-3 (API B13.6): the {@code AI_GENERATED} version an AI job produced, through the
     * {@code uq_content_revision_ai_job} UNIQUE index (at most one row per job). Used for the job's result link
     * ({@code contentDocumentId} is readable from the lazy document reference without a query) and to detect a
     * result that is already stored. Empty when the job produced no version (pending, failed, cancelled, or not
     * a product-description job). Plain read, no lock and no document-kind filter: the caller checks the job's
     * purpose, and the UNIQUE index stays the last defence against a second version of the same job.
     */
    @Query("select r from ContentRevision r where r.aiJobId = :aiJobId")
    Optional<ContentRevision> findByAiJobId(@Param("aiJobId") Long aiJobId);

    /**
     * W1-3 (API B13.5 {@code brandDocument}): the version the confirmed pointer of the profile's result document
     * for {@code source} names, i.e. the latest confirmed result (not the highest number), with its document.
     * Empty when the source has no record yet. Plain read without locks; uses the
     * {@code (creator_profile_id, result_source)} UNIQUE index and the primary key.
     */
    @Query("""
            select r from ContentRevision r join fetch r.contentDocument d
            where d.creatorProfile.creatorProfileId = :profileId and d.resultSource = :resultSource
              and r.contentRevisionId = d.confirmedRevisionId and r.confirmedAt is not null
            """)
    Optional<ContentRevision> findLatestConfirmedResult(
            @Param("profileId") Long profileId, @Param("resultSource") ResultSource resultSource);

    /** Highest version number of the document, 0 without versions; the next version is this + 1. */
    @Query("select coalesce(max(r.revisionNo), 0) from ContentRevision r where r.contentDocument.contentDocumentId = :documentId")
    int findMaxRevisionNo(@Param("documentId") Long documentId);

    /** Inserts a new version and assigns its ID, so the document pointers can be moved to it. */
    <S extends ContentRevision> S saveAndFlush(S revision);

    /**
     * W1 EP-WR-06 with {@code confirmedOnly=false} (API B13.4): every version of one document, past and
     * confirmed versions included, in the fixed order {@code revisionNo DESC, contentRevisionId DESC}. Whether
     * the document exists and is a W1 product description is the caller's check
     * ({@link ContentDocumentRepository#findProductDescriptionById}, 404 before this query), so this filters by
     * the version's own FK column only (no join, no lock). The highest number is not assumed to be the current
     * text; the caller compares with the document pointers. The document stays a lazy reference (its ID is
     * readable without a query). Spring Data derives the count query from this one (same predicate, without
     * the order). Pass an unsorted {@link Pageable}: the order is part of the contract and a Pageable sort
     * would be appended after it. Offset paging: a version added between two page requests shifts later pages.
     */
    @Query("""
            select r from ContentRevision r
            where r.contentDocument.contentDocumentId = :documentId
            order by r.revisionNo desc, r.contentRevisionId desc
            """)
    Page<ContentRevision> findPageByDocumentId(@Param("documentId") Long documentId, Pageable pageable);

    /**
     * W1 EP-WR-06 with {@code confirmedOnly=true}: the document's confirmation history, i.e. every version
     * with {@code confirmed_at} set, not only the one the document's confirmed pointer names (a version keeps
     * its {@code confirmedAt} after the pointer moves on; the latest one is marked by the caller as
     * {@code isLatestConfirmed}). Same order, scope, caller checks and derived count as
     * {@link #findPageByDocumentId}.
     */
    @Query("""
            select r from ContentRevision r
            where r.contentDocument.contentDocumentId = :documentId and r.confirmedAt is not null
            order by r.revisionNo desc, r.contentRevisionId desc
            """)
    Page<ContentRevision> findConfirmedPageByDocumentId(@Param("documentId") Long documentId, Pageable pageable);

    /**
     * D-RS-01 (API 6.9, ERD 8.9): every confirmed version of the profile's result documents, all past versions
     * included, ordered {@code confirmed_at ASC, content_revision_id ASC}: the onboarding result documents
     * ({@code result_source} set) and, since W2-7 (WU-03 변경), the work draft product descriptions
     * ({@code PRODUCT_DESCRIPTION} linked to a work draft, {@code result_source} NULL). A version counts only
     * through its own {@code confirmed_at}, never through the document's current pointer, so unconfirmed
     * AI/manual/review-applied versions stay out and every past confirmation stays in. Optional filters: list
     * category and source (null = no filter; a source filter never matches product descriptions). The document
     * is fetched in the same query (no per-row document load); the separate count query has no fetch. One
     * query keeps the contract order and paging across both kinds. Pass an unsorted {@link Pageable}: the
     * order is part of the contract. Work drafts and unconfirmed texts never appear.
     */
    @Query(value = """
            select r from ContentRevision r join fetch r.contentDocument d
            where d.creatorProfile.creatorProfileId = :profileId
              and r.confirmedAt is not null
              and (d.resultSource is not null
                   or (d.documentType = com.axcoaching.backend.writing.entity.DocumentType.PRODUCT_DESCRIPTION
                       and d.workProject is not null))
              and (:documentType is null or d.documentType = :documentType)
              and (:resultSource is null or d.resultSource = :resultSource)
            order by r.confirmedAt asc, r.contentRevisionId asc
            """,
            countQuery = """
            select count(r) from ContentRevision r join r.contentDocument d
            where d.creatorProfile.creatorProfileId = :profileId
              and r.confirmedAt is not null
              and (d.resultSource is not null
                   or (d.documentType = com.axcoaching.backend.writing.entity.DocumentType.PRODUCT_DESCRIPTION
                       and d.workProject is not null))
              and (:documentType is null or d.documentType = :documentType)
              and (:resultSource is null or d.resultSource = :resultSource)
            """)
    Page<ContentRevision> findResults(@Param("profileId") Long profileId,
                                      @Param("documentType") DocumentType documentType,
                                      @Param("resultSource") ResultSource resultSource, Pageable pageable);

    /**
     * One confirmed onboarding result version with its document (same query), e.g. the version a
     * stage acceptance is linked to ({@code accepted_revision_id}) for a repeated D-CP-02 response.
     */
    @Query("""
            select r from ContentRevision r join fetch r.contentDocument d
            where r.contentRevisionId = :revisionId and d.creatorProfile.creatorProfileId = :profileId
              and d.resultSource is not null and r.confirmedAt is not null
            """)
    Optional<ContentRevision> findResultById(@Param("profileId") Long profileId, @Param("revisionId") Long revisionId);
}
