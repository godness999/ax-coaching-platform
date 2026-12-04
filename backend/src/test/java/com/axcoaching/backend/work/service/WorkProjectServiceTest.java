package com.axcoaching.backend.work.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.work.dto.WorkCreateCommand;
import com.axcoaching.backend.work.dto.WorkListQuery;
import com.axcoaching.backend.work.dto.WorkPatchCommand;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** Mock unit tests: call order, rollback and every branch. Real locking, UNIQUE and FK are in the MySQL test. */
class WorkProjectServiceTest {
    private static final String KEY = "work-create-key-0001";
    private static final Instant CREATED = Instant.parse("2026-11-23T00:00:00Z");
    private static final Instant NOW = CREATED.plusSeconds(60);
    private static final long PROFILE = 1L;

    private final WorkProjectRepository works = mock(WorkProjectRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final CreatorProfileRepository profiles = mock(CreatorProfileRepository.class);
    private final CreatorProfile profile = mock(CreatorProfile.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);
    private final WorkProjectService service = new WorkProjectService(works, products, profiles,
            Clock.fixed(NOW, ZoneOffset.UTC), transactions);

    @BeforeEach void setUp() {
        when(transactions.getTransaction(any())).thenReturn(transaction);
        when(profiles.findById(PROFILE)).thenReturn(Optional.of(profile));
        // AUTH-2-2: 요청 상품의 사전 소유 확인(일반 조회)은 이 프로필 상품이면 통과한다(남의 프로필은 mock 기본값 empty).
        when(products.findByProductIdAndCreatorProfile_CreatorProfileId(anyLong(), eq(PROFILE)))
                .thenReturn(Optional.of(mock(Product.class)));
    }

    // ---- D-WK-02 -------------------------------------------------------------------------------------

    @Test void createInsertsDraftWithKeyAndHashThenCommits() {
        Product product = product(12L, "놋쇠", "120000", null);
        when(products.findByIdAndCreatorProfileIdForShare(12L, PROFILE)).thenReturn(Optional.of(product));
        when(works.saveAndFlush(any(WorkProject.class))).thenAnswer(call -> persisted(call.getArgument(0), 31L, 0L));
        var command = new WorkCreateCommand(WorkProject.WorkType.DETAIL_PAGE, 12L, "유기 그릇 상세페이지");

        var result = service.create(1L, KEY, command);

        assertThat(result.replayed()).isFalse();
        var created = result.workProject();
        assertThat(created.workProjectId()).isEqualTo("31");
        assertThat(created.productId()).isEqualTo("12");
        assertThat(created.productAvailable()).isTrue();
        assertThat(created.status()).isEqualTo("DRAFT");
        assertThat(created.step()).isZero();
        assertThat(created.context()).isNull();
        assertThat(created.version()).isEqualTo("0");
        assertThat(created.createdAt()).isEqualTo("2026-11-23T00:01:00.000000Z");
        var order = inOrder(works, profiles, products, transactions);
        order.verify(works).findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY);
        order.verify(profiles).findById(PROFILE);
        order.verify(products).findByIdAndCreatorProfileIdForShare(12L, PROFILE);
        order.verify(works).saveAndFlush(argThat(draft -> draft.getCreationIdempotencyKey().equals(KEY)
                && draft.getCreationRequestHash().equals(hash(command))));
        order.verify(transactions).commit(transaction);
    }

    @Test void createWithoutProductSkipsTheProductRead() {
        when(works.saveAndFlush(any(WorkProject.class))).thenAnswer(call -> persisted(call.getArgument(0), 32L, 0L));
        var result = service.create(1L, KEY, new WorkCreateCommand(WorkProject.WorkType.PRINT, null, null));
        assertThat(result.workProject().productId()).isNull();
        assertThat(result.workProject().productAvailable()).isFalse();
        verifyNoInteractions(products);
    }

    @Test void createRejectsMalformedKeyBeforeAnyRead() {
        for (String key : new String[] {null, "", "short-key", "work key with spaces", "x".repeat(65)}) {
            assertThat(code(() -> service.create(1L, key, new WorkCreateCommand(WorkProject.WorkType.PRINT, null, null))))
                    .as(String.valueOf(key)).isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        verifyNoInteractions(works, products, transactions);
    }

    @Test void sameKeySameRequestReplaysTheCurrentStateWithoutRevalidation() {
        var command = new WorkCreateCommand(WorkProject.WorkType.DETAIL_PAGE, 12L, "이름");
        WorkProject stored = persisted(new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE,
                product(12L, null, null, Instant.parse("2026-11-23T05:00:00Z")), "이름", KEY, hash(command), CREATED), 31L, 0L);
        stored.changeDraft("나중에 바꾼 이름", stored.getProduct(), "이야기", null, 2, NOW);
        ReflectionTestUtils.setField(stored, "version", 3L);
        when(works.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY)).thenReturn(Optional.of(stored));

