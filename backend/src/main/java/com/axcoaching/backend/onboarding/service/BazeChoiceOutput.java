package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the BAZE model's message content into candidates and checks what the shared
 * {@link ChoiceCandidateValidator} cannot know about a model answer. Every violation is
 * FAILED/INVALID_AI_OUTPUT with a fixed message (the generated text is never echoed or logged):
 * <ul>
 *   <li>one JSON object {@code {"candidates": [...]}} with no other keys and no duplicate keys (a single
 *   surrounding Markdown code fence is tolerated for models without structured output);</li>
 *   <li>each candidate has exactly title/summary/text/reason/evidence (+ attributes for DESIGN), all strings;
 *   texts are trimmed and optional "" becomes null (no value), like the mock's null;</li>
 *   <li>then {@link ChoiceCandidateValidator} (3 candidates, lengths, DESIGN attribute schema);</li>
 *   <li>titles are distinct, and a non-empty evidence must occur verbatim (whitespace runs collapsed) in the
 *   inputs sent to the model, so no invented quotation is shown as the author's words.</li>
 * </ul>
 * Palette colours are upper-cased before validation ({@code #a1b2c3} and {@code #A1B2C3} are the same colour).
 */
final class BazeChoiceOutput {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final Set<String> TEXT_FIELDS = Set.of("title", "summary", "text", "reason", "evidence");

    private BazeChoiceOutput() {}

    static List<GeneratedCandidate> parse(ChoiceItemKey key, ChoiceInputs inputs, String content) {
        JsonNode root;
        try {
            root = JSON.readTree(stripFence(content));
        } catch (JacksonException e) {
            throw invalid("AI 응답 형식이 맞지 않아요.");
        }
        if (root == null || !root.isObject() || !keys(root).equals(Set.of("candidates")) || !root.get("candidates").isArray()) {
            throw invalid("AI 응답 형식이 맞지 않아요.");
        }
        boolean design = key.getGroup() == ChoiceItemGroup.DESIGN;
        Set<String> expected = new HashSet<>(TEXT_FIELDS);
        if (design) expected.add("attributes");

        List<GeneratedCandidate> result = new ArrayList<>();
        for (JsonNode node : root.get("candidates")) {
            if (!node.isObject() || !keys(node).equals(expected)) throw invalid("AI 응답 형식이 맞지 않아요.");
            for (String field : TEXT_FIELDS) {
                if (!node.get(field).isString()) throw invalid("AI 응답 형식이 맞지 않아요.");
            }
            Map<String, Object> attributes = null;
            if (design) {
                if (!node.get("attributes").isObject()) throw invalid("디자인 후보의 속성이 맞지 않아요.");
                @SuppressWarnings("unchecked")
                Map<String, Object> plain = (Map<String, Object>) plain(node.get("attributes"));
                attributes = key == ChoiceItemKey.DESIGN_PALETTE ? upperSwatches(plain) : plain;
            }
            result.add(new GeneratedCandidate(BlankText.trim(node.get("title").asString()),
                    optional(node.get("summary")), BlankText.trim(node.get("text").asString()),
                    optional(node.get("reason")), optional(node.get("evidence")), attributes));
        }

        ChoiceCandidateValidator.validate(key, result);
        requireDistinctTitles(result);
        requireQuotedEvidence(key, inputs, result);
        return result;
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

    private static String optional(JsonNode node) {
        String value = BlankText.trim(node.asString());
        return value.isEmpty() ? null : value;
    }

    /** JSON → plain values the validator understands; non-integral numbers stay Double (and fail validation). */
    private static Object plain(JsonNode node) {
        if (node.isObject()) {
            var map = new LinkedHashMap<String, Object>();
            for (String name : node.propertyNames()) map.put(name, plain(node.get(name)));
            return map;
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>();
            for (JsonNode element : node) list.add(plain(element));
            return list;
        }
        if (node.isString()) return node.asString();
        if (node.isIntegralNumber()) {
            if (!node.canConvertToLong()) return Double.NaN;
            long value = node.longValue();
            return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE ? (Object) (int) value : (Object) value;
        }
        if (node.isNumber()) return node.doubleValue();
        if (node.isBoolean()) return node.booleanValue();
        return null;
    }

    private static Map<String, Object> upperSwatches(Map<String, Object> attributes) {
        if (!(attributes.get("swatches") instanceof List<?> swatches)) return attributes;
        var copy = new LinkedHashMap<>(attributes);
        copy.put("swatches", swatches.stream()
                .map(s -> s instanceof String color ? color.toUpperCase(Locale.ROOT) : s).toList());
        return copy;
    }

    private static void requireDistinctTitles(List<GeneratedCandidate> candidates) {
        Set<String> titles = new HashSet<>();
        for (GeneratedCandidate c : candidates) {
            if (!titles.add(collapse(c.title()).toLowerCase(Locale.ROOT))) throw invalid("후보 이름이 서로 겹쳐요.");
        }
    }

    private static void requireQuotedEvidence(ChoiceItemKey key, ChoiceInputs inputs, List<GeneratedCandidate> candidates) {
        List<String> sources = sources(key, inputs);
        for (GeneratedCandidate c : candidates) {
            if (c.evidence() == null) continue;
            String quote = collapse(c.evidence());
            if (sources.stream().noneMatch(source -> source.contains(quote))) {
                throw invalid("후보 근거가 작가님 자료에 없는 내용이에요.");
            }
        }
    }

    /** The texts {@link BazeChoicePrompts#data} sent for this item, whitespace-collapsed. */
    private static List<String> sources(ChoiceItemKey key, ChoiceInputs inputs) {
        List<String> sources = new ArrayList<>(inputs.evidence());
        sources.add(inputs.workshopName());
        if (key.getGroup() == ChoiceItemGroup.BRAND) sources.add(inputs.works());
        if (key.getGroup() == ChoiceItemGroup.DESIGN) {
            inputs.brand().stream().filter(ChoiceInputs.BrandLine::approved).forEach(line -> sources.add(line.text()));
        }
        return sources.stream().filter(s -> !s.isEmpty()).map(BazeChoiceOutput::collapse).toList();
    }

    /** Whitespace runs (the JS trim set) become one space; trimmed. */
    static String collapse(String value) {
        var out = new StringBuilder(value.length());
        boolean inSpace = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (BlankText.isBlank(String.valueOf(c))) {
                if (!inSpace) out.append(' ');
                inSpace = true;
            } else {
                out.append(c);
                inSpace = false;
            }
        }
        return BlankText.trim(out.toString());
    }

    private static AiJobFailure invalid(String message) {
        return new AiJobFailure(AiJobErrorCode.INVALID_AI_OUTPUT, message);
    }
}
