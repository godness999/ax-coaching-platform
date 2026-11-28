package com.axcoaching.backend.product.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.product.dto.ImagePatchRequest;
import com.axcoaching.backend.product.dto.ImageReplaceRequest;
import com.axcoaching.backend.product.dto.ImageUploadRequest;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.entity.ProductImage;
import com.axcoaching.backend.product.entity.ProductImage.CutCode;
import com.axcoaching.backend.product.entity.ProductImage.StoredFile;
import com.axcoaching.backend.product.entity.ProductImageOriginal;
import com.axcoaching.backend.product.repository.ProductImageOriginalRepository;
import com.axcoaching.backend.product.repository.ProductImageRepository;
import com.axcoaching.backend.product.repository.ProductPhoto;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.TreeMap;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

class ProductImageServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-23T11:00:00Z");
    private static final String KEY = "creation_photo_001";
    private static final StoredFile OLD = new StoredFile("old", "original.png", "image/png", 3);
    private static final StoredFile NEW = new StoredFile("new", "new.png", "image/png", 3);
    private static final MockMultipartFile PART = new MockMultipartFile("file", new byte[]{1, 2, 3});
    private static final ImageUploadRequest.Command UPLOAD = new ImageUploadRequest.Command(PART, 0, CutCode.TOP);

    private final ProductRepository products = mock(ProductRepository.class);
    private final ProductImageRepository images = mock(ProductImageRepository.class);
    private final ProductImageOriginalRepository originals = mock(ProductImageOriginalRepository.class);
    private final ProductImageFiles files = mock(ProductImageFiles.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);
    private final ProductImageService service = new ProductImageService(products, images, originals, files,
            Clock.fixed(NOW, ZoneOffset.UTC), transactions);
    private final Product product = new Product(mock(CreatorProfile.class),
            new Product.Content(null, null, null, null, null, null), KEY, "product-hash", NOW);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(product, "productId", 4L);
        ReflectionTestUtils.setField(product, "version", 0L);
        when(transactions.getTransaction(any())).thenReturn(transaction);
        when(products.findByProductIdAndCreatorProfile_CreatorProfileId(4L, 1L)).thenReturn(Optional.of(product));
        when(products.findByIdAndCreatorProfileIdForUpdate(4L, 1L)).thenReturn(Optional.of(product));
        var checked = new ProductImageFiles.CheckedFile(new byte[]{1, 2, 3}, "new.png", "image/png", "sha");
        when(files.inspect(PART)).thenReturn(checked);
        when(files.save(checked)).thenReturn(NEW);
    }

    @Test
    void uploadAndReplayUseTheCommittedCurrentPhoto() {
        when(images.countByProduct_ProductId(4L)).thenReturn(9L);
        when(images.findMaxSortOrderByProductId(4L)).thenReturn(Optional.of(8));
        when(images.saveAndFlush(any(ProductImage.class))).thenAnswer(call -> {
            ProductImage image = persisted(call.getArgument(0));
            ReflectionTestUtils.setField(product, "version", 1L);
            when(images.findByProduct_ProductIdAndCreationIdempotencyKey(4L, KEY)).thenReturn(Optional.of(image));
            when(images.findFirstByProduct_ProductIdOrderBySortOrderAsc(4L)).thenReturn(Optional.of(image));
            return image;
        });
        var created = service.upload(1L, 4L, KEY, UPLOAD);
        assertThat(created.replayed()).isFalse();
        assertThat(created.result().image().sortOrder()).isEqualTo(9);
        assertThat(created.result().product().version()).isEqualTo("1");
        assertThat(product.getUpdatedAt()).isAfter(NOW);

        when(images.countByProduct_ProductId(4L)).thenReturn(10L);
        var replay = service.upload(1L, 4L, KEY, UPLOAD);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.result().image().productImageId()).isEqualTo("7");
        verify(images).saveAndFlush(any(ProductImage.class));
        assertCode(() -> service.upload(1L, 4L, KEY, new ImageUploadRequest.Command(PART, 1, CutCode.TOP)),
                ErrorCode.IDEMPOTENCY_KEY_REUSED);
    }

    @Test
    void anotherOwnerCannotReadOrReplaceImageBeforeFileAccess() {
        assertCode(() -> service.readFile(22L, 4L, 7L), ErrorCode.RESOURCE_NOT_FOUND);
        assertCode(() -> service.replace(22L, 4L, 7L, new ImageReplaceRequest.Command(PART, 0, 0)),
                ErrorCode.RESOURCE_NOT_FOUND);
        verifyNoInteractions(files, images, originals);
    }

    @Test
    void productListsUseEachOwnersProductsAndPhotoSlots() {
        var other = new Product(mock(CreatorProfile.class), product.content(), KEY, "product-hash", NOW);
        ReflectionTestUtils.setField(other, "productId", 5L);
        ReflectionTestUtils.setField(other, "version", 0L);
        ProductImage firstPhoto = persisted(new ProductImage(product, OLD, 0, CutCode.FRONT, KEY, "photo-hash", NOW));
        ProductImage otherPhoto = persisted(new ProductImage(other, NEW, 0, CutCode.FRONT, KEY, "photo-hash", NOW));
        ReflectionTestUtils.setField(otherPhoto, "productImageId", 8L);
        when(products.findAllByCreatorProfileIdInCreationOrder(11L)).thenReturn(List.of(product));
        when(products.findAllByCreatorProfileIdInCreationOrder(22L)).thenReturn(List.of(other));
        when(images.findCurrentPhotosByCreatorProfileId(11L)).thenReturn(List.of(new ProductPhoto(4L, firstPhoto)));
        when(images.findCurrentPhotosByCreatorProfileId(22L)).thenReturn(List.of(new ProductPhoto(5L, otherPhoto)));

        var query = new ProductQueryService(products, images);
        assertThat(query.listForProfile(11L)).singleElement().satisfies(row -> {
            assertThat(row.productId()).isEqualTo("4");
            assertThat(row.images()).singleElement().satisfies(photo -> assertThat(photo.productImageId()).isEqualTo("7"));
        });
        assertThat(query.listForProfile(22L)).singleElement().satisfies(row -> {
            assertThat(row.productId()).isEqualTo("5");
            assertThat(row.images()).singleElement().satisfies(photo -> assertThat(photo.productImageId()).isEqualTo("8"));
        });
    }

    @Test
    void capacityIsRecheckedAfterLockAndLosingFileIsDiscarded() {
        when(images.countByProduct_ProductId(4L)).thenReturn(9L).thenReturn(10L);
        assertCode(() -> service.upload(1L, 4L, KEY, UPLOAD), ErrorCode.IMAGE_LIMIT_EXCEEDED);
        verify(images, never()).saveAndFlush(any());
        var order = inOrder(products, transactions, files);
        order.verify(products).findByIdAndCreatorProfileIdForUpdate(4L, 1L);
        order.verify(transactions).rollback(transaction);
        order.verify(files).discard("new");
    }

    @Test
    void sameKeyBeatsStaleParentVersionAfterTakingTheProductLock() {
        ProductImage winner = winningUpload();
        when(images.findByProduct_ProductIdAndCreationIdempotencyKey(4L, KEY)).thenReturn(Optional.empty()).thenAnswer(call -> {
            ReflectionTestUtils.setField(product, "version", 1L);
            return Optional.of(winner);
        });

        assertThat(service.upload(1L, 4L, KEY, UPLOAD).replayed()).isTrue();
        verify(images, never()).saveAndFlush(any());
        verify(files).discard("new");
    }

    @Test
    void uniqueKeyRaceRereadsWinnerAfterRollback() {
        var conflict = new DataIntegrityViolationException("duplicate key",
                new ConstraintViolationException("duplicate key", new SQLException(),
                        "product_image.uq_product_image_creation_idempotency_key"));
        when(images.saveAndFlush(any(ProductImage.class))).thenThrow(conflict);
        when(images.findByProduct_ProductIdAndCreationIdempotencyKey(4L, KEY)).thenReturn(Optional.empty())
                .thenReturn(Optional.empty()).thenReturn(Optional.of(winningUpload()));

        assertThat(service.upload(1L, 4L, KEY, UPLOAD).replayed()).isTrue();
        var order = inOrder(images, transactions, files);
        order.verify(images).saveAndFlush(any(ProductImage.class));
        order.verify(transactions).rollback(transaction);
        order.verify(files).discard("new");
        order.verify(images).findByProduct_ProductIdAndCreationIdempotencyKey(4L, KEY);
    }

    @Test
    void replacePreservesTheOldFileInHistoryAndClearsPhotoPreparation() {
        ProductImage image = lockedImage();
        image.changePreparation("Keep this", new ProductImage.Checks(true, true, true, true, true), null, NOW);
        image.approveReview(NOW);
        image.requestCutout(NOW);
        image.changeCompositionRequests(PhotoCompositionRequests.build(image.getRequestPrompt()), NOW);

        var response = service.replace(1L, 4L, 7L, new ImageReplaceRequest.Command(PART, 0, 0));

        var history = org.mockito.ArgumentCaptor.forClass(ProductImageOriginal.class);
        var order = inOrder(products, images, originals);
        order.verify(products).findByIdAndCreatorProfileIdForUpdate(4L, 1L);
        order.verify(images).findByProductIdAndImageIdForUpdate(4L, 7L);
        order.verify(originals).save(history.capture());
        order.verify(images).flush();
        assertThat(ReflectionTestUtils.getField(history.getValue(), "storageKey")).isEqualTo("old");
        assertThat(response.image().originalFilename()).isEqualTo("new.png");
        assertThat(response.image().requestPrompt()).isEqualTo("Keep this");
        assertThat(response.image().reviewApprovedAt()).isNull();
        assertThat(response.image().reviewChecks().shape()).isFalse();
        assertThat(response.image().cutoutRequestedAt()).isNull();
        assertThat(response.image().compositionRequests()).isNull();
        verify(files, never()).discard(any());
    }

    @Test
    void replaceVersionConflictAndWriteFailureDiscardOnlyTheNewFile() {
        ProductImage image = lockedImage();
        assertCode(() -> service.replace(1L, 4L, 7L, new ImageReplaceRequest.Command(PART, 1, 0)),
                ErrorCode.VERSION_CONFLICT);
        assertThat(image.storedFile()).isEqualTo(OLD);
        verify(originals, never()).save(any());

        var failure = new DataIntegrityViolationException("write failed");
        doThrow(failure).when(images).flush();
        assertThatThrownBy(() -> service.replace(1L, 4L, 7L, new ImageReplaceRequest.Command(PART, 0, 0)))
                .isSameAs(failure);
        verify(transactions, org.mockito.Mockito.times(2)).rollback(transaction);
        verify(files, org.mockito.Mockito.times(2)).discard("new");
        verify(files, never()).discard("old");
    }

    @Test
    void readRequiresThePhotoToBelongToTheRequestedProduct() {
        assertCode(() -> service.readFile(1L, 4L, 7L), ErrorCode.RESOURCE_NOT_FOUND);
        verify(files, never()).read(any());
        ProductImage image = persisted(new ProductImage(product, OLD, 0, CutCode.FRONT, KEY, "photo-hash", NOW));
        when(images.findByProduct_ProductIdAndProductImageId(4L, 7L)).thenReturn(Optional.of(image));
        when(files.read(OLD)).thenReturn(new byte[]{1, 2, 3});
        assertThat(service.readFile(1L, 4L, 7L).etag()).matches("\"[a-f0-9]{64}\"");
    }

    @Test
    void previewAndReviewOnlyMutatePhotoAndApprovalRetriesAreSafe() {
        ProductImage image = lockedImage();
        var noSelection = PatchValue.<Integer>absent();
        var noPrompt = PatchValue.<String>absent();
        assertCode(() -> service.approveReview(1L, 4L, 7L, 0), ErrorCode.PHOTO_REVIEW_INCOMPLETE);
        assertCode(() -> service.patch(1L, 4L, 7L,
                new ImagePatchRequest.Command(0, noPrompt, null, PatchValue.supplied(1))),
                ErrorCode.VALIDATION_FAILED);
        assertThat(service.requestComposition(1L, 4L, 7L, 0).image().compositionRequests()).hasSize(3);
        assertThat(service.requestCutout(1L, 4L, 7L, 0).image().cutoutNote()).isNotNull();
        service.patch(1L, 4L, 7L, new ImagePatchRequest.Command(0, noPrompt,
                new ImagePatchRequest.ReviewChecks(true, true, true, true, true), noSelection));
        assertThat(service.approveReview(1L, 4L, 7L, 0).image().reviewApprovedAt()).isNotNull();
        assertThat(service.approveReview(1L, 4L, 7L, 99).image().reviewApprovedAt()).isNotNull();
        assertThat(service.patch(1L, 4L, 7L, new ImagePatchRequest.Command(0, noPrompt, null, PatchValue.supplied(1)))
                .image().reviewApprovedAt()).isNull();
        assertThat(image.checks().complete()).isFalse();
        assertThat(product.getUpdatedAt()).isEqualTo(NOW);
        verify(products, never()).findByIdAndCreatorProfileIdForUpdate(4L, 1L);
    }

    @Test
    void cleanupPreservesBothKindsOfReferences() {
        when(files.expiredKeys(NOW.minusSeconds(86_400))).thenReturn(List.of("current", "archived", "orphan"));
        when(images.existsByStorageKey("current")).thenReturn(true);
        when(originals.existsByStorageKey("archived")).thenReturn(true);

        service.cleanupUnreferencedFiles();

        verify(files).discard("orphan");
        verify(files, never()).discard("archived");
        verify(files, never()).discard("current");
    }

    private ProductImage lockedImage() {
        ProductImage image = persisted(new ProductImage(product, OLD, 0, CutCode.FRONT, KEY, "photo-hash", NOW));
        when(images.findByProductIdAndImageIdForUpdate(4L, 7L)).thenReturn(Optional.of(image));
        when(images.findByProduct_ProductIdAndProductImageId(4L, 7L)).thenReturn(Optional.of(image));
        return image;
    }

    private ProductImage winningUpload() {
        var file = new TreeMap<>(Map.of("sha256", "sha", "byteSize", "3",
                "detectedType", "image/png", "originalFilename", "new.png"));
        var body = new TreeMap<>(Map.of("expectedProductVersion", "0", "cutCode", "TOP", "file", file));
        String hash = ProductCreationHash.canonical("/api/products/4/images", body);
        return persisted(new ProductImage(product, OLD, 0, CutCode.TOP, KEY, hash, NOW));
    }

    private static ProductImage persisted(ProductImage image) {
        ReflectionTestUtils.setField(image, "productImageId", 7L);
        ReflectionTestUtils.setField(image, "version", 0L);
        return image;
    }

    private static void assertCode(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }
}
