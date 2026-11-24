package com.axcoaching.backend.writing.repository;

import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ResultSource;
import jakarta.persistence.LockModeType;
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

    /** Inserts a new result document (pointers NULL) so its ID exists before the first version row. */
    <S extends ContentDocument> S saveAndFlush(S document);

    /** Writes the pointer move so the document version increment is applied inside the transaction. */
    void flush();
}
