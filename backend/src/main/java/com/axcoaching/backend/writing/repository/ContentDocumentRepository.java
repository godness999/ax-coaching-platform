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
 * content_document persistence for onboarding result documents (ERD 4.9, 8.9). Narrow {@link Repository}:
 * no delete/findAll (documents are never deleted; result documents are never archived).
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

    /** Inserts a new result document (pointers NULL) so its ID exists before the first version row. */
    <S extends ContentDocument> S saveAndFlush(S document);

    /** Writes the pointer move so the document version increment is applied inside the transaction. */
    void flush();
}
