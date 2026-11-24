package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.onboarding.dto.CheckpointSection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code onboarding_checkpoint.sections} JSON contract (ERD 4.26): an array of 1~5 objects with exactly
 * {@code heading} (1~100 UTF-16 units) and {@code body} (0~60,000 UTF-16 units). The body limit holds the
 * longest checkpoint-v1 section built from inputs within their own limits (e.g. 5 story answers of 5,000
 * characters), so a valid input never fails to summarize. Writing an invalid shape or reading a stored value
 * that violates it is a server error (500), never silently repaired. MySQL may reformat the stored JSON
 * (key order, spacing); decoding does not depend on it.
 */
final class CheckpointSectionsCodec {
    static final int MAX_SECTIONS = 5;
    static final int MAX_HEADING = 100;
    static final int MAX_BODY = 60_000;
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private CheckpointSectionsCodec() {}

    static String encode(List<CheckpointSection> sections) {
        validate(sections);
        List<Object> array = new ArrayList<>();
        for (CheckpointSection section : sections) {
            var object = new LinkedHashMap<String, Object>();
            object.put("heading", section.heading());
            object.put("body", section.body());
            array.add(object);
        }
        return CanonicalJson.write(array);
    }

    static List<CheckpointSection> decode(String json) {
        if (json == null) throw new IllegalStateException("sections are not built");
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (RuntimeException e) {
            throw new IllegalStateException("stored sections are not JSON", e);
        }
        if (root == null || !root.isArray()) throw new IllegalStateException("stored sections are not an array");
        List<CheckpointSection> sections = new ArrayList<>();
        for (JsonNode element : root) {
            Set<String> names = new HashSet<>();
            if (element.isObject()) element.propertyNames().forEach(names::add);
            JsonNode heading = element.get("heading");
            JsonNode body = element.get("body");
            if (!names.equals(Set.of("heading", "body")) || heading == null || !heading.isString()
                    || body == null || !body.isString()) {
                throw new IllegalStateException("stored section must be {heading, body} strings");
            }
            sections.add(new CheckpointSection(heading.asString(), body.asString()));
        }
        validate(sections);
        return List.copyOf(sections);
    }

    private static void validate(List<CheckpointSection> sections) {
        if (sections.isEmpty() || sections.size() > MAX_SECTIONS) {
            throw new IllegalStateException("1~" + MAX_SECTIONS + " sections expected: " + sections.size());
        }
        for (CheckpointSection section : sections) {
            if (section.heading().isEmpty() || section.heading().length() > MAX_HEADING) {
                throw new IllegalStateException("section heading must be 1~" + MAX_HEADING + " characters");
            }
            if (section.body().length() > MAX_BODY) {
                throw new IllegalStateException("section body exceeds " + MAX_BODY + " characters");
            }
        }
    }
}
