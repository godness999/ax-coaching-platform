package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobAcceptance;
import com.axcoaching.backend.coaching.dto.ReviewRequest;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport.LockedTarget;
import java.time.Clock;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** 접수 서비스가 검증·게이트·제공자 계약을 호출하는 순서와 조기 종료를 DB 없이 확인한다. */
class ContentReviewAcceptanceServiceTest {
    /** 유효한 문서 version과 원문 ID다. */
    private static final ReviewRequest REQUEST = new ReviewRequest("7", "43");
    /** 검토 경로의 문서 ID다. */
    private static final long DOCUMENT = 20L;
    /** 사전 조회가 쓰기 트랜잭션에 넘겨주는 작업 ID다. */
    private static final long WORK = 31L;
    /** 재생과 신규 접수에 공통으로 사용하는 유효한 멱등 키다. */
    private static final String KEY = "review-service-key-001";

    private final ProductDescriptionReviewSupport writing = mock(ProductDescriptionReviewSupport.class);
    private final ContentReviewProviders providers = mock(ContentReviewProviders.class);
    private final AiJobAcceptance acceptance = mock(AiJobAcceptance.class);
    private final AiJobRepository jobs = mock(AiJobRepository.class);
    private final LockedTarget locked = mock(LockedTarget.class);
    private final ContentDocument document = mock(ContentDocument.class);
    private final ContentReviewAcceptanceService service =
            new ContentReviewAcceptanceService(writing, acceptance, providers, jobs, Clock.systemUTC());

    /** 사전 조회가 W1 자격을 거절하면 공통 쓰기 트랜잭션을 열지 않는다. */
    @Test void rejectsMissingDocumentBeforeEnteringAcceptance() {
        when(writing.writeTarget(1L, DOCUMENT)).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        assertThatExceptionOfType(ApiException.class).isThrownBy(() -> service.accept(1L, REQUEST.toCommand(DOCUMENT, KEY)))
                .satisfies(error -> assertThat(error.code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
        verifyNoInteractions(acceptance, locked, providers, jobs);
    }

    /** 같은 키가 재생되면 순서대로 잠금·게이트·키만 확인하고 원문과 설정을 조회하지 않는다. */
    @Test void replayEndsBeforeBusinessValidation() {
        prepareTarget();
        var command = REQUEST.toCommand(DOCUMENT, KEY);
        var replay = new AiJobAcceptedResponse("501", "CONTENT_REVIEW", "SUCCEEDED", "/api/ai-jobs/501", 0, true);
        when(acceptance.replay(1L, KEY, command.requestHash())).thenReturn(Optional.of(replay));

        assertThat(service.accept(1L, command)).isSameAs(replay);
        var order = inOrder(writing, acceptance);
        order.verify(writing).writeTarget(1L, DOCUMENT);
        order.verify(acceptance).accept(eq(1L), eq(KEY), eq(command.requestHash()), any());
        order.verify(writing).lockForAcceptance(1L, DOCUMENT, WORK);
        order.verify(acceptance).lockGate();
        order.verify(acceptance).replay(1L, KEY, command.requestHash());
        verifyNoMoreInteractions(writing, acceptance);
        verifyNoInteractions(locked, providers, jobs);
    }

    /** 원문이 소속되지 않으면 stale version과 설정을 확인하기 전에 404로 끝난다. */
    @Test void rejectsForeignRevisionBeforeCheckingDocumentVersion() {
        prepareTarget();
        when(locked.document()).thenReturn(document);
        when(writing.requireRevision(document, 43)).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));

        assertThatExceptionOfType(ApiException.class).isThrownBy(() -> service.accept(1L, REQUEST.toCommand(DOCUMENT, KEY)))
                .satisfies(error -> assertThat(error.code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
        verify(locked, never()).requireVersion(7);
        verifyNoInteractions(document, providers, jobs);
    }

    /** 공통 접수를 대역으로 실행해 콜백의 업무 흐름만 보며 실제 트랜잭션은 격리 MySQL에서 검증한다. */
    private void prepareTarget() {
        var command = REQUEST.toCommand(DOCUMENT, KEY);
        when(writing.writeTarget(1L, DOCUMENT)).thenReturn(WORK);
        when(writing.lockForAcceptance(1L, DOCUMENT, WORK)).thenReturn(locked);
        when(acceptance.accept(eq(1L), eq(KEY), eq(command.requestHash()), any())).thenAnswer(call -> {
            // AUTH-FINAL: accept(profileId, key, hash, attempt)로 프로필 인자가 앞에 붙어 콜백은 네 번째(색인 3) 인자다.
            Supplier<AiJobAcceptedResponse> attempt = call.getArgument(3);
            return attempt.get();
        });
    }
}
