package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobAcceptance;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.ai.service.BazeChatClient;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationCommand;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationRequest;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.TransactionSystemException;

/**
 * Mock unit tests of EP-WR-05 acceptance ({@link ProductDescriptionGenerationService}, API B13.4~B13.6, 3.6, 4.1~4.2):
 * the decision order, what a replay skips, what is fixed into the job, which rows are never written (document,
 * versions), the limits, the snapshot cap and the lost INSERT race. The plain W1 lookup and the locked document are
 * different instances, as in the two real transactions, so every decision is shown to use the locked state. Real
 * locks, snapshots and concurrency are in the isolated MySQL tests.
 */
class ProductDescriptionGenerationServiceTest {
    private static final long PROFILE = CreatorProfile.SINGLETON_ID;
    private static final long WORK = 31L;
    private static final long PRODUCT = 12L;
    private static final long DOCUMENT = 20L;
    private static final String KEY = "019a52d0-0000-7000-8000-000000000101";
    private static final Instant CREATED = Instant.parse("2026-11-27T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00.123456Z");

    private final ContentDocumentRepository documents = mock(ContentDocumentRepository.class);
    private final WorkProjectRepository works = mock(WorkProjectRepository.class);
    private final AiJobRepository jobs = mock(AiJobRepository.class);
    private final ProductDescriptionInputReader reader = mock(ProductDescriptionInputReader.class);
    private final BazeChatClient baze = mock(BazeChatClient.class);
    private final CreatorProfileRepository profiles = mock(CreatorProfileRepository.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);
    private final CreatorProfile profile = instanceWithId(CreatorProfile.class, "creatorProfileId", PROFILE);
    private final Product product = product(PRODUCT);
    private final List<AiJob> saved = new ArrayList<>();
    private AiProperties properties;
    private ProductDescriptionGenerationService service;

