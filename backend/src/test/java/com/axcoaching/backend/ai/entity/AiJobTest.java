package com.axcoaching.backend.ai.entity;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/**
 * DB-free state machine of ai_job (ERD 4.6, API 4.2/4.3). Persistence, CHECK constraints, JSON storage,
 * locking and the cross-table apply/cancel rules need the isolated MySQL and service tests.
 */
class AiJobTest {
    private static final Instant T0 = Instant.parse("2026-11-23T01:00:00.123456789Z");
    private static final Instant T1 = Instant.parse("2026-11-23T01:00:01Z");
    private static final Instant T2 = Instant.parse("2026-11-23T01:00:02Z");
    private static final String KEY = "019a52d0-0000-7000-8000-000000000101";
    private static final String HASH = "a".repeat(64);

    private static AiJob pending() {
        return AiJob.accept(1L, AiJobPurpose.BRAND_LAYER, null, KEY, HASH, "{\"schemaVersion\":1}", 1,
                "depth-template-v1", "mock", "depth-template-v1", T0);
    }

    @Test void acceptCreatesPendingJobWithMicrosecondTimestamps() {
        AiJob job = pending();
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.PENDING);
        assertThat(job.getCreatedAt()).isEqualTo(Instant.parse("2026-11-23T01:00:00.123456Z"));
        assertThat(job.getUpdatedAt()).isEqualTo(job.getCreatedAt());
        assertThat(job.getFinishedAt()).isNull();
        assertThat(job.getCancelRequestedAt()).isNull();
        assertThat(job.getErrorCode()).isNull();
        assertThat(job.getVersion()).as("Hibernate sets the initial version on persist").isNull();
    }

    @Test void acceptRejectsMalformedRequestFields() {
        assertThatIllegalArgumentException().isThrownBy(() -> AiJob.accept(1L, AiJobPurpose.BRAND_LAYER, 10L, KEY,
                HASH, "{}", 1, "v1", "mock", "m", T0)).as("onboarding purposes have no product");
        assertThatIllegalArgumentException().isThrownBy(() -> AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION,
                null, KEY, HASH, "{}", 1, "v1", "mock", "m", T0)).as("product purposes need a product");
        assertThatIllegalArgumentException().isThrownBy(() -> AiJob.accept(1L, AiJobPurpose.BRAND_LAYER, null,
                "short-key", HASH, "{}", 1, "v1", "mock", "m", T0));
        assertThatIllegalArgumentException().isThrownBy(() -> AiJob.accept(1L, AiJobPurpose.BRAND_LAYER, null,
                KEY + "!", HASH, "{}", 1, "v1", "mock", "m", T0));
        assertThatIllegalArgumentException().isThrownBy(() -> AiJob.accept(1L, AiJobPurpose.BRAND_LAYER, null,
                KEY, "A".repeat(64), "{}", 1, "v1", "mock", "m", T0)).as("lowercase hex only");
        assertThatIllegalArgumentException().isThrownBy(() -> AiJob.accept(1L, AiJobPurpose.BRAND_LAYER, null,
                KEY, HASH, "{}", 0, "v1", "mock", "m", T0));
        assertThatIllegalArgumentException().isThrownBy(() -> AiJob.accept(1L, AiJobPurpose.BRAND_LAYER, null,
                KEY, HASH, " ", 1, "v1", "mock", "m", T0));
        assertThat(AiJob.accept(1L, AiJobPurpose.REACTION_CLASSIFICATION, null, KEY, HASH, "{}", 1, "v1", "mock",
                "m", T0).getProductId()).as("reaction classification may omit the product").isNull();
    }

    @Test void runningJobSucceedsAndRecordsTokens() {
        AiJob job = pending();
        job.start(T1);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.RUNNING);
        assertThat(job.getStartedAt()).isEqualTo(T1);
        job.succeed(T2, 10L, 20L);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.SUCCEEDED);
        assertThat(job.getFinishedAt()).isEqualTo(T2);
        assertThat(job.getInputTokens()).isEqualTo(10L);
        assertThat(job.isTerminal()).isTrue();
        assertThatIllegalStateException().isThrownBy(() -> job.start(T2));
        assertThatIllegalStateException().isThrownBy(() -> job.finishWithoutResult(AiJobErrorCode.SOURCE_CHANGED, null, T2));
    }

    @Test void pendingJobCannotSucceedAndNegativeTokensAreRejected() {
        AiJob job = pending();
        assertThatIllegalStateException().isThrownBy(() -> job.succeed(T1, null, null));
        job.start(T1);
        assertThatIllegalArgumentException().isThrownBy(() -> job.succeed(T2, -1L, null));
    }

    @Test void cancellingPendingJobEndsItImmediately() {
        AiJob job = pending();
        assertThat(job.requestCancellation(T1)).isEqualTo(AiJob.CancelOutcome.CANCELLED);
        assertThat(job.getStatus()).isEqualTo(AiJobStatus.CANCELLED);
        assertThat(job.getCancelRequestedAt()).as("CHECK: CANCELLED requires cancel_requested_at").isEqualTo(T1);
        assertThat(job.getFinishedAt()).isEqualTo(T1);
        assertThat(job.getErrorCode()).as("cancellation is not an error").isNull();
        assertThatIllegalStateException().as("a cancelled job is never executed").isThrownBy(() -> job.start(T2));
        assertThat(job.requestCancellation(T2)).isEqualTo(AiJob.CancelOutcome.ALREADY_FINISHED);
        assertThat(job.getUpdatedAt()).as("repeated cancel is a no-op").isEqualTo(T1);
    }

    @Test void cancellingRunningJobDiscardsTheLateResult() {
        AiJob job = pending();
        job.start(T1);
        assertThat(job.requestCancellation(T1)).isEqualTo(AiJob.CancelOutcome.CANCEL_REQUESTED);
        assertThat(job.getStatus()).as("the in-flight call is not interrupted").isEqualTo(AiJobStatus.RUNNING);
        assertThat(job.getFinishedAt()).isNull();
        assertThat(job.requestCancellation(T2)).isEqualTo(AiJob.CancelOutcome.ALREADY_REQUESTED);
        assertThat(job.getCancelRequestedAt()).isEqualTo(T1);

        assertThatIllegalStateException().as("result must not be applied").isThrownBy(() -> job.succeed(T2, 1L, 1L));
        assertThat(job.finishWithoutResult(AiJobErrorCode.SOURCE_CHANGED, "ignored", T2))
                .isEqualTo(AiJobStatus.CANCELLED);
        assertThat(job.getErrorCode()).isNull();
        assertThat(job.getErrorMessage()).isNull();
        assertThat(job.getFinishedAt()).isEqualTo(T2);
    }

    @Test void failureWithoutCancellationRecordsTheCode() {
        AiJob running = pending();
        running.start(T1);
        assertThat(running.finishWithoutResult(AiJobErrorCode.INVALID_AI_OUTPUT, "후보 수가 맞지 않아요.", T2))
                .isEqualTo(AiJobStatus.FAILED);
        assertThat(running.getErrorCode()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        assertThat(running.getErrorMessage()).isEqualTo("후보 수가 맞지 않아요.");

        AiJob queued = pending();
        assertThat(queued.finishWithoutResult(AiJobErrorCode.QUEUE_EXPIRED, null, T2))
                .as("recovery may fail a job that never started").isEqualTo(AiJobStatus.FAILED);
        assertThat(queued.getStartedAt()).isNull();

        AiJob tooLong = pending();
        assertThatIllegalArgumentException().isThrownBy(() ->
                tooLong.finishWithoutResult(AiJobErrorCode.PROVIDER_UNAVAILABLE, "x".repeat(501), T2));
        assertThat(tooLong.getStatus()).isEqualTo(AiJobStatus.PENDING);
    }
}
