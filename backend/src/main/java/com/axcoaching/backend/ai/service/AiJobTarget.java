package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import java.time.Instant;

/**
 * Narrow port between the ai domain (job state, execution, cancellation) and the domain that owns a
 * purpose's input and result rows (onboarding candidates now; B-part purposes later). The ai domain only
 * depends on this interface, so there is no ai → owner dependency (ERD 5: owners depend on ai).
 *
 * <p>Transaction and lock contract (API 8.9 "ai_job → 루트 → choice_item"): {@link #apply} and
 * {@link #release} are called inside the ai transaction after the {@code ai_job} row is locked, and take
 * the owner's locks themselves. {@link #execute} runs outside any transaction.
 *
 * @param <R> the provider result handed from {@link #execute} to {@link #apply}
 */
public interface AiJobTarget<R> {

    boolean supports(AiJobPurpose purpose);

    /**
     * Produces the result from the job's fixed input snapshot (the provider call: mock or external). Never reads
     * current data and never writes. Throws {@link AiJobFailure} for provider errors and results that fail
     * validation (INVALID_AI_OUTPUT); nothing is stored then.
     */
    R execute(AiJob job);

    /**
     * Stores the result only when it still belongs to the current state (API 4.2 conditions), in the
     * caller's transaction. The job is locked, RUNNING and has no cancellation request. Returns a rejection
     * (e.g. SOURCE_CHANGED) without writing anything when a condition fails; the caller then ends the job
     * and calls {@link #release} in the same transaction.
     */
    AiJobApplyOutcome apply(AiJob job, R result, Instant now);

    /**
     * Every non-success end and every cancellation, in the same transaction as the job's state change:
     * clears the owner's pending pointer if it still points to this job (and bumps the owner's version).
     * Results, earlier output and user edits are never touched.
     */
    void release(AiJob job, Instant now);

    /** Provider token counts carried by {@code result}, stored when the job succeeds. */
    default AiJobUsage usage(R result) {
        return AiJobUsage.NONE;
    }

    /** API 4.4 {@code result} of a SUCCEEDED job (read transaction). */
    AiJobResultResponse resultOf(AiJob job);

    /** API 7.1 {@code sourceChanged}: current inputs differ from the job's snapshot (read transaction). */
    boolean sourceChanged(AiJob job);
}
