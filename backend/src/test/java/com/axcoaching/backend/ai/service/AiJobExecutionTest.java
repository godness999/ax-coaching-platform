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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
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
        target = new FakeTarget();
        properties = new AiProperties();
        properties.setProvider("mock");
        var tx = new TransactionTemplate(mock(PlatformTransactionManager.class));
        execution = new AiJobExecution(jobs, new AiJobTargets(List.of(target)), tx, properties,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private AiJob stored(long id, Instant createdAt) {
        AiJob job = AiJob.accept(1L, AiJobPurpose.BRAND_LAYER, null, "019a52d0-0000-7000-8000-00000000010" + id,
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
