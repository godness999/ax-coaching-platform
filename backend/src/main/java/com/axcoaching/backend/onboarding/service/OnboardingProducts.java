package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.entity.ProductImage;
import com.axcoaching.backend.product.repository.ProductImageRepository;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Onboarding's read adapter over the product domain (ERD 5: onboarding → product, reads only). Implements
 * {@link OnboardingProductReadiness} (API 8.2 PRODUCTS: a basicReady product exists) and reads the
 * representative product (API 8.7: the first basicReady product in creation order, else the first product,
 * else none) with its current photos for the PRODUCTS summary signature and text (API 8.4).
 *
 * <p>Plain reads without product locks: onboarding summaries never lock products (API 8.9); a product change
 * after acceptance shows up as a changed signature (NEEDS_RECHECK). One product query plus one photo query
 * for the representative product only.
 */
@Component
public class OnboardingProducts implements OnboardingProductReadiness {
    private final ProductRepository products;
    private final ProductImageRepository images;

    public OnboardingProducts(ProductRepository products, ProductImageRepository images) {
        this.products = products;
        this.images = images;
    }

    /** One current photo of the representative product as used by the PRODUCTS signature. */
    record Photo(long productImageId, String originalFilename, String storageKey) {}

    /** The representative product's summary inputs, or {@link #NONE}. */
    record Representative(Long productId, String name, String material, BigDecimal price, String sizeDescription,
                          String productionMethod, String description, List<Photo> photos) {
        static final Representative NONE = new Representative(null, null, null, null, null, null, null, List.of());

        boolean exists() {
            return productId != null;
        }
    }

    /** Readiness and the representative product from one product read. */
    record Snapshot(boolean ready, Representative representative) {}

    @Override
    public boolean anyBasicReadyProduct() {
        return products.findAllByCreatorProfileIdInCreationOrder(CreatorProfile.SINGLETON_ID).stream()
                .anyMatch(Product::isBasicReady);
    }

    Snapshot read() {
        List<Product> ordered = products.findAllByCreatorProfileIdInCreationOrder(CreatorProfile.SINGLETON_ID);
        boolean ready = ordered.stream().anyMatch(Product::isBasicReady);
        Product chosen = ordered.stream().filter(Product::isBasicReady).findFirst()
                .orElse(ordered.isEmpty() ? null : ordered.getFirst());
        if (chosen == null) return new Snapshot(false, Representative.NONE);
        List<Photo> photos = images.findAllByProduct_ProductIdOrderBySortOrderAsc(chosen.getProductId()).stream()
                .map(OnboardingProducts::photo).toList();
        Product.Content content = chosen.content();
        return new Snapshot(ready, new Representative(chosen.getProductId(), content.name(), content.material(),
                content.price(), content.sizeDescription(), content.productionMethod(), content.description(), photos));
    }

    private static Photo photo(ProductImage image) {
        ProductImage.StoredFile file = image.storedFile();
        return new Photo(image.getProductImageId(), file.originalFilename(), file.storageKey());
    }
}
