package com.axcoaching.backend.product.dto;

/** Data for photo write responses. D-IM-03 returns raw bytes. */
public record ImageResult(ProductResponse.Image image, ProductHead product) {}
