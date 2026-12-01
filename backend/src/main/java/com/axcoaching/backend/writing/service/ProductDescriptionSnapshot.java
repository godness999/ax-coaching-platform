package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.BrandResult;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.Source;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W1-3 (API B13.5): {@code ai_job.input_snapshot} of a {@code PRODUCT_DESCRIPTION} job, schema version 1:
 * <pre>{"schemaVersion":1,"purpose":"PRODUCT_DESCRIPTION",
 *  "target":{"contentDocumentId","workProjectId","productId","expectedDocumentVersion","currentRevisionId"},
 *  "sources":{"product":{"id","version","values"},"creatorProfile":{…},"workProject":{…},
 *             "brandDocument":{"resultId","version","body"}|null},
 *  "inputHash":"64 hex"}</pre>
 * IDs and versions are decimal strings, the brand result {@code version} is its number (JSON integer, like
 * {@code ResultVersion.version}). Written once as canonical JSON at acceptance and never modified.
 *
 * <p>{@link #parse} is strict because a stored snapshot is the only record of what a draft was generated from:
 * any unreadable JSON, other schema version or purpose, missing or extra key, wrong value type, or an
 * {@code inputHash} that is not the hash of the stored values fails with {@link IllegalStateException} (a 500 with
 * the generic message, API error rules) instead of being read as "unchanged". The message never contains the
 * snapshot text. MySQL may reorder keys and spacing of the stored JSON; values are unchanged, so the
 * recomputed hash still matches.
 */
public record ProductDescriptionSnapshot(Target target, ProductDescriptionInputs inputs, String inputHash) {
    public static final int SCHEMA_VERSION = 1;
    /** API 3.2: the stored snapshot is at most 256 KiB of UTF-8 (larger is 422 INPUT_TOO_LARGE at acceptance). */
    public static final int MAX_BYTES = 256 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");
    private static final Set<String> ROOT_KEYS = Set.of("schemaVersion", "purpose", "target", "sources", "inputHash");
    private static final Set<String> TARGET_KEYS = Set.of("contentDocumentId", "workProjectId", "productId",
            "expectedDocumentVersion", "currentRevisionId");
    private static final Set<String> SOURCES_KEYS = Set.of("product", "creatorProfile", "workProject", "brandDocument");
    private static final Set<String> SOURCE_KEYS = Set.of("id", "version", "values");
    private static final Set<String> BRAND_KEYS = Set.of("resultId", "version", "body");

    /** B13.5 {@code target}: the document state the job expects to still find when its result is applied. */
    public record Target(long contentDocumentId, long workProjectId, long productId, long expectedDocumentVersion,
                         Long currentRevisionId) {}

    public ProductDescriptionSnapshot {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(inputs, "inputs");
        Objects.requireNonNull(inputHash, "inputHash");
    }

    /**
     * The snapshot of {@code document} as it is now (version and current pointer as read in the caller's
     * transaction) with {@code inputs} read in the same transaction. The inputs must be the document's own
     * product and work draft.
     */
    public static ProductDescriptionSnapshot of(ContentDocument document, ProductDescriptionInputs inputs) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(inputs, "inputs");
        Long documentId = Objects.requireNonNull(document.getContentDocumentId(), "document must be persisted");
        Long workProjectId = Objects.requireNonNull(document.getWorkProjectId(), "not a work draft product description");
        Long productId = Objects.requireNonNull(document.getProductId(), "document product");
        if (inputs.product().id() != productId || inputs.workProject().id() != workProjectId) {
            throw new IllegalArgumentException("inputs are not the document's product and work draft");
        }
        Target target = new Target(documentId, workProjectId, productId,
                Objects.requireNonNull(document.getVersion(), "document version"), document.getCurrentRevisionId());
        return new ProductDescriptionSnapshot(target, inputs, inputs.inputHash());
    }

    /** Canonical JSON text to store in {@code ai_job.input_snapshot}. */
    public String write() {
        Map<String, Object> target = new LinkedHashMap<>();
        target.put("contentDocumentId", DecimalStrings.id(this.target.contentDocumentId()));
        target.put("workProjectId", DecimalStrings.id(this.target.workProjectId()));
        target.put("productId", DecimalStrings.id(this.target.productId()));
        target.put("expectedDocumentVersion", DecimalStrings.version(this.target.expectedDocumentVersion()));
        target.put("currentRevisionId", this.target.currentRevisionId() == null ? null
                : DecimalStrings.id(this.target.currentRevisionId()));
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("purpose", AiJobPurpose.PRODUCT_DESCRIPTION.name());
        root.put("target", target);
        root.put("sources", sourcesJson(inputs));
        root.put("inputHash", inputHash);
        return CanonicalJson.write(root);
    }

    public static int utf8Length(String json) {
        return json.getBytes(StandardCharsets.UTF_8).length;
    }

    /**
     * Reads a stored snapshot strictly (see the class comment).
     *
     * @throws IllegalStateException for anything that is not a complete, self-consistent schema-1
     *                               {@code PRODUCT_DESCRIPTION} snapshot
     */
    public static ProductDescriptionSnapshot parse(String json) {
        try {
            JsonNode root = JSON.readTree(Objects.requireNonNull(json, "snapshot"));
            requireKeys(root, ROOT_KEYS, "root");
            JsonNode schema = root.get("schemaVersion");
            if (!schema.isIntegralNumber() || !schema.canConvertToInt() || schema.intValue() != SCHEMA_VERSION) {
                throw invalid("unsupported schemaVersion");
            }
            if (!AiJobPurpose.PRODUCT_DESCRIPTION.name().equals(string(root.get("purpose"), "purpose"))) {
                throw invalid("purpose is not PRODUCT_DESCRIPTION");
            }
            JsonNode t = root.get("target");
            requireKeys(t, TARGET_KEYS, "target");
            JsonNode current = t.get("currentRevisionId");
            Target target = new Target(id(t.get("contentDocumentId"), "target.contentDocumentId"),
                    id(t.get("workProjectId"), "target.workProjectId"), id(t.get("productId"), "target.productId"),
                    version(t.get("expectedDocumentVersion"), "target.expectedDocumentVersion"),
                    current.isNull() ? null : id(current, "target.currentRevisionId"));

            ProductDescriptionInputs inputs = readSources(root.get("sources"));
            if (target.productId() != inputs.product().id() || target.workProjectId() != inputs.workProject().id()) {
                throw invalid("target does not match its sources");
            }

            String hash = string(root.get("inputHash"), "inputHash");
            if (!SHA256_HEX.matcher(hash).matches() || !hash.equals(inputs.inputHash())) {
                throw invalid("inputHash is not the hash of the stored values");
            }
            return new ProductDescriptionSnapshot(target, inputs, hash);
        } catch (IllegalStateException e) {
            throw e;
        } catch (RuntimeException e) {
            // JSON syntax, number format or value checks; the cause type is kept, the snapshot text is not
            throw new IllegalStateException("unreadable product description snapshot (" + e.getClass().getSimpleName() + ")");
        }
    }

    /**
     * W2-2-3: {@code sources} 객체(B13.5)를 엄격히 읽는다. 상품 소개글 스냅샷과 AI 검토 스냅샷(B14.5, coaching의
     * {@code ContentReviewSnapshot})이 같은 필드·형식·{@code inputHash} 기준을 쓰도록 {@link #parse}에서 분리한 공개 메서드다.
     * 키 집합·값 형식이 계약과 다르면 {@link IllegalStateException}이며 문구에 저장 값을 싣지 않는다. 대상({@code target})과의
     * 대조는 각 스냅샷 파서가 한다.
     */
    public static ProductDescriptionInputs readSources(JsonNode s) {
        requireKeys(s, SOURCES_KEYS, "sources");
        Source product = source(s.get("product"), ProductDescriptionInputs.PRODUCT_FIELDS, "product");
        Source profile = source(s.get("creatorProfile"), ProductDescriptionInputs.PROFILE_FIELDS, "creatorProfile");
        Source work = source(s.get("workProject"), ProductDescriptionInputs.WORK_FIELDS, "workProject");
        JsonNode b = s.get("brandDocument");
        BrandResult brand = null;
        if (!b.isNull()) {
            requireKeys(b, BRAND_KEYS, "brandDocument");
            JsonNode number = b.get("version");
            if (!number.isIntegralNumber() || !number.canConvertToInt() || number.intValue() < 1) {
                throw invalid("brandDocument.version");
            }
            brand = new BrandResult(id(b.get("resultId"), "brandDocument.resultId"), number.intValue(),
                    string(b.get("body"), "brandDocument.body"));
        }
        return new ProductDescriptionInputs(product, profile, work, brand);
    }

    /**
     * W2-2-3: {@code sources} 객체를 정규 JSON에 넣을 맵으로 만든다({@link #write}와 AI 검토 스냅샷의 정규 형태·크기 계산이
     * 공유한다). ID·version은 10진 문자열, 브랜드 결과 번호는 JSON 정수다.
     */
    public static Map<String, Object> sourcesJson(ProductDescriptionInputs inputs) {
        Map<String, Object> sources = new LinkedHashMap<>();
        sources.put("product", sourceJson(inputs.product()));
        sources.put("creatorProfile", sourceJson(inputs.creatorProfile()));
        sources.put("workProject", sourceJson(inputs.workProject()));
        BrandResult brand = inputs.brandDocument();
        sources.put("brandDocument", brand == null ? null : Map.of("resultId", DecimalStrings.id(brand.resultId()),
                "version", brand.version(), "body", brand.body()));
        return sources;
    }

    private static Map<String, Object> sourceJson(Source source) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", DecimalStrings.id(source.id()));
        json.put("version", DecimalStrings.version(source.version()));
        json.put("values", source.values());
        return json;
    }

    private static Source source(JsonNode node, List<String> fields, String name) {
        requireKeys(node, SOURCE_KEYS, name);
        JsonNode values = node.get("values");
        requireKeys(values, new LinkedHashSet<>(fields), name + ".values");
        Map<String, Object> read = new LinkedHashMap<>();
        for (String field : fields) {
            JsonNode value = values.get(field);
            String path = name + ".values." + field;
            if (value.isNull()) {
                read.put(field, null);
            } else if (field.equals("activityYears")) {
                if (!value.isIntegralNumber() || !value.canConvertToInt()) throw invalid(path);
                read.put(field, value.intValue());
            } else if (field.equals("price")) {
                String price = string(value, path);
                DecimalStrings.money(price);   // format check only; the decimal string itself is the value
                read.put(field, price);
            } else {
                read.put(field, string(value, path));
            }
        }
        return new Source(id(node.get("id"), name + ".id"), version(node.get("version"), name + ".version"), read);
    }

    private static void requireKeys(JsonNode node, Set<String> keys, String name) {
        if (node == null || !node.isObject()) throw invalid(name + " is not an object");
        Set<String> present = new LinkedHashSet<>();
        node.propertyNames().forEach(present::add);
        if (!present.equals(keys)) throw invalid(name + " keys");
    }

    private static String string(JsonNode node, String name) {
        if (node == null || !node.isString()) throw invalid(name + " is not a string");
        return node.asString();
    }

    private static long id(JsonNode node, String name) {
        return DecimalStrings.id(string(node, name));
    }

    private static long version(JsonNode node, String name) {
        return DecimalStrings.version(string(node, name));
    }

    private static IllegalStateException invalid(String what) {
        return new IllegalStateException("invalid product description snapshot: " + what);
    }
}
