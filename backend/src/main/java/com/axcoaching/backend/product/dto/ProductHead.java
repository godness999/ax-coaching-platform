package com.axcoaching.backend.product.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.product.entity.Product;
import com.fasterxml.jackson.annotation.JsonInclude;

/** API.md 7.1. The caller computes the representative ID from current photos. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ProductHead(String productId, String version, boolean basicReady, String primaryImageId) {
    public static ProductHead from(Product product, Long primaryImageId) {
        return new ProductHead(DecimalStrings.id(product.getProductId()), DecimalStrings.version(product.getVersion()),
                product.isBasicReady(), primaryImageId == null ? null : DecimalStrings.id(primaryImageId));
    }
}
