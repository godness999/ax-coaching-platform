package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.ai.service.AiProperties;
import org.springframework.stereotype.Component;

/**
 * {@code ai.provider=mock}: {@link MockChoiceCandidates} templates, no external call and no billing
 * ({@code AiJob.simulated=true}). {@code ai.mock-delay} adds a simulated latency.
 */
@Component
class MockChoiceProvider implements ChoiceCandidateProvider {
    private final AiProperties properties;

    MockChoiceProvider(AiProperties properties) {
        this.properties = properties;
    }

    @Override public String provider() { return AiJob.MOCK_PROVIDER; }

    @Override public String promptVersion() { return MockChoiceCandidates.PROMPT_VERSION; }

    @Override public String currentModelName() { return MockChoiceCandidates.MODEL_NAME; }

    @Override
    public GeneratedCandidates generate(ChoiceSnapshot snapshot, String modelName) {
        simulateLatency();
        return new GeneratedCandidates(MockChoiceCandidates.generate(snapshot.itemKey(), snapshot.inputs()),
                AiJobUsage.NONE);
    }

    private void simulateLatency() {
        long millis = properties.getMockDelay().toMillis();
        if (millis <= 0) return;
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiJobFailure(AiJobErrorCode.WORKER_INTERRUPTED, "준비가 중단되었어요. 다시 시도해 주세요.");
        }
    }
}
