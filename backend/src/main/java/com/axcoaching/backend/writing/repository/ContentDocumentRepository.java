package com.axcoaching.backend.writing.repository;

import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ResultSource;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * content_document persistence (ERD 4.9, 8.9) for onboarding result documents and, since W1 (API B13), the
 * product descriptions of work drafts. Narrow {@link Repository}: no delete/findAll (documents are never
 * deleted; result documents are never archived). The two kinds never share a query: result queries filter
 * {@code result_source IS NOT NULL}, the {@code findProductDescription*} queries only match
 * {@code PRODUCT_DESCRIPTION} documents with {@code result_source IS NULL} that are linked to a work draft.
 *
 * <p>Lock order (API 8.9): the caller's onboarding write already holds the onboarding root, then its
 * choice_item / onboarding_checkpoint rows; the result document row is locked last, before its versions
 * are read or inserted. Because every result record runs under the root lock, two records of the same
 * source never interleave; the {@code (creator_profile_id, result_source)} UNIQUE is the last defence
 * against a duplicate first INSERT (the caller maps that violation to a retryable 503).
 */
public interface ContentDocumentRepository extends Repository<ContentDocument, Long> {

    /**
     * {@code SELECT ... FOR UPDATE} of the result document of {@code source} through the
     * (creator_profile_id, result_source) unique index. Empty means the source has no record yet (the
     * caller then inserts the document with its first version in the same transaction); the empty locking
     * read also takes the gap lock on that key.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select d from ContentDocument d
            where d.creatorProfile.creatorProfileId = :profileId and d.resultSource = :resultSource
            """)
    Optional<ContentDocument> findResultDocumentForUpdate(
            @Param("profileId") Long profileId, @Param("resultSource") ResultSource resultSource);

    /**
     * D-ON-01 {@code resultHeads}: one row per onboarding result document that has a record, with the version
     * its confirmed pointer names (not the highest revision number) in the same query. Sources without a
     * record have no document and are absent. Ordered by source code order (API 7.3); the stored codes would
     * sort alphabetically. Product texts ({@code result_source IS NULL}) never appear, and only confirmed
     * versions are named, like D-RS-01. Plain read without locks.
     */
    @Query("""
            select new com.axcoaching.backend.writing.repository.ResultHeadRow(
                d.resultSource, d.documentType, r.contentRevisionId, r.revisionNo, r.confirmedAt)
            from ContentDocument d
            join ContentRevision r on r.contentRevisionId = d.confirmedRevisionId and r.contentDocument = d
            where d.creatorProfile.creatorProfileId = :profileId
              and d.resultSource is not null and r.confirmedAt is not null
            order by case d.resultSource
                when com.axcoaching.backend.writing.entity.ResultSource.BRAND_FIRST_DOCUMENT then 0
                when com.axcoaching.backend.writing.entity.ResultSource.BRAND_DOCUMENT then 1
                when com.axcoaching.backend.writing.entity.ResultSource.DESIGN_SYSTEM then 2
                when com.axcoaching.backend.writing.entity.ResultSource.CHECKPOINT_ABOUT then 3
                when com.axcoaching.backend.writing.entity.ResultSource.CHECKPOINT_START then 4
                when com.axcoaching.backend.writing.entity.ResultSource.CHECKPOINT_BRAND then 5
                when com.axcoaching.backend.writing.entity.ResultSource.CHECKPOINT_PRODUCTS then 6
                else 7 end asc
            """)
    List<ResultHeadRow> findResultHeads(@Param("profileId") Long profileId);

    /**
     * W1 EP-WR-12/13 (API B13.4): the product description of one work draft, plain read without locks.
     * Empty means the work draft has no document yet (EP-WR-13 answers {@code document: null}; EP-WR-12 then
     * creates it). Only the work draft's own document matches, so another draft of the same product never
     * does, and result documents ({@code result_source} set, no work draft) are excluded. Uses the
     * {@code uq_content_document_work_project} index; the work draft's ID is compared as the document's FK
     * column (no join). Product and work draft stay lazy references: their IDs are readable without a
     * query, which is all EP-WR-03/13 need for the "same product" check.
     */
    @Query("""
            select d from ContentDocument d
            where d.workProject.workProjectId = :workProjectId
              and d.creatorProfile.creatorProfileId = :profileId
              and d.documentType = com.axcoaching.backend.writing.entity.DocumentType.PRODUCT_DESCRIPTION
              and d.resultSource is null
            """)
    Optional<ContentDocument> findProductDescriptionByWorkProjectId(
            @Param("profileId") Long profileId, @Param("workProjectId") Long workProjectId);

    /**
     * W1 EP-WR-03 (API B13.4): a product description by document ID, plain read without locks. Documents
     * that are not W1 documents (onboarding results, texts without a work draft, other types) are empty,
     * which the service answers with 404 like a missing ID.
     */
    @Query("""
            select d from ContentDocument d
            where d.contentDocumentId = :documentId
              and d.creatorProfile.creatorProfileId = :profileId
              and d.documentType = com.axcoaching.backend.writing.entity.DocumentType.PRODUCT_DESCRIPTION
              and d.resultSource is null and d.workProject is not null
            """)
    Optional<ContentDocument> findProductDescriptionById(
            @Param("profileId") Long profileId, @Param("documentId") Long documentId);

    /**
     * W1 EP-WR-05/08/09/10 and the AI result apply (API B13.8): {@code SELECT ... FOR UPDATE} of one product
     * description by its primary key. Only that row is locked (no joins, the work draft and product are lazy
     * references and stay unlocked). The W1 conditions are part of the predicate, so a result document ID
     * yields empty; but InnoDB still takes the primary-key record lock on the examined row (and the gap lock
     * for an ID that does not exist) until the transaction ends. A caller that must not touch other rows
     * therefore first confirms the document with {@link #findProductDescriptionById} (plain read) and locks
     * only when it exists; the document's kind and work draft never change, so the plain read cannot go
     * stale. A competing transaction reads the pointers and {@code version} only after the first one
     * commits, so the caller's {@code expectedVersion} check sees the committed value.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select d from ContentDocument d
            where d.contentDocumentId = :documentId
              and d.creatorProfile.creatorProfileId = :profileId
              and d.documentType = com.axcoaching.backend.writing.entity.DocumentType.PRODUCT_DESCRIPTION
              and d.resultSource is null and d.workProject is not null
            """)
    Optional<ContentDocument> findProductDescriptionByIdForUpdate(
            @Param("profileId") Long profileId, @Param("documentId") Long documentId);

    /** Inserts a new result document (pointers NULL) so its ID exists before the first version row. */
    <S extends ContentDocument> S saveAndFlush(S document);

    /** Writes the pointer move so the document version increment is applied inside the transaction. */
    void flush();
}