        var result = service.create(1L, KEY, command);

        assertThat(result.replayed()).isTrue();
        assertThat(result.workProject().title()).as("current state, not the first response").isEqualTo("나중에 바꾼 이름");
        assertThat(result.workProject().version()).isEqualTo("3");
        assertThat(result.workProject().productAvailable()).as("archived later, still replayed").isFalse();
        verify(works, never()).saveAndFlush(any());
        verifyNoInteractions(products);
        verify(profiles, never()).findById(anyLong());
    }

    @Test void sameKeyDifferentRequestIsConflictAndCreatesNothing() {
        WorkProject stored = persisted(new WorkProject(profile, WorkProject.WorkType.PRINT, null, null, KEY,
                hash(new WorkCreateCommand(WorkProject.WorkType.PRINT, null, null)), CREATED), 31L, 0L);
        when(works.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY)).thenReturn(Optional.of(stored));

        assertThat(code(() -> service.create(1L, KEY, new WorkCreateCommand(WorkProject.WorkType.SNS_IMAGE, null, null))))
                .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        assertThat(code(() -> service.create(1L, KEY, new WorkCreateCommand(WorkProject.WorkType.PRINT, null, "x"))))
                .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        verify(works, never()).saveAndFlush(any());
    }

    @Test void createRejectsMissingOrForeignProductWith404AndArchivedOwnedProductWith422() {
        when(products.findByIdAndCreatorProfileIdForShare(12L, PROFILE)).thenReturn(Optional.empty());
        var missing = apiError(() -> service.create(1L, KEY, new WorkCreateCommand(WorkProject.WorkType.PRINT, 12L, null)));
        assertThat(missing.code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(missing.fieldErrors()).isEmpty();

        when(products.findByIdAndCreatorProfileIdForShare(13L, PROFILE))
                .thenReturn(Optional.of(product(13L, "놋쇠", "1000", NOW)));
        var archived = apiError(() -> service.create(1L, KEY, new WorkCreateCommand(WorkProject.WorkType.PRINT, 13L, null)));
        assertThat(archived.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(archived.fieldErrors()).extracting(e -> e.field()).containsExactly("productId");

        verify(works, never()).saveAndFlush(any());
        verify(transactions, times(2)).rollback(transaction);          // both write transactions
        verify(transactions, times(4)).commit(transaction);            // read-only only: 2 replay checks + 2 AUTH-2-2 product ownership checks
        verify(works, times(2)).findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY);
    }

    @Test void createWithoutProfileRowIs503() {
        when(profiles.findById(PROFILE)).thenReturn(Optional.empty());
        assertThat(code(() -> service.create(1L, KEY, new WorkCreateCommand(WorkProject.WorkType.PRINT, null, null))))
                .isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        verify(works, never()).saveAndFlush(any());
    }

    @Test void anotherOwnerCannotReadDraftOrAttachItsProduct() {
        long otherOwner = 22L;
        when(profiles.findById(otherOwner)).thenReturn(Optional.of(profile));
        assertThat(code(() -> service.get(otherOwner, 31L))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(code(() -> service.create(otherOwner, KEY,
                new WorkCreateCommand(WorkProject.WorkType.PRINT, 12L, null))))
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(works).findByWorkProjectIdAndCreatorProfile_CreatorProfileId(31L, otherOwner);
        // AUTH-2-2: 남의 상품은 공유 잠금 조회 전에 사전 확인(일반 조회)에서 404다.
        verify(products).findByProductIdAndCreatorProfile_CreatorProfileId(12L, otherOwner);
        verify(products, never()).findByIdAndCreatorProfileIdForShare(anyLong(), anyLong());
        assertThat(code(() -> service.update(otherOwner, 31L, stepPatch(0L, 0)))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(works, never()).findByIdAndCreatorProfileIdForUpdate(anyLong(), anyLong());
        verify(works, never()).saveAndFlush(any());
    }

    @Test void losingTheUniqueKeyRaceReReadsTheCommittedRow() {
        var command = new WorkCreateCommand(WorkProject.WorkType.PRINT, null, "이름");
        WorkProject winner = persisted(new WorkProject(profile, WorkProject.WorkType.PRINT, null, "이름", KEY,
                hash(command), CREATED), 40L, 0L);
        when(works.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY)).thenReturn(Optional.empty(), Optional.of(winner));
        when(works.saveAndFlush(any(WorkProject.class))).thenThrow(uniqueViolation("uq_work_project_creation_idempotency_key"));

        var result = service.create(1L, KEY, command);

        assertThat(result.replayed()).isTrue();
        assertThat(result.workProject().workProjectId()).isEqualTo("40");
        verify(transactions).rollback(transaction);
    }

    @Test void otherConstraintFailuresAreNotTreatedAsReplay() {
        when(works.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY)).thenReturn(Optional.empty());
        var failure = uniqueViolation("fk_work_project_product");
        when(works.saveAndFlush(any(WorkProject.class))).thenThrow(failure);
        assertThatThrownBy(() -> service.create(1L, KEY, new WorkCreateCommand(WorkProject.WorkType.PRINT, null, null)))
                .isSameAs(failure);
        verify(works, times(1)).findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, KEY);
    }

    // ---- D-WK-01 / D-WK-03 ---------------------------------------------------------------------------

    @Test void listMapsTheRepositoryPageInItsOrder() {
        var page = new PageImpl<>(List.of(work(41L, 0L, null), work(40L, 2L, product(12L, "놋쇠", "1", null))),
                PageRequest.of(0, 100), 2);
        when(works.findPageByCreatorProfileId(eq(PROFILE), any())).thenReturn(page);

        var result = service.list(1L, new WorkListQuery(0, 100));

        assertThat(result.items()).extracting(item -> item.workProjectId()).containsExactly("41", "40");
        assertThat(result.items().get(1).productAvailable()).isTrue();
        assertThat(result.totalElements()).isEqualTo("2");
        verify(works).findPageByCreatorProfileId(eq(PROFILE), argThat(p -> p.getSort().isUnsorted()
                && p.getPageNumber() == 0 && p.getPageSize() == 100));
    }

    @Test void listWithoutProfileRowIs503NotAnEmptyList() {
        when(profiles.findById(PROFILE)).thenReturn(Optional.empty());
        assertThat(code(() -> service.list(1L, new WorkListQuery(0, 100)))).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        verify(works, never()).findPageByCreatorProfileId(anyLong(), any());
    }

    @Test void getReturnsTheDraftOr404() {
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(31L, PROFILE))
                .thenReturn(Optional.of(work(31L, 5L, null)));
        assertThat(service.get(1L, 31L).version()).isEqualTo("5");
        assertThat(code(() -> service.get(1L, 32L))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(works, never()).saveAndFlush(any());
    }

    // ---- D-WK-04 -------------------------------------------------------------------------------------

    @Test void updateLocksChecksVersionAppliesAndFlushes() {
        WorkProject work = lockable(31L, 2L, null);

        var result = service.update(1L, 31L, patch(2L, PatchValue.supplied("새 이름"), PatchValue.absent(),
                PatchValue.supplied("이야기"), PatchValue.absent(), PatchValue.absent()));

        assertThat(result.title()).isEqualTo("새 이름");
        assertThat(result.context()).isEqualTo("이야기");
        assertThat(work.getUpdatedAt()).isEqualTo(NOW);
        var order = inOrder(works, transactions);
        order.verify(works).findByIdAndCreatorProfileIdForUpdate(31L, PROFILE);
        order.verify(works).flush();
        order.verify(transactions).commit(transaction);
    }

    @Test void updateUnknownIdIs404() {
        when(works.findByIdAndCreatorProfileIdForUpdate(31L, PROFILE)).thenReturn(Optional.empty());
        assertThat(code(() -> service.update(1L, 31L, stepPatch(0L, 0)))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test void staleVersionIs409AfterCheckingTheRequestedProductOwner() {
        WorkProject work = lockable(31L, 4L, null);
        when(products.findByIdAndCreatorProfileIdForShare(99L, PROFILE))
                .thenReturn(Optional.of(product(99L, null, null, null)));
        var error = apiError(() -> service.update(1L, 31L, patch(3L, PatchValue.absent(), PatchValue.supplied(99L),
                PatchValue.absent(), PatchValue.absent(), PatchValue.supplied(3))));
        assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(error.details()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "resourceType", "WORK_PROJECT", "resourceId", "31", "currentVersion", "4"));
        assertThat(apiError(() -> service.update(1L, 31L, stepPatch(3L, 0))).code())
                .as("even an identical request: version before no-op").isEqualTo(ErrorCode.VERSION_CONFLICT);
        verify(products).findByIdAndCreatorProfileIdForShare(99L, PROFILE);
        verify(works, never()).flush();
        assertThat(work.getTitle()).isEqualTo("작업");
    }

    @Test void identicalStateIsNoOpWithoutFlush() {
        WorkProject work = lockable(31L, 2L, null);
        // Commands arrive normalized by the DTO (a blank context is already null).
        var result = service.update(1L, 31L, patch(2L, PatchValue.supplied("작업"), PatchValue.supplied(null),
                PatchValue.supplied(null), PatchValue.absent(), PatchValue.supplied(0)));
        assertThat(result.version()).isEqualTo("2");
        assertThat(work.getUpdatedAt()).isEqualTo(CREATED);
        verify(works, never()).flush();
    }

    @Test void newProductReferenceMustExistAndNotBeArchived() {
        lockable(31L, 0L, null);
        when(products.findByIdAndCreatorProfileIdForShare(12L, PROFILE)).thenReturn(Optional.empty());
        when(products.findByIdAndCreatorProfileIdForShare(13L, PROFILE))
                .thenReturn(Optional.of(product(13L, "놋쇠", "1000", NOW)));

        for (long productId : new long[] {12L, 13L}) {
            var error = apiError(() -> service.update(1L, 31L, patch(0L, PatchValue.absent(), PatchValue.supplied(productId),
                    PatchValue.absent(), PatchValue.absent(), PatchValue.absent())));
            assertThat(error.code()).isEqualTo(productId == 12L ? ErrorCode.RESOURCE_NOT_FOUND : ErrorCode.VALIDATION_FAILED);
        }
        verify(works, never()).flush();
        verify(transactions, times(2)).rollback(transaction);
    }

    @Test void keptArchivedProductOmittedIsKeptExplicitIsCheckedNullClears() {
        Product archived = product(12L, "놋쇠", "1000", NOW);
        when(products.findByIdAndCreatorProfileIdForShare(12L, PROFILE)).thenReturn(Optional.of(archived));

        lockable(31L, 0L, archived);                                    // a. omitted: kept, temporary save
        var saved = service.update(1L, 31L, patch(0L, PatchValue.supplied("이름"), PatchValue.absent(),
                PatchValue.absent(), PatchValue.absent(), PatchValue.absent()));
        assertThat(saved.productId()).isEqualTo("12");
        assertThat(saved.productAvailable()).isFalse();

        WorkProject explicit = lockable(31L, 0L, archived);             // b. the same ID sent explicitly
        var error = apiError(() -> service.update(1L, 31L, patch(0L, PatchValue.supplied("새 이름"), PatchValue.supplied(12L),
                PatchValue.absent(), PatchValue.absent(), PatchValue.absent())));
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).extracting(e -> e.field()).containsExactly("productId");
        assertThat(explicit.getTitle()).as("nothing applied").isEqualTo("작업");

        lockable(31L, 0L, archived);                                    // d. null clears, no advance
        var cleared = service.update(1L, 31L, patch(0L, PatchValue.absent(), PatchValue.supplied(null),
                PatchValue.absent(), PatchValue.absent(), PatchValue.absent()));
        assertThat(cleared.productId()).isNull();
        assertThat(cleared.productAvailable()).isFalse();
        verify(products, times(2)).findByIdAndCreatorProfileIdForShare(12L, PROFILE); // a and b only
    }

    @Test void advancingFromStepZeroNeedsAReadyProduct() {
        assertProductNotReady(null);                                         // not selected
        assertProductNotReady(product(12L, null, "1000", null));             // no material
        assertProductNotReady(product(12L, "  ", "1000", null));             // blank material
        assertProductNotReady(product(12L, "놋쇠", null, null));             // no price
        assertProductNotReady(product(12L, "놋쇠", "0", null));              // zero price
        assertProductNotReady(product(12L, "놋쇠", "1000", NOW));            // archived (kept reference)

        Product unnamed = product(12L, "놋쇠", "1", null);
        ReflectionTestUtils.setField(unnamed, "name", null);
        lockable(31L, 0L, unnamed);
        when(products.findByIdAndCreatorProfileIdForShare(12L, PROFILE)).thenReturn(Optional.of(unnamed));
        assertThat(service.update(1L, 31L, stepPatch(0L, 1)).step()).as("name is not required").isEqualTo(1);
    }

    @Test void advancingChecksEveryEarlierStepOnTheMergedState() {
        Product ready = product(12L, "놋쇠", "120000", null);
        when(products.findByIdAndCreatorProfileIdForShare(12L, PROFILE)).thenReturn(Optional.of(ready));

        WorkProject work = lockable(31L, 0L, ready);
        work.changeDraft(null, ready, null, null, 1, CREATED);
        var titleMissing = apiError(() -> service.update(1L, 31L, stepPatch(0L, 2)));
        assertThat(titleMissing.code()).isEqualTo(ErrorCode.WORK_STEP_INCOMPLETE);
        assertThat(titleMissing.fieldErrors()).extracting(e -> e.field()).containsExactly("title");
        assertThat(titleMissing.fieldErrors()).allSatisfy(e -> assertThat(e.code()).isEqualTo("WORK_STEP_INCOMPLETE"));

        lockable(31L, 0L, ready);
        var both = apiError(() -> service.update(1L, 31L, patch(0L, PatchValue.supplied(null), PatchValue.absent(),
                PatchValue.supplied(null), PatchValue.absent(), PatchValue.supplied(3))));
        assertThat(both.fieldErrors()).extracting(e -> e.field()).containsExactly("title", "context");

        lockable(31L, 0L, null);
        assertThat(code(() -> service.update(1L, 31L, patch(0L, PatchValue.supplied(null), PatchValue.absent(),
                PatchValue.absent(), PatchValue.absent(), PatchValue.supplied(3)))))
                .as("step 0 is reported first").isEqualTo(ErrorCode.PRODUCT_NOT_READY);

        lockable(31L, 0L, null);
        var merged = service.update(1L, 31L, patch(0L, PatchValue.supplied("이름"), PatchValue.supplied(12L),
                PatchValue.supplied("이야기"), PatchValue.absent(), PatchValue.supplied(3)));
        assertThat(merged.step()).as("values sent with the move count").isEqualTo(3);
        verify(works, times(1)).flush();
    }

    @Test void sameOrBackwardStepIsATemporarySaveWithoutRequiredValues() {
        WorkProject work = lockable(31L, 0L, null);
        work.changeDraft(null, null, null, null, 3, CREATED);
        assertThat(service.update(1L, 31L, stepPatch(0L, 3)).step()).isEqualTo(3);
        assertThat(service.update(1L, 31L, stepPatch(0L, 1)).step()).isEqualTo(1);
        verifyNoInteractions(products);
    }

    // ---- helpers ------------------------------------------------------------------------------------

    private void assertProductNotReady(Product product) {
        lockable(31L, 0L, product);
        if (product != null) {
            when(products.findByIdAndCreatorProfileIdForShare(12L, PROFILE)).thenReturn(Optional.of(product));
        }
        assertThat(code(() -> service.update(1L, 31L, stepPatch(0L, 1)))).isEqualTo(ErrorCode.PRODUCT_NOT_READY);
        verify(works, never()).flush();
    }

    private WorkProject lockable(long id, long version, Product product) {
        WorkProject work = work(id, version, product);
        when(works.findByIdAndCreatorProfileIdForUpdate(id, PROFILE)).thenReturn(Optional.of(work));
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(id, PROFILE)).thenReturn(Optional.of(work));
        return work;
    }

    private WorkProject work(long id, long version, Product product) {
        return persisted(new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "작업",
                "work-key-" + id + "-0000000", "a".repeat(64), CREATED), id, version);
    }

    private static WorkProject persisted(WorkProject work, long id, long version) {
        ReflectionTestUtils.setField(work, "workProjectId", id);
        ReflectionTestUtils.setField(work, "version", version);
        return work;
    }

    private Product product(long id, String material, String price, Instant archivedAt) {
        Product product = new Product(profile, new Product.Content("유기 그릇", material,
                price == null ? null : new BigDecimal(price), null, null, null), "product-key-" + id + "-000000",
                "b".repeat(64), CREATED);
        ReflectionTestUtils.setField(product, "productId", id);
        ReflectionTestUtils.setField(product, "archivedAt", archivedAt);
        return product;
    }

    private static WorkPatchCommand stepPatch(long version, int step) {
        return patch(version, PatchValue.absent(), PatchValue.absent(), PatchValue.absent(), PatchValue.absent(),
                PatchValue.supplied(step));
    }

    private static WorkPatchCommand patch(long version, PatchValue<String> title, PatchValue<Long> productId,
            PatchValue<String> context, PatchValue<String> concept, PatchValue<Integer> step) {
        return new WorkPatchCommand(version, title, productId, context, concept, step);
    }

    private static String hash(WorkCreateCommand command) {
        return CanonicalJson.sha256Hex(Map.of("method", "POST", "path", "/api/work-projects",
                "body", command.requestHashBody()));
    }

    private static DataIntegrityViolationException uniqueViolation(String constraint) {
        return new DataIntegrityViolationException("duplicate", new ConstraintViolationException("duplicate",
                new SQLException("duplicate"), constraint));
    }

    private static ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    private static ErrorCode code(Runnable call) {
        return apiError(call).code();
    }
}
