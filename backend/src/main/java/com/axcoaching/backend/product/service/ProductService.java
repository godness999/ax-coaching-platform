package com.axcoaching.backend.product.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.product.dto.ProductCreateRequest;
import com.axcoaching.backend.product.dto.ProductPatchCommand;
import com.axcoaching.backend.product.dto.ProductResponse;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductImageRepository;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ProductService {
    private static final Pattern CREATION_KEY = Pattern.compile("[A-Za-z0-9_-]{16,64}");
    private static final String CREATION_KEY_UNIQUE = "uq_product_creation_idempotency_key";

    private final ProductRepository products;
    private final ProductImageRepository images;
    private final CreatorProfileRepository profiles;
    private final Clock clock;
    private final TransactionTemplate write;
    private final TransactionTemplate read;

    public ProductService(ProductRepository products, ProductImageRepository images, CreatorProfileRepository profiles,
            Clock clock, PlatformTransactionManager transactionManager) {
        this.products = products;
        this.images = images;
        this.profiles = profiles;
        this.clock = clock;
        write = new TransactionTemplate(transactionManager);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read = new TransactionTemplate(transactionManager);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
    }

    public record CreationResult(ProductResponse product, boolean replayed) {}

    /** D-PD-02. The insert transaction ends before a losing request reads the winning row. */
    public CreationResult create(long profileId, String key, ProductCreateRequest request) {
        if (key == null || !CREATION_KEY.matcher(key).matches()) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        Product.Content content = request.toContent();
        String hash = ProductCreationHash.of(content);
        Optional<CreationResult> existing = findReplay(profileId, key, hash);
        if (existing.isPresent()) {
            return existing.get();
        }
        try {
            return write.execute(status -> {
                CreatorProfile profile = profiles.findById(profileId)
                        .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
                Product product = new Product(profile, content, key, hash, clock.instant());
                return new CreationResult(ProductResponse.from(products.saveAndFlush(product), List.of()), false);
            });
        } catch (RuntimeException exception) {
            if (!isCreationKeyViolation(exception)) {
                throw exception;
            }
            return findReplay(profileId, key, hash).orElseThrow(() -> exception);
        }
    }

    /** D-PD-04. The response leaves the service only after the write transaction commits. */
    public ProductResponse update(long profileId, long productId, ProductPatchCommand command) {
        // AUTH-2-2: 잠금 전 소유 확인(별도 읽기 전용 트랜잭션의 일반 조회). 프로필 조건을 붙인 FOR UPDATE만으로는 InnoDB가
        // PK 행 잠금을 먼저 기다린 뒤 조건을 보므로, 다른 계정이 그 상품을 쥔 동안 남의 요청이 기다린다. 소유자는 바뀌지 않으므로
        // 이 확인은 낡지 않고, 아래 잠금 조회가 같은 조건으로 다시 확인한다.
        read.executeWithoutResult(status -> products.findByProductIdAndCreatorProfile_CreatorProfileId(productId, profileId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND)));
        return write.execute(status -> {
            Product product = products.findByIdAndCreatorProfileIdForUpdate(productId, profileId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
            if (product.getArchivedAt() != null) {
                throw new ApiException(ErrorCode.RESOURCE_ARCHIVED);
            }
            long currentVersion = product.getVersion();
            if (currentVersion != command.expectedVersion()) {
                throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of(
                        "resourceType", "PRODUCT",
                        "resourceId", DecimalStrings.id(productId),
                        "currentVersion", DecimalStrings.version(currentVersion)));
            }
            if (product.changeContent(command.mergeInto(product.content()), clock.instant())) {
                products.flush();
            }
            return response(product);
        });
    }

    private Optional<CreationResult> findReplay(long profileId, String key, String hash) {
        return read.execute(status -> products.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(profileId, key).map(product -> {
            if (!hash.equals(product.getCreationRequestHash())) {
                throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            }
            return new CreationResult(response(product), true);
        }));
    }

    private static boolean isCreationKeyViolation(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return name != null && (name.equals(CREATION_KEY_UNIQUE)
                        || name.endsWith("." + CREATION_KEY_UNIQUE));
            }
        }
        return false;
    }

    private ProductResponse response(Product product) {
        long productId = product.getProductId();
        var current = images.findAllByProduct_ProductIdOrderBySortOrderAsc(productId).stream()
                .map(image -> ProductImageService.toResponse(image, productId)).toList();
        return ProductResponse.from(product, current);
    }
}
