package com.axcoaching.backend.product.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.entity.ProductImage;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/** API.md 7.1 Product, used as the data of the shared success envelope. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ProductResponse(
        String productId, String name, String material, String sizeDescription, String price,
        String productionMethod, String description, String features, String careInstructions,
        String verificationStatus, String verifiedAt, String archivedAt, boolean basicReady,
        String primaryImageId, List<Image> images, String version, String createdAt, String updatedAt) {

    /** The caller supplies the product's current images. This mapper performs no persistence reads. */
    public static ProductResponse from(Product product, List<Image> images) {
        var content = product.content();
        List<Image> ordered = images.stream().sorted(Comparator.comparingInt(Image::sortOrder)).toList();
        String primaryImageId = ordered.stream()
                .filter(image -> image.reviewApprovedAt() != null)
                .findFirst()
                .or(() -> ordered.stream().findFirst())
                .map(Image::productImageId)
                .orElse(null);
        return new ProductResponse(DecimalStrings.id(product.getProductId()), content.name(),
                content.material(), content.sizeDescription(), DecimalStrings.money(content.price()),
                content.productionMethod(), content.description(), product.getFeatures(), product.getCareInstructions(),
                product.getVerificationStatus().name(), UtcTimestamps.formatNullable(product.getVerifiedAt()),
                UtcTimestamps.formatNullable(product.getArchivedAt()), product.isBasicReady(), primaryImageId, ordered,
                DecimalStrings.version(product.getVersion()), UtcTimestamps.format(product.getCreatedAt()),
                UtcTimestamps.format(product.getUpdatedAt()));
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Image(
            String productImageId, String productId, String originalFilename, String contentType, String byteSize,
            int sortOrder, String cutCode, String imageUrl, String requestPrompt, String cutoutRequestedAt,
            String cutoutNote, List<CompositionRequest> compositionRequests, Integer selectedRequestNo,
            ReviewChecks reviewChecks, String reviewApprovedAt, String fileReplacedAt, String altText,
            String version, String createdAt, String updatedAt) {

        /** Maps the current slot's persisted values, including the URL and UTC wire timestamps. */
        public static Image from(long imageId, long productId, ProductImage.StoredFile file,
                int sortOrder, ProductImage.CutCode cutCode, String requestPrompt, Instant cutoutRequestedAt,
                List<CompositionRequest> compositionRequests, Integer selectedRequestNo, ReviewChecks reviewChecks,
                Instant reviewApprovedAt, Instant fileReplacedAt, String altText, long version,
                Instant createdAt, Instant updatedAt) {
            String imageKey = DecimalStrings.id(imageId);
            String productKey = DecimalStrings.id(productId);
            String url = "/api/products/" + productKey + "/images/" + imageKey + "/file";
            return new Image(imageKey, productKey, file.originalFilename(), file.contentType(),
                    Long.toString(file.byteSize()), sortOrder, cutCode.name(), url, requestPrompt,
                    UtcTimestamps.formatNullable(cutoutRequestedAt),
                    cutoutRequestedAt == null ? null : "실제 이미지 AI는 연결 전이라 결과 이미지는 없어요",
                    compositionRequests, selectedRequestNo, reviewChecks, UtcTimestamps.formatNullable(reviewApprovedAt),
                    UtcTimestamps.formatNullable(fileReplacedAt), altText, DecimalStrings.version(version),
                    UtcTimestamps.format(createdAt), UtcTimestamps.format(updatedAt));
        }
    }

    public record CompositionRequest(String title, String text, String reason) {}

    public record ReviewChecks(boolean shape, boolean pattern, boolean color, boolean detail, boolean lighting) {}
}
