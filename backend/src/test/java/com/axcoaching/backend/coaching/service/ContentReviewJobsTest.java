package com.axcoaching.backend.coaching.service;

import static com.axcoaching.backend.coaching.service.ContentReviewOutputFixtures.output;
import static com.axcoaching.backend.coaching.service.ContentReviewOutputFixtures.suggestion;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.coaching.repository.ContentReviewRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

/** 검토 대상의 제공자 선택, 원문 검증, 저장 값 및 결과 링크를 DB 없이 확인한다. */
class ContentReviewJobsTest {
    /** 결과와 제안의 저장 시각을 고정한다. */
    private static final Instant NOW = Instant.parse("2026-12-02T00:00:00Z");
    /** 이모지 뒤의 UTF-16 위치와 제안 순서를 확인하는 원문이다. */
    private static final String BODY = "유기 🥣\n첫  문장.\n둘째  문장.\n셋째  문장.";

    private final ContentReviewProvider baze = mock(ContentReviewProvider.class);
    private final MockContentReviewProvider mockProvider = new MockContentReviewProvider();
    private final ProductDescriptionReviewSupport writing = mock(ProductDescriptionReviewSupport.class);
    private final ContentReviewRepository reviews = mock(ContentReviewRepository.class);
    private final EntityManager em = mock(EntityManager.class);
    private final ContentReviewJobs target = new ContentReviewJobs(
            new ContentReviewProviders(List.of(mockProvider, baze), new AiProperties()), writing, reviews, em);
    private final ContentReviewSnapshot snapshot = ContentReviewOutputFixtures.snapshot(BODY);
    private final ContentDocument document = mock(ContentDocument.class);
    private final ContentRevision source = mock(ContentRevision.class);

    /** 구현한 목적은 CONTENT_REVIEW 한 가지다. */
    @Test void supportsOnlyContentReview() {
        assertThat(AiJobPurpose.values()).filteredOn(target::supports).containsExactly(AiJobPurpose.CONTENT_REVIEW);
    }

    /** 현재 설정 기본값이 mock이어도 기록된 BAZE 제공자·버전·모델과 저장 스냅샷을 사용한다. */
    @Test void usesOnlyRecordedSettingsAndInputs() {
        configureBaze();
        var result = result(1, new AiJobUsage(23L, null));
        when(baze.review(snapshot, "recorded-model")).thenReturn(result);

        assertThat(target.execute(bazeJob("stored-review-v1"))).isSameAs(result);
        assertThat(target.usage(result)).isEqualTo(new AiJobUsage(23L, null));
        verify(baze).review(snapshot, "recorded-model");
        verifyNoInteractions(writing, reviews, em);
    }

    /** 제공자 실패 코드와 예외를 그대로 넘기고 한 번만 실행한다. */
    @Test void providerFailurePropagatesWithoutRetryOrFallback() {
        configureBaze();
        var failure = new AiJobFailure(AiJobErrorCode.PROVIDER_TIMEOUT, "검토 응답이 늦어요.");
        when(baze.review(snapshot, "recorded-model")).thenThrow(failure);
        assertThatThrownBy(() -> target.execute(bazeJob("stored-review-v1"))).isSameAs(failure);
        verify(baze).review(snapshot, "recorded-model");
        verifyNoInteractions(writing, reviews, em);
    }

    /** 실제 선택기가 모르는 프롬프트 버전을 거절한다. */
    @Test void rejectsUnknownPromptVersionBeforeReview() {
        configureBaze();
        assertThatThrownBy(() -> target.execute(bazeJob("old-review-v1"))).isInstanceOfSatisfying(AiJobFailure.class,
                failure -> assertThat(failure.code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE));
        verify(baze).provider();
        verify(baze).promptVersion();
        verifyNoMoreInteractions(baze);
        verifyNoInteractions(writing, reviews, em);
    }

    /** 목표·스키마·상품·JSON·해시가 손상되면 제공자 호출 전에 내부 오류로 거절한다. */
    @Test void rejectsCorruptedJobBeforeSelectingProvider() {
        String json = snapshot.canonicalJson();
        List<AiJob> corrupted = List.of(
                job(AiJobPurpose.PRODUCT_DESCRIPTION, 12L, 1, json),
                job(AiJobPurpose.CONTENT_REVIEW, 12L, 2, json),
                job(AiJobPurpose.CONTENT_REVIEW, 12L, 1, json.replace("\"schemaVersion\":1", "\"schemaVersion\":2")),
                job(AiJobPurpose.CONTENT_REVIEW, 13L, 1, json),
                job(AiJobPurpose.CONTENT_REVIEW, 12L, 1, "{"),
                job(AiJobPurpose.CONTENT_REVIEW, 12L, 1, json.replace(snapshot.inputHash(), "a".repeat(64))));
        for (AiJob job : corrupted) {
            assertThatIllegalStateException().isThrownBy(() -> target.execute(job)).withMessageNotContaining(BODY);
        }
        verifyNoInteractions(baze, writing, reviews, em);
    }

