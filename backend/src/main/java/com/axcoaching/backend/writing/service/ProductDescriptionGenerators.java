package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiProperties;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Chooses and runs the product description generator (API B13.5 "제공자", 4.1): at acceptance the configured one
 * ({@code ai.provider}, only when {@link AiProperties#providerConfigured()}), at execution the one recorded in the
 * job. There is no fallback: an unknown or unconfigured provider is AI_NOT_CONFIGURED at acceptance and
 * PROVIDER_UNAVAILABLE at execution, and a failed generation is never retried or re-run with the mock.
 *
 * <p>{@link #generate} is what the W1-3-4 {@code AiJobTarget.execute} calls: it reads the job's fixed snapshot
 * (never current data), runs the job's generator with the job's model once, and applies
 * {@link ProductDescriptionOutputRules} — the same final check for every provider.
 */
@Component
class ProductDescriptionGenerators {
    private final List<ProductDescriptionGenerator> generators;
    private final AiProperties properties;

    ProductDescriptionGenerators(List<ProductDescriptionGenerator> generators, AiProperties properties) {
        this.generators = List.copyOf(generators);
        this.properties = properties;
    }

    /** The generator new jobs are accepted for; empty = 503 AI_NOT_CONFIGURED. */
    Optional<ProductDescriptionGenerator> current() {
        if (!properties.providerConfigured()) return Optional.empty();
        return byName(properties.getProvider());
    }

    /** The generator an accepted job runs with, whatever is configured now. */
    ProductDescriptionGenerator forJob(AiJob job) {
        ProductDescriptionGenerator generator = byName(job.getProvider()).orElseThrow(() ->
                new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "소개글 생성 기능이 설정되지 않았어요."));
        if (!generator.promptVersion().equals(job.getPromptVersion())) {
            // Prompts are code: a job accepted before a template change is not silently run with the new one.
            throw new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "소개글 준비 방식이 바뀌었어요. 다시 시도해 주세요.");
        }
        return generator;
    }

    /**
     * Produces the validated draft of a {@code PRODUCT_DESCRIPTION} job from its snapshot, outside any transaction.
     *
     * @throws AiJobFailure         PROVIDER_* for an unavailable generator, template mismatch or provider error;
     *                              INVALID_AI_OUTPUT for output that fails parsing or the result rules
     * @throws IllegalStateException for a job of another purpose or an unreadable snapshot (a server defect)
     */
    GeneratedProductDescription generate(AiJob job) {
        Objects.requireNonNull(job, "job");
        if (job.getPurpose() != AiJobPurpose.PRODUCT_DESCRIPTION) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " is not a product description job");
        }
        ProductDescriptionGenerator generator = forJob(job);
        ProductDescriptionInputs inputs = ProductDescriptionSnapshot.parse(job.getInputSnapshot()).inputs();
        return ProductDescriptionOutputRules.validate(inputs, generator.generate(inputs, job.getModelName()));
    }

    private Optional<ProductDescriptionGenerator> byName(String name) {
        if (name == null) return Optional.empty();
        return generators.stream().filter(g -> g.provider().equals(name)).findFirst();
    }
}
