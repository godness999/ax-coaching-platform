package com.axcoaching.backend.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.sql.SQLException;
import java.time.Instant;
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

/**
 * DB-free rules of the shared AI job acceptance ({@link AiJobAcceptance}): the gate must come first and only inside
 * {@code accept}, replay and limits refuse to run without it, the limits and {@code Retry-After} are unchanged, and only
 * MySQL 1062 on {@code uq_ai_job_idempotency_key} is resolved by a re-read in a new transaction. Real locks, snapshots
 * and concurrency are in the isolated MySQL tests.
 */
class AiJobAcceptanceTest {
    private static final String KEY = "019a52d0-0000-7000-8000-000000000201";
    private static final String HASH = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00Z");

    private final AiJobRepository jobs = mock(AiJobRepository.class);
    private final CreatorProfileRepository profiles = mock(CreatorProfileRepository.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);
    private final AiProperties properties = new AiProperties();
    private AiJobAcceptance acceptance;

    @BeforeEach void setUp() {
        when(transactions.getTransaction(any())).thenReturn(transaction);
        when(jobs.lockAcceptanceGate()).thenReturn(Optional.of(1L));
        acceptance = new AiJobAcceptance(jobs, properties, transactions);
    }

    @Test void gateThenReplayThenLimitsInOneTransaction() {
        AiJobAcceptedResponse fresh = new AiJobAcceptedResponse("7", "PRODUCT_DESCRIPTION", "PENDING", "/api/ai-jobs/7", 2000, false);
        AiJobAcceptedResponse result = acceptance.accept(1L, KEY, HASH, () -> {
            acceptance.lockGate();
            assertThat(acceptance.replay(1L, KEY, HASH)).isEmpty();
            acceptance.requireCapacity(NOW);
            return fresh;
        });
        assertThat(result).isSameAs(fresh);
        var order = inOrder(transactions, jobs);
        order.verify(transactions).getTransaction(any());
        order.verify(jobs).lockAcceptanceGate();
        order.verify(jobs).findByProfileAndIdempotencyKey(1L, KEY);
        order.verify(jobs).countByStatusIn(List.of(AiJobStatus.PENDING, AiJobStatus.RUNNING));
        order.verify(jobs).countCreatedSince(NOW.minusSeconds(60));
        order.verify(transactions).commit(transaction);
    }

    @Test void replayAndLimitsRefuseToRunWithoutTheGate() {
        assertThat(catchThrowable(() -> acceptance.lockGate())).as("outside accept").isInstanceOf(IllegalStateException.class);
        assertThat(catchThrowable(() -> acceptance.replay(1L, KEY, HASH))).isInstanceOf(IllegalStateException.class);
        assertThat(catchThrowable(() -> acceptance.requireCapacity(NOW))).isInstanceOf(IllegalStateException.class);
        assertThat(catchThrowable(() -> acceptance.accept(1L, KEY, HASH, () -> {
            acceptance.replay(1L, KEY, HASH);
            return null;
        }))).as("replay before the gate").isInstanceOf(IllegalStateException.class);
        assertThat(catchThrowable(() -> acceptance.accept(1L, KEY, HASH, () -> {
            acceptance.requireCapacity(NOW);
            return null;
        }))).as("limits before the gate").isInstanceOf(IllegalStateException.class);
        assertThat(catchThrowable(() -> acceptance.accept(1L, KEY, HASH, () -> {
            acceptance.lockGate();
            acceptance.lockGate();
            return null;
        }))).as("the gate once").isInstanceOf(IllegalStateException.class);
        assertThat(catchThrowable(() -> acceptance.accept(1L, KEY, HASH, () -> acceptance.accept(1L, KEY, HASH, () -> null))))
                .as("no nested acceptance").isInstanceOf(IllegalStateException.class);
        verify(jobs, never()).findByProfileAndIdempotencyKey(org.mockito.ArgumentMatchers.eq(1L), any());
        verify(jobs, never()).countByStatusIn(any());
        // the thread is clean again after every failure
        acceptance.accept(1L, KEY, HASH, () -> {
            acceptance.lockGate();
            return null;
        });
    }

