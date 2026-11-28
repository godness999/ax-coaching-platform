package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.ai.service.BazeChatClient;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Acceptance uses the configured provider; execution the job's recorded provider; no fallback to mock. */
class ChoiceCandidateProvidersTest {
    private AiProperties properties;
    private ChoiceCandidateProviders providers;

    @BeforeEach void setUp() {
        properties = new AiProperties();
        providers = new ChoiceCandidateProviders(List.of(new MockChoiceProvider(properties),
                new BazeChoiceProvider(mock(BazeChatClient.class), properties)), properties);
    }

    private void configureBaze(String model) {
        properties.setProvider("baze");
        properties.getBaze().setApiKey("key-value");
        properties.getBaze().setModel(model);
    }

    static AiJob job(String provider, String promptVersion, String model) {
        return AiJob.accept(1L, AiJobPurpose.ONBOARDING_DIRECTION, null, "019a52d0-0000-7000-8000-000000000901",
                "a".repeat(64), "{}", 1, promptVersion, provider, model, Instant.parse("2026-11-25T00:00:00Z"));
    }

    @Test void currentFollowsConfigurationWithoutFallback() {
        assertThat(providers.current()).isEmpty();
        properties.setProvider("mock");
        assertThat(providers.current()).get().extracting(ChoiceCandidateProvider::provider).isEqualTo("mock");
        assertThat(providers.current().get().currentModelName()).isEqualTo("depth-template-v1");

        properties.setProvider("baze");
        assertThat(providers.current()).as("baze without key/model is not configured, not mock").isEmpty();
        configureBaze("model-a");
        var current = providers.current().orElseThrow();
        assertThat(current.provider()).isEqualTo("baze");
        assertThat(current.currentModelName()).isEqualTo("model-a");
        assertThat(current.promptVersion()).isEqualTo(BazeChoicePrompts.PROMPT_VERSION);

        properties.setProvider("openai");
        assertThat(providers.current()).isEmpty();
    }

    @Test void executionUsesTheJobsProviderWhateverIsConfiguredNow() {
        properties.setProvider("mock");
        assertThat(providers.forJob(job("baze", BazeChoicePrompts.PROMPT_VERSION, "model-a")).provider())
                .isEqualTo("baze");
        configureBaze("model-b");
        assertThat(providers.forJob(job("mock", "depth-template-v1", "depth-template-v1")).provider())
                .isEqualTo("mock");
    }

    @Test void unknownProviderOrPromptVersionFails() {
        assertThatThrownBy(() -> providers.forJob(job("external", "v", "m")))
                .isInstanceOfSatisfying(AiJobFailure.class, f -> assertThat(f.code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE));
        assertThatThrownBy(() -> providers.forJob(job("baze", "depth-choice-baze-v0", "model-a")))
                .isInstanceOfSatisfying(AiJobFailure.class, f -> assertThat(f.code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE));
    }
}