    @BeforeEach void setUp() {
        properties = new AiProperties();
        properties.setProvider("mock");
        when(transactions.getTransaction(any())).thenReturn(transaction);
        when(jobs.lockAcceptanceGate()).thenReturn(Optional.of(PROFILE));
        when(jobs.findByProfileAndIdempotencyKey(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(Optional.empty());
        when(jobs.save(any(AiJob.class))).thenAnswer(call -> {
            AiJob job = call.getArgument(0);
            ReflectionTestUtils.setField(job, "aiJobId", 501L + saved.size());
            ReflectionTestUtils.setField(job, "version", 0L);
            saved.add(job);
            return job;
        });
        when(reader.read(any())).thenReturn(ProductDescriptionGenerationFixtures.inputs());
        var generators = new ProductDescriptionGenerators(List.of(new MockProductDescriptionGenerator(properties),
                new BazeProductDescriptionGenerator(baze, properties)), properties);
        service = new ProductDescriptionGenerationService(documents, works, jobs, reader, generators,
                new AiJobAcceptance(jobs, properties, transactions), Clock.fixed(NOW, ZoneOffset.UTC), transactions);
    }

    // ---- acceptance ---------------------------------------------------------------------------------

    @Test void acceptsAPendingJobWithTheSnapshotAndTheConfiguredProviderFixed() {
        ContentDocument locked = setup(3L, 100L, work(PRODUCT));

        AiJobAcceptedResponse accepted = service.accept(1L, command(3));

        assertThat(accepted).isEqualTo(new AiJobAcceptedResponse("501", "PRODUCT_DESCRIPTION", "PENDING",
                "/api/ai-jobs/501", 2000, false));
        AiJob job = saved.getFirst();
        assertThat(job.getPurpose()).isEqualTo(AiJobPurpose.PRODUCT_DESCRIPTION);
        assertThat(job.getProductId()).as("the document's product").isEqualTo(PRODUCT);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.PENDING);
        assertThat(job.getIdempotencyKey()).isEqualTo(KEY);
        assertThat(job.getRequestHash()).isEqualTo(ProductDescriptionGenerationRequest.requestHash(DOCUMENT, 3));
        assertThat(job.getProvider()).isEqualTo("mock");
        assertThat(job.getModelName()).isEqualTo(MockProductDescriptionGenerator.MODEL_NAME);
        assertThat(job.getPromptVersion()).isEqualTo(MockProductDescriptionGenerator.PROMPT_VERSION);
        assertThat(job.getSnapshotSchemaVersion()).isEqualTo(ProductDescriptionSnapshot.SCHEMA_VERSION);
        assertThat(job.getCreatedAt()).isEqualTo(NOW);
        ProductDescriptionSnapshot snapshot = ProductDescriptionSnapshot.parse(job.getInputSnapshot());
        assertThat(snapshot.target()).isEqualTo(new ProductDescriptionSnapshot.Target(DOCUMENT, WORK, PRODUCT, 3L, 100L));
        assertThat(snapshot.inputs()).isEqualTo(ProductDescriptionGenerationFixtures.inputs());
        assertThat(job.getInputSnapshot()).contains("\"schemaVersion\":1", "\"purpose\":\"PRODUCT_DESCRIPTION\"");

        assertThat(locked.getVersion()).as("document untouched").isEqualTo(3L);
        assertThat(locked.getCurrentRevisionId()).isEqualTo(100L);
        verify(documents, never()).flush();
        verify(documents, never()).saveAndFlush(any());
        verify(reader).read(locked);
        var order = inOrder(documents, works, jobs, reader, transactions);
        order.verify(documents).findProductDescriptionById(PROFILE, DOCUMENT);          // read-only transaction
        order.verify(transactions).commit(transaction);
        order.verify(works).findByIdAndCreatorProfileIdForShare(WORK, PROFILE);        // write transaction
        order.verify(documents).findProductDescriptionByIdForUpdate(PROFILE, DOCUMENT);
        order.verify(jobs).lockAcceptanceGate();                                   // gate before any plain read
        order.verify(jobs).findByProfileAndIdempotencyKey(1L, KEY);
        order.verify(reader).read(locked);
        order.verify(jobs).countByStatusIn(List.of(AiJobStatus.PENDING, AiJobStatus.RUNNING));
        order.verify(jobs).save(any(AiJob.class));
        order.verify(jobs).flush();
        order.verify(transactions).commit(transaction);
    }

    @Test void bazeAcceptanceFixesTheConfiguredModelWithoutCallingIt() {
        properties.setProvider("baze");
        properties.getBaze().setApiKey("test-key-not-a-real-secret");
        properties.getBaze().setModel("test-model-a");
        setup(0L, null, work(PRODUCT));

        service.accept(1L, command(0));
        properties.getBaze().setModel("test-model-b");   // a later settings change does not touch the job

        AiJob job = saved.getFirst();
        assertThat(job.getProvider()).isEqualTo(AiJob.BAZE_PROVIDER);
        assertThat(job.getModelName()).isEqualTo("test-model-a");
        assertThat(job.getPromptVersion()).isEqualTo(BazeProductDescriptionPrompts.PROMPT_VERSION);
        verifyNoInteractions(baze);
    }

    @Test void sameDocumentAcceptsSeveralJobsWithDifferentKeys() {
        setup(3L, 100L, work(PRODUCT));
        service.accept(1L, command(3));
        service.accept(1L, new ProductDescriptionGenerationCommand(DOCUMENT, 3, "019a52d0-0000-7000-8000-000000000102",
                ProductDescriptionGenerationRequest.requestHash(DOCUMENT, 3)));
        assertThat(saved).hasSize(2).extracting(AiJob::getIdempotencyKey).doesNotHaveDuplicates();
    }

    // ---- idempotency ----------------------------------------------------------------------------------

    @Test void sameKeyAndHashReplaysTheStoredJobsCurrentStateWithoutAnyFurtherCheck() {
        // every later check would fail: stale version, changed product, no provider, full queue
        setup(9L, 100L, work(99L));
        properties.setProvider(null);
        when(jobs.countByStatusIn(any())).thenReturn(100L);
        for (AiJobStatus status : AiJobStatus.values()) {
            AiJob stored = storedJob(ProductDescriptionGenerationRequest.requestHash(DOCUMENT, 3), status);
            when(jobs.findByProfileAndIdempotencyKey(1L, KEY)).thenReturn(Optional.of(stored));

            AiJobAcceptedResponse replay = service.accept(1L, command(3));

            assertThat(replay.aiJobId()).isEqualTo("900");
            assertThat(replay.status()).isEqualTo(status.name());
            assertThat(replay.replayed()).isTrue();
            assertThat(replay.pollAfterMs()).isEqualTo(status.terminal() ? 0 : 2000);
        }
        assertThat(saved).isEmpty();
        verifyNoInteractions(reader);
        verify(jobs, never()).countByStatusIn(any());
        verify(jobs, never()).countCreatedSince(any());
        verify(documents, never()).flush();
    }

    @Test void sameKeyWithAnotherHashIs409AndCreatesNothing() {
        setup(3L, 100L, work(PRODUCT));
        // the same key used for expectedVersion 2, or for another document
        for (String hash : List.of(ProductDescriptionGenerationRequest.requestHash(DOCUMENT, 2),
                ProductDescriptionGenerationRequest.requestHash(DOCUMENT + 1, 3))) {
            when(jobs.findByProfileAndIdempotencyKey(1L, KEY)).thenReturn(Optional.of(storedJob(hash, AiJobStatus.PENDING)));
            assertThat(code(() -> service.accept(1L, command(3)))).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
        assertThat(saved).isEmpty();
        verifyNoInteractions(reader);
        verify(transactions, times(2)).rollback(transaction);
    }

    @Test void lostInsertRaceIsReReadInANewTransaction() {
        setup(3L, 100L, work(PRODUCT));
        String hash = ProductDescriptionGenerationRequest.requestHash(DOCUMENT, 3);
        when(jobs.save(any(AiJob.class))).thenThrow(duplicate(1062, "ai_job.uq_ai_job_idempotency_key"));

        when(jobs.findByProfileAndIdempotencyKey(1L, KEY)).thenReturn(Optional.empty(), Optional.of(storedJob(hash, AiJobStatus.RUNNING)));
        AiJobAcceptedResponse replay = service.accept(1L, command(3));
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.status()).isEqualTo("RUNNING");

        when(jobs.findByProfileAndIdempotencyKey(1L, KEY)).thenReturn(Optional.empty(),
                Optional.of(storedJob(ProductDescriptionGenerationRequest.requestHash(DOCUMENT + 1, 3), AiJobStatus.PENDING)));
        assertThat(code(() -> service.accept(1L, command(3)))).as("key of another document").isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);

        when(jobs.findByProfileAndIdempotencyKey(1L, KEY)).thenReturn(Optional.empty(), Optional.empty());
        assertThat(catchThrowable(() -> service.accept(1L, command(3)))).as("never reported as success")
                .isInstanceOf(IllegalStateException.class);
    }

