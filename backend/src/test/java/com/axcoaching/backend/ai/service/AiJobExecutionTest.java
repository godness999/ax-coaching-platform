package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Job state machine around a fake target (no DB, no Spring): claim, execute outside a transaction,
 * apply or fail with release, cancellation during execution, save failure, recovery re-checks.
 */
class AiJobExecutionTest {
    private static final Instant NOW = Instant.parse("2026-11-23T12:00:00Z");

    private AiJobRepository jobs;
    private PlatformTransactionManager transactions;
    private FakeTarget target;
    private AiProperties properties;
    private AiJobExecution execution;

    /** Records calls; behaviour of execute/apply is configurable per test. */
    static final class FakeTarget implements AiJobTarget<String> {
        final List<String> calls = new ArrayList<>();
        Consumer<AiJob> onExecute = job -> {};
        RuntimeException executeError;
        AiJobApplyOutcome applyOutcome = AiJobApplyOutcome.applied(AiJobResultResponse.choiceCandidates(12L, 1));
        RuntimeException applyError;

        @Override public boolean supports(AiJobPurpose purpose) { return purpose.onboardingCandidates(); }
        @Override public String execute(AiJob job) {
            calls.add("execute");
            onExecute.accept(job);
            if (executeError != null) throw executeError;
            return "result";
        }
        @Override public AiJobApplyOutcome apply(AiJob job, String result, Instant now) {
            calls.add("apply:" + result);
            if (applyError != null) throw applyError;
            return applyOutcome;
        }
        @Override public void release(AiJob job, Instant now) { calls.add("release"); }
        @Override public AiJobResultResponse resultOf(AiJob job) { return applyOutcome.result(); }
        @Override public boolean sourceChanged(AiJob job) { return false; }
    }

    @BeforeEach void setUp() {
        jobs = mock(AiJobRepository.class);
        when(jobs.lockAcceptanceGate()).thenReturn(Optional.of(1L));
        target = new FakeTarget();
        properties = new AiProperties();
        properties.setProvider("mock");
        properties.setMaxRunning(2);
        transactions = mock(PlatformTransactionManager.class);
        var tx = new TransactionTemplate(transactions);
        execution = new AiJobExecution(jobs, new AiJobTargets(List.of(target)), tx, properties,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private AiJob stored(long id, Instant createdAt) {
        return stored(id, 1L, createdAt);
    }

    /** {@code profileId}: 작업 소유 프로필. 실행 예약의 게이트·한도는 소유 프로필과 무관한 전역 값이다. */
    private AiJob stored(long id, long profileId, Instant createdAt) {
        AiJob job = AiJob.accept(profileId, AiJobPurpose.BRAND_LAYER, null, "019a52d0-0000-7000-8000-00000000010" + id,
                "a".repeat(64), "{}", 1, "v", "mock", "m", createdAt);
        ReflectionTestUtils.setField(job, "aiJobId", id);
        when(jobs.findByIdForUpdate(id)).thenReturn(Optional.of(job));
        return job;
    }

    @Test void successfulRunAppliesAndSucceeds() {
        AiJob job = stored(1, NOW);
        assertThat(execution.run(1)).isTrue();
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.SUCCEEDED);
        assertThat(job.getStartedAt()).isEqualTo(NOW);
        assertThat(target.calls).containsExactly("execute", "apply:result");
    }

    @Test void onlyPendingJobsAreClaimed() {
        AiJob job = stored(1, NOW);
        job.requestCancellation(NOW);
        assertThat(execution.run(1)).isFalse();
        assertThat(target.calls).as("a cancelled job is never executed").isEmpty();
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.empty());
        assertThat(execution.run(9)).isFalse();
    }

    // ---- W2-3-7A-R1-2: global RUNNING limit in the claim (job row → gate → RUNNING count) ----

    private static final List<AiJobStatus> RUNNING_ONLY = List.of(AiJobStatus.RUNNING);

