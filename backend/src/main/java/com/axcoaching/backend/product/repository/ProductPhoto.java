package com.axcoaching.backend.product.repository;

import com.axcoaching.backend.product.entity.ProductImage;

/**
 * One current photo with its product ID (projection, not an API DTO), so every product's photos can be read
 * in one query without touching the lazy {@code product} association.
 */
public record ProductPhoto(Long productId, ProductImage image) {}
