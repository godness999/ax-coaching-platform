package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * W1-3-2 {@code ContentRevision.sourceChanged} with mocked repositories (API B13.6/B13.7): MANUAL_EDIT is null
 * without any read, AI drafts compare their job snapshot's {@code inputHash} with the current inputs, the current
 * inputs are read once per call, and a missing/foreign/damaged job is an error instead of a guessed false.
 */
class ProductDescriptionSourceChangesTest {
    private static final Instant T0 = Instant.parse("2026-11-27T01:00:00Z");

    private final CreatorProfileRepository profiles = mock(CreatorProfileRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final WorkProjectRepository works = mock(WorkProjectRepository.class);
    private final ContentRevisionRepository revisions = mock(ContentRevisionRepository.class);
    private final AiJobRepository jobs = mock(AiJobRepository.class);
    private final ProductDescriptionSourceChanges changes = new ProductDescriptionSourceChanges(
            new ProductDescriptionInputReader(profiles, products, works, revisions), jobs);

    private CreatorProfile profile;
    private Product product;
    private WorkProject work;
    private ContentDocument document;

    @BeforeEach void setUp() {
        profile = instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
        ReflectionTestUtils.setField(profile, "workshopName", "놋 공방");
        ReflectionTestUtils.setField(profile, "version", 2L);
        product = new Product(profile, new Product.Content("유기 그릇", "놋쇠", new BigDecimal("38000"), null, null, null),
                "source-changes-product-01", "a".repeat(64), T0);
        ReflectionTestUtils.setField(product, "productId", 12L);
        ReflectionTestUtils.setField(product, "version", 1L);
        work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "상세페이지",
                "source-changes-work-0001", "b".repeat(64), T0);
        ReflectionTestUtils.setField(work, "workProjectId", 31L);
        ReflectionTestUtils.setField(work, "context", "선물용");
        ReflectionTestUtils.setField(work, "concept", "단정함");
        ReflectionTestUtils.setField(work, "version", 3L);
        document = ContentDocument.forProductDescription(work, product, T0);
        ReflectionTestUtils.setField(document, "contentDocumentId", 20L);
        ReflectionTestUtils.setField(document, "version", 0L);
        when(profiles.findById(1L)).thenReturn(Optional.of(profile));
        when(products.findByProductIdAndCreatorProfile_CreatorProfileId(12L, 1L)).thenReturn(Optional.of(product));
        when(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(31L, 1L)).thenReturn(Optional.of(work));
        when(revisions.findLatestConfirmedResult(1L, ResultSource.BRAND_DOCUMENT)).thenReturn(Optional.empty());
    }

    @Test void manualEditsAreNullWithoutReadingAnything() {
        ContentRevision manual = revision(ContentRevision.manualEdit(document, 1, "제목", "본문", T0), 100L);

        assertThat(changes.of(document, manual)).isNull();
        assertThat(changes.of(document, List.of(manual)).of(manual)).isNull();
        verifyNoInteractions(profiles, products, works, revisions, jobs);
    }