    @Test void otherConstraintFailuresAreRethrownWithoutARetry() {
        setup(3L, 100L, work(PRODUCT));
        for (RuntimeException failure : List.of(duplicate(1062, "uq_content_document_work_project"),
                duplicate(1452, "fk_ai_job_product"), duplicate(1062, null))) {
            when(jobs.save(any(AiJob.class))).thenThrow(failure);
            assertThat(catchThrowable(() -> service.accept(1L, command(3)))).isSameAs(failure);
        }
        verify(jobs, times(3)).findByProfileAndIdempotencyKey(1L, KEY);   // only the lookup inside each attempt
    }

    @Test void aFailedCommitIsNeverReportedAsAccepted() {
        setup(3L, 100L, work(PRODUCT));
        TransactionSystemException failure = new TransactionSystemException("commit failed");
        // the read-only lookup commits, the write transaction's commit fails
        org.mockito.Mockito.doNothing().doThrow(failure).when(transactions).commit(transaction);
        assertThat(catchThrowable(() -> service.accept(1L, command(3)))).isSameAs(failure);
    }

    // ---- decision order --------------------------------------------------------------------------------

    @Test void unknownOrNonW1DocumentIs404WithoutAnyLock() {
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.empty());
        assertThat(code(() -> service.accept(1L, command(3)))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(works, never()).findByIdAndCreatorProfileIdForShare(anyLong(), anyLong());
        verify(documents, never()).findProductDescriptionByIdForUpdate(anyLong(), anyLong());
        verifyNoInteractions(jobs, reader);
    }

