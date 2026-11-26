package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.global.text.BlankText;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the BAZE model's message content into a draft. The content must be one JSON object with exactly the keys
 * {@code title} and {@code body}, both strings (no null, no other type, no duplicate key, nothing after the
 * object); one Markdown code fence around the whole answer is tolerated for models without structured output, as
 * in the onboarding candidates. Anything else is {@code FAILED/INVALID_AI_OUTPUT} with a fixed message (the
 * generated text is never echoed or logged). The strings are kept exactly; length, blank and guarded-term rules
 * follow in {@link ProductDescriptionOutputRules}.
 *
 * <p>Truncation ({@code finish_reason=length}), refusal, empty content and bodies over 1 MiB are already rejected
 * by {@code BazeChatClient} before this parser runs.
 */
final class BazeProductDescriptionOutput {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final Set<String> KEYS = Set.of("title", "body");

    private BazeProductDescriptionOutput() {}

    static GeneratedProductDescription parse(String content, AiJobUsage usage) {
        if (content == null) throw ProductDescriptionOutputRules.invalid("AI 응답 형식이 맞지 않아요.");
        JsonNode root;
        try {
            root = JSON.readTree(stripFence(content));
        } catch (JacksonException e) {
            throw ProductDescriptionOutputRules.invalid("AI 응답 형식이 맞지 않아요.");
        }
        if (root == null || !root.isObject() || !keys(root).equals(KEYS)
                || !root.get("title").isString() || !root.get("body").isString()) {
            throw ProductDescriptionOutputRules.invalid("AI 응답 형식이 맞지 않아요.");
        }
        return new GeneratedProductDescription(root.get("title").asString(), root.get("body").asString(), usage);
    }

    /** Removes one surrounding {@code ```} / {@code ```json} fence; anything else is returned unchanged. */
    static String stripFence(String content) {
        String text = BlankText.trim(content);
        if (!text.startsWith("```") || !text.endsWith("```") || text.length() < 6) return text;
        int firstLineEnd = text.indexOf('\n');
        if (firstLineEnd < 0) return text;
        String info = text.substring(3, firstLineEnd).trim().toLowerCase(Locale.ROOT);
        if (!info.isEmpty() && !info.equals("json")) return text;
        return text.substring(firstLineEnd + 1, text.length() - 3);
    }

    private static Set<String> keys(JsonNode node) {
        Set<String> keys = new HashSet<>();
        node.propertyNames().forEach(keys::add);
        return keys;
    }
}