    /** Mock은 저장된 원문을 검토하며 사용량은 미보고다. */
    @Test void runsMockWithoutReadingDatabase() {
        var result = target.execute(mockJob());
        assertThat(result.review().suggestions()).hasSize(3);
        assertThat(target.usage(result)).isEqualTo(AiJobUsage.NONE);
        verifyNoInteractions(writing, reviews, em);
    }

    /** 이전 문서 version으로 검토해도 검증된 제안 순번·위치와 최초 결정 상태를 유지해 저장한다. */
    @ParameterizedTest @ValueSource(ints = {0, 1, 3})
    void storesValidatedReviewWithItsOrderedSuggestions(int count) {
        storedSource();
        List<ContentReviewSuggestion> inserted = new ArrayList<>();
        doAnswer(invocation -> {
            Object row = invocation.getArgument(0);
            if (row instanceof ContentReview review) {
                assertThat(review.getAiJobId()).isEqualTo(75L);
                assertThat(review.getContentRevisionId()).isEqualTo(104L);
                assertThat(review.getSummary()).isEqualTo("요약입니다.");
                assertThat(review.getCreatedAt()).isEqualTo(NOW);
                ReflectionTestUtils.setField(review, "contentReviewId", 21L);
            } else {
                inserted.add((ContentReviewSuggestion) row);
            }
            return null;
        }).when(em).persist(any());
        var result = result(count, AiJobUsage.NONE);

        AiJob job = mockJob();
        job.start(NOW);
        assertThat(target.apply(job, result, NOW).result()).isEqualTo(AiJobResultResponse.contentReview(21, 20, 104));
        assertThat(inserted).hasSize(count);
        for (int i = 0; i < count; i++) {
            var expected = result.review().suggestions().get(i);
            var actual = inserted.get(i);
            assertThat(actual.getSequenceNo()).isEqualTo(expected.sequenceNo());
            assertThat(actual.getStartOffset()).isEqualTo(expected.startOffset());
            assertThat(actual.getEndOffset()).isEqualTo(expected.endOffset());
            assertThat(actual.getOriginalText()).isEqualTo(expected.originalText());
            assertThat(actual.getReplacementText()).isEqualTo(expected.replacementText());
            assertThat(actual.getReason()).isEqualTo(expected.reason());
            assertThat(actual.getDecision()).isEqualTo(SuggestionDecision.PENDING);
            assertThat(actual.getAppliedRevisionId()).isNull();
            assertThat(actual.getDecidedAt()).isNull();
            assertThat(actual.getCreatedAt()).isEqualTo(NOW);
            assertThat(actual.getUpdatedAt()).isEqualTo(NOW);
        }
        verify(writing).findDocument(1L, 20L);
        verify(writing).revisionsOf(document, List.of(104L));
        verifyNoMoreInteractions(writing);
        verifyNoInteractions(reviews);
    }

    /** 원문이 다른 문서에 있거나 저장된 원문 사본 또는 문서의 고정 참조가 다르면 INSERT 전에 멈춘다. */
    @Test void rejectsSourceAndFixedDocumentMismatches() {
        storedSource();
        var result = result(0, AiJobUsage.NONE);
        when(writing.revisionsOf(document, List.of(104L))).thenReturn(Map.of());
        assertThatIllegalStateException().isThrownBy(() -> target.apply(mockJob(), result, NOW));
        when(writing.revisionsOf(document, List.of(104L))).thenReturn(Map.of(104L, source));
        when(source.hasBody(BODY)).thenReturn(false);
        assertThatIllegalStateException().isThrownBy(() -> target.apply(mockJob(), result, NOW));
        when(document.getProductId()).thenReturn(13L);
        assertThatIllegalStateException().isThrownBy(() -> target.apply(mockJob(), result, NOW));
        verifyNoInteractions(em);
    }

    /** 영속화 예외를 실행기에 전달하며 포인터 정리는 아무 쓰기도 하지 않는다. */
    @Test void saveFailurePropagatesAndReleaseDoesNotTouchBusinessRows() {
        storedSource();
        var failure = new IllegalStateException("test insert failure");
        doThrow(failure).when(em).persist(any(ContentReview.class));
        var result = result(0, AiJobUsage.NONE);
        var job = mockJob();
        assertThatThrownBy(() -> target.apply(job, result, NOW)).isSameAs(failure);
        target.release(job, NOW);
        verify(em).persist(any(ContentReview.class));
        verifyNoMoreInteractions(em);
        verifyNoInteractions(reviews, baze);
    }

