package com.axcoaching.backend.product.repository;

import com.axcoaching.backend.product.entity.Product;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Persistence operations used by D-PD-02 and D-PD-04. */
public interface ProductRepository extends Repository<Product, Long> {

    /** Reads by the globally unique creation key without locking the row. */
    Optional<Product> findByCreationIdempotencyKey(String creationIdempotencyKey);

    /** Locks the owned product in the caller's write transaction before checking its version. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select p from Product p
            where p.productId = :productId and p.creatorProfile.creatorProfileId = :creatorProfileId
            """)
    Optional<Product> findByIdAndCreatorProfileIdForUpdate(
            @Param("productId") Long productId, @Param("creatorProfileId") Long creatorProfileId);

    /** Inserts a new draft in the caller's creation transaction. */
    <S extends Product> S saveAndFlush(S draft);

    /** Flushes changes to the managed product so its new version is available before mapping the response. */
    void flush();
}
