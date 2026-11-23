package com.axcoaching.backend.product.repository;

import com.axcoaching.backend.product.entity.ProductImage;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Persistence of current photo slots (D-IM-02 through D-IM-08). */
public interface ProductImageRepository extends Repository<ProductImage, Long> {

    /** The key is unique across products. Compare the stored hash before treating a hit as a replay. */
    Optional<ProductImage> findByCreationIdempotencyKey(String creationIdempotencyKey);

    /** Scopes file lookup to the requested product and current slot. */
    Optional<ProductImage> findByProduct_ProductIdAndProductImageId(Long productId, Long imageId);

    /** Runs in the caller's write transaction, after the product lock when both rows are needed. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select i from ProductImage i
            where i.product.productId = :productId and i.productImageId = :imageId
            """)
    Optional<ProductImage> findByProductIdAndImageIdForUpdate(
            @Param("productId") Long productId, @Param("imageId") Long imageId);

    long countByProduct_ProductId(Long productId);

    @Query("select max(i.sortOrder) from ProductImage i where i.product.productId = :productId")
    Optional<Integer> findMaxSortOrderByProductId(@Param("productId") Long productId);

    List<ProductImage> findAllByProduct_ProductIdOrderBySortOrderAsc(Long productId);

    /** First choice for the representative photo (API.md 8.7). */
    Optional<ProductImage> findFirstByProduct_ProductIdAndReviewApprovedAtIsNotNullOrderBySortOrderAsc(Long productId);

    /** Representative fallback when the product has no approved photo. */
    Optional<ProductImage> findFirstByProduct_ProductIdOrderBySortOrderAsc(Long productId);

    boolean existsByStorageKey(String storageKey);

    <S extends ProductImage> S saveAndFlush(S image);

    void flush();
}
