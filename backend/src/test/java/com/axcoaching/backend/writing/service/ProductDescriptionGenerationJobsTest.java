package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobApplyOutcome;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiJobTarget;
import com.axcoaching.backend.ai.service.AiJobTargets;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W1-3-4 {@code PRODUCT_DESCRIPTION} {@link AiJobTarget} without a DB (mocked repositories, the real input reader,
 * hash and snapshot code): purpose ownership, execution from the fixed snapshot, the four current-text conditions
 * (a draft that fails one is still stored, history only), result link, {@code sourceChanged}, the no-op release, and
 * whole runs through the real {@link AiJobExecution} (cancellation, provider/output failures, unexpected errors, save
 * failure). The generator is a test double around the mock template; nothing calls a provider.
 */
class ProductDescriptionGenerationJobsTest {
    private static final Instant T0 = Instant.parse("2026-11-27T05:00:00Z");
    private static final long DOC = 20L;
    private static final long JOB = 701L;

    private final CreatorProfileRepository profiles = mock(CreatorProfileRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final WorkProjectRepository works = mock(WorkProjectRepository.class);
    private final ContentRevisionRepository revisions = mock(ContentRevisionRepository.class);
    private final ContentDocumentRepository documents = mock(ContentDocumentRepository.class);
    private final AiJobRepository jobs = mock(AiJobRepository.class);
    private final ProductDescriptionInputReader reader = new ProductDescriptionInputReader(profiles, products, works, revisions);
    private final List<ContentRevision> saved = new ArrayList<>();

    private TestGenerator generator;
    private ProductDescriptionGenerationJobs target;
    private CreatorProfile profile;
    private Product product;
    private WorkProject work;
    private ContentDocument document;
    private ContentRevision current;

    /** Delegates to the mock template unless {@link #behaviour} says otherwise; counts calls. */
    static final class TestGenerator implements ProductDescriptionGenerator {
        Function<ProductDescriptionInputs, GeneratedProductDescription> behaviour = MockProductDescriptionGenerator::compose;
        int calls;

        @Override public String provider() { return AiJob.MOCK_PROVIDER; }
        @Override public String promptVersion() { return MockProductDescriptionGenerator.PROMPT_VERSION; }
        @Override public String currentModelName() { return MockProductDescriptionGenerator.MODEL_NAME; }
        @Override public GeneratedProductDescription generate(ProductDescriptionInputs inputs, String modelName) {
            calls++;
            return behaviour.apply(inputs);
        }
    }

    @BeforeEach void setUp() {
        profile = instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
        ReflectionTestUtils.setField(profile, "workshopName", "놋 공방");
        ReflectionTestUtils.setField(profile, "version", 2L);
        product = new Product(profile, new Product.Content("유기 그릇", "놋쇠", new BigDecimal("38000"), null, null, null),
                "generation-jobs-product-1", "a".repeat(64), T0);
        ReflectionTestUtils.setField(product, "productId", 12L);
        ReflectionTestUtils.setField(product, "version", 1L);
        work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "상세페이지",
                "generation-jobs-work-0001", "b".repeat(64), T0);
        ReflectionTestUtils.setField(work, "workProjectId", 31L);
        ReflectionTestUtils.setField(work, "context", "선물용");
        ReflectionTestUtils.setField(work, "version", 3L);
        document = ContentDocument.forProductDescription(work, product, T0);
        ReflectionTestUtils.setField(document, "contentDocumentId", DOC);
        current = revision(ContentRevision.manualEdit(document, 1, "직접 쓴 제목", "직접 쓴 본문", T0), 100L);
        document.moveCurrent(current, T0);
        ReflectionTestUtils.setField(document, "version", 1L);

        when(profiles.findById(1L)).thenReturn(Optional.of(profile));
        when(products.findByProductIdAndCreatorProfile_CreatorProfileId(12L, 1L)).thenReturn(Optional.of(product));
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(31L, 1L)).thenReturn(Optional.of(work));
        when(revisions.findLatestConfirmedResult(1L, ResultSource.BRAND_DOCUMENT)).thenReturn(Optional.empty());
        when(documents.findProductDescriptionByIdForUpdate(1L, DOC)).thenReturn(Optional.of(document));
        when(documents.findProductDescriptionById(1L, DOC)).thenReturn(Optional.of(document));
        when(revisions.findByAiJobId(any())).thenReturn(Optional.empty());
        when(revisions.findMaxRevisionNo(DOC)).thenReturn(1);
        when(revisions.saveAndFlush(any(ContentRevision.class))).thenAnswer(call -> {
            ContentRevision r = call.getArgument(0);
            ReflectionTestUtils.setField(r, "contentRevisionId", 200L + saved.size());
            saved.add(r);
            return r;
        });

