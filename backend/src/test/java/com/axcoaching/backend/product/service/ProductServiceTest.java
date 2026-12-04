package com.axcoaching.backend.product.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.product.dto.ProductCreateRequest;
import com.axcoaching.backend.product.dto.ProductPatchCommand;
import com.axcoaching.backend.product.dto.ProductPatchRequest;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.product.repository.ProductImageRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

class ProductServiceTest {
    private static final String KEY = "creation_key_0001";
    private static final Instant CREATED = Instant.parse("2026-11-23T00:00:00Z");
    private static final Instant NOW = CREATED.plusSeconds(60);
    private static final ProductCreateRequest REQUEST = request(" 유기 그릇 ");

    private final ProductRepository products = mock(ProductRepository.class);
    private final CreatorProfileRepository profiles = mock(CreatorProfileRepository.class);
    private final CreatorProfile profile = mock(CreatorProfile.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);
    private final ProductService service = new ProductService(products, mock(ProductImageRepository.class), profiles,
            Clock.fixed(NOW, ZoneOffset.UTC), transactions);

    @BeforeEach
    void setUp() {
        when(transactions.getTransaction(any())).thenReturn(transaction);
        // AUTH-2-2: 수정 전 소유 확인(일반 조회)은 프로필 1의 상품이면 통과한다(남의 프로필은 mock 기본값 empty).
        when(products.findByProductIdAndCreatorProfile_CreatorProfileId(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.eq(1L))).thenReturn(Optional.of(mock(Product.class)));
    }