    /** The claim takes the job row, then the gate, then counts RUNNING jobs, and only then starts the job. */
    @Test void claimLocksTheJobThenTheGateThenCountsRunningJobs() {
        AiJob job = stored(1, NOW);
        when(jobs.countByStatusIn(RUNNING_ONLY)).thenReturn(1L);
        assertThat(execution.run(1)).isTrue();
        InOrder order = inOrder(jobs);
        order.verify(jobs).findByIdForUpdate(1L);
        order.verify(jobs).lockAcceptanceGate();   // 접수(AiJobAcceptance.lockGate)와 같은 전용 게이트 행
        order.verify(jobs).countByStatusIn(RUNNING_ONLY);
        order.verify(jobs).flush();
        verify(jobs, never()).countByStatusIn(List.of(AiJobStatus.PENDING, AiJobStatus.RUNNING));
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.SUCCEEDED);
        assertThat(job.getStartedAt()).isEqualTo(NOW);
        assertThat(target.calls).containsExactly("execute", "apply:result");
    }

    /** Below the limit (0 and max-1 RUNNING) the job starts and the provider is called once. */
    @ParameterizedTest @ValueSource(longs = {0, 1})
    void belowTheLimitTheJobStarts(long running) {
        AiJob job = stored(1, NOW);
        when(jobs.countByStatusIn(RUNNING_ONLY)).thenReturn(running);
        assertThat(execution.run(1)).isTrue();
        assertThat(job.getStartedAt()).isEqualTo(NOW);
        assertThat(target.calls).containsExactly("execute", "apply:result");
    }

    /**
     * At or above the limit (a state above it, e.g. from an earlier per-process limit, never lets another job in):
     * nothing is written and the provider is never called; the job stays PENDING for a later dispatch.
     */
    @ParameterizedTest @ValueSource(longs = {2, 3})
    void atOrAboveTheLimitNothingStarts(long running) {
        AiJob job = stored(1, NOW.minusSeconds(5));
        Long version = job.getVersion();
        Instant updatedAt = job.getUpdatedAt();
        when(jobs.countByStatusIn(RUNNING_ONLY)).thenReturn(running);
        assertThat(execution.run(1)).isFalse();
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.PENDING);
        assertThat(job.getVersion()).isEqualTo(version);
        assertThat(job.getUpdatedAt()).isEqualTo(updatedAt);
        assertThat(job.getStartedAt()).isNull();
        assertThat(job.getFinishedAt()).isNull();
        assertThat(job.getErrorCode()).isNull();
        assertThat(job.getInputTokens()).isNull();
        assertThat(target.calls).as("no provider call, no apply, no release").isEmpty();
        verify(jobs, never()).flush();

        when(jobs.countByStatusIn(RUNNING_ONLY)).thenReturn(1L);  // a slot was returned meanwhile
        assertThat(execution.run(1)).as("the next dispatch starts it").isTrue();
        assertThat(target.calls).containsExactly("execute", "apply:result");
    }

    /** A job that is missing, cancelled, already RUNNING or finished is skipped without the gate or the count. */
    @Test void jobsThatAreNotPendingNeverTakeTheGate() {
        AiJob cancelled = stored(1, NOW);
        cancelled.requestCancellation(NOW);
        AiJob running = stored(2, NOW);
        running.start(NOW);
        AiJob finished = stored(3, NOW);
        finished.start(NOW);
        finished.succeed(NOW, null, null);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.empty());
        for (long id : new long[] {1, 2, 3, 9}) assertThat(execution.run(id)).as("job " + id).isFalse();
        verify(jobs, never()).lockAcceptanceGate();
        verify(jobs, never()).countByStatusIn(any());
        assertThat(target.calls).isEmpty();
    }

    /** Duplicate claim of one job (second dispatch or another JVM): the second sees RUNNING and never runs it. */
    @Test void secondClaimOfTheSameJobDoesNothing() {
        AiJob job = stored(1, NOW);
        target.onExecute = running -> assertThat(execution.run(1)).as("claim while it runs").isFalse();
        assertThat(execution.run(1)).isTrue();
        assertThat(execution.run(1)).as("claim after it finished").isFalse();
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.SUCCEEDED);
        assertThat(target.calls).containsExactly("execute", "apply:result");
        verify(jobs, times(1)).lockAcceptanceGate();
    }

    /**
     * AUTH-1-2A: 실행 예약은 작업 소유 프로필과 무관하게 같은 전용 게이트를 잡고 전역 RUNNING 수로만 판정한다.
     * 다른 프로필의 작업이라도 전역 한도에 닿으면 시작하지 않고, 소유 프로필별 잠금이나 계정별 수는 쓰지 않는다.
     */
    @Test void claimUsesTheSharedGateAndTheGlobalCountForEveryProfile() {
        AiJob first = stored(1, 1L, NOW);
        AiJob second = stored(2, 2L, NOW);
        AiJob third = stored(3, 3L, NOW);
        when(jobs.countByStatusIn(RUNNING_ONLY)).thenReturn(0L, 1L, 2L);
        assertThat(execution.run(1)).isTrue();
        assertThat(execution.run(2)).as("다른 프로필도 같은 전역 한도 안에서 시작").isTrue();
        assertThat(execution.run(3)).as("전역 RUNNING 2개면 어느 프로필이든 대기").isFalse();
        assertThat(first.getStatus()).isEqualTo(AiJobStatus.SUCCEEDED);
        assertThat(second.getStatus()).isEqualTo(AiJobStatus.SUCCEEDED);
        assertThat(third.getStatus()).isEqualTo(AiJobStatus.PENDING);
        assertThat(third.getStartedAt()).isNull();
        verify(jobs, times(3)).lockAcceptanceGate();
        verify(jobs, times(3)).countByStatusIn(RUNNING_ONLY);
        verify(jobs, never()).findByProfileAndIdForUpdate(anyLong(), anyLong());
    }

    /** A missing gate row (broken initialization) starts nothing and counts nothing. */
    @Test void missingGateRowStartsNothing() {
        AiJob job = stored(1, NOW);
        when(jobs.lockAcceptanceGate()).thenReturn(Optional.empty());
        assertThat(execution.run(1)).isFalse();
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.PENDING);
        assertThat(job.getStartedAt()).isNull();
        verify(jobs, never()).countByStatusIn(any());
        assertThat(target.calls).isEmpty();
    }

    /** A lock wait timeout on the gate, a failing count or a failing flush propagate before any provider call. */
    @ParameterizedTest @ValueSource(strings = {"gate", "count", "flush"})
    void reservationErrorsNeverReachTheProvider(String failing) {
        AiJob job = stored(1, NOW);
        var error = new PessimisticLockingFailureException("Lock wait timeout exceeded");
        switch (failing) {
            case "gate" -> when(jobs.lockAcceptanceGate()).thenThrow(error);
            case "count" -> when(jobs.countByStatusIn(RUNNING_ONLY)).thenThrow(error);
            default -> doThrow(error).when(jobs).flush();
        }
        assertThatThrownBy(() -> execution.run(1)).isSameAs(error);
        assertThat(target.calls).isEmpty();
        verify(transactions).rollback(any());
        verify(transactions, never()).commit(any());
        if (!failing.equals("flush")) assertThat(job.getStatus()).isEqualTo(AiJobStatus.PENDING);
    }

    /** The provider is called only after the reservation committed: a failing commit stops the run. */
    @Test void failedReservationCommitNeverReachesTheProvider() {
        stored(1, NOW);
        var error = new TransactionSystemException("commit failed");
        doThrow(error).when(transactions).commit(any());
        assertThatThrownBy(() -> execution.run(1)).isSameAs(error);
        assertThat(target.calls).isEmpty();
        verify(transactions, times(1)).commit(any());
    }

    /** The claim never joins a caller's transaction (its read view would be older than the gate). */
    @Test void runRefusesToJoinAnActiveTransaction() {
        stored(1, NOW);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThatThrownBy(() -> execution.run(1)).isInstanceOf(IllegalStateException.class);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        verifyNoInteractions(transactions);
        verify(jobs, never()).findByIdForUpdate(anyLong());
        verify(jobs, never()).lockAcceptanceGate();
        assertThat(target.calls).isEmpty();
    }

    @Test void providerFailureEndsFailedAndReleases() {
        AiJob job = stored(1, NOW);
        target.executeError = new AiJobFailure(AiJobErrorCode.INVALID_AI_OUTPUT, "후보가 3개가 아니에요.");
        execution.run(1);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.FAILED);
        assertThat(job.getErrorCode()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        assertThat(job.getErrorMessage()).isEqualTo("후보가 3개가 아니에요.");
        assertThat(target.calls).containsExactly("execute", "release");
    }

    @Test void unexpectedProviderErrorIsSanitized() {
        AiJob job = stored(1, NOW);
        target.executeError = new IllegalStateException("secret provider detail");
        execution.run(1);
        assertThat(job.getErrorCode()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        assertThat(job.getErrorMessage()).doesNotContain("secret");
        assertThat(job.getErrorMessage()).as("purpose-neutral: shared by candidates and product descriptions")
                .isEqualTo(AiJobExecution.UNEXPECTED_FAILURE_MESSAGE).doesNotContain("후보");
        assertThat(target.calls).containsExactly("execute", "release");
    }

    @Test void cancellationDuringExecutionDiscardsTheResult() {
        AiJob job = stored(1, NOW);
        target.onExecute = running -> running.requestCancellation(NOW);  // D-AI-02 while RUNNING
        execution.run(1);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.CANCELLED);
        assertThat(job.getErrorCode()).isNull();
        assertThat(target.calls).as("never applied").containsExactly("execute", "release");
    }

    @Test void rejectedResultEndsFailedAndReleases() {
        AiJob job = stored(1, NOW);
        target.applyOutcome = AiJobApplyOutcome.rejected(AiJobErrorCode.SOURCE_CHANGED, "그 사이 답변이 바뀌었어요.");
        execution.run(1);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.FAILED);
        assertThat(job.getErrorCode()).isEqualTo(AiJobErrorCode.SOURCE_CHANGED);
        assertThat(target.calls).containsExactly("execute", "apply:result", "release");
    }

    @Test void failingSaveIsClosedAsResultSaveFailed() {
        AiJob job = stored(1, NOW);
        target.applyError = new IllegalStateException("db down");
        execution.run(1);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.FAILED);
        assertThat(job.getErrorCode()).isEqualTo(AiJobErrorCode.RESULT_SAVE_FAILED);
        assertThat(target.calls).containsExactly("execute", "apply:result", "release");
    }

    @Test void jobRecoveredDuringExecutionIsLeftAlone() {
        AiJob job = stored(1, NOW);
        target.onExecute = running -> running.finishWithoutResult(AiJobErrorCode.WORKER_INTERRUPTED, null, NOW);
        execution.run(1);
        assertThat(job.getErrorCode()).isEqualTo(AiJobErrorCode.WORKER_INTERRUPTED);
        assertThat(target.calls).as("no apply after recovery").containsExactly("execute");
    }

    @Test void recoveryClosesOnlyJobsStillOverdueUnderTheLock() {
        properties.setPendingTimeout(java.time.Duration.ofSeconds(300));
        properties.setRunningTimeout(java.time.Duration.ofSeconds(180));
        AiJob oldPending = stored(1, NOW.minusSeconds(301));
        AiJob freshPending = stored(2, NOW.minusSeconds(10));       // listed by a stale query, no longer overdue
        AiJob oldRunning = stored(3, NOW.minusSeconds(400));
        ReflectionTestUtils.setField(oldRunning, "status", AiJobStatus.RUNNING);
        ReflectionTestUtils.setField(oldRunning, "startedAt", NOW.minusSeconds(181));
        AiJob cancelRequested = stored(4, NOW.minusSeconds(400));
        ReflectionTestUtils.setField(cancelRequested, "status", AiJobStatus.RUNNING);
        ReflectionTestUtils.setField(cancelRequested, "startedAt", NOW.minusSeconds(200));
        cancelRequested.requestCancellation(NOW.minusSeconds(190));
        AiJob finished = stored(5, NOW.minusSeconds(400));
        finished.requestCancellation(NOW.minusSeconds(390));
        when(jobs.findIdsByStatusCreatedBefore(AiJobStatus.PENDING, NOW.minusSeconds(300))).thenReturn(List.of(1L, 2L, 5L));
        when(jobs.findIdsByStatusStartedBefore(AiJobStatus.RUNNING, NOW.minusSeconds(180))).thenReturn(List.of(3L, 4L));

        execution.recover();

        assertThat(oldPending.getErrorCode()).isEqualTo(AiJobErrorCode.QUEUE_EXPIRED);
        assertThat(freshPending.getStatus()).isEqualTo(AiJobStatus.PENDING);
        assertThat(oldRunning.getErrorCode()).isEqualTo(AiJobErrorCode.WORKER_INTERRUPTED);
        assertThat(cancelRequested.getStatus()).as("requested cancellation wins").isEqualTo(AiJobStatus.CANCELLED);
        assertThat(finished.getFinishedAt()).isEqualTo(NOW.minusSeconds(390));
        assertThat(target.calls).containsExactly("release", "release", "release");
    }
}