        AiProperties properties = new AiProperties();
        properties.setProvider("mock");
        generator = new TestGenerator();
        target = new ProductDescriptionGenerationJobs(documents, revisions, works,
                new ProductDescriptionSourceChanges(reader, jobs), new ProductDescriptionGenerators(List.of(generator), properties));
    }

    // ---- ownership -----------------------------------------------------------------------------------------

    @Test void supportsProductDescriptionOnly() {
        for (AiJobPurpose purpose : AiJobPurpose.values()) {
            assertThat(target.supports(purpose)).as(purpose.name()).isEqualTo(purpose == AiJobPurpose.PRODUCT_DESCRIPTION);
        }
    }

    @Test void targetsFindExactlyOneOwnerPerPurpose() {
        AiJobTarget<?> onboarding = new OnboardingStub();
        AiJobTargets targets = new AiJobTargets(List.of(onboarding, target));
        assertThat(targets.forPurpose(AiJobPurpose.PRODUCT_DESCRIPTION)).isSameAs(target);
        for (AiJobPurpose purpose : List.of(AiJobPurpose.ONBOARDING_DIRECTION, AiJobPurpose.BRAND_LAYER, AiJobPurpose.DESIGN_ITEM)) {
            assertThat(targets.forPurpose(purpose)).as(purpose.name()).isSameAs(onboarding);
        }
        assertThatIllegalStateException().isThrownBy(() -> targets.forPurpose(AiJobPurpose.FUNDING_STORY));
        AiJobTargets duplicated = new AiJobTargets(List.of(onboarding, target, target));
        assertThatIllegalStateException().isThrownBy(() -> duplicated.forPurpose(AiJobPurpose.PRODUCT_DESCRIPTION))
                .withMessageContaining("2 AI job targets");
    }

    // ---- execute / usage / release ---------------------------------------------------------------------------

    @Test void executeUsesTheFixedSnapshotAndReadsNothing() {
        AiJob job = job(snapshotNow());
        ProductDescriptionInputs snapshotInputs = ProductDescriptionSnapshot.parse(job.getInputSnapshot()).inputs();
        ReflectionTestUtils.setField(product, "material", "청동");   // current data changes after acceptance
        clearInvocations(documents, revisions, works, profiles, products, jobs);

        GeneratedProductDescription draft = target.execute(job);
        assertThat(draft).isEqualTo(MockProductDescriptionGenerator.compose(snapshotInputs));
        assertThat(draft.body()).contains("놋쇠").doesNotContain("청동");
        assertThat(target.usage(draft)).isEqualTo(AiJobUsage.NONE);
        verifyNoInteractions(documents, revisions, works, profiles, products, jobs);
    }

    @Test void usageIsTheProvidersTokenCount() {
        assertThat(target.usage(new GeneratedProductDescription("제목", "본문", new AiJobUsage(12L, 34L))))
                .isEqualTo(new AiJobUsage(12L, 34L));
        assertThat(target.usage(new GeneratedProductDescription("제목", "본문", null))).isEqualTo(AiJobUsage.NONE);
    }

    @Test void releaseWritesNothing() {
        AiJob job = job(snapshotNow());
        clearInvocations(documents, revisions, works, profiles, products, jobs);
        target.release(job, T0);
        verifyNoInteractions(documents, revisions, works, profiles, products, jobs);
    }

    // ---- apply ---------------------------------------------------------------------------------------------

    @Test void unchangedDocumentAndInputsMoveTheCurrentTextOnly() {
        document.confirmCurrent(current, T0);
        ReflectionTestUtils.setField(document, "version", 2L);
        AiJob job = job(snapshotNow());

        AiJobApplyOutcome outcome = target.apply(job, draft(), T0);
        assertThat(outcome.applied()).isTrue();
        assertThat(outcome.result()).isEqualTo(AiJobResultResponse.contentRevision(DOC, 200L));
        ContentRevision created = saved.getFirst();
        assertThat(created.getRevisionNo()).isEqualTo(2);
        assertThat(created.getAiJobId()).isEqualTo(JOB);
        assertThat(created.getConfirmedAt()).isNull();
        assertThat(document.getCurrentRevisionId()).isEqualTo(200L);
        assertThat(document.getConfirmedRevisionId()).as("confirmed pointer kept").isEqualTo(100L);
        verify(documents).flush();
    }

    @Test void documentVersionChangedKeepsTheDraftInTheHistoryOnly() {
        AiJob job = job(snapshotNow());
        ReflectionTestUtils.setField(document, "version", 2L);   // e.g. a confirmation of the same current text
        assertHistoryOnly(job);
    }

    @Test void currentPointerChangedKeepsTheDraftInTheHistoryOnly() {
        AiJob job = job(snapshotNow());
        ReflectionTestUtils.setField(document, "currentRevisionId", 150L);
        assertHistoryOnly(job);
    }

    @Test void inputsChangedKeepTheDraftInTheHistoryOnly() {
        AiJob job = job(snapshotNow());
        ReflectionTestUtils.setField(work, "context", "혼수용");
        assertHistoryOnly(job);
        assertThat(target.sourceChanged(job)).isTrue();
    }

    @Test void workProductChangedOrClearedKeepsTheDraftInTheHistoryOnly() {
        AiJob job = job(snapshotNow());
        Product other = new Product(profile, new Product.Content("다른 그릇", "놋쇠", new BigDecimal("1000"), null, null, null),
                "generation-jobs-product-2", "a".repeat(64), T0);
        ReflectionTestUtils.setField(other, "productId", 13L);
        ReflectionTestUtils.setField(work, "product", other);
        assertHistoryOnly(job);
        assertThat(target.sourceChanged(job)).as("product change is productMatchesWork, not sourceChanged").isFalse();

        saved.clear();
        ReflectionTestUtils.setField(work, "product", null);
        assertHistoryOnly(job);
    }

    @Test void missingOrForeignTargetsAreErrorsAndWriteNothing() {
        AiJob job = job(snapshotNow());
        when(documents.findProductDescriptionByIdForUpdate(1L, DOC)).thenReturn(Optional.empty());
        assertThatIllegalStateException().isThrownBy(() -> target.apply(job, draft(), T0));

        when(documents.findProductDescriptionByIdForUpdate(1L, DOC)).thenReturn(Optional.of(document));
        ContentRevision existing = revision(ContentRevision.aiGenerated(document, 2, "t", "b", JOB, T0), 150L);
        when(revisions.findByAiJobId(JOB)).thenReturn(Optional.of(existing));
        assertThatIllegalStateException().isThrownBy(() -> target.apply(job, draft(), T0))
                .withMessageContaining("already has a version");

        AiJob otherProduct = job(snapshotNow(), 99L);
        assertThatIllegalStateException().isThrownBy(() -> target.apply(otherProduct, draft(), T0));
        assertThat(saved).isEmpty();
        verify(revisions, never()).saveAndFlush(any());
    }

    // ---- resultOf / sourceChanged ---------------------------------------------------------------------------

    @Test void resultLinksTheStoredDraft() {
        AiJob job = job(snapshotNow());
        ContentRevision draft = revision(ContentRevision.aiGenerated(document, 2, "t", "b", JOB, T0), 101L);
        when(revisions.findByAiJobId(JOB)).thenReturn(Optional.of(draft));
        AiJobResultResponse result = target.resultOf(job);
        assertThat(result.type()).isEqualTo("CONTENT_REVISION");
        assertThat(result.resourceIds()).isEqualTo(new AiJobResultResponse.ContentRevisionIds("20", "101"));
        assertThat(result.url()).isEqualTo("/api/documents/20/revisions/101");

        when(revisions.findByAiJobId(JOB)).thenReturn(Optional.empty());
        assertThatIllegalStateException().isThrownBy(() -> target.resultOf(job)).withMessageContaining("has no version");
    }

    @Test void sourceChangedComparesOnlyTheInputHash() {
        AiJob job = job(snapshotNow());
        assertThat(target.sourceChanged(job)).isFalse();
        ReflectionTestUtils.setField(document, "version", 9L);
        ReflectionTestUtils.setField(work, "step", 1);
        assertThat(target.sourceChanged(job)).as("version and step are not inputs").isFalse();
        ReflectionTestUtils.setField(profile, "workshopName", "새 공방");
        assertThat(target.sourceChanged(job)).isTrue();
        ReflectionTestUtils.setField(profile, "workshopName", "놋 공방");
        assertThat(target.sourceChanged(job)).as("restored value").isFalse();
    }

    @Test void otherPurposesAndDamagedSnapshotsAreRejected() {
        AiJob choice = AiJob.accept(AiJobPurpose.BRAND_LAYER, null, "generation-jobs-key-0002", "c".repeat(64), "{}", 1,
                "v", AiJob.MOCK_PROVIDER, "m", T0);
        AiJob damaged = job(snapshotNow().replace("\"inputHash\":\"", "\"inputHash\":\"0"));
        for (AiJob job : List.of(choice, damaged)) {
            assertThatIllegalStateException().isThrownBy(() -> target.apply(job, draft(), T0));
            assertThatIllegalStateException().isThrownBy(() -> target.resultOf(job));
            assertThatIllegalStateException().isThrownBy(() -> target.sourceChanged(job));
            assertThatIllegalStateException().isThrownBy(() -> target.execute(job));
        }
        String foreign = snapshotNow().replace("\"contentDocumentId\":\"20\"", "\"contentDocumentId\":\"21\"");
        ContentDocument other = ContentDocument.forProductDescription(work, product, T0);
        ReflectionTestUtils.setField(other, "contentDocumentId", 21L);
        ReflectionTestUtils.setField(other, "workProject", instance(WorkProject.class));
        when(documents.findProductDescriptionById(1L, 21L)).thenReturn(Optional.of(other));
        assertThatIllegalStateException().isThrownBy(() -> target.sourceChanged(job(foreign)))
                .withMessageContaining("is not the target");
        assertThat(saved).isEmpty();
    }

    // ---- whole runs through the real AiJobExecution ----------------------------------------------------------

    @Test void runStoresTheDraftAndSucceeds() {
        generator.behaviour = inputs -> new GeneratedProductDescription(MockProductDescriptionGenerator.compose(inputs).title(),
                MockProductDescriptionGenerator.compose(inputs).body(), new AiJobUsage(10L, 20L));
        AiJob job = stored(snapshotNow());
        assertThat(execution().run(JOB)).isTrue();
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.SUCCEEDED);
        assertThat(job.getInputTokens()).isEqualTo(10L);
        assertThat(job.getOutputTokens()).isEqualTo(20L);
        assertThat(saved).hasSize(1);
        assertThat(document.getCurrentRevisionId()).isEqualTo(200L);
    }

    @Test void cancellationBeforeOrDuringExecutionStoresNothing() {
        AiJob pending = stored(snapshotNow());
        pending.requestCancellation(T0);
        assertThat(execution().run(JOB)).isFalse();
        assertThat(generator.calls).as("no provider call for a PENDING cancellation").isZero();

        AiJob running = stored(snapshotNow());
        generator.behaviour = inputs -> {
            running.requestCancellation(T0);   // D-AI-02 while RUNNING; the call still completes
            return MockProductDescriptionGenerator.compose(inputs);
        };
        execution().run(JOB);
        assertThat(running.getStatus()).isEqualTo(AiJobStatus.CANCELLED);
        assertThat(running.getErrorCode()).isNull();
        assertThat(generator.calls).isOne();
        assertThat(saved).isEmpty();
        verify(documents, never()).findProductDescriptionByIdForUpdate(any(), any());
        assertThat(document.getCurrentRevisionId()).isEqualTo(100L);
    }

    @Test void providerAndOutputFailuresStoreNothing() {
        AiJob timeout = stored(snapshotNow());
        generator.behaviour = inputs -> { throw new AiJobFailure(AiJobErrorCode.PROVIDER_TIMEOUT, "응답이 늦어요."); };
        execution().run(JOB);
        assertThat(timeout.getErrorCode()).isEqualTo(AiJobErrorCode.PROVIDER_TIMEOUT);

        AiJob invalid = stored(snapshotNow());
        generator.behaviour = inputs -> new GeneratedProductDescription("유기 그릇", "특허 받은 그릇입니다.", AiJobUsage.NONE);
        execution().run(JOB);
        assertThat(invalid.getStatus()).isEqualTo(AiJobStatus.FAILED);
        assertThat(invalid.getErrorCode()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        assertThat(invalid.getErrorMessage()).doesNotContain("특허 받은");

        AiJob empty = stored(snapshotNow());
        generator.behaviour = inputs -> new GeneratedProductDescription("  ", "본문", AiJobUsage.NONE);
        execution().run(JOB);
        assertThat(empty.getErrorCode()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);

        assertThat(saved).isEmpty();
        verify(documents, never()).findProductDescriptionByIdForUpdate(any(), any());
        assertThat(document.getCurrentRevisionId()).isEqualTo(100L);
    }

    @Test void unexpectedErrorsGetAPurposeNeutralMessage() {
        AiJob job = stored(snapshotNow());
        generator.behaviour = inputs -> { throw new IllegalStateException("prompt text and key sk-secret"); };
        execution().run(JOB);
        assertThat(job.getErrorCode()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        assertThat(job.getErrorMessage()).isEqualTo("결과를 만들지 못했어요. 다시 시도해 주세요.")
                .doesNotContain("후보").doesNotContain("secret");
    }

    @Test void saveFailureEndsResultSaveFailed() {
        AiJob job = stored(snapshotNow());
        when(revisions.saveAndFlush(any(ContentRevision.class))).thenThrow(new IllegalStateException("duplicate key SQL"));
        execution().run(JOB);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.FAILED);
        assertThat(job.getErrorCode()).isEqualTo(AiJobErrorCode.RESULT_SAVE_FAILED);
        assertThat(job.getErrorMessage()).doesNotContain("SQL");
    }

    // ---- fixtures -------------------------------------------------------------------------------------------

    private void assertHistoryOnly(AiJob job) {
        Long currentBefore = document.getCurrentRevisionId();
        Long confirmedBefore = document.getConfirmedRevisionId();
        Long versionBefore = document.getVersion();
        AiJobApplyOutcome outcome = target.apply(job, draft(), T0);
        assertThat(outcome.applied()).as("the job still succeeds").isTrue();
        assertThat(saved).hasSize(1);
        assertThat(saved.getFirst().getAiJobId()).isEqualTo(JOB);
        assertThat(document.getCurrentRevisionId()).isEqualTo(currentBefore);
        assertThat(document.getConfirmedRevisionId()).isEqualTo(confirmedBefore);
        assertThat(document.getVersion()).isEqualTo(versionBefore);
        verify(documents, never()).flush();
    }

    private AiJobExecution execution() {
        AiProperties properties = new AiProperties();
        properties.setProvider("mock");
        return new AiJobExecution(jobs, new AiJobTargets(List.of(new OnboardingStub(), target)),
                new TransactionTemplate(mock(PlatformTransactionManager.class)), properties, Clock.fixed(T0, ZoneOffset.UTC),
                openGate());
    }

    /** The executor claim's gate row exists (no RUNNING job is counted by the mock repository). */
    private static CreatorProfileRepository openGate() {
        CreatorProfileRepository gate = mock(CreatorProfileRepository.class);
        when(gate.lockRowById(CreatorProfile.SINGLETON_ID)).thenReturn(Optional.of(CreatorProfile.SINGLETON_ID));
        return gate;
    }

    private AiJob stored(String snapshot) {
        AiJob job = job(snapshot);
        when(jobs.findByIdForUpdate(JOB)).thenReturn(Optional.of(job));
        return job;
    }

    private GeneratedProductDescription draft() {
        return new GeneratedProductDescription("유기 그릇", "놋쇠로 만든 그릇입니다.", AiJobUsage.NONE);
    }

    private String snapshotNow() {
        return ProductDescriptionSnapshot.of(document, reader.read(document)).write();
    }

    private static AiJob job(String snapshot) {
        return job(snapshot, 12L);
    }

    private static AiJob job(String snapshot, long productId) {
        AiJob job = AiJob.accept(AiJobPurpose.PRODUCT_DESCRIPTION, productId, "generation-jobs-key-0001", "c".repeat(64),
                snapshot, 1, MockProductDescriptionGenerator.PROMPT_VERSION, AiJob.MOCK_PROVIDER,
                MockProductDescriptionGenerator.MODEL_NAME, T0);
        ReflectionTestUtils.setField(job, "aiJobId", JOB);
        return job;
    }

    private static ContentRevision revision(ContentRevision revision, long id) {
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        return revision;
    }

    private static <T> T instance(Class<T> type) {
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Stands in for the onboarding candidate target (its class is package-private to onboarding). */
    static final class OnboardingStub implements AiJobTarget<String> {
        @Override public boolean supports(AiJobPurpose purpose) { return purpose.onboardingCandidates(); }
        @Override public String execute(AiJob job) { throw new UnsupportedOperationException(); }
        @Override public AiJobApplyOutcome apply(AiJob job, String result, Instant now) { throw new UnsupportedOperationException(); }
        @Override public void release(AiJob job, Instant now) {}
        @Override public AiJobResultResponse resultOf(AiJob job) { throw new UnsupportedOperationException(); }
        @Override public boolean sourceChanged(AiJob job) { return false; }
    }
}