    /** AUTH-2-2: 남의 상품 수정은 행 잠금 조회 없이 404다(남의 잠긴 행을 기다리지 않는다). */
    @Test
    void foreignProductIsRefusedBeforeTheRowLock() {
        assertThatThrownBy(() -> service.update(2L, 7L, patch("0", "남의 상품"))).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
        verify(products).findByProductIdAndCreatorProfile_CreatorProfileId(7L, 2L);
        verify(products, never()).findByIdAndCreatorProfileIdForUpdate(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void createsNormalizedDraftAndReturnsAfterCommit() {
        when(profiles.findById(1L)).thenReturn(Optional.of(profile));
        when(products.saveAndFlush(any(Product.class))).thenAnswer(call -> {
            Product draft = call.getArgument(0);
            assertThat(draft.getCreationIdempotencyKey()).isEqualTo(KEY);
            assertThat(draft.getCreationRequestHash()).isEqualTo(ProductCreationHash.of(REQUEST.toContent()));
            return persisted(draft, 0L);
        });

        var result = service.create(1L, KEY, REQUEST);

        assertThat(result.replayed()).isFalse();
        assertThat(result.product().name()).isEqualTo(" 유기 그릇 ");
        assertThat(result.product().material()).isNull();
        assertThat(result.product().price()).isEqualTo("0");
        assertThat(result.product().version()).isEqualTo("0");
        var order = inOrder(products, profiles, transactions);
        order.verify(products).findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY);
        order.verify(profiles).findById(1L);
        order.verify(products).saveAndFlush(any(Product.class));
        order.verify(transactions).commit(transaction);
    }

    @Test
    void hashIncludesAllFieldsAsCanonicalUtf8Json() throws Exception {
        var input = new ProductCreateRequest("유기 🥣", " \t", "0", null, null, "첫째\n둘째");
        String json = "{\"body\":{\"description\":\"첫째\\n둘째\",\"material\":null,\"name\":\"유기 🥣\","
                + "\"price\":\"0\",\"productionMethod\":null,\"sizeDescription\":null},"
                + "\"method\":\"POST\",\"path\":\"/api/products\"}";
        String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json.getBytes(StandardCharsets.UTF_8)));
        assertThat(ProductCreationHash.of(input.toContent())).isEqualTo(expected);
    }

    @Test
    void rejectsInvalidKeyBeforeReadingAndMissingProfileBeforeInsert() {
        assertThatThrownBy(() -> service.create(1L, "short", REQUEST)).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo(ErrorCode.INVALID_REQUEST));
        verifyNoInteractions(products, profiles, transactions);

        assertThatThrownBy(() -> service.create(1L, KEY, REQUEST)).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED));
        verify(products, never()).saveAndFlush(any(Product.class));
        verify(transactions).rollback(transaction);
    }

    @Test
    void replaysCurrentStateWithoutRepeatingCreationChecks() {
        Product product = draft(1L);
        product.changeContent(request("수정된 제목").toContent(), NOW);
        when(products.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY)).thenReturn(Optional.of(product));

        var result = service.create(1L, KEY, new ProductCreateRequest(" 유기 그릇 ", null, "0", null, null, null));

        assertThat(result.replayed()).isTrue();
        assertThat(result.product().name()).isEqualTo("수정된 제목");
        verifyNoInteractions(profiles);
        verify(products, never()).saveAndFlush(any(Product.class));
    }

    @Test
    void rejectsSameKeyWithDifferentNormalizedContent() {
        when(products.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY)).thenReturn(Optional.of(draft(0L)));

        assertThatThrownBy(() -> service.create(1L, KEY, request("다른 상품"))).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
        verifyNoInteractions(profiles);
        verify(products, never()).saveAndFlush(any(Product.class));
    }

    @Test
    void rereadsTheWinnerOnlyAfterRollingBackTheLosingInsert() {
        when(profiles.findById(1L)).thenReturn(Optional.of(profile));
        when(products.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY)).thenReturn(Optional.empty(), Optional.of(draft(0L)));
        when(products.saveAndFlush(any(Product.class))).thenThrow(integrityFailure(
                "product.uq_product_creation_idempotency_key"));

        assertThat(service.create(1L, KEY, REQUEST).replayed()).isTrue();
        var order = inOrder(products, transactions);
        order.verify(products).saveAndFlush(any(Product.class));
        order.verify(transactions).rollback(transaction);
        order.verify(products).findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY);
    }

    @Test
    void propagatesOtherIntegrityFailuresWithoutReplaying() {
        when(profiles.findById(1L)).thenReturn(Optional.of(profile));
        var failure = integrityFailure("fk_product_creator_profile");
        when(products.saveAndFlush(any(Product.class))).thenThrow(failure);

        assertThatThrownBy(() -> service.create(1L, KEY, REQUEST)).isSameAs(failure);
        verify(products).findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY);
        verify(transactions).rollback(transaction);
    }

    @Test
    void sameIdempotencyKeyIsLookedUpSeparatelyForEachOwner() {
        var otherProfile = mock(CreatorProfile.class);
        when(profiles.findById(11L)).thenReturn(Optional.of(profile));
        when(profiles.findById(22L)).thenReturn(Optional.of(otherProfile));
        when(products.saveAndFlush(any(Product.class))).thenAnswer(call -> persisted(call.getArgument(0), 0L));
        assertThat(service.create(11L, KEY, REQUEST).replayed()).isFalse();
        assertThat(service.create(22L, KEY, REQUEST).replayed()).isFalse();
        verify(products).findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(11L, KEY);
        verify(products).findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(22L, KEY);
    }

    @Test
    void missingOwnedProductIsNotFoundAndNeverFlushed() {
        assertThatThrownBy(() -> service.update(1L, 7L, patch("0", "수정"))).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
        verify(products).findByIdAndCreatorProfileIdForUpdate(7L, 1L);
        verify(products, never()).flush();
    }

    @Test
    void archivedProductIsRejectedBeforeEditing() {
        Product product = draft(0L);
        ReflectionTestUtils.setField(product, "archivedAt", CREATED);
        when(products.findByIdAndCreatorProfileIdForUpdate(7L, 1L)).thenReturn(Optional.of(product));

        assertThatThrownBy(() -> service.update(1L, 7L, patch("0", "수정"))).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo(ErrorCode.RESOURCE_ARCHIVED));
        assertThat(product.content()).isEqualTo(REQUEST.toContent());
        verify(products, never()).flush();
    }

    @Test
    void staleVersionConflictsEvenForANoOpAndPreservesContent() {
        Product product = draft(2L);
        when(products.findByIdAndCreatorProfileIdForUpdate(7L, 1L)).thenReturn(Optional.of(product));

        assertThatThrownBy(() -> service.update(1L, 7L, patch("1", REQUEST.name())))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
                    assertThat(error.details()).containsEntry("currentVersion", "2");
                });
        assertThat(product.content()).isEqualTo(REQUEST.toContent());
        assertThat(product.getUpdatedAt()).isEqualTo(CREATED);
        verify(products, never()).flush();
    }

    @Test
    void matchingVersionAndSameValuesKeepVerificationAndTimestamp() {
        Product product = verifiedDraft();
        when(products.findByIdAndCreatorProfileIdForUpdate(7L, 1L)).thenReturn(Optional.of(product));

        var response = service.update(1L, 7L, patch("2", REQUEST.name()));

        assertThat(response.version()).isEqualTo("2");
        assertThat(response.verificationStatus()).isEqualTo("CONFIRMED");
        assertThat(product.getUpdatedAt()).isEqualTo(CREATED);
        verify(products, never()).flush();
    }

    @Test
    void actualChangeClearsVerificationAndReturnsFlushedVersion() {
        Product product = verifiedDraft();
        when(products.findByIdAndCreatorProfileIdForUpdate(7L, 1L)).thenReturn(Optional.of(product));
        org.mockito.Mockito.doAnswer(call -> {
            ReflectionTestUtils.setField(product, "version", 3L);
            return null;
        }).when(products).flush();

        var response = service.update(1L, 7L, patch("2", null));

        assertThat(response.name()).isNull();
        assertThat(response.price()).isEqualTo("0");
        assertThat(response.verificationStatus()).isEqualTo("UNCONFIRMED");
        assertThat(response.verifiedAt()).isNull();
        assertThat(response.version()).isEqualTo("3");
        assertThat(product.getUpdatedAt()).isEqualTo(NOW);
        var order = inOrder(products, transactions);
        order.verify(products).findByIdAndCreatorProfileIdForUpdate(7L, 1L);
        order.verify(products).flush();
        order.verify(transactions).commit(transaction);
    }

    @Test
    void flushFailureRollsBackWithoutReturningSuccess() {
        when(products.findByIdAndCreatorProfileIdForUpdate(7L, 1L)).thenReturn(Optional.of(draft(0L)));
        var failure = new DataIntegrityViolationException("write failed");
        org.mockito.Mockito.doThrow(failure).when(products).flush();

        assertThatThrownBy(() -> service.update(1L, 7L, patch("0", "수정"))).isSameAs(failure);
        verify(transactions).rollback(transaction);
        verify(transactions, org.mockito.Mockito.times(1)).commit(transaction);   // AUTH-2-2: 읽기 전용 소유 확인만, 쓰기는 롤백
    }

    private Product verifiedDraft() {
        Product product = draft(2L);
        ReflectionTestUtils.setField(product, "verificationStatus", Product.VerificationStatus.CONFIRMED);
        ReflectionTestUtils.setField(product, "verifiedAt", CREATED);
        return product;
    }

    private Product draft(long version) {
        return persisted(new Product(profile, REQUEST.toContent(), KEY,
                ProductCreationHash.of(REQUEST.toContent()), CREATED), version);
    }

    private static Product persisted(Product product, long version) {
        ReflectionTestUtils.setField(product, "productId", 7L);
        ReflectionTestUtils.setField(product, "version", version);
        return product;
    }

    private static DataIntegrityViolationException integrityFailure(String constraint) {
        return new DataIntegrityViolationException("constraint failure",
                new ConstraintViolationException("constraint failure", new SQLException(), constraint));
    }

    private static ProductCreateRequest request(String name) {
        return new ProductCreateRequest(name, " ", "0", null, null, null);
    }

    private static ProductPatchCommand patch(String version, String name) {
        var request = new ProductPatchRequest();
        request.setExpectedVersion(version);
        request.setName(name);
        return request.toCommand();
    }
}
