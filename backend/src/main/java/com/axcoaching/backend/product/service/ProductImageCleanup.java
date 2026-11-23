package com.axcoaching.backend.product.service;

import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class ProductImageCleanup {
    private final ProductImageService images;

    ProductImageCleanup(ProductImageService images) {
        this.images = images;
    }

    @Scheduled(initialDelay = 1, fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    void discardUnreferencedFiles() {
        images.cleanupUnreferencedFiles();
    }
}
