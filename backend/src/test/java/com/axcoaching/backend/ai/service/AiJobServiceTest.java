package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** D-AI-01/02 with a mocked repository and the fake target (API 4.3, 6.10). */
class AiJobServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-23T13:00:00Z");

    private AiJobRepository jobs;
    private AiJobExecutionTest.FakeTarget target;
    private AiJobService service;

    @BeforeEach void setUp() {
        jobs = mock(AiJobRepository.class);
        target = new AiJobExecutionTest.FakeTarget();
        service = new AiJobService(jobs, new AiJobTargets(List.of(target)), Clock.fixed(NOW, ZoneOffset.UTC),
                org.mockito.Mockito.mock(org.springframework.transaction.PlatformTransactionManager.class));
    }

    private AiJob stored() {
        AiJob job = AiJob.accept(1L, AiJobPurpose.DESIGN_ITEM, null, "019a52d0-0000-7000-8000-000000000101",
                "a".repeat(64), "{}", 1, "v", "mock", "m", NOW);
        ReflectionTestUtils.setField(job, "aiJobId", 7L);
        ReflectionTestUtils.setField(job, "version", 0L);
        when(jobs.findByProfileAndId(1L, 7L)).thenReturn(Optional.of(job));
        when(jobs.findByProfileAndIdForUpdate(1L, 7L)).thenReturn(Optional.of(job));
        return job;
    }

    private static ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    @Test void knownJobOfAnotherOwnerIsInvisibleAndCannotBeCancelled() {
        AiJob job = stored();
        when(jobs.findByProfileAndId(1L, job.getAiJobId())).thenReturn(Optional.of(job));
        assertThat(service.get(1L, job.getAiJobId()).status()).isEqualTo("PENDING");
        assertThat(apiError(() -> service.get(22L, job.getAiJobId())).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(apiError(() -> service.cancel(22L, job.getAiJobId())).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.PENDING);
        // AUTH-1-2B: 남의 작업 취소는 잠금 조회에 닿지 않는다(소유 확인이 먼저, 잠금 없는 일반 조회).
        org.mockito.Mockito.verify(jobs, org.mockito.Mockito.never()).findByProfileAndIdForUpdate(
                org.mockito.ArgumentMatchers.eq(22L), org.mockito.ArgumentMatchers.anyLong());
    }

    /** AUTH-1-2B: 자기 작업 취소는 소유 확인(일반 조회) 뒤 같은 조건의 잠금 조회로 다시 읽고 바꾼다. */
    @Test void cancellationChecksOwnershipBeforeTheRowLock() {
        AiJob job = stored();
        service.cancel(1L, job.getAiJobId());
        var order = org.mockito.Mockito.inOrder(jobs);
        order.verify(jobs).findByProfileAndId(1L, 7L);
        order.verify(jobs).findByProfileAndIdForUpdate(1L, 7L);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.CANCELLED);
    }

    @Test void unknownJobIs404ForBothApis() {
        when(jobs.findByProfileAndId(1L, 8L)).thenReturn(Optional.empty());
        when(jobs.findByProfileAndIdForUpdate(1L, 8L)).thenReturn(Optional.empty());
        assertThat(apiError(() -> service.get(1L, 8)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(apiError(() -> service.cancel(1L, 8)).code()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test void statusIncludesResultOnlyWhenSucceeded() {
        AiJob job = stored();
        var pending = service.get(1L, 7);
        assertThat(pending.status()).isEqualTo("PENDING");
        assertThat(pending.result()).isNull();
        assertThat(pending.simulated()).isTrue();
        job.start(NOW);
        job.succeed(NOW, null, null);
        var succeeded = service.get(1L, 7);
        assertThat(succeeded.result()).isNotNull();
        assertThat(succeeded.result().type()).isEqualTo("CHOICE_CANDIDATES");
        assertThat(target.calls).as("reads never release").isEmpty();
    }

    @Test void cancellingPendingEndsItAndReleasesAtOnce() {
        AiJob job = stored();
        var response = service.cancel(1L, 7);
        assertThat(response.status()).isEqualTo("CANCELLED");
        assertThat(response.pollAfterMs()).isZero();
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.CANCELLED);
        assertThat(target.calls).containsExactly("release");
        verify(jobs).flush();
    }

    @Test void cancellingRunningRecordsTheRequestAndReleases() {
        AiJob job = stored();
        job.start(NOW);
        var response = service.cancel(1L, 7);
        assertThat(response.status()).as("ends CANCELLED when execution returns").isEqualTo("RUNNING");
        assertThat(response.cancelRequestedAt()).isNotNull();
        assertThat(target.calls).containsExactly("release");
        service.cancel(1L, 7);
        assertThat(target.calls).as("repeat is a no-op").containsExactly("release");
    }

    @Test void cancellingAFinishedJobIsANoOp() {
        AiJob job = stored();
        job.start(NOW);
        job.succeed(NOW, null, null);
        var response = service.cancel(1L, 7);
        assertThat(response.status()).isEqualTo("SUCCEEDED");
        assertThat(response.result()).isNotNull();
        assertThat(target.calls).isEmpty();
        verify(jobs, never()).flush();
    }
}