    @Test void versionThenProductAreCheckedOnTheLockedRow() {
        // the plain lookup saw version 3, the locked row is version 4
        ContentDocument plain = document(work(PRODUCT), 3L, 100L);
        ContentDocument locked = document(work(PRODUCT), 4L, 101L);
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT)).thenReturn(Optional.of(plain));
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(work(99L)));
        when(documents.findProductDescriptionByIdForUpdate(PROFILE, DOCUMENT)).thenReturn(Optional.of(locked));

        ApiException conflict = apiError(() -> service.accept(1L, command(3)));
        assertThat(conflict.code()).as("version before product").isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(conflict.details()).containsExactly(Map.entry("resourceType", "CONTENT_DOCUMENT"),
                Map.entry("resourceId", "20"), Map.entry("currentVersion", "4"));

        ApiException changed = apiError(() -> service.accept(1L, command(4)));
        assertThat(changed.code()).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertThat(changed.details()).containsExactly(Map.entry("documentProductId", "12"), Map.entry("workProductId", "99"));

        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(work(null)));
        ApiException cleared = apiError(() -> service.accept(1L, command(4)));
        assertThat(cleared.code()).isEqualTo(ErrorCode.WORK_PRODUCT_CHANGED);
        assertThat(cleared.details()).containsEntry("workProductId", null);
        assertThat(saved).isEmpty();
        verifyNoInteractions(reader);
    }

    @Test void minimumInputReportsEveryMissingPartFromTheStoredValues() {
        setup(3L, 100L, work(PRODUCT));
        var base = ProductDescriptionGenerationFixtures.product();
        var noName = ProductDescriptionGenerationFixtures.with(base, "name", null);
        var noDetail = new java.util.LinkedHashMap<>(base);
        noDetail.put("material", null);
        noDetail.put("productionMethod", null);
        noDetail.put("description", null);
        var neither = new java.util.LinkedHashMap<>(noDetail);
        neither.put("name", null);

        assertThat(fields(noName)).containsExactly("productName");
        assertThat(fields(noDetail)).containsExactly("productDetail");
        assertThat(fields(neither)).containsExactly("productName", "productDetail");
        for (String kept : List.of("material", "productionMethod", "description")) {
            var one = new java.util.LinkedHashMap<>(noDetail);
            one.put(kept, base.get(kept));
            when(reader.read(any())).thenReturn(inputsWith(one));
            service.accept(1L, new ProductDescriptionGenerationCommand(DOCUMENT, 3, "key-with-" + kept + "-000000",
                    ProductDescriptionGenerationRequest.requestHash(DOCUMENT, 3)));
        }
        assertThat(saved).as("any one descriptive field is enough").hasSize(3);
    }

    @Test void providerQueueAndRateComeAfterTheInputAndInThatOrder() {
        setup(3L, 100L, work(PRODUCT));
        properties.setProvider(null);
        when(jobs.countByStatusIn(any())).thenReturn(10L);
        assertThat(code(() -> service.accept(1L, command(3)))).isEqualTo(ErrorCode.AI_NOT_CONFIGURED);
        verify(jobs, never()).countByStatusIn(any());

        properties.setProvider("baze");   // no key, no model: not configured, and never replaced by mock
        assertThat(code(() -> service.accept(1L, command(3)))).isEqualTo(ErrorCode.AI_NOT_CONFIGURED);
        properties.setProvider("unknown");
        assertThat(code(() -> service.accept(1L, command(3)))).isEqualTo(ErrorCode.AI_NOT_CONFIGURED);

        properties.setProvider("mock");
        assertThat(code(() -> service.accept(1L, command(3)))).isEqualTo(ErrorCode.AI_QUEUE_FULL);
        verify(jobs, never()).countCreatedSince(any());

        when(jobs.countByStatusIn(any())).thenReturn(9L);
        when(jobs.countCreatedSince(NOW.minusSeconds(60))).thenReturn(5L);
        when(jobs.findEarliestCreatedSince(NOW.minusSeconds(60))).thenReturn(NOW.minusSeconds(45).minusMillis(500));
        ApiException limited = apiError(() -> service.accept(1L, command(3)));
        assertThat(limited.code()).isEqualTo(ErrorCode.AI_RATE_LIMITED);
        assertThat(limited.details()).containsExactly(Map.entry("retryAfterSeconds", "15"));

        when(jobs.countCreatedSince(NOW.minusSeconds(60))).thenReturn(4L);
        service.accept(1L, command(3));
        assertThat(saved).hasSize(1);
    }

    @Test void insufficientInputComesBeforeTheProvider() {
        setup(3L, 100L, work(PRODUCT));
        properties.setProvider(null);
        assertThat(fields(ProductDescriptionGenerationFixtures.with(ProductDescriptionGenerationFixtures.product(),
                "name", null))).containsExactly("productName");
    }

    @Test void snapshotOver256KiBIs422AndNothingIsSaved() {
        setup(3L, 100L, work(PRODUCT));
        // 3-byte characters: 87,382 of them is just over 256 KiB on their own
        var large = ProductDescriptionGenerationFixtures.with(ProductDescriptionGenerationFixtures.product(),
                "description", "가".repeat(ProductDescriptionSnapshot.MAX_BYTES / 3 + 1));
        when(reader.read(any())).thenReturn(inputsWith(large));
        assertThat(code(() -> service.accept(1L, command(3)))).isEqualTo(ErrorCode.INPUT_TOO_LARGE);
        assertThat(saved).isEmpty();

        // just under the cap is accepted (the rest of the snapshot is small)
        var fits = ProductDescriptionGenerationFixtures.with(ProductDescriptionGenerationFixtures.product(),
                "description", "가".repeat(ProductDescriptionSnapshot.MAX_BYTES / 3 - 1000));
        when(reader.read(any())).thenReturn(inputsWith(fits));
        service.accept(1L, command(3));
        assertThat(ProductDescriptionSnapshot.utf8Length(saved.getFirst().getInputSnapshot()))
                .isLessThanOrEqualTo(ProductDescriptionSnapshot.MAX_BYTES);
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    private List<String> fields(Map<String, Object> productValues) {
        when(reader.read(any())).thenReturn(inputsWith(productValues));
        ApiException error = apiError(() -> service.accept(1L, command(3)));
        assertThat(error.code()).isEqualTo(ErrorCode.INSUFFICIENT_INPUT);
        assertThat(error.fieldErrors()).extracting(ApiError.FieldError::code).containsOnly("INSUFFICIENT_INPUT");
        return error.fieldErrors().stream().map(ApiError.FieldError::field).toList();
    }

    private static ProductDescriptionInputs inputsWith(Map<String, Object> product) {
        ProductDescriptionInputs base = ProductDescriptionGenerationFixtures.inputs();
        return ProductDescriptionGenerationFixtures.inputs(product, base.creatorProfile().values(),
                base.workProject().values(), base.brandDocument());
    }

    private static ProductDescriptionGenerationCommand command(long expectedVersion) {
        return new ProductDescriptionGenerationCommand(DOCUMENT, expectedVersion, KEY,
                ProductDescriptionGenerationRequest.requestHash(DOCUMENT, expectedVersion));
    }

    /** Plain lookup and locked read return different instances with the same state; returns the locked one. */
    private ContentDocument setup(long version, Long current, WorkProject lockedWork) {
        ContentDocument locked = document(work(PRODUCT), version, current);
        when(documents.findProductDescriptionById(PROFILE, DOCUMENT))
                .thenReturn(Optional.of(document(work(PRODUCT), version, current)));
        when(works.findByIdAndCreatorProfileIdForShare(WORK, PROFILE)).thenReturn(Optional.of(lockedWork));
        when(documents.findProductDescriptionByIdForUpdate(PROFILE, DOCUMENT)).thenReturn(Optional.of(locked));
        return locked;
    }

    private static AiJob storedJob(String hash, AiJobStatus status) {
        AiJob job = AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, PRODUCT, KEY, hash,
                ProductDescriptionGenerationFixtures.snapshotJson(ProductDescriptionGenerationFixtures.inputs()),
                1, MockProductDescriptionGenerator.PROMPT_VERSION, "mock", MockProductDescriptionGenerator.MODEL_NAME, CREATED);
        ReflectionTestUtils.setField(job, "aiJobId", 900L);
        ReflectionTestUtils.setField(job, "status", status);
        return job;
    }

    private WorkProject work(Long productId) {
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "작업",
                "work-key-31-0000000", "a".repeat(64), CREATED);
        ReflectionTestUtils.setField(work, "workProjectId", WORK);
        ReflectionTestUtils.setField(work, "version", 4L);
        ReflectionTestUtils.setField(work, "product", productId == null ? null : productId == PRODUCT ? product : product(productId));
        return work;
    }

    private ContentDocument document(WorkProject work, long version, Long current) {
        Product original = (Product) ReflectionTestUtils.getField(work, "product");
        ReflectionTestUtils.setField(work, "product", product);
        ContentDocument document = ContentDocument.forProductDescription(work, product, CREATED);
        ReflectionTestUtils.setField(work, "product", original);
        ReflectionTestUtils.setField(document, "contentDocumentId", DOCUMENT);
        ReflectionTestUtils.setField(document, "version", version);
        ReflectionTestUtils.setField(document, "currentRevisionId", current);
        return document;
    }

    private Product product(long id) {
        Product product = new Product(profile, new Product.Content("유기 그릇", "놋쇠", new BigDecimal("120000"), null,
                null, null), "product-key-" + id + "-000000", "b".repeat(64), CREATED);
        ReflectionTestUtils.setField(product, "productId", id);
        return product;
    }

    private static DataIntegrityViolationException duplicate(int errorCode, String constraint) {
        return new DataIntegrityViolationException("could not execute statement", new ConstraintViolationException(
                "could not execute statement", new SQLException("Duplicate or FK", "23000", errorCode), constraint));
    }

    private static ErrorCode code(Runnable call) {
        return apiError(call).code();
    }

    private static ApiException apiError(Runnable call) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    private static <T> T instanceWithId(Class<T> type, String field, Object id) {
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            T instance = constructor.newInstance();
            ReflectionTestUtils.setField(instance, field, id);
            return instance;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
