package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code ai_job.input_snapshot} of an onboarding candidate job (ERD 8.1, 8.7; schema version 1): the
 * inputs actually handed to the provider, their sources' versions, the target item with the item version
 * expected after acceptance, the basis hash to store with the bundle and the generation input hash.
 * Written once as canonical JSON at acceptance and never modified; no secrets or prompts.
 */
public record ChoiceSnapshot(AiJobPurpose purpose, long choiceItemId, ChoiceItemKey itemKey,
                             long expectedItemVersion, ChoiceInputs inputs, String basisHash, String inputHash) {
    public static final int SCHEMA_VERSION = 1;
    /** API 3.2: the snapshot may be at most 256 KiB of UTF-8. */
    public static final int MAX_BYTES = 256 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static ChoiceSnapshot of(AiJobPurpose purpose, long choiceItemId, ChoiceItemKey itemKey,
                                    long expectedItemVersion, ChoiceInputs inputs) {
        return new ChoiceSnapshot(purpose, choiceItemId, itemKey, expectedItemVersion, inputs,
                inputs.basisHash(itemKey), inputs.inputHash(itemKey));
    }

    /** Canonical JSON text; {@code sources} records the versions the inputs were read from. */
    public String write(long profileVersion, List<Long> answerVersions) {
        var target = new LinkedHashMap<String, Object>();
        target.put("choiceItemId", DecimalStrings.id(choiceItemId));
        target.put("itemKey", itemKey.name());
        target.put("expectedItemVersion", DecimalStrings.version(expectedItemVersion));
        var sources = Map.<String, Object>of(
                "creatorProfile", Map.of("id", "1", "version", DecimalStrings.version(profileVersion)),
                "storyAnswerVersions", answerVersions.stream().map(DecimalStrings::version).toList());
        var root = new LinkedHashMap<String, Object>();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("purpose", purpose.name());
        root.put("target", target);
        root.put("sources", sources);
        root.put("inputs", inputsJson(inputs));
        root.put("basis", inputs.basis(itemKey));
        root.put("basisHash", basisHash);
        root.put("inputHash", inputHash);
        return CanonicalJson.write(root);
    }

    public static int utf8Length(String json) {
        return json.getBytes(StandardCharsets.UTF_8).length;
    }

    /** Reads a stored snapshot (MySQL may have reformatted the JSON; values are unchanged). */
    public static ChoiceSnapshot parse(String json) {
        JsonNode root = JSON.readTree(json);
        if (root.path("schemaVersion").asInt() != SCHEMA_VERSION) {
            throw new IllegalStateException("unsupported snapshot schema");
        }
        JsonNode target = root.path("target");
        JsonNode in = root.path("inputs");
        List<String> evidence = new ArrayList<>();
        in.path("evidence").forEach(e -> evidence.add(e.asString()));
        List<ChoiceInputs.BrandLine> brand = new ArrayList<>();
        in.path("brand").forEach(b -> brand.add(new ChoiceInputs.BrandLine(
                ChoiceItemKey.valueOf(b.path("itemKey").asString()), b.path("text").asString(),
                b.path("approved").asBoolean())));
        var inputs = new ChoiceInputs(evidence, in.path("workshopName").asString(), in.path("works").asString(), brand);
        return new ChoiceSnapshot(AiJobPurpose.valueOf(root.path("purpose").asString()),
                DecimalStrings.id(target.path("choiceItemId").asString()),
                ChoiceItemKey.valueOf(target.path("itemKey").asString()),
                DecimalStrings.version(target.path("expectedItemVersion").asString()), inputs,
                root.path("basisHash").asString(), root.path("inputHash").asString());
    }

    private static Map<String, Object> inputsJson(ChoiceInputs inputs) {
        return Map.of("evidence", inputs.evidence(), "workshopName", inputs.workshopName(), "works", inputs.works(),
                "brand", inputs.brand().stream().map(line -> Map.<String, Object>of("itemKey", line.itemKey().name(),
                        "text", line.text(), "approved", line.approved())).toList());
    }
}
