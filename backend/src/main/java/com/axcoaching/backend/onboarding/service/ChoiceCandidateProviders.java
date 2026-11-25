package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiProperties;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Chooses the candidate provider: at acceptance the configured one ({@code ai.provider}, only when
 * {@link AiProperties#providerConfigured()}), at execution the one recorded in the job. There is no fallback:
 * an unknown or unconfigured provider is AI_NOT_CONFIGURED at acceptance and PROVIDER_UNAVAILABLE at execution.
 */
@Component
class ChoiceCandidateProviders {
    private final List<ChoiceCandidateProvider> providers;
    private final AiProperties properties;

    ChoiceCandidateProviders(List<ChoiceCandidateProvider> providers, AiProperties properties) {
        this.providers = List.copyOf(providers);
        this.properties = properties;
    }

    /** The provider new jobs are accepted for; empty = 503 AI_NOT_CONFIGURED. */
    Optional<ChoiceCandidateProvider> current() {
        if (!properties.providerConfigured()) return Optional.empty();
        return byName(properties.getProvider());
    }

    /** The provider an accepted job runs with, whatever is configured now. */
    ChoiceCandidateProvider forJob(AiJob job) {
        ChoiceCandidateProvider provider = byName(job.getProvider()).orElseThrow(() ->
                new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "후보 생성 기능이 설정되지 않았어요."));
        if (!provider.promptVersion().equals(job.getPromptVersion())) {
            // Prompts are code: a job accepted before a prompt change is not silently run with the new prompt.
            throw new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "후보 준비 방식이 바뀌었어요. 다시 시도해 주세요.");
        }
        return provider;
    }

    private Optional<ChoiceCandidateProvider> byName(String name) {
        if (name == null) return Optional.empty();
        return providers.stream().filter(p -> p.provider().equals(name)).findFirst();
    }
}
