package com.axcoaching.backend.product.repository;

import com.axcoaching.backend.product.entity.Product;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Persistence operations for product drafts and the parent of a photo slot. */
public interface ProductRepository extends Repository<Product, Long> {

    /** Reads by the globally unique creation key without locking the row. */
    Optional<Product> findByCreationIdempotencyKey(String creationIdempotencyKey);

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

    /** Inserts a new draft in the caller's creation transaction. */
    <S extends Product> S saveAndFlush(S draft);

    /** Flushes changes to the managed product so its new version is available before mapping the response. */
    void flush();
}
