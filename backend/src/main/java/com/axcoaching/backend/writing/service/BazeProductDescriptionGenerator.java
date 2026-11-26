package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.ai.service.BazeChatClient;
import org.springframework.stereotype.Component;

/**
 * {@code ai.provider=baze} for product descriptions (API B13.5): one BAZE Gateway Chat Completions call per job
 * through the shared {@link BazeChatClient} (same key, base URL, timeouts, 1 MiB body limit, strict
 * {@code json_schema} when {@code BAZE_STRUCTURED_OUTPUT=true}) with prompt template
 * {@value BazeProductDescriptionPrompts#PROMPT_VERSION} and the job's recorded model, then
 * {@link BazeProductDescriptionOutput} parsing. The reported token counts travel with the draft. Errors are the
 * client's sanitized job failures; there is no retry and no mock fallback. Runs outside any transaction.
 */
@Component
class BazeProductDescriptionGenerator implements ProductDescriptionGenerator {
    private final BazeChatClient client;
    private final AiProperties properties;

    BazeProductDescriptionGenerator(BazeChatClient client, AiProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    @Override public String provider() { return AiJob.BAZE_PROVIDER; }

    @Override public String promptVersion() { return BazeProductDescriptionPrompts.PROMPT_VERSION; }

    @Override public String currentModelName() { return properties.getBaze().getModel(); }

    @Override
    public GeneratedProductDescription generate(ProductDescriptionInputs inputs, String modelName) {
        if (modelName == null || modelName.isBlank()) {
            throw new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "AI 서비스 설정이 없어 만들지 못했어요.");
        }
        var request = new BazeChatClient.Request(modelName, BazeProductDescriptionPrompts.SYSTEM,
                BazeProductDescriptionPrompts.user(inputs), BazeProductDescriptionPrompts.SCHEMA_NAME,
                BazeProductDescriptionPrompts.schema());
        BazeChatClient.Response response = client.complete(request);
        return BazeProductDescriptionOutput.parse(response.content(), response.usage());
    }
}
