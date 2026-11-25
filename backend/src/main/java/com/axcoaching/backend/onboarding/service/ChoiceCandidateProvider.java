package com.axcoaching.backend.onboarding.service;

/**
 * One way of producing the 3 candidates of an onboarding item (API 4.1): the in-server mock templates or the
 * BAZE Gateway. Acceptance (D-CH-02) records {@link #provider()}, {@link #currentModelName()} and
 * {@link #promptVersion()} in {@code ai_job}; execution then picks the provider by the job's stored provider
 * and passes the job's stored model, so a settings change after acceptance never changes an accepted job.
 */
interface ChoiceCandidateProvider {

    /** {@code ai_job.provider}. */
    String provider();

    /** {@code ai_job.prompt_version}; a job accepted with another version is not run with this one. */
    String promptVersion();

    /** {@code ai_job.model_name} for a job accepted now. */
    String currentModelName();

    /**
     * Produces candidates from the job's fixed snapshot with the job's model, outside any transaction. Reads no
     * current data and writes nothing. Throws {@code AiJobFailure} for provider errors and invalid output.
     */
    GeneratedCandidates generate(ChoiceSnapshot snapshot, String modelName);
}
