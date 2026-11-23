package com.axcoaching.backend.product.dto;

import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.product.entity.Product;
import java.math.BigDecimal;

/** Validated patch values. The service checks the locked product's state and version before merging. */
public record ProductPatchCommand(
        long expectedVersion,
        PatchValue<String> name,
        PatchValue<String> material,
        PatchValue<BigDecimal> price,
        PatchValue<String> sizeDescription,
        PatchValue<String> productionMethod,
        PatchValue<String> description) {

    public Product.Content mergeInto(Product.Content current) {
        return new Product.Content(
                name.orExisting(current.name()),
                material.orExisting(current.material()),
                price.orExisting(current.price()),
                sizeDescription.orExisting(current.sizeDescription()),
                productionMethod.orExisting(current.productionMethod()),
                description.orExisting(current.description()));
    }
}
