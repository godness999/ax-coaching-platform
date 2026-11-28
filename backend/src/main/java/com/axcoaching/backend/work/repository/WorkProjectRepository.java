package com.axcoaching.backend.work.repository;

import com.axcoaching.backend.work.entity.WorkProject;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Persistence for work drafts (D-WK-01~04). Reads that build a {@code WorkProject} response fetch the
 * optional product in the same query (left join) so the derived {@code productAvailable} needs no extra
 * select per row. The write lock deliberately does not join the product: the service reads it afterwards
 * with {@code ProductRepository#findByIdAndCreatorProfileIdForShare} (lock order work_project → product).
 */
public interface WorkProjectRepository extends Repository<WorkProject, Long> {

    /**
     * D-WK-02 replay check by the profile-scoped unique creation key (ASCII binary, case-sensitive), without a
     * lock. Returns the current state of the committed row, product included.
     */
    @EntityGraph(attributePaths = "product")
    Optional<WorkProject> findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(long profileId, String creationIdempotencyKey);

    /** D-WK-03 and response re-read: the owned draft with its product, without a lock. */
    @EntityGraph(attributePaths = "product")
    Optional<WorkProject> findByWorkProjectIdAndCreatorProfile_CreatorProfileId(
            Long workProjectId, Long creatorProfileId);

    /**
     * D-WK-01 page in the fixed order {@code createdAt DESC, workProjectId DESC} (index
     * {@code ix_work_project_profile_created}). Pass an unsorted {@code PageRequest}: the order is part of the
     * contract, and a Pageable sort would be appended after it. Product fetch join is to-one, so the limit
     * stays in SQL; the count query has no join.
     */
    @Query(value = """
            select w from WorkProject w left join fetch w.product
            where w.creatorProfile.creatorProfileId = :creatorProfileId
            order by w.createdAt desc, w.workProjectId desc
            """,
            countQuery = """
            select count(w) from WorkProject w
            where w.creatorProfile.creatorProfileId = :creatorProfileId
            """)
    Page<WorkProject> findPageByCreatorProfileId(@Param("creatorProfileId") Long creatorProfileId, Pageable page);

    /** D-WK-04 first step: locks only the owned work row ({@code FOR UPDATE}) before the version check. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select w from WorkProject w
            where w.workProjectId = :workProjectId and w.creatorProfile.creatorProfileId = :creatorProfileId
            """)
    Optional<WorkProject> findByIdAndCreatorProfileIdForUpdate(
            @Param("workProjectId") Long workProjectId, @Param("creatorProfileId") Long creatorProfileId);

    /**
     * W1 EP-WR-12 first step (API B13.4, B13.8): locks only the owned work row with a shared lock (MySQL
     * {@code FOR SHARE}) before the document is looked up or created. Other shared holders and plain reads
     * proceed; {@code FOR UPDATE} (D-WK-04) and updates of the row wait for this transaction, so the
     * stored work fields cannot change while the document conditions are checked. The shared lock does
     * <b>not</b> serialize two requests of the same work draft (both may hold it); the document's UNIQUE
     * {@code work_project_id} does. The product is not joined (the service reads it afterwards with
     * {@code ProductRepository#findByIdAndCreatorProfileIdForShare}, lock order work_project → product).
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("""
            select w from WorkProject w
            where w.workProjectId = :workProjectId and w.creatorProfile.creatorProfileId = :creatorProfileId
            """)
    Optional<WorkProject> findByIdAndCreatorProfileIdForShare(
            @Param("workProjectId") Long workProjectId, @Param("creatorProfileId") Long creatorProfileId);

    /** D-WK-02 insert in the caller's creation transaction; a duplicate key fails on the UNIQUE constraint. */
    <S extends WorkProject> S saveAndFlush(S draft);

    /** Flushes D-WK-04 changes so the incremented version is available before mapping the response. */
    void flush();
}
