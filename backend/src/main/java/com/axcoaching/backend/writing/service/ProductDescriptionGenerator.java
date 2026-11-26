package com.axcoaching.backend.writing.service;

/**
 * One way of producing a product description draft (API B13.5 "제공자"): the in-server mock template or the BAZE
 * Gateway. Acceptance (EP-WR-05, W1-3-4) records {@link #provider()}, {@link #currentModelName()} and
 * {@link #promptVersion()} in {@code ai_job}; execution picks the generator by the job's stored provider and passes
 * the job's stored model ({@link ProductDescriptionGenerators}), so a settings change after acceptance never
 * changes an accepted job.
 */
interface ProductDescriptionGenerator {

    /** {@code ai_job.provider}. */
    String provider();

    /** {@code ai_job.prompt_version}; a job accepted with another version is not run with this one. */
    String promptVersion();

    /** {@code ai_job.model_name} for a job accepted now. */
    String currentModelName();

    /**
     * Produces a draft from the job's fixed snapshot values with the job's model, outside any transaction. Reads no
     * current data and writes nothing. At most one external call, never retried. Throws {@code AiJobFailure} for
     * provider errors and unreadable output; the shared result rules are applied afterwards by
     * {@link ProductDescriptionGenerators#generate}.
     */
    GeneratedProductDescription generate(ProductDescriptionInputs inputs, String modelName);
}