    /** 성공 링크는 유일한 검토 행이 있어야 하며 다른 원문을 가리키면 실패한다. */
    @Test void succeededResultRequiresMatchingReview() {
        storedSource();
        var job = mockJob();
        job.start(NOW);
        job.succeed(NOW, null, null);
        assertThatIllegalStateException().isThrownBy(() -> target.resultOf(job)).withMessageContaining("has no review");
        var review = ContentReview.create(104L, 75L, "요약", null, null, NOW);
        ReflectionTestUtils.setField(review, "contentReviewId", 21L);
        when(reviews.findByAiJobId(75L)).thenReturn(Optional.of(review));
        assertThat(target.resultOf(job)).isEqualTo(new AiJobResultResponse("CONTENT_REVIEW",
                new AiJobResultResponse.ContentReviewIds("21", "20", "104"), "/api/reviews/21"));
        ReflectionTestUtils.setField(review, "contentRevisionId", 105L);
        assertThatIllegalStateException().isThrownBy(() -> target.resultOf(job));
    }

    /** 현재 글 포인터와 관계없이 현재 출처 해시만 다르면 sourceChanged가 켜진다. */
    @Test void comparesOnlySourceHashes() {
        storedSource();
        when(document.getCurrentRevisionId()).thenReturn(105L);
        when(writing.currentInputHash(document)).thenReturn(snapshot.inputHash(), "a".repeat(64));
        assertThat(target.sourceChanged(mockJob())).isFalse();
        assertThat(target.sourceChanged(mockJob())).isTrue();
        verifyNoInteractions(reviews, em, baze);
    }

    /** 현재 설정과 별도로 BAZE 작업 행에 저장되는 메타데이터를 준비한다. */
    private void configureBaze() {
        when(baze.provider()).thenReturn(AiJob.BAZE_PROVIDER);
        when(baze.promptVersion()).thenReturn("stored-review-v1");
    }

    /** 검토 대상 경계가 받는 BAZE 작업이다. */
    private AiJob bazeJob(String promptVersion) {
        return AiJob.accept(1L, AiJobPurpose.CONTENT_REVIEW, 12L, "baze-review-test-job", "a".repeat(64),
                snapshot.canonicalJson(), 1, promptVersion, AiJob.BAZE_PROVIDER, "recorded-model", NOW);
    }

    /** 저장된 스냅샷을 포함한 모의 검토 작업이다. */
    private AiJob mockJob() {
        return job(AiJobPurpose.CONTENT_REVIEW, 12L, 1, snapshot.canonicalJson());
    }

    /** 입력 데이터 불일치를 만드는 데도 쓰는 작업 팩터리다. */
    private AiJob job(AiJobPurpose purpose, long product, int schema, String json) {
        var job = AiJob.accept(1L, purpose, product, "mock-review-test-job", "a".repeat(64), json, schema,
                mockProvider.promptVersion(), mockProvider.provider(), mockProvider.currentModelName(), NOW);
        ReflectionTestUtils.setField(job, "aiJobId", 75L);
        return job;
    }

    /** 문서의 고정 참조와 검토한 버전이 일치하는 읽기 결과를 준비한다. */
    private void storedSource() {
        when(writing.findDocument(1L, 20L)).thenReturn(Optional.of(document));
        when(document.getContentDocumentId()).thenReturn(20L);
        when(document.getWorkProjectId()).thenReturn(31L);
        when(document.getProductId()).thenReturn(12L);
        when(document.getVersion()).thenReturn(9L);
        when(writing.revisionsOf(document, List.of(104L))).thenReturn(Map.of(104L, source));
        when(source.getContentRevisionId()).thenReturn(104L);
        when(source.getRevisionNo()).thenReturn(snapshot.text().revisionNo());
        when(source.getSourceType()).thenReturn(snapshot.text().sourceType());
        when(source.getTitle()).thenReturn(snapshot.text().title());
        when(source.hasBody(BODY)).thenReturn(true);
    }

    /** 역순 제안을 검증해 정렬은 결과 검증 단계에서 한 번만 이루어지도록 한다. */
    private ContentReviewProvider.Result result(int count, AiJobUsage usage) {
        var proposals = List.of(suggestion("셋째  문장.", "셋째 문장."), suggestion("둘째  문장.", "둘째 문장."),
                suggestion("첫  문장.", "첫 문장."));
        return new ContentReviewProvider.Result(ValidatedContentReview.validate(snapshot,
                output(proposals.subList(0, count).toArray(ContentReviewOutput.Suggestion[]::new))), usage);
    }
}
