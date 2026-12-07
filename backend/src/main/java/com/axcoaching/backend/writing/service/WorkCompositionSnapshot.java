package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.Source;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W3-1 {@code WORK_COMPOSITION} 입력 스냅샷(API B15.5). 출처는 W1과 같은 네 가지(상품·프로필·작업·최신 확정 브랜드 문서)를
 * 같은 형식({@link ProductDescriptionSnapshot#sourcesJson})으로 고정하되, 작업의 {@code concept}는 null로 둔다. 구성 제안은
 * 구성 방향을 만드는 일이므로 지금 적힌 방향은 입력이 아니며, 후보를 고르면 concept가 바뀌어도 {@code sourceChanged}가
 * 켜지지 않아야 한다.
 *
 * <pre>{"schemaVersion":1,"purpose":"WORK_COMPOSITION","target":{"workProjectId","productId","expectedWorkVersion"},
 * "sources":{…},"inputHash":"…"}</pre>
 */
record WorkCompositionSnapshot(long workProjectId, long productId, long expectedWorkVersion,
                               ProductDescriptionInputs inputs, String inputHash) {
    static final int SCHEMA_VERSION = 1;
    static final int MAX_BYTES = 256 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    WorkCompositionSnapshot {
        Objects.requireNonNull(inputs, "inputs");
        Objects.requireNonNull(inputHash, "inputHash");
    }

    /** 접수 시점의 작업과 현재 입력으로 만든다. */
    static WorkCompositionSnapshot of(WorkProject work, ProductDescriptionInputs current) {
        ProductDescriptionInputs inputs = withoutConcept(current);
        long workId = Objects.requireNonNull(work.getWorkProjectId(), "work must be persisted");
        if (inputs.workProject().id() != workId || !Objects.equals(work.getProductId(), inputs.product().id())) {
            throw new IllegalArgumentException("inputs are not the work's product and work draft");
        }
        return new WorkCompositionSnapshot(workId, inputs.product().id(), work.getVersion(), inputs, inputs.inputHash());
    }

    /** 현재 입력의 비교 해시(concept 제외). */
    static String currentHash(ProductDescriptionInputs current) {
        return withoutConcept(current).inputHash();
    }

    /** 작업 값에서 concept만 null로 바꾼 같은 출처. */
    static ProductDescriptionInputs withoutConcept(ProductDescriptionInputs inputs) {
        Source work = inputs.workProject();
        Map<String, Object> values = new LinkedHashMap<>(work.values());
        values.put("concept", null);
        return new ProductDescriptionInputs(inputs.product(), inputs.creatorProfile(),
                new Source(work.id(), work.version(), values), inputs.brandDocument());
    }

    String write() {
        Map<String, Object> target = new LinkedHashMap<>();
        target.put("workProjectId", DecimalStrings.id(workProjectId));
        target.put("productId", DecimalStrings.id(productId));
        target.put("expectedWorkVersion", DecimalStrings.version(expectedWorkVersion));
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("purpose", AiJobPurpose.WORK_COMPOSITION.name());
        root.put("target", target);
        root.put("sources", ProductDescriptionSnapshot.sourcesJson(inputs));
        root.put("inputHash", inputHash);
        return CanonicalJson.write(root);
    }

    static int utf8Length(String json) {
        return json.getBytes(StandardCharsets.UTF_8).length;
    }

    static WorkCompositionSnapshot fromJob(AiJob job) {
        if (job.getPurpose() != AiJobPurpose.WORK_COMPOSITION) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " is not a composition job");
        }
        return parse(job.getInputSnapshot());
    }

    /** 저장된 스냅샷을 엄격히 읽는다. 형식이 다르면 서버 결함(IllegalStateException)이며 스냅샷 본문은 메시지에 넣지 않는다. */
    static WorkCompositionSnapshot parse(String json) {
        try {
            JsonNode root = JSON.readTree(Objects.requireNonNull(json, "snapshot"));
            requireKeys(root, Set.of("schemaVersion", "purpose", "target", "sources", "inputHash"));
            if (!root.get("schemaVersion").isIntegralNumber() || root.get("schemaVersion").intValue() != SCHEMA_VERSION
                    || !AiJobPurpose.WORK_COMPOSITION.name().equals(root.get("purpose").asString())) {
                throw new IllegalArgumentException("schema or purpose");
            }
            JsonNode t = root.get("target");
            requireKeys(t, Set.of("workProjectId", "productId", "expectedWorkVersion"));
            long workId = DecimalStrings.id(t.get("workProjectId").asString());
            long productId = DecimalStrings.id(t.get("productId").asString());
            long version = Long.parseLong(t.get("expectedWorkVersion").asString());
            ProductDescriptionInputs inputs = ProductDescriptionSnapshot.readSources(root.get("sources"));
            String hash = root.get("inputHash").asString();
            if (inputs.workProject().values().get("concept") != null || inputs.workProject().id() != workId
                    || inputs.product().id() != productId || !hash.equals(inputs.inputHash())) {
                throw new IllegalArgumentException("target, concept or hash");
            }
            return new WorkCompositionSnapshot(workId, productId, version, inputs, hash);
        } catch (RuntimeException e) {
            throw new IllegalStateException("unreadable composition snapshot (" + e.getClass().getSimpleName() + ")");
        }
    }

    private static void requireKeys(JsonNode node, Set<String> keys) {
        if (node == null || !node.isObject()) throw new IllegalArgumentException("not an object");
        Set<String> names = new HashSet<>();
        node.propertyNames().forEach(names::add);
        if (!names.equals(keys)) throw new IllegalArgumentException("keys");
    }
}