    @Test void missingProfileRowIs503() {
        when(jobs.lockAcceptanceGate()).thenReturn(Optional.empty());
        Throwable thrown = catchThrowable(() -> acceptance.accept(1L, KEY, HASH, () -> {
            acceptance.lockGate();
            return null;
        }));
        assertThat(((ApiException) thrown).code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        verify(transactions).rollback(transaction);
    }

    @Test void replayReturnsTheStoredJobsCurrentStateOr409() {
        when(jobs.findByProfileAndIdempotencyKey(1L, KEY)).thenReturn(Optional.of(job(HASH, AiJobStatus.FAILED)));
        AiJobAcceptedResponse replay = acceptance.accept(1L, KEY, HASH, () -> {
            acceptance.lockGate();
            return acceptance.replay(1L, KEY, HASH).orElseThrow();
        });
        assertThat(replay).isEqualTo(new AiJobAcceptedResponse("900", "ONBOARDING_DIRECTION", "FAILED", "/api/ai-jobs/900", 0, true));
        Throwable reused = catchThrowable(() -> acceptance.accept(1L, KEY, "b".repeat(64), () -> {
            acceptance.lockGate();
            return acceptance.replay(1L, KEY, "b".repeat(64)).orElseThrow();
        }));
        assertThat(((ApiException) reused).code()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
    }

    @Test void limitsAndRetryAfterAreUnchanged() {
        when(jobs.countByStatusIn(any())).thenReturn(10L);
        assertThat(code(this::limited)).isEqualTo(ErrorCode.AI_QUEUE_FULL);
        verify(jobs, never()).countCreatedSince(any());

        when(jobs.countByStatusIn(any())).thenReturn(9L);
        when(jobs.countCreatedSince(NOW.minusSeconds(60))).thenReturn(5L);
        when(jobs.findEarliestCreatedSince(NOW.minusSeconds(60))).thenReturn(NOW.minusSeconds(60));   // exactly on the boundary
        ApiException boundary = (ApiException) catchThrowable(this::limited);
        assertThat(boundary.code()).isEqualTo(ErrorCode.AI_RATE_LIMITED);
        assertThat(boundary.details()).containsExactly(Map.entry("retryAfterSeconds", "1"));
        when(jobs.findEarliestCreatedSince(NOW.minusSeconds(60))).thenReturn(NOW.minusSeconds(1).minusMillis(1));   // 58.999 s left → 59
        assertThat(((ApiException) catchThrowable(this::limited)).details()).containsEntry("retryAfterSeconds", "59");
        when(jobs.findEarliestCreatedSince(NOW.minusSeconds(60))).thenReturn(null);
        assertThat(((ApiException) catchThrowable(this::limited)).details()).containsEntry("retryAfterSeconds", "1");

        when(jobs.countCreatedSince(NOW.minusSeconds(60))).thenReturn(4L);
        limited();
    }

    @Test void onlyTheKeyDuplicateIsReReadInANewTransaction() {
        when(jobs.findByProfileAndIdempotencyKey(1L, KEY)).thenReturn(Optional.of(job(HASH, AiJobStatus.PENDING)));
        AiJobAcceptedResponse replay = acceptance.accept(1L, KEY, HASH, () -> {
            throw duplicate(1062, "ai_job.uq_ai_job_idempotency_key");
        });
        assertThat(replay.replayed()).isTrue();
        verify(transactions).rollback(transaction);
        verify(transactions, times(2)).getTransaction(any());

        when(jobs.findByProfileAndIdempotencyKey(1L, KEY)).thenReturn(Optional.of(job("c".repeat(64), AiJobStatus.PENDING)));
        Throwable reused = catchThrowable(() -> acceptance.accept(1L, KEY, HASH, () -> {
            throw duplicate(1062, "uq_ai_job_idempotency_key");
        }));
        assertThat(((ApiException) reused).code()).as("another request (e.g. D-CH-02 vs EP-WR-05)")
                .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);

        when(jobs.findByProfileAndIdempotencyKey(1L, KEY)).thenReturn(Optional.empty());
        assertThat(catchThrowable(() -> acceptance.accept(1L, KEY, HASH, () -> {
            throw duplicate(1062, "uq_ai_job_idempotency_key");
        }))).as("never a made-up success").isInstanceOf(IllegalStateException.class);

        for (RuntimeException other : List.of(duplicate(1062, "uq_choice_item_pending_job"), duplicate(1452, "fk_ai_job_product"),
                duplicate(1062, null), new IllegalStateException("x"))) {
            assertThat(catchThrowable(() -> acceptance.accept(1L, KEY, HASH, () -> {
                throw other;
            }))).isSameAs(other);
        }
        assertThat(AiJobAcceptance.isKeyDuplicate(duplicate(1062, "ai_job.uq_ai_job_idempotency_key"))).isTrue();
        assertThat(AiJobAcceptance.isKeyDuplicate(duplicate(1062, "x_uq_ai_job_idempotency_key"))).isFalse();
    }

    private AiJobAcceptedResponse limited() {
        return acceptance.accept(1L, KEY, HASH, () -> {
            acceptance.lockGate();
            acceptance.requireCapacity(NOW);
            return null;
        });
    }

    private static AiJob job(String hash, AiJobStatus status) {
        AiJob job = AiJob.accept(1L, AiJobPurpose.ONBOARDING_DIRECTION, null, KEY, hash, "{}", 1, "v", "mock", "m", NOW);
        ReflectionTestUtils.setField(job, "aiJobId", 900L);
        ReflectionTestUtils.setField(job, "status", status);
        return job;
    }

    private static DataIntegrityViolationException duplicate(int errorCode, String constraint) {
        return new DataIntegrityViolationException("could not execute statement", new ConstraintViolationException(
                "could not execute statement", new SQLException("Duplicate or FK", "23000", errorCode), constraint));
    }

    private static ErrorCode code(Runnable call) {
        return ((ApiException) catchThrowable(call::run)).code();
    }
}
