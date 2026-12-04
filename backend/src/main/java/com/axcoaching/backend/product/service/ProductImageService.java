package com.axcoaching.backend.product.service;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.product.dto.ImagePatchRequest;
import com.axcoaching.backend.product.dto.ImageReplaceRequest;
import com.axcoaching.backend.product.dto.ImageResult;
import com.axcoaching.backend.product.dto.ImageUploadRequest;
import com.axcoaching.backend.product.dto.ProductHead;
import com.axcoaching.backend.product.dto.ProductResponse;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.entity.ProductImage;
import com.axcoaching.backend.product.entity.ProductImage.CutCode;
import com.axcoaching.backend.product.entity.ProductImage.StoredFile;
import com.axcoaching.backend.product.entity.ProductImageOriginal;
import com.axcoaching.backend.product.repository.ProductImageOriginalRepository;
import com.axcoaching.backend.product.repository.ProductImageRepository;
import com.axcoaching.backend.product.repository.ProductRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ProductImageService {
    private static final int PHOTO_LIMIT = 10;
    private static final Pattern CREATION_KEY = Pattern.compile("[A-Za-z0-9_-]{16,64}");
    private static final String UPLOAD_UNIQUE = "uq_product_image_creation_idempotency_key";

    private final ProductRepository products;
    private final ProductImageRepository images;
    private final ProductImageOriginalRepository originals;
    private final ProductImageFiles files;
    private final Clock clock;
    private final TransactionTemplate read;
    private final TransactionTemplate write;

    public ProductImageService(ProductRepository products, ProductImageRepository images,
            ProductImageOriginalRepository originals, ProductImageFiles files, Clock clock,
            PlatformTransactionManager transactions) {
        this.products = products;
        this.images = images;
        this.originals = originals;
        this.files = files;
        this.clock = clock;
        read = new TransactionTemplate(transactions);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        read.setReadOnly(true);
        write = new TransactionTemplate(transactions);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // The post-lock key and count reads must see the preceding uploader's commit.
        write.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public record UploadResult(ImageResult result, boolean replayed) {}
    public record FileResult(byte[] bytes, String contentType, String etag) {}

    public UploadResult upload(long profileId, long productId, String key, ImageUploadRequest.Command command) {
        if (key == null || !CREATION_KEY.matcher(key).matches()) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        boolean keyExists = Boolean.TRUE.equals(read.execute(status -> {
            Product product = product(profileId, productId, false);
            if (images.findByProduct_ProductIdAndCreationIdempotencyKey(productId, key).isPresent()) {
                return true;
            }
            requireActive(product);
            requireCapacity(productId);
            return false;
        }));
        var checked = files.inspect(command.file());
        String hash = uploadHash(productId, command, checked);
        if (keyExists) {
            return read.execute(status -> images.findByProduct_ProductIdAndCreationIdempotencyKey(productId, key)
                    .map(image -> replay(profileId, productId, image, hash))
                    .orElseThrow(() -> new ApiException(ErrorCode.SERVICE_UNAVAILABLE)));
        }
        StoredFile file = files.save(checked);
        try {
            var outcome = withNewFile(file, () -> {
                Product product = product(profileId, productId, true);
                var previous = images.findByProduct_ProductIdAndCreationIdempotencyKey(productId, key);
                if (previous.isPresent()) {
                    return replay(profileId, productId, previous.get(), hash);
                }
                requireActive(product);
                requireVersion(productId, "PRODUCT", product.getVersion(), command.expectedProductVersion());
                long count = requireCapacity(productId);
                int order = images.findMaxSortOrderByProductId(productId).orElse(-1) + 1;
                CutCode cut = command.cutCode() == null ? nextCut(productId, count) : command.cutCode();
                var now = clock.instant();
                product.photoFileChanged(now);
                ProductImage saved = images.saveAndFlush(new ProductImage(product, file, order, cut, key, hash, now));
                return new UploadResult(result(productId, product, saved), false);
            });
            if (outcome.replayed()) {
                files.discard(file.storageKey());
            }
            return outcome;
        } catch (RuntimeException error) {
            if (!isUploadKeyViolation(error)) {
                throw error;
            }
            return read.execute(status -> images.findByProduct_ProductIdAndCreationIdempotencyKey(productId, key)
                    .map(image -> replay(profileId, productId, image, hash)).orElseThrow(() -> error));
        }
    }

    public FileResult readFile(long profileId, long productId, long imageId) {
        StoredFile file = read.execute(status -> ownedImage(profileId, productId, imageId).storedFile());
        String etag = '"' + ProductCreationHash.sha256(file.storageKey().getBytes(StandardCharsets.US_ASCII)) + '"';
        return new FileResult(files.read(file), file.contentType(), etag);
    }

    public ImageResult replace(long profileId, long productId, long imageId, ImageReplaceRequest.Command command) {
        read.executeWithoutResult(status -> ownedImage(profileId, productId, imageId));
        StoredFile file = files.save(files.inspect(command.file()));
        return withNewFile(file, () -> {
            Product product = product(profileId, productId, true);
            requireActive(product);
            ProductImage image = lockImage(productId, imageId);
            requireVersion(productId, "PRODUCT", product.getVersion(), command.expectedProductVersion());
            requireImageVersion(imageId, image, command.expectedVersion());
            var now = clock.instant();
            originals.save(new ProductImageOriginal(image, now));
            image.replaceFile(file, now);
            product.photoFileChanged(now);
            images.flush();
            return result(productId, product, image);
        });
    }

    private ProductImage ownedImage(long profileId, long productId, long imageId) {
        product(profileId, productId, false);
        return images.findByProduct_ProductIdAndProductImageId(productId, imageId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    public ImageResult patch(long profileId, long productId, long imageId, ImagePatchRequest.Command command) {
        return change(profileId, productId, imageId, image -> {
            requireImageVersion(imageId, image, command.expectedVersion());
            Integer selection = command.selectedRequestNo().orExisting(image.getSelectedRequestNo());
            var requests = image.getCompositionRequests();
            if (selection != null && (selection < 0 || requests == null || selection >= requests.size())) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, List.of(
                        new ApiError.FieldError("selectedRequestNo",
                                ErrorCode.VALIDATION_FAILED.name(), "저장된 요청안을 선택해 주세요.")), Map.of());
            }
            var current = image.checks();
            var patch = command.reviewChecks();
            var merged = patch == null ? current : new ProductImage.Checks(
                    keep(patch.shape(), current.shape()), keep(patch.pattern(), current.pattern()),
                    keep(patch.color(), current.color()), keep(patch.detail(), current.detail()),
                    keep(patch.lighting(), current.lighting()));
            return image.changePreparation(command.requestPrompt().orExisting(image.getRequestPrompt()), merged,
                    selection, clock.instant());
        });
    }

    public ImageResult requestCutout(long profileId, long productId, long imageId, long expectedVersion) {
        return change(profileId, productId, imageId, image -> {
            requireImageVersion(imageId, image, expectedVersion);
            image.requestCutout(clock.instant());
            return true;
        });
    }

    public ImageResult requestComposition(long profileId, long productId, long imageId, long expectedVersion) {
        return change(profileId, productId, imageId, image -> {
            requireImageVersion(imageId, image, expectedVersion);
            return image.changeCompositionRequests(PhotoCompositionRequests.build(image.getRequestPrompt()), clock.instant());
        });
    }

    public ImageResult approveReview(long profileId, long productId, long imageId, long expectedVersion) {
        return change(profileId, productId, imageId, image -> {
            if (image.getReviewApprovedAt() != null) {
                return false;
            }
            requireImageVersion(imageId, image, expectedVersion);
            if (!image.checks().complete()) {
                throw new ApiException(ErrorCode.PHOTO_REVIEW_INCOMPLETE);
            }
            image.approveReview(clock.instant());
            return true;
        });
    }

    void cleanupUnreferencedFiles() {
        for (String key : files.expiredKeys(clock.instant().minus(Duration.ofHours(24)))) {
            boolean referenced = Boolean.TRUE.equals(read.execute(status ->
                    images.existsByStorageKey(key) || originals.existsByStorageKey(key)));
            if (!referenced) {
                files.discard(key);
            }
        }
    }

    private ImageResult change(long profileId, long productId, long imageId, Function<ProductImage, Boolean> change) {
        // AUTH-2-2: 잠금 전에 상품 소유와 사진 소속을 함께 확인한다. 상품만 확인하면 자기 상품 ID와 남의 사진 ID를 섞은 요청이
        // 아래 사진 행 FOR UPDATE에서 남의 잠긴 사진을 기다린다(교체 경로와 같은 사전 확인).
        read.executeWithoutResult(status -> ownedImage(profileId, productId, imageId));
        return write.execute(status -> {
            ProductImage image = lockImage(productId, imageId);
            Product product = product(profileId, productId, false);
            requireActive(product);
            if (change.apply(image)) {
                images.flush();
            }
            return result(productId, product, image);
        });
    }

    private ProductImage lockImage(long productId, long imageId) {
        return images.findByProductIdAndImageIdForUpdate(productId, imageId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    private Product product(long profileId, long id, boolean lock) {
        var product = lock ? products.findByIdAndCreatorProfileIdForUpdate(id, profileId)
                : products.findByProductIdAndCreatorProfile_CreatorProfileId(id, profileId);
        return product.orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    private static void requireActive(Product product) {
        if (product.getArchivedAt() != null) {
            throw new ApiException(ErrorCode.RESOURCE_ARCHIVED);
        }
    }

    private long requireCapacity(long productId) {
        long count = images.countByProduct_ProductId(productId);
        if (count >= PHOTO_LIMIT) {
            throw new ApiException(ErrorCode.IMAGE_LIMIT_EXCEEDED);
        }
        return count;
    }

    private CutCode nextCut(long productId, long count) {
        var unused = EnumSet.allOf(CutCode.class);
        images.findAllByProduct_ProductIdOrderBySortOrderAsc(productId)
                .forEach(image -> unused.remove(image.getCutCode()));
        if (!unused.isEmpty()) {
            return unused.iterator().next();
        }
        return CutCode.values()[(int) (count % CutCode.values().length)];
    }

    private UploadResult replay(long profileId, long productId, ProductImage image, String hash) {
        if (image.getProduct().getProductId() != productId || !hash.equals(image.getCreationRequestHash())) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
        return new UploadResult(result(productId, product(profileId, productId, false), image), true);
    }

    private ImageResult result(long productId, Product product, ProductImage image) {
        Long primary = images.findFirstByProduct_ProductIdAndReviewApprovedAtIsNotNullOrderBySortOrderAsc(productId)
                .or(() -> images.findFirstByProduct_ProductIdOrderBySortOrderAsc(productId))
                .map(ProductImage::getProductImageId).orElse(null);
        return new ImageResult(toResponse(image, productId), ProductHead.from(product, primary));
    }

    static ProductResponse.Image toResponse(ProductImage image, long productId) {
        var checks = image.checks();
        var requests = image.getCompositionRequests();
        return ProductResponse.Image.from(image.getProductImageId(), productId, image.storedFile(), image.getSortOrder(),
                image.getCutCode(), image.getRequestPrompt(), image.getCutoutRequestedAt(),
                requests == null ? null : requests.stream()
                        .map(item -> new ProductResponse.CompositionRequest(item.title(), item.text(), item.reason())).toList(),
                image.getSelectedRequestNo(),
                new ProductResponse.ReviewChecks(checks.shape(), checks.pattern(), checks.color(), checks.detail(), checks.lighting()),
                image.getReviewApprovedAt(), image.getFileReplacedAt(), image.getAltText(), image.getVersion(),
                image.getCreatedAt(), image.getUpdatedAt());
    }

    private static String uploadHash(long productId, ImageUploadRequest.Command command, ProductImageFiles.CheckedFile file) {
        Map<String, Object> body = new TreeMap<>();
        body.put("expectedProductVersion", DecimalStrings.version(command.expectedProductVersion()));
        body.put("cutCode", command.cutCode() == null ? null : command.cutCode().name());
        body.put("file", new TreeMap<>(Map.of("sha256", file.sha256(), "byteSize", Long.toString(file.bytes().length),
                "detectedType", file.contentType(), "originalFilename", file.filename())));
        return ProductCreationHash.canonical("/api/products/" + DecimalStrings.id(productId) + "/images", body);
    }

    private <T> T withNewFile(StoredFile file, Supplier<T> work) {
        var outcome = new AtomicInteger(TransactionSynchronization.STATUS_ROLLED_BACK);
        try {
            return write.execute(status -> {
                if (TransactionSynchronizationManager.isSynchronizationActive()) {
                    outcome.set(TransactionSynchronization.STATUS_UNKNOWN);
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override public void afterCompletion(int status) {
                            outcome.set(status);
                        }
                    });
                }
                return work.get();
            });
        } catch (RuntimeException | Error error) {
            // An ambiguous commit may already reference the file; only discard on a known rollback.
            if (outcome.get() == TransactionSynchronization.STATUS_ROLLED_BACK) {
                files.discard(file.storageKey());
            }
            throw error;
        }
    }

    private static boolean isUploadKeyViolation(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return name != null && (name.equals(UPLOAD_UNIQUE) || name.endsWith("." + UPLOAD_UNIQUE));
            }
        }
        return false;
    }

    private static boolean keep(Boolean value, boolean current) {
        return value == null ? current : value;
    }

    private static void requireImageVersion(long id, ProductImage image, long expected) {
        requireVersion(id, "PRODUCT_IMAGE", image.getVersion(), expected);
    }

    private static void requireVersion(long id, String type, long actual, long expected) {
        if (actual != expected) {
            throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of(
                    "resourceType", type, "resourceId", DecimalStrings.id(id),
                    "currentVersion", DecimalStrings.version(actual)));
        }
    }
}
