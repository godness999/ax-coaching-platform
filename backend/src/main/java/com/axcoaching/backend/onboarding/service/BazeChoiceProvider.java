package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.ai.service.BazeChatClient;
import org.springframework.stereotype.Component;

/**
 * {@code ai.provider=baze}: one BAZE Gateway Chat Completions call per job with prompt template
 * {@value BazeChoicePrompts#PROMPT_VERSION} and the job's recorded model, then {@link BazeChoiceOutput}
 * parsing and validation. Errors are the client's sanitized job failures; there is no retry and no mock
 * fallback. Runs outside any transaction.
 */
@Component
class BazeChoiceProvider implements ChoiceCandidateProvider {
    private final BazeChatClient client;
    private final AiProperties properties;

    BazeChoiceProvider(BazeChatClient client, AiProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    @Override public String provider() { return AiJob.BAZE_PROVIDER; }

    @Override public String promptVersion() { return BazeChoicePrompts.PROMPT_VERSION; }

    @Override public String currentModelName() { return properties.getBaze().getModel(); }

    @Override
    public GeneratedCandidates generate(ChoiceSnapshot snapshot, String modelName) {
        var request = new BazeChatClient.Request(modelName, BazeChoicePrompts.SYSTEM,
                BazeChoicePrompts.user(snapshot.itemKey(), snapshot.inputs()), BazeChoicePrompts.SCHEMA_NAME,
                BazeChoicePrompts.schema(snapshot.itemKey()));
        BazeChatClient.Response response = client.complete(request);
        return new GeneratedCandidates(BazeChoiceOutput.parse(snapshot.itemKey(), snapshot.inputs(), response.content()),
                response.usage());
    }
}
