package com.axcoaching.backend.product.service;

import com.axcoaching.backend.product.dto.ProductResponse;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductImageRepository;
import com.axcoaching.backend.product.repository.ProductPhoto;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The product domain's read contract for D-ON-01 {@code products} (API 7.1): every product of profile 1 in
 * creation order ({@code createdAt ASC, productId ASC}) with its current photos in slot order, mapped exactly like
 * the D-PD-02/04 and D-IM-* responses (same {@link ProductResponse} factory and photo mapping, so
 * {@code basicReady} and {@code primaryImageId} agree with the write responses). Two queries, no per-product
 * photo query, no locks, never creates rows. Archived products are included: the A part has no archiving.
 *
 * <p>Called by onboarding (onboarding → product, ERD 5); joins the caller's read-only snapshot.
 */
@Service
public class ProductQueryService {
    private final ProductRepository products;
    private final ProductImageRepository images;

    public ProductQueryService(ProductRepository products, ProductImageRepository images) {
        this.products = products;
        this.images = images;
    }

    @Transactional(readOnly = true)
    public List<ProductResponse> listForProfile() {
        List<Product> ordered = products.findAllByCreatorProfileIdInCreationOrder(CreatorProfile.SINGLETON_ID);
        Map<Long, List<ProductResponse.Image>> photos = new HashMap<>();
        for (ProductPhoto photo : images.findCurrentPhotosByCreatorProfileId(CreatorProfile.SINGLETON_ID)) {
            photos.computeIfAbsent(photo.productId(), id -> new ArrayList<>())
                    .add(ProductImageService.toResponse(photo.image(), photo.productId()));
        }
        List<ProductResponse> result = ordered.stream()
                .map(product -> ProductResponse.from(product, photos.getOrDefault(product.getProductId(), List.of())))
                .toList();
        if (!ordered.stream().map(Product::getProductId).toList().containsAll(photos.keySet())) {
            throw new IllegalStateException("a photo belongs to a product outside the product list");
        }
        return result;
    }
}
