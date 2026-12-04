package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.dto.ContentReviewResponse;
import com.axcoaching.backend.coaching.dto.ReviewDetailResponse;
import com.axcoaching.backend.coaching.dto.ReviewListQuery;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.repository.ContentReviewRepository;
import com.axcoaching.backend.coaching.repository.ContentReviewSuggestionCount;
import com.axcoaching.backend.coaching.repository.ContentReviewSuggestionRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.Source;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * W2-2-3: {@link ContentReviewQueryService}의 판정 순서·일괄 조회·파생값·데이터 불일치 처리를 저장소 mock으로 검증한다(DB 없음).
 * 실제 JPA 조회·SQL 수·트랜잭션 스냅샷은 {@code ContentReviewQueryServiceMysqlTest}가 격리 MySQL로 확인한다.
 *
 * <p>엔티티는 운영 팩터리({@code ContentDocument.forProductDescription}, {@code ContentRevision.*}, {@code ContentReview.create},
 * {@code ContentReviewSuggestion.create}, {@code AiJob.accept}·{@code start}·{@code succeed})로 만들고 DB가 정하는 ID만 반사로
 * 채운다. 검토 스냅샷은 {@link ContentReviewSnapshot#canonicalJson()}으로 만든다.
 */
class ContentReviewQueryServiceTest {
    private static final Instant T0 = Instant.parse("2026-12-01T01:00:00.123456Z");
    private static final long DOCUMENT = 20L;
    private static final String CURRENT_HASH = "c".repeat(64);

    private final ContentReviewRepository reviews = mock(ContentReviewRepository.class);
    private final ContentReviewSuggestionRepository suggestions = mock(ContentReviewSuggestionRepository.class);
    private final AiJobRepository jobs = mock(AiJobRepository.class);
    private final ProductDescriptionReviewSupport writing = mock(ProductDescriptionReviewSupport.class);
    private final ContentReviewQueryService service = new ContentReviewQueryService(reviews, suggestions, jobs, writing,
            mock(PlatformTransactionManager.class));

    private ContentDocument document;
    private ContentRevision v1;
    private ContentRevision v2;

    /** 문서 20(작업 31·상품 12)에 원문 두 버전을 두고 v2를 현재 글로 한다. 현재 입력 해시는 고정 값이다. */
    @BeforeEach void setUp() {
        document = document(DOCUMENT);
        v1 = revision(ContentRevision.manualEdit(document, 1, "제목", "첫 본문", T0), 101L);
        v2 = revision(ContentRevision.reviewApplied(document, 2, "제목", "고친 본문", T0), 102L);
        ReflectionTestUtils.setField(document, "currentRevisionId", 102L);
        when(writing.requireDocument(1L, DOCUMENT)).thenReturn(document);
        when(writing.findDocument(1L, DOCUMENT)).thenReturn(Optional.of(document));
        when(writing.currentInputHash(document)).thenReturn(CURRENT_HASH);
    }

    // ---- EP-RV-02 --------------------------------------------------------------------------------------

    /** 빈 페이지는 합계만 그대로 돌려주고 원문·작업·제안 수·현재 입력을 읽지 않는다. */
    @Test void anEmptyPageReadsNothingElse() {
        when(reviews.findPageByDocumentId(eq(DOCUMENT), eq(null), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(3, 20), 41));

        PageResponse<ContentReviewResponse> page = service.reviewPage(1L, DOCUMENT, new ReviewListQuery(3, 20, null));

        assertThat(page.items()).isEmpty();
        assertThat(page.totalElements()).as("범위 밖 빈 페이지도 실제 합계").isEqualTo("41");
        assertThat(page.page()).isEqualTo(3);
        verifyNoInteractions(jobs, suggestions);
        verify(writing, never()).revisionsOf(any(), any());
        verify(writing, never()).currentInputHash(any());
    }

    /** 검토 여러 건도 원문·작업·제안 수를 한 번씩만 읽고 현재 입력 해시도 한 번만 계산한다. 결과에 없는 제안 수는 0이다. */
    @Test void aPageBatchesEveryLookupAndComputesTheCurrentHashOnce() {
        AiJob mock70 = reviewJob(70L, v1, AiJob.MOCK_PROVIDER, currentInputs());
        AiJob baze71 = reviewJob(71L, v2, "baze", inputsWith("청동"));
        AiJob mock72 = reviewJob(72L, v2, AiJob.MOCK_PROVIDER, currentInputs());
        ContentReview r1 = review(1L, v1, 70L);
        ContentReview r2 = review(2L, v2, 71L);
        ContentReview r3 = review(3L, v2, 72L);
        Pageable pageable = PageRequest.of(0, 20);
        when(reviews.findPageByDocumentId(DOCUMENT, null, pageable)).thenReturn(new PageImpl<>(List.of(r3, r2, r1), pageable, 3));
        when(writing.revisionsOf(eq(document), any())).thenReturn(Map.of(101L, v1, 102L, v2));
        when(jobs.findAllByProfileAndAiJobIdIn(eq(1L), any())).thenReturn(List.of(mock70, baze71, mock72));
        when(suggestions.countByReviewIds(any())).thenReturn(List.of(new ContentReviewSuggestionCount(3L, 3),
                new ContentReviewSuggestionCount(1L, 1)));
        when(writing.currentInputHash(document)).thenReturn(currentInputs().inputHash());

        List<ContentReviewResponse> items = service.reviewPage(1L, DOCUMENT, new ReviewListQuery(0, 20, null)).items();

        assertThat(items).extracting(ContentReviewResponse::contentReviewId).containsExactly("3", "2", "1");
        assertThat(items).extracting(ContentReviewResponse::suggestionCount).as("집계에 없는 검토 2는 0").containsExactly(3, 0, 1);
        assertThat(items).extracting(ContentReviewResponse::simulated).containsExactly(true, false, true);
        assertThat(items).extracting(ContentReviewResponse::isCurrentRevision).containsExactly(true, true, false);
        assertThat(items).extracting(ContentReviewResponse::sourceChanged).as("검토 71만 다른 소재로 검토").containsExactly(false, true, false);
        assertThat(items).extracting(ContentReviewResponse::sourceRevisionNo).containsExactly(2, 2, 1);
        verify(writing, times(1)).revisionsOf(eq(document), argThat((Collection<Long> ids) -> Set.copyOf(ids).equals(Set.of(101L, 102L))));
        verify(jobs, times(1)).findAllByProfileAndAiJobIdIn(eq(1L), argThat(ids -> Set.copyOf(ids).equals(Set.of(70L, 71L, 72L))));
        verify(suggestions, times(1)).countByReviewIds(argThat(ids -> Set.copyOf(ids).equals(Set.of(1L, 2L, 3L))));
        verify(writing, times(1)).currentInputHash(document);
        verify(suggestions, never()).countByReviewId(anyLong());
    }

    /** 문서 확인 → 필터 소속 확인 순서이며, 앞에서 404면 저장소 목록을 읽지 않는다. */
    @Test void documentAndFilterAreCheckedBeforeTheList() {
        when(writing.requireDocument(1L, 99L)).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        assertThat(code(() -> service.reviewPage(1L, 99L, new ReviewListQuery(0, 20, 101L)))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(writing, never()).requireRevision(any(), anyLong());

        when(writing.requireRevision(document, 555L)).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        assertThat(code(() -> service.reviewPage(1L, DOCUMENT, new ReviewListQuery(0, 20, 555L)))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verifyNoInteractions(reviews, jobs, suggestions);

        when(writing.requireRevision(document, 101L)).thenReturn(v1);
        when(reviews.findPageByDocumentId(eq(DOCUMENT), eq(101L), any())).thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));
        assertThat(service.reviewPage(1L, DOCUMENT, new ReviewListQuery(0, 20, 101L)).totalElements()).isEqualTo("0");
        verify(reviews).findPageByDocumentId(DOCUMENT, 101L, PageRequest.of(0, 20));
    }

    /** 원문·작업이 없거나 작업·스냅샷이 이 검토와 맞지 않으면 500이며, 그때는 현재 입력을 읽지 않는다. */
    @Test void inconsistentReviewDataIsAnErrorNotAHiddenItem() {
        assertPageFails("작업 없음", job -> {}, List.of(), Map.of(101L, v1));
        assertPageFails("원문 없음", job -> {}, null, Map.of());
        assertPageFails("다른 목적", job -> ReflectionTestUtils.setField(job, "purpose", AiJobPurpose.PRODUCT_DESCRIPTION), null, null);
        assertPageFails("성공 아님", job -> ReflectionTestUtils.setField(job, "status",
                AiJobStatus.RUNNING), null, null);
        assertPageFails("스키마 기록 2", job -> ReflectionTestUtils.setField(job, "snapshotSchemaVersion", 2), null, null);
        assertPageFails("작업 상품 다름", job -> ReflectionTestUtils.setField(job, "productId", 13L), null, null);
        assertPageFails("스냅샷 손상", job -> ReflectionTestUtils.setField(job, "inputSnapshot", "{}"), null, null);
        assertPageFails("다른 문서 대상", job -> ReflectionTestUtils.setField(job, "inputSnapshot",
                snapshot(21L, v1, currentInputs(), v1.getBody()).canonicalJson()), null, null);
        assertPageFails("다른 원문 본문", job -> ReflectionTestUtils.setField(job, "inputSnapshot",
                snapshot(DOCUMENT, v1, currentInputs(), "다른 본문").canonicalJson()), null, null);
    }

    // ---- EP-RV-03 --------------------------------------------------------------------------------------

    /** 상세는 제안 목록 크기를 제안 수로 쓰고(count 쿼리 없음) 현재 입력 해시 하나를 검토와 원문 응답에 함께 쓴다. */
    @Test void detailUsesTheListSizeAndOneCurrentHash() {
        ContentReview r1 = review(1L, v1, 70L);
        AiJob job = reviewJob(70L, v1, AiJob.MOCK_PROVIDER, inputsWith("청동"));
        when(reviews.findById(1L)).thenReturn(Optional.of(r1));
        when(writing.documentIdOfRevision(101L)).thenReturn(Optional.of(DOCUMENT));
        when(writing.revisionsOf(eq(document), any())).thenReturn(Map.of(101L, v1));
        when(jobs.findById(70L)).thenReturn(Optional.of(job));
        List<ContentReviewSuggestion> list = List.of(suggestion(r1, 1, 11L), suggestion(r1, 2, 12L));
        when(suggestions.findAllByReviewIdInSequenceOrder(1L)).thenReturn(list);
        when(writing.revisionResponse(document, v1, CURRENT_HASH)).thenReturn(ContentRevisionResponse.from(v1, document, null));

        ReviewDetailResponse detail = service.reviewDetail(1L, 1L);

        assertThat(detail.review().suggestionCount()).isEqualTo(2);
        assertThat(detail.review().isCurrentRevision()).as("과거 원문").isFalse();
        assertThat(detail.review().sourceChanged()).isTrue();
        assertThat(detail.sourceRevision().contentRevisionId()).isEqualTo("101");
        assertThat(detail.suggestions()).extracting(s -> s.sequenceNo()).containsExactly(1, 2);
        verify(writing, times(1)).currentInputHash(document);
        verify(writing, times(1)).revisionResponse(document, v1, CURRENT_HASH);
        verify(suggestions, never()).countByReviewId(anyLong());
        verify(suggestions, never()).countByReviewIds(any());
    }

    /** 없는 검토·W1이 아닌 문서의 검토는 404, 원문 버전 자체가 없으면(FK 위반) 500이다. */
    @Test void detailNotFoundAndMissingSource() {
        when(reviews.findById(9L)).thenReturn(Optional.empty());
        assertThat(code(() -> service.reviewDetail(1L, 9L))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        ContentReview onResult = review(2L, v1, 70L);
        ReflectionTestUtils.setField(onResult, "contentRevisionId", 500L);
        when(reviews.findById(2L)).thenReturn(Optional.of(onResult));
        when(writing.documentIdOfRevision(500L)).thenReturn(Optional.of(77L));
        when(writing.findDocument(1L, 77L)).thenReturn(Optional.empty());
        assertThat(code(() -> service.reviewDetail(1L, 2L))).as("문답 결과 문서 등").isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        ContentReview orphan = review(3L, v1, 70L);
        ReflectionTestUtils.setField(orphan, "contentRevisionId", 600L);
        when(reviews.findById(3L)).thenReturn(Optional.of(orphan));
        when(writing.documentIdOfRevision(600L)).thenReturn(Optional.empty());
        assertThatIllegalStateException().isThrownBy(() -> service.reviewDetail(1L, 3L)).withMessageContaining("missing");
        verifyNoInteractions(jobs, suggestions);
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    /** 기본 작업 하나(70, v1 검토)를 망가뜨린 뒤 이력 조회가 500으로 끝나고 현재 입력을 읽지 않는지 본다. */
    private void assertPageFails(String label, Consumer<AiJob> corrupt, List<AiJob> jobList, Map<Long, ContentRevision> sources) {
        AiJob job = reviewJob(70L, v1, AiJob.MOCK_PROVIDER, currentInputs());
        corrupt.accept(job);
        ContentReview r1 = review(1L, v1, 70L);
        Pageable pageable = PageRequest.of(0, 20);
        when(reviews.findPageByDocumentId(DOCUMENT, null, pageable)).thenReturn(new PageImpl<>(List.of(r1), pageable, 1));
        when(writing.revisionsOf(eq(document), any())).thenReturn(sources == null ? Map.of(101L, v1) : sources);
        when(jobs.findAllByProfileAndAiJobIdIn(eq(1L), any())).thenReturn(jobList == null ? List.of(job) : jobList);
        when(suggestions.countByReviewIds(any())).thenReturn(List.of());
        clearInvocations(writing);
        assertThatIllegalStateException().as(label)
                .isThrownBy(() -> service.reviewPage(1L, DOCUMENT, new ReviewListQuery(0, 20, null)))
                .withMessageNotContaining("첫 본문").withMessageNotContaining("놋쇠");
        verify(writing, never()).currentInputHash(any());
    }

    private static ContentDocument document(long id) {
        CreatorProfile profile = instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
        Product product = instance(Product.class);
        ReflectionTestUtils.setField(product, "productId", 12L);
        ReflectionTestUtils.setField(product, "creatorProfile", profile);
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "유기 그릇 상세페이지",
                "review-query-work-key-1", "a".repeat(64), T0);
        ReflectionTestUtils.setField(work, "workProjectId", 31L);
        ContentDocument document = ContentDocument.forProductDescription(work, product, T0);
        ReflectionTestUtils.setField(document, "contentDocumentId", id);
        ReflectionTestUtils.setField(document, "version", 3L);
        return document;
    }

    private static ContentRevision revision(ContentRevision revision, long id) {
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        return revision;
    }

    private static ContentReview review(long id, ContentRevision source, long jobId) {
        ContentReview review = ContentReview.create(source.getContentRevisionId(), jobId, "요약", null, null, T0);
        ReflectionTestUtils.setField(review, "contentReviewId", id);
        return review;
    }

    private static ContentReviewSuggestion suggestion(ContentReview review, int sequence, long id) {
        ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(review, sequence, "첫", "이유", "다른",
                sequence * 2, sequence * 2 + 1, T0);
        ReflectionTestUtils.setField(suggestion, "contentReviewSuggestionId", id);
        ReflectionTestUtils.setField(suggestion, "version", 0L);
        return suggestion;
    }

    /** 원문 {@code source}를 {@code inputs} 기준으로 검토한 성공 작업. */
    private AiJob reviewJob(long id, ContentRevision source, String provider, ProductDescriptionInputs inputs) {
        AiJob job = AiJob.accept(1L, AiJobPurpose.CONTENT_REVIEW, 12L, "review-query-job-" + id + "0000", "d".repeat(64),
                snapshot(DOCUMENT, source, inputs, source.getBody()).canonicalJson(), 1, "content-review-template-v1",
                provider, "depth-template-v1", T0);
        ReflectionTestUtils.setField(job, "aiJobId", id);
        job.start(T0);
        job.succeed(T0, null, null);
        return job;
    }

    private static ContentReviewSnapshot snapshot(long documentId, ContentRevision source, ProductDescriptionInputs inputs,
                                                  String body) {
        return new ContentReviewSnapshot(new ContentReviewSnapshot.Target(documentId, 31, 12, 3, source.getContentRevisionId()),
                new ContentReviewSnapshot.Text(source.getContentRevisionId(), source.getRevisionNo(), source.getSourceType(),
                        source.getTitle(), body), inputs, inputs.inputHash());
    }

    /** 현재 입력으로 쓰는 출처 값(소재 놋쇠). */
    private static ProductDescriptionInputs currentInputs() {
        return inputsWith("놋쇠");
    }

    private static ProductDescriptionInputs inputsWith(String material) {
        Map<String, Object> product = new LinkedHashMap<>();
        for (String field : ProductDescriptionInputs.PRODUCT_FIELDS) product.put(field, null);
        product.put("name", "유기 그릇");
        product.put("material", material);
        Map<String, Object> profile = new LinkedHashMap<>();
        for (String field : ProductDescriptionInputs.PROFILE_FIELDS) profile.put(field, null);
        Map<String, Object> work = new LinkedHashMap<>();
        for (String field : ProductDescriptionInputs.WORK_FIELDS) work.put(field, null);
        work.put("workType", "DETAIL_PAGE");
        return new ProductDescriptionInputs(new Source(12, 1, product), new Source(1, 1, profile), new Source(31, 1, work), null);
    }

    private static ErrorCode code(Runnable call) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return ((ApiException) thrown).code();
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
