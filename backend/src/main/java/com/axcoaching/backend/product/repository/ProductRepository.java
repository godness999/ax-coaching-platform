package com.axcoaching.backend.product.repository;

import com.axcoaching.backend.product.entity.Product;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Persistence operations for product drafts and the parent of a photo slot. */
public interface ProductRepository extends Repository<Product, Long> {

    /** Reads by the globally unique creation key without locking the row. */
    Optional<Product> findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(long profileId, String creationIdempotencyKey);

    /** Checks ownership without taking a write lock, including before starting an upload. */
    Optional<Product> findByProductIdAndCreatorProfile_CreatorProfileId(Long productId, Long creatorProfileId);

    /** Locks the owned product in the caller's write transaction before checking its version. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select p from Product p
            where p.productId = :productId and p.creatorProfile.creatorProfileId = :creatorProfileId
            """)
    Optional<Product> findByIdAndCreatorProfileIdForUpdate(
            @Param("productId") Long productId, @Param("creatorProfileId") Long creatorProfileId);

    /**
     * Shared lock (MySQL {@code FOR SHARE}) for readers that must not see the product change before they
     * commit, without blocking each other: D-WK-02 checks the product before inserting the work row, D-WK-04
     * reads it after locking its work row (lock order work_project → product, ERD 8.11). Product writers
     * ({@code FOR UPDATE}) wait for both until they commit.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("""
            select p from Product p
            where p.productId = :productId and p.creatorProfile.creatorProfileId = :creatorProfileId
            """)
    Optional<Product> findByIdAndCreatorProfileIdForShare(
            @Param("productId") Long productId, @Param("creatorProfileId") Long creatorProfileId);

    /**
     * The profile's products in creation order ({@code created_at ASC, product_id ASC}), plain read without
     * locks: onboarding PRODUCTS readiness ("basicReady 상품이 하나 이상") and the representative product
     * ("만든 순서에서 basicReady인 첫 상품, 없으면 첫 상품") of API 8.2/8.7, for D-CH-05 (DESIGN prerequisite)
     * and D-CP-01/02 (PRODUCTS). Onboarding summaries never lock products (API 8.9); a later product change
     * shows up as a changed signature. Uses the (creator_profile_id, archived_at, created_at, product_id)
     * index prefix; archived products are included because the A part has no archiving (API 8.7 names no
     * archive rule).
     */
    @Query("""
            select p from Product p
            where p.creatorProfile.creatorProfileId = :creatorProfileId
            order by p.createdAt asc, p.productId asc
            """)
    List<Product> findAllByCreatorProfileIdInCreationOrder(@Param("creatorProfileId") Long creatorProfileId);

    /** Inserts a new draft in the caller's creation transaction. */
    <S extends Product> S saveAndFlush(S draft);

    /** Flushes changes to the managed product so its new version is available before mapping the response. */
    void flush();
}
