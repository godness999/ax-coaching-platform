package com.axcoaching.backend.product.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.product.entity.Product;
import com.fasterxml.jackson.annotation.JsonInclude;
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
            String version, String createdAt, String updatedAt) {}

    public record CompositionRequest(String title, String text, String reason) {}

    public record ReviewChecks(boolean shape, boolean pattern, boolean color, boolean detail, boolean lighting) {}
}
