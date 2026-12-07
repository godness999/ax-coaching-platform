package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.BrandResult;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * W1-3 (API B13.5): reads the current stored inputs of a work draft's product description: the document's own
 * product (fixed when the document was made) and work draft, the creator profile, and the latest confirmed
 * {@code BRAND_DOCUMENT} result (the confirmed pointer's version; never the onboarding draft selections).
 *
 * <p>Four plain reads, no locks, nothing written (no version of any row changes). It joins the caller's
 * transaction ({@code MANDATORY}) so all four values come from one InnoDB REPEATABLE READ snapshot: in a
 * read-only transaction they describe one committed state; in a write transaction (EP-WR-05 acceptance, the
 * result apply) the caller takes its locks first, so the snapshot starts after them (B13.8: no plain read before
 * the document lock). Rows already in the persistence context (e.g. the work draft read {@code FOR SHARE}) are
 * returned as loaded in this transaction.
 *
 * <p>Whether the work draft still uses the document's product is not part of the inputs; it is the separate
 * {@code productMatchesWork} / {@code WORK_PRODUCT_CHANGED} rule (B13.3).
 */
@Component
public class ProductDescriptionInputReader {

    private final CreatorProfileRepository profiles;
    private final ProductRepository products;
    private final WorkProjectRepository works;
    private final ContentRevisionRepository revisions;

    public ProductDescriptionInputReader(CreatorProfileRepository profiles, ProductRepository products,
                                         WorkProjectRepository works, ContentRevisionRepository revisions) {
        this.profiles = profiles;
        this.products = products;
        this.works = works;
        this.revisions = revisions;
    }

    /**
     * The current inputs of {@code document}, a W1 product description.
     *
     * @throws ApiException          503 INITIALIZATION_REQUIRED without the profile row (never empty defaults)
     * @throws IllegalStateException when the document's product or work draft row is missing (the RESTRICT FKs
     *                               prevent it) or the document is not a work draft product description
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ProductDescriptionInputs read(ContentDocument document) {
        long profileId = document.getCreatorProfile().getCreatorProfileId();
        Objects.requireNonNull(document, "document");
        Long productId = document.getProductId();
        Long workProjectId = document.getWorkProjectId();
        if (productId == null || workProjectId == null || document.isResultDocument()) {
            throw new IllegalStateException("document " + document.getContentDocumentId()
                    + " is not a work draft product description");
        }
        CreatorProfile profile = profiles.findById(profileId)
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        Product product = products.findByProductIdAndCreatorProfile_CreatorProfileId(productId, profileId)
                .orElseThrow(() -> new IllegalStateException("product " + productId + " of document "
                        + document.getContentDocumentId() + " is missing"));
        WorkProject work = works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(workProjectId, profileId)
                .orElseThrow(() -> new IllegalStateException("work draft " + workProjectId + " of document "
                        + document.getContentDocumentId() + " is missing"));
        BrandResult brand = revisions.findLatestConfirmedResult(profileId, ResultSource.BRAND_DOCUMENT)
                .map(r -> new BrandResult(r.getContentRevisionId(), r.getRevisionNo(), r.getBody()))
                .orElse(null);
        return new ProductDescriptionInputs(ProductDescriptionInputs.product(product),
                ProductDescriptionInputs.creatorProfile(profile), ProductDescriptionInputs.workProject(work), brand);
    }

    /**
     * W3-1 구성 제안(API B15.5)의 현재 입력: 작업 소유 프로필의 프로필·작업의 현재 상품·작업·최신 확정 브랜드 문서. 같은 네
     * 가지 일반 조회이며 문서는 필요 없다. 작업에 상품이 없으면 빈 값(호출자가 접수에서는 422, 출처 비교에서는 변경으로 본다).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public java.util.Optional<ProductDescriptionInputs> readForWork(long profileId, WorkProject work) {
        Objects.requireNonNull(work, "work");
        Long productId = work.getProductId();
        if (productId == null) return java.util.Optional.empty();
        CreatorProfile profile = profiles.findById(profileId)
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        Product product = products.findByProductIdAndCreatorProfile_CreatorProfileId(productId, profileId)
                .orElseThrow(() -> new IllegalStateException("product " + productId + " of work draft "
                        + work.getWorkProjectId() + " is missing"));
        BrandResult brand = revisions.findLatestConfirmedResult(profileId, ResultSource.BRAND_DOCUMENT)
                .map(r -> new BrandResult(r.getContentRevisionId(), r.getRevisionNo(), r.getBody()))
                .orElse(null);
        return java.util.Optional.of(new ProductDescriptionInputs(ProductDescriptionInputs.product(product),
                ProductDescriptionInputs.creatorProfile(profile), ProductDescriptionInputs.workProject(work), brand));
    }
}