    @Test void aiDraftIsUnchangedUntilAHashedValueChangesAndAgainWhenItIsRestored() {
        String stored = snapshotNow();
        AiJob job = job(70L, stored);
        ContentRevision draft = ai(101L, 1, 70L);
        when(jobs.findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(List.of(job));

        assertThat(changes.of(document, draft)).isFalse();
        ReflectionTestUtils.setField(product, "material", "청동");
        assertThat(changes.of(document, draft)).as("material changed").isTrue();
        ReflectionTestUtils.setField(product, "material", "놋쇠");
        assertThat(changes.of(document, draft)).as("restored").isFalse();
        ReflectionTestUtils.setField(product, "version", 9L);
        ReflectionTestUtils.setField(work, "step", 2);
        assertThat(changes.of(document, draft)).as("versions and step only").isFalse();
        assertThat(job.getInputSnapshot()).as("snapshot untouched").isEqualTo(stored);
    }

    @Test void currentInputsAreReadOnceForManyDraftsAndJobsInOneQuery() {
        String before = snapshotNow();
        ReflectionTestUtils.setField(profile, "workshopName", "새 공방");
        String after = snapshotNow();
        when(jobs.findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(List.of(job(70L, before), job(71L, after)));
        ContentRevision manual = revision(ContentRevision.manualEdit(document, 1, "제목", "본문", T0), 100L);
        ContentRevision old = ai(101L, 2, 70L);
        ContentRevision fresh = ai(102L, 3, 71L);
        clearInvocations(profiles, products, works, revisions, jobs);

        ProductDescriptionSourceChanges.Changes result = changes.of(document, List.of(fresh, old, manual));

        assertThat(result.of(old)).as("taken before the workshop name changed").isTrue();
        assertThat(result.of(fresh)).isFalse();
        assertThat(result.of(manual)).isNull();
        verify(profiles, times(1)).findById(1L);
        verify(products, times(1)).findByProductIdAndCreatorProfile_CreatorProfileId(12L, 1L);
        verify(revisions, times(1)).findLatestConfirmedResult(1L, ResultSource.BRAND_DOCUMENT);
        verify(jobs, times(1)).findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any());
    }

    @Test void newerConfirmedBrandResultChangesOlderDrafts() {
        ContentRevision brandV1 = brand(88L, 1, "브랜드 A");
        when(revisions.findLatestConfirmedResult(1L, ResultSource.BRAND_DOCUMENT)).thenReturn(Optional.of(brandV1));
        AiJob withV1 = job(70L, snapshotNow());
        when(jobs.findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(List.of(withV1));
        ContentRevision draft = ai(101L, 1, 70L);
        assertThat(changes.of(document, draft)).isFalse();

        when(revisions.findLatestConfirmedResult(1L, ResultSource.BRAND_DOCUMENT)).thenReturn(Optional.of(brand(89L, 2, "브랜드 B")));
        assertThat(changes.of(document, draft)).isTrue();
    }

    @Test void missingForeignOrDamagedJobsAreErrorsNotGuessedFalse() {
        ContentRevision draft = ai(101L, 1, 70L);
        when(jobs.findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(List.of());
        assertThatIllegalStateException().as("missing job").isThrownBy(() -> changes.of(document, draft))
                .withMessageContaining("AI job 70");

        AiJob otherPurpose = AiJob.accept(1L, AiJobPurpose.BRAND_LAYER, null, "source-changes-job-0070", "c".repeat(64),
                snapshotNow(), 1, "depth-template-v1", AiJob.MOCK_PROVIDER, "depth-template-v1", T0);
        ReflectionTestUtils.setField(otherPurpose, "aiJobId", 70L);
        when(jobs.findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(List.of(otherPurpose));
        assertThatIllegalStateException().as("other purpose").isThrownBy(() -> changes.of(document, draft));

        when(jobs.findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(List.of(job(70L, "{\"schemaVersion\":2,\"note\":\"작가 원문\"}")));
        assertThatIllegalStateException().as("unsupported schema").isThrownBy(() -> changes.of(document, draft))
                .withMessageNotContaining("작가 원문");

        ReflectionTestUtils.setField(document, "contentDocumentId", 21L);
        String foreign = snapshotNow();
        ReflectionTestUtils.setField(document, "contentDocumentId", 20L);
        when(jobs.findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(List.of(job(70L, foreign)));
        assertThatIllegalStateException().as("targets another document").isThrownBy(() -> changes.of(document, draft))
                .withMessageContaining("another document");
    }

    /**
     * W2-2-1(API B14.9): {@code MANUAL_EDIT}·{@code REVIEW_APPLIED}만 있으면 작업 조회와 현재 입력 해시 계산 없이 null이다.
     * 반영 버전은 자기 생성 작업 스냅샷이 없어 비교할 대상이 없다.
     */
    @Test void reviewAppliedVersionsAreNullWithoutReadingAnything() {
        ContentRevision manual = revision(ContentRevision.manualEdit(document, 1, "제목", "본문", T0), 100L);
        ContentRevision applied = applied(103L, 2);

        assertThat(changes.of(document, applied)).isNull();
        ProductDescriptionSourceChanges.Changes result = changes.of(document, List.of(applied, manual));
        assertThat(result.of(applied)).isNull();
        assertThat(result.of(manual)).isNull();
        verifyNoInteractions(profiles, products, works, revisions, jobs);
    }

    /**
     * W2-2-1: 반영 버전과 AI 초안이 한 목록에 섞여도 작업 조회는 AI 초안의 작업 ID로만 한 번, 현재 입력 읽기도 한 번이다.
     * AI 초안의 스냅샷 해시 비교 결과는 반영 버전이 섞이기 전과 같다.
     */
    @Test void reviewAppliedMixedWithAiDraftsLooksUpOnlyTheDraftJobsOnce() {
        String before = snapshotNow();
        ReflectionTestUtils.setField(product, "material", "청동");
        String after = snapshotNow();
        when(jobs.findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(List.of(job(70L, before), job(71L, after)));
        ContentRevision manual = revision(ContentRevision.manualEdit(document, 1, "제목", "본문", T0), 100L);
        ContentRevision old = ai(101L, 2, 70L);
        ContentRevision appliedToOld = applied(103L, 3);
        ContentRevision fresh = ai(102L, 4, 71L);
        ContentRevision appliedToFresh = applied(104L, 5);
        clearInvocations(profiles, products, works, revisions, jobs);

        ProductDescriptionSourceChanges.Changes result =
                changes.of(document, List.of(appliedToFresh, fresh, appliedToOld, old, manual));

        assertThat(result.of(old)).as("재료가 바뀌기 전 스냅샷").isTrue();
        assertThat(result.of(fresh)).isFalse();
        assertThat(result.of(appliedToOld)).isNull();
        assertThat(result.of(appliedToFresh)).isNull();
        assertThat(result.of(manual)).isNull();
        verify(jobs, times(1)).findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), argThat(ids -> Set.copyOf(ids).equals(Set.of(70L, 71L))));
        verify(profiles, times(1)).findById(1L);
        verify(products, times(1)).findByProductIdAndCreatorProfile_CreatorProfileId(12L, 1L);
        verify(revisions, times(1)).findLatestConfirmedResult(1L, ResultSource.BRAND_DOCUMENT);
    }

    /**
     * W2-2-1: 상품 소개글이 아닌 {@code COMPOSED}는 반영 버전 허용 뒤에도 오류다. AI 초안과 함께 평가해도 같고, 반영 버전에 잘못
     * 저장된 작업 ID는 작업 조회를 일으키지 않는다(그 불일치는 응답 변환이 거절한다).
     */
    @Test void composedStaysAnErrorAndAStrayJobOnAReviewAppliedVersionIsNotLookedUp() {
        ContentRevision composed = revision(ContentRevision.manualEdit(document, 1, "제목", "본문", T0), 100L);
        ReflectionTestUtils.setField(composed, "sourceType", RevisionSourceType.COMPOSED);
        assertThatIllegalStateException().as("without AI drafts").isThrownBy(() -> changes.of(document, composed))
                .withMessageContaining("COMPOSED");

        // 스냅샷은 mock 저장소를 읽으므로 when(...) 안에서 만들지 않고 먼저 만든다.
        AiJob current = job(70L, snapshotNow());
        when(jobs.findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.eq(1L), any())).thenReturn(List.of(current));
        ProductDescriptionSourceChanges.Changes withAi = changes.of(document, List.of(ai(101L, 2, 70L), composed));
        assertThatIllegalStateException().as("with AI drafts").isThrownBy(() -> withAi.of(composed))
                .withMessageContaining("COMPOSED");

        ContentRevision stray = applied(103L, 3);
        ReflectionTestUtils.setField(stray, "aiJobId", 99L);
        clearInvocations(jobs);
        assertThat(changes.of(document, stray)).isNull();
        verify(jobs, never()).findAllByProfileAndAiJobIdIn(org.mockito.ArgumentMatchers.anyLong(), any());
    }

    @Test void versionsOfAnotherDocumentAreRejected() {
        ContentDocument other = ContentDocument.forProductDescription(work, product, T0);
        ReflectionTestUtils.setField(other, "contentDocumentId", 22L);
        ContentRevision foreign = revision(ContentRevision.manualEdit(other, 1, "제목", "본문", T0), 300L);
        assertThatIllegalArgumentException().isThrownBy(() -> changes.of(document, foreign));
    }

    @Test void anAiDraftNotPassedToTheCallIsNotAnswered() {
        ContentRevision manual = revision(ContentRevision.manualEdit(document, 1, "제목", "본문", T0), 100L);
        ProductDescriptionSourceChanges.Changes result = changes.of(document, List.of(manual));
        assertThatIllegalStateException().isThrownBy(() -> result.of(ai(101L, 2, 70L)));
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    /** The snapshot JSON a job accepted now would store (inputs read through the real reader). */
    private String snapshotNow() {
        ProductDescriptionInputs inputs = new ProductDescriptionInputReader(profiles, products, works, revisions).read(document);
        return ProductDescriptionSnapshot.of(document, inputs).write();
    }

    private static AiJob job(long id, String snapshot) {
        AiJob job = AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, 12L, "source-changes-job-" + id + "00", "c".repeat(64),
                snapshot, 1, "product-description-template-v1", AiJob.MOCK_PROVIDER, "depth-template-v1", T0);
        ReflectionTestUtils.setField(job, "aiJobId", id);
        return job;
    }

    private ContentRevision ai(long id, int no, long jobId) {
        return revision(ContentRevision.aiGenerated(document, no, "초안", "본문", jobId, T0), id);
    }

    /** W2-2-1: 운영 코드와 같은 {@link ContentRevision#reviewApplied} 팩터리로 만든 반영 버전(작업 ID 없음)이다. */
    private ContentRevision applied(long id, int no) {
        return revision(ContentRevision.reviewApplied(document, no, "반영 제목", "반영 본문", T0), id);
    }

    private ContentRevision brand(long id, int no, String body) {
        ContentDocument result = ContentDocument.forResult(profile, ResultSource.BRAND_DOCUMENT, T0);
        ReflectionTestUtils.setField(result, "contentDocumentId", 5L);
        return revision(ContentRevision.composed(result, no, "브랜드 문서", body, "result-v1", T0), id);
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
}
