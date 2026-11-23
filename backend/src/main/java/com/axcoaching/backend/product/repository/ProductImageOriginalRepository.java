package com.axcoaching.backend.product.repository;

import com.axcoaching.backend.product.entity.ProductImageOriginal;
import java.util.List;
import org.springframework.data.repository.Repository;

/** Internal history and storage references for files displaced by D-IM-04. */
public interface ProductImageOriginalRepository extends Repository<ProductImageOriginal, Long> {

    <S extends ProductImageOriginal> S save(S original);

    /** Orders records from one slot by archive time, then ID to break ties. */
    List<ProductImageOriginal> findAllByProductImage_ProductImageIdOrderByCreatedAtAscProductImageOriginalIdAsc(
            Long imageId);

    boolean existsByStorageKey(String storageKey);
}
