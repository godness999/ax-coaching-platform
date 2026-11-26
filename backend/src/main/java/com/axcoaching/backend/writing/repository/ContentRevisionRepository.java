package com.axcoaching.backend.writing.repository;

import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.DocumentType;
import com.axcoaching.backend.writing.entity.ResultSource;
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
     * D-RS-01 (API 6.9, ERD 8.9): every confirmed version of the profile's onboarding result documents,
     * all past versions included, ordered {@code confirmed_at ASC, content_revision_id ASC}. Optional
     * filters: list category and source (null = no filter). The document is fetched in the same query (no
     * per-row document load); the separate count query has no fetch. Pass an unsorted {@link Pageable}:
     * the order is part of the contract. Product texts ({@code result_source IS NULL}) and work drafts
     * never appear.
     */
    @Query(value = """
            select r from ContentRevision r join fetch r.contentDocument d
            where d.creatorProfile.creatorProfileId = :profileId
              and d.resultSource is not null and r.confirmedAt is not null
              and (:documentType is null or d.documentType = :documentType)
              and (:resultSource is null or d.resultSource = :resultSource)
            order by r.confirmedAt asc, r.contentRevisionId asc
            """,
            countQuery = """
            select count(r) from ContentRevision r join r.contentDocument d
            where d.creatorProfile.creatorProfileId = :profileId
              and d.resultSource is not null and r.confirmedAt is not null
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
