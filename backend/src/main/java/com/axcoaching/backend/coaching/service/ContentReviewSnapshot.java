package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import com.axcoaching.backend.writing.service.ProductDescriptionSnapshot;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * API B14.5의 {@code CONTENT_REVIEW} 작업 입력 스냅샷(스키마 버전 1)을 만들고 읽는다.
 * <pre>{"schemaVersion":1,"purpose":"CONTENT_REVIEW",
 *  "target":{"contentDocumentId","workProjectId","productId","expectedDocumentVersion","contentRevisionId"},
 *  "text":{"revisionId","revisionNo","sourceType","title","body"},
 *  "sources":{…B13.5와 같음…},
 *  "inputHash":"64자 소문자 16진"}</pre>
 * ID·version은 10진 문자열, {@code text.revisionNo}와 브랜드 결과 {@code version}은 JSON 정수다. {@code sources}의 필드·형식과
 * {@code inputHash} 계산은 상품 소개글 스냅샷과 같은 writing 코드({@link ProductDescriptionSnapshot#readSources},
 * {@link ProductDescriptionInputs#inputHash})를 쓴다. 검토 원문 {@code text}는 해시에 넣지 않는다(버전 행은 불변이고 원문 변경은
 * {@code isCurrentRevision}이 알린다).
 *
 * <p>{@link #parse}가 엄격한 이유: 저장된 스냅샷은 그 검토가 무엇을 보고 만들어졌는지의 유일한 기록이다. 읽을 수 없는 JSON,
 * 중복 키·뒤따르는 토큰, 다른 스키마 버전·목적, 누락·추가 키, 값 형식 오류, 허용하지 않는 원문 유형, {@code target}과
 * {@code text}·{@code sources}의 불일치, 저장 값의 해시가 아닌 {@code inputHash}, 정규 형태 256 KiB(3.2절) 초과는 모두
 * {@link IllegalStateException}(일반 문구의 500)이며 ‘근거 변경 없음’으로 읽지 않는다. 오류 문구에 스냅샷 본문·원문·작가 값을
 * 싣지 않는다.
 *
 * <p>크기 상한은 저장 문자열이 아니라 다시 만든 <b>정규 JSON</b>의 UTF-8 바이트로 잰다. {@code input_snapshot}은 MySQL JSON
 * 컬럼이라 읽을 때 키 순서·공백이 바뀌어 돌아오지만(값은 같음), 접수 때의 상한(EP-RV-01 422 {@code INPUT_TOO_LARGE})은 정규
 * 형태 기준이기 때문이다.
 *
 * <p>{@link #of}는 접수에서 검증한 문서와 원문으로 스냅샷을 고정한다. {@link #canonicalJson()}은 용량 검사와 저장에
 * 쓰는 형식이다.
 */
public record ContentReviewSnapshot(Target target, Text text, ProductDescriptionInputs inputs, String inputHash) {
    public static final int SCHEMA_VERSION = 1;
    /** API 3.2·B14.5.1: 스냅샷은 정규 형태로 UTF-8 256 KiB 이하다. */
    public static final int MAX_BYTES = 256 * 1024;
    /**
     * 파싱 전에 거절할 저장 문자열 크기. MySQL이 덧붙이는 공백(콜론·쉼표 뒤 한 칸)으로 정규 형태보다 조금 커질 수 있으므로
     * 넉넉히 두 배로 잡는다. 정확한 상한 판정은 파싱 뒤 정규 형태로 한다.
     */
    private static final int MAX_STORED_BYTES = 2 * MAX_BYTES;
    /** 중복 키와 뒤따르는 토큰을 거절하는 엄격 파서(BAZE 출력 파서와 같은 설정). */
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");
    private static final Set<String> ROOT_KEYS = Set.of("schemaVersion", "purpose", "target", "text", "sources", "inputHash");
    private static final Set<String> TARGET_KEYS = Set.of("contentDocumentId", "workProjectId", "productId",
            "expectedDocumentVersion", "contentRevisionId");
    private static final Set<String> TEXT_KEYS = Set.of("revisionId", "revisionNo", "sourceType", "title", "body");
    /** 검토 원문이 될 수 있는 유형(B14.3 EP-RV-01). 문답 결과용 {@code COMPOSED}는 허용하지 않는다. */
    private static final Set<RevisionSourceType> REVIEWABLE = Set.of(
            RevisionSourceType.MANUAL_EDIT, RevisionSourceType.AI_GENERATED, RevisionSourceType.REVIEW_APPLIED);

    /** 접수 때 고정한 대상: 문서·작업·상품, 그때의 문서 version, 검토한 원문 버전. */
    public record Target(long contentDocumentId, long workProjectId, long productId, long expectedDocumentVersion,
                         long contentRevisionId) {}

    /** 접수 때 읽은 검토 원문 버전의 사본. 버전 행은 불변이므로 지금 행과 같아야 한다. */
    public record Text(long revisionId, int revisionNo, RevisionSourceType sourceType, String title, String body) {
        /** 필수 값과 원문 유형을 확인한다. */
        public Text {
            Objects.requireNonNull(sourceType, "sourceType");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(body, "body");
        }
    }

    /** 네 부분이 모두 있는지 확인한다(관계 검증은 {@link #parse}가 한다). */
    public ContentReviewSnapshot {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(inputs, "inputs");
        Objects.requireNonNull(inputHash, "inputHash");
    }

    /**
     * 같은 트랜잭션에서 읽은 상품 소개글 문서·원문·출처로 접수용 스냅샷을 만든다. 호출자는
     * {@link ProductDescriptionReviewSupport}로 원문 소속을 조회하고, 문서 version·현재 글·작업 상품을 검증한 뒤 호출한다.
     * 원문 제목과 본문은 저장값을 그대로 쓰며, 정규 JSON만 256 KiB를 넘을 때 422 {@code INPUT_TOO_LARGE}를 반환한다.
     */
    public static ContentReviewSnapshot of(ContentDocument document, ContentRevision revision, ProductDescriptionInputs inputs) {
        Long documentId = Objects.requireNonNull(document.getContentDocumentId(), "document must be persisted");
        Long revisionId = Objects.requireNonNull(revision.getContentRevisionId(), "revision must be persisted");
        if (!documentId.equals(revision.getContentDocument().getContentDocumentId())) {
            throw new IllegalArgumentException("revision belongs to another document");
        }
        if (document.isResultDocument() || !document.isWorkProductDescription()
                || !REVIEWABLE.contains(revision.getSourceType())) {
            throw new IllegalArgumentException("revision is not reviewable product description text");
        }
        long productId = document.getProductId();
        long workProjectId = document.getWorkProjectId();
        if (inputs.product().id() != productId || inputs.workProject().id() != workProjectId) {
            throw new IllegalArgumentException("inputs are not the document's product and work draft");
        }
        Target target = new Target(documentId, workProjectId, productId, document.getVersion(), revisionId);
        Text text = new Text(revisionId, revision.getRevisionNo(), revision.getSourceType(), revision.getTitle(), revision.getBody());
        ContentReviewSnapshot snapshot = new ContentReviewSnapshot(target, text, inputs, inputs.inputHash());
        if (snapshot.canonicalSize() > MAX_BYTES) {
            throw new ApiException(ErrorCode.INPUT_TOO_LARGE);
        }
        return snapshot;
    }

    /**
     * 저장된 스냅샷을 엄격히 읽는다(클래스 설명 참고).
     *
     * @throws IllegalStateException 완전하고 스스로 일관된 스키마 1의 {@code CONTENT_REVIEW} 스냅샷이 아닌 모든 경우
     */
    public static ContentReviewSnapshot parse(String json) {
        Objects.requireNonNull(json, "snapshot");
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_STORED_BYTES) {
            throw invalid("stored snapshot exceeds " + MAX_STORED_BYTES + " bytes");
        }
        ContentReviewSnapshot snapshot;
        try {
            JsonNode root = JSON.readTree(json);
            requireKeys(root, ROOT_KEYS, "root");
            JsonNode schema = root.get("schemaVersion");
            if (!schema.isIntegralNumber() || !schema.canConvertToInt() || schema.intValue() != SCHEMA_VERSION) {
                throw invalid("unsupported schemaVersion");
            }
            if (!AiJobPurpose.CONTENT_REVIEW.name().equals(string(root.get("purpose"), "purpose"))) {
                throw invalid("purpose is not CONTENT_REVIEW");
            }
            Target target = target(root.get("target"));
            Text text = text(root.get("text"));
            if (text.revisionId() != target.contentRevisionId()) {
                throw invalid("text.revisionId differs from target.contentRevisionId");
            }
            ProductDescriptionInputs inputs = sources(root.get("sources"));
            if (target.productId() != inputs.product().id() || target.workProjectId() != inputs.workProject().id()) {
                throw invalid("target does not match its sources");
            }
            String hash = string(root.get("inputHash"), "inputHash");
            // 저장된 값만으로 해시를 다시 계산해 대조한다: 출처 값이 바뀐 스냅샷이나 임의의 해시를 정상으로 보지 않는다.
            if (!SHA256_HEX.matcher(hash).matches() || !hash.equals(inputs.inputHash())) {
                throw invalid("inputHash is not the hash of the stored values");
            }
            snapshot = new ContentReviewSnapshot(target, text, inputs, hash);
        } catch (IllegalStateException e) {
            throw e;
        } catch (RuntimeException e) {
            // JSON 문법·중복 키·뒤따르는 토큰·숫자 형식 등. 원인 종류만 남기고 스냅샷 내용은 싣지 않는다.
            throw invalid("unreadable (" + e.getClass().getSimpleName() + ")");
        }
        int bytes = snapshot.canonicalSize();
        if (bytes > MAX_BYTES) {
            throw invalid("canonical snapshot is " + bytes + " bytes, over " + MAX_BYTES);
        }
        return snapshot;
    }

    /** 실행·결과 적용·조회가 작업 메타데이터와 저장 스냅샷을 같은 기준으로 검증한다. */
    static ContentReviewSnapshot fromJob(AiJob job) {
        if (job.getPurpose() != AiJobPurpose.CONTENT_REVIEW) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " is not a content review job");
        }
        if (!Objects.equals(job.getSnapshotSchemaVersion(), SCHEMA_VERSION)) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " records snapshot schema "
                    + job.getSnapshotSchemaVersion());
        }
        ContentReviewSnapshot snapshot;
        try {
            snapshot = parse(job.getInputSnapshot());
        } catch (IllegalStateException exception) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + ": " + exception.getMessage());
        }
        if (!Objects.equals(job.getProductId(), snapshot.target().productId())) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " product does not match its snapshot");
        }
        return snapshot;
    }

    /** W1 일반 조회로 읽은 문서의 고정 참조를 확인한다. 작업의 현재 상품과 문서 version은 변할 수 있다. */
    void requireDocument(ContentDocument document) {
        if (!Objects.equals(document.getContentDocumentId(), target.contentDocumentId())
                || !Objects.equals(document.getWorkProjectId(), target.workProjectId())
                || !Objects.equals(document.getProductId(), target.productId())) {
            throw new IllegalStateException("document " + document.getContentDocumentId() + " does not match review target "
                    + target.contentDocumentId());
        }
    }

    /** 문서 소속을 확인해 읽은 버전과 스냅샷의 불변 원문 사본을 대조한다. */
    void requireSource(ContentRevision source) {
        if (!Objects.equals(source.getContentRevisionId(), target.contentRevisionId())
                || text.revisionNo() != source.getRevisionNo() || text.sourceType() != source.getSourceType()
                || !text.title().equals(source.getTitle()) || !source.hasBody(text.body())) {
            throw new IllegalStateException("review snapshot differs from source version " + source.getContentRevisionId());
        }
    }

    /** 원문이나 현재 포인터 변경과 별개로 W1 출처 해시만 비교한다. */
    static boolean sourceChanged(String snapshotInputHash, String currentInputHash) {
        return !snapshotInputHash.equals(currentInputHash);
    }

    /** 생성과 저장본 읽기에 같은 정규 JSON UTF-8 바이트 수를 사용한다. */
    private int canonicalSize() {
        return canonicalJson().getBytes(StandardCharsets.UTF_8).length;
    }

    /**
     * 정규 JSON(키 사전순·공백 없음·UTF-8, API 3.6) 문자열. 크기 상한 판정의 기준이며 같은 값이면 언제나 같은 문자열이다.
     */
    public String canonicalJson() {
        Map<String, Object> targetJson = new LinkedHashMap<>();
        targetJson.put("contentDocumentId", DecimalStrings.id(target.contentDocumentId()));
        targetJson.put("workProjectId", DecimalStrings.id(target.workProjectId()));
        targetJson.put("productId", DecimalStrings.id(target.productId()));
        targetJson.put("expectedDocumentVersion", DecimalStrings.version(target.expectedDocumentVersion()));
        targetJson.put("contentRevisionId", DecimalStrings.id(target.contentRevisionId()));
        Map<String, Object> textJson = new LinkedHashMap<>();
        textJson.put("revisionId", DecimalStrings.id(text.revisionId()));
        textJson.put("revisionNo", text.revisionNo());
        textJson.put("sourceType", text.sourceType().name());
        textJson.put("title", text.title());
        textJson.put("body", text.body());
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("purpose", AiJobPurpose.CONTENT_REVIEW.name());
        root.put("target", targetJson);
        root.put("text", textJson);
        root.put("sources", ProductDescriptionSnapshot.sourcesJson(inputs));
        root.put("inputHash", inputHash);
        return CanonicalJson.write(root);
    }

    /** {@code target}: 다섯 키, 모두 10진 문자열(ID는 1 이상, 문서 version은 0 이상). 원문 ID는 필수다. */
    private static Target target(JsonNode t) {
        requireKeys(t, TARGET_KEYS, "target");
        return new Target(id(t.get("contentDocumentId"), "target.contentDocumentId"),
                id(t.get("workProjectId"), "target.workProjectId"), id(t.get("productId"), "target.productId"),
                version(t.get("expectedDocumentVersion"), "target.expectedDocumentVersion"),
                id(t.get("contentRevisionId"), "target.contentRevisionId"));
    }

    /** {@code text}: 원문 ID 문자열, 번호 JSON 정수(1 이상), 세 가지 원문 유형 중 하나, 제목·본문 문자열(저장값 그대로). */
    private static Text text(JsonNode t) {
        requireKeys(t, TEXT_KEYS, "text");
        JsonNode number = t.get("revisionNo");
        if (!number.isIntegralNumber() || !number.canConvertToInt() || number.intValue() < 1) {
            throw invalid("text.revisionNo");
        }
        String type = string(t.get("sourceType"), "text.sourceType");
        RevisionSourceType sourceType = REVIEWABLE.stream().filter(candidate -> candidate.name().equals(type))
                .findFirst().orElseThrow(() -> invalid("text.sourceType is not reviewable product description text"));
        return new Text(id(t.get("revisionId"), "text.revisionId"), number.intValue(), sourceType,
                string(t.get("title"), "text.title"), string(t.get("body"), "text.body"));
    }

    /** {@code sources}는 writing의 공용 파서로 읽고, 그 오류는 검토 스냅샷의 오류로 바꿔 알린다(문구에 값 없음). */
    private static ProductDescriptionInputs sources(JsonNode sources) {
        try {
            return ProductDescriptionSnapshot.readSources(sources);
        } catch (IllegalStateException e) {
            throw invalid("sources (" + e.getMessage() + ")");
        }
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
        try {
            return DecimalStrings.id(string(node, name));
        } catch (RuntimeException e) {
            if (e instanceof IllegalStateException state) throw state;
            throw invalid(name);
        }
    }

    private static long version(JsonNode node, String name) {
        try {
            return DecimalStrings.version(string(node, name));
        } catch (RuntimeException e) {
            if (e instanceof IllegalStateException state) throw state;
            throw invalid(name);
        }
    }

    private static IllegalStateException invalid(String what) {
        return new IllegalStateException("invalid content review snapshot: " + what);
    }
}
