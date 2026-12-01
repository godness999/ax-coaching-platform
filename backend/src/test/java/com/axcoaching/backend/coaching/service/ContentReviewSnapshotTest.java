package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.product.dto.ProductCreateRequest;
import com.axcoaching.backend.writing.dto.RevisionCreateRequest;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.BrandResult;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.Source;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * W2-2-3(API B14.5): {@link ContentReviewSnapshot#parse}의 엄격한 읽기와 자기 일관성 검사를 DB 없이 검증한다. 정상 스냅샷은
 * 레코드와 {@link ContentReviewSnapshot#canonicalJson()}으로 만들고, 잘못된 스냅샷은 그 JSON 트리를 고쳐 만든다. 오류 문구에는
 * 원문·작가 값이 없어야 한다.
 */
class ContentReviewSnapshotTest {
    /** 공백·줄바꿈·이모지를 담은 원문. 오류 문구에 나오면 안 되는 표식도 겸한다. */
    private static final String BODY = "  첫 문장 🪴\n\n두 번째 문장.  ";
    private static final String MATERIAL = "놋쇠";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** 정규 스냅샷을 읽으면 값이 그대로이고, 다시 만든 정규 JSON이 처음 문자열과 같다. */
    @Test void parsesACanonicalSnapshotAndKeepsTheTextExactly() {
        String json = snapshot(RevisionSourceType.MANUAL_EDIT, BODY).canonicalJson();

        ContentReviewSnapshot parsed = ContentReviewSnapshot.parse(json);

        assertThat(parsed.target()).isEqualTo(new ContentReviewSnapshot.Target(20, 31, 12, 5, 104));
        assertThat(parsed.text()).isEqualTo(new ContentReviewSnapshot.Text(104, 4, RevisionSourceType.MANUAL_EDIT,
                " 제목 ", BODY));
        assertThat(parsed.inputs()).isEqualTo(inputs(MATERIAL));
        assertThat(parsed.inputHash()).isEqualTo(inputs(MATERIAL).inputHash());
        assertThat(parsed.canonicalJson()).as("정규 형태 왕복").isEqualTo(json);
    }

    /** MySQL JSON 컬럼처럼 공백·줄바꿈이 더해지고 키 순서가 바뀐 저장 문자열도 값이 같으면 읽는다. */
    @Test void acceptsTheSameValuesWithOtherSpacingAndKeyOrder() {
        ContentReviewSnapshot original = snapshot(RevisionSourceType.AI_GENERATED, BODY);
        ObjectNode tree = tree(original.canonicalJson());
        ObjectNode reordered = JSON.createObjectNode();
        for (String key : new String[] {"inputHash", "sources", "text", "target", "purpose", "schemaVersion"}) {
            reordered.set(key, tree.get(key));
        }
        String spaced = JSON.writerWithDefaultPrettyPrinter().writeValueAsString(reordered);

        assertThat(ContentReviewSnapshot.parse(spaced)).isEqualTo(original);
    }

    /** 세 가지 상품 소개글 유형만 원문이 될 수 있고 COMPOSED·모르는 유형은 거절한다. */
    @Test void onlyTheThreeProductDescriptionTypesCanBeReviewed() {
        for (RevisionSourceType type : new RevisionSourceType[] {RevisionSourceType.MANUAL_EDIT,
                RevisionSourceType.AI_GENERATED, RevisionSourceType.REVIEW_APPLIED}) {
            assertThat(ContentReviewSnapshot.parse(snapshot(type, BODY).canonicalJson()).text().sourceType()).isEqualTo(type);
        }
        assertInvalid("COMPOSED", t -> text(t).put("sourceType", "COMPOSED"));
        assertInvalid("소문자", t -> text(t).put("sourceType", "manual_edit"));
        assertInvalid("숫자", t -> text(t).put("sourceType", 1));
    }

    /** 스키마 버전 1·목적 CONTENT_REVIEW만 받는다(형식이 다른 1도 거절). */
    @Test void schemaVersionAndPurposeMustMatch() {
        assertInvalid("schema 2", t -> t.put("schemaVersion", 2));
        assertInvalid("schema 문자열", t -> t.put("schemaVersion", "1"));
        assertInvalid("schema 실수", t -> t.put("schemaVersion", 1.0));
        assertInvalid("상품 소개글 목적", t -> t.put("purpose", "PRODUCT_DESCRIPTION"));
        assertInvalid("목적 없음", t -> t.putNull("purpose"));
    }

    /** 원문 ID 두 곳이 다르거나 대상의 상품·작업이 출처와 다르면 거절한다. */
    @Test void targetTextAndSourcesMustAgree() {
        assertInvalid("text.revisionId", t -> text(t).put("revisionId", "105"));
        assertInvalid("target.contentRevisionId", t -> target(t).put("contentRevisionId", "105"));
        assertInvalid("target.productId", t -> target(t).put("productId", "13"));
        assertInvalid("target.workProjectId", t -> target(t).put("workProjectId", "32"));
    }

    /** 저장 값의 해시가 아닌 inputHash(다른 값·대문자·짧은 값)와 해시를 고치지 않은 출처 값 변경은 거절한다. */
    @Test void inputHashMustBeTheHashOfTheStoredSources() {
        assertInvalid("다른 해시", t -> t.put("inputHash", "0".repeat(64)));
        assertInvalid("대문자", t -> t.put("inputHash", t.get("inputHash").asString().toUpperCase()));
        assertInvalid("짧은 해시", t -> t.put("inputHash", "abc"));
        assertInvalid("소재 변경", t -> values(t, "product").put("material", "청동"));
        assertInvalid("공방 변경", t -> values(t, "creatorProfile").put("workshopName", "새 공방"));
        assertInvalid("브랜드 결과 변경", t -> ((ObjectNode) t.get("sources").get("brandDocument")).put("resultId", "89"));

        // text와 version 번호는 해시에 들어가지 않는다(B14.5): 바꿔도 해시 대조는 통과한다.
        ObjectNode tree = tree(snapshot(RevisionSourceType.MANUAL_EDIT, BODY).canonicalJson());
        text(tree).put("body", "다른 본문");
        ((ObjectNode) tree.get("sources").get("product")).put("version", "99");
        assertThat(ContentReviewSnapshot.parse(tree.toString()).text().body()).isEqualTo("다른 본문");
    }

    /** 키 집합이 정확히 계약과 같아야 한다(최상위·target·text·sources·values의 추가·누락). */
    @Test void extraOrMissingKeysAreRejected() {
        assertInvalid("최상위 추가", t -> t.put("extra", 1));
        assertInvalid("최상위 누락", t -> t.remove("text"));
        assertInvalid("target 추가", t -> target(t).put("currentRevisionId", "104"));
        assertInvalid("target 누락", t -> target(t).remove("expectedDocumentVersion"));
        assertInvalid("text 추가", t -> text(t).put("confirmedAt", "x"));
        assertInvalid("text 누락", t -> text(t).remove("title"));
        assertInvalid("sources 추가", t -> ((ObjectNode) t.get("sources")).putNull("productEvidence"));
        assertInvalid("values 추가", t -> values(t, "product").putNull("features"));
        assertInvalid("values 누락", t -> values(t, "workProject").remove("concept"));
        assertInvalid("text가 객체 아님", t -> t.put("text", "본문"));
    }

    /** 중복 키와 JSON 뒤의 다른 토큰은 같은 값이 반복돼도 거절한다. */
    @Test void duplicateKeysAndTrailingTokensAreRejected() {
        String json = snapshot(RevisionSourceType.MANUAL_EDIT, BODY).canonicalJson();
        String duplicated = json.replace("\"purpose\":\"CONTENT_REVIEW\"",
                "\"purpose\":\"CONTENT_REVIEW\",\"purpose\":\"CONTENT_REVIEW\"");
        assertThat(duplicated).isNotEqualTo(json);
        assertInvalidText("중복 키", duplicated);
        String nestedDuplicate = json.replace("\"revisionNo\":4", "\"revisionNo\":4,\"revisionNo\":4");
        assertInvalidText("안쪽 중복 키", nestedDuplicate);
        assertInvalidText("뒤 객체", json + " {}");
        assertInvalidText("뒤 문자", json + "x");
        assertInvalidText("JSON 아님", "not json");
        assertInvalidText("배열", "[]");
    }

    /** ID·version·번호·문자열의 형식 오류(0·선행 0·부호·숫자 타입·null)를 거절한다. */
    @Test void malformedIdsVersionsNumbersAndStringsAreRejected() {
        assertInvalid("ID 0", t -> target(t).put("contentDocumentId", "0"));
        assertInvalid("ID 선행 0", t -> target(t).put("contentDocumentId", "020"));
        assertInvalid("ID 부호", t -> target(t).put("contentDocumentId", "+20"));
        assertInvalid("ID 숫자 타입", t -> target(t).put("contentDocumentId", 20));
        assertInvalid("원문 ID null", t -> target(t).putNull("contentRevisionId"));
        assertInvalid("version 음수", t -> target(t).put("expectedDocumentVersion", "-1"));
        assertInvalid("번호 0", t -> text(t).put("revisionNo", 0));
        assertInvalid("번호 문자열", t -> text(t).put("revisionNo", "4"));
        assertInvalid("번호 실수", t -> text(t).put("revisionNo", 4.5));
        assertInvalid("제목 null", t -> text(t).putNull("title"));
        assertInvalid("본문 숫자", t -> text(t).put("body", 1));
        assertInvalid("가격 형식", t -> values(t, "product").put("price", "38,000"));
        assertInvalid("활동 연수 문자열", t -> values(t, "creatorProfile").put("activityYears", "30"));
    }

    /** 정규 형태 UTF-8 256 KiB까지 받고 1바이트라도 넘으면 거절한다. 저장 문자열이 너무 크면 파싱 전에 거절한다. */
    @Test void canonicalSizeLimitIs256KiB() {
        int base = bytes(snapshot(RevisionSourceType.MANUAL_EDIT, "").canonicalJson());
        String exact = snapshot(RevisionSourceType.MANUAL_EDIT, "a".repeat(ContentReviewSnapshot.MAX_BYTES - base))
                .canonicalJson();
        assertThat(bytes(exact)).isEqualTo(ContentReviewSnapshot.MAX_BYTES);
        assertThat(ContentReviewSnapshot.parse(exact).text().body()).hasSize(ContentReviewSnapshot.MAX_BYTES - base);

        String over = snapshot(RevisionSourceType.MANUAL_EDIT, "a".repeat(ContentReviewSnapshot.MAX_BYTES - base + 1))
                .canonicalJson();
        assertThatIllegalStateException().isThrownBy(() -> ContentReviewSnapshot.parse(over))
                .withMessageContaining("canonical snapshot").withMessageNotContaining("aaaa");
        // 한글은 UTF-8 3바이트다: 글자 수가 아니라 바이트로 잰다.
        String korean = snapshot(RevisionSourceType.MANUAL_EDIT, "가".repeat((ContentReviewSnapshot.MAX_BYTES - base) / 3 + 1))
                .canonicalJson();
        assertThatIllegalStateException().isThrownBy(() -> ContentReviewSnapshot.parse(korean));

        String huge = " ".repeat(2 * ContentReviewSnapshot.MAX_BYTES) + exact;
        assertThatIllegalStateException().isThrownBy(() -> ContentReviewSnapshot.parse(huge))
                .withMessageContaining("stored snapshot exceeds");
    }

    /** 유효한 W1 본문·상품 설명에서도 한글·이모지·이스케이프가 합쳐진 정규 262,144바이트가 접수의 마지막 허용 값이다. */
    @Test void captureUsesTheCanonicalUtf8BoundaryForLegalStoredInputs() {
        var original = inputs(MATERIAL);
        var description = new ProductCreateRequest(null, null, null, null, null, "상품".repeat(1500))
                .toContent().description();
        var values = new LinkedHashMap<>(original.product().values());
        values.put("description", description);
        var inputs = new ProductDescriptionInputs(new Source(12, 7, values), original.creatorProfile(),
                original.workProject(), original.brandDocument());
        var document = persistedDocument();
        String prefix = "한글🪴\"\\\n";
        var small = ContentReviewSnapshot.of(document, storedManual(document, prefix), inputs);
        assertThat(small.canonicalJson()).contains("한글🪴\\\"\\\\\\n");
        assertThat(bytes(prefix)).isEqualTo(13);

        // U+0001 한 글자는 UTF-8 1바이트이고 정규 JSON에서는 6바이트로 이스케이프된다.
        int remaining = 262_144 - bytes(small.canonicalJson());
        String exactBody = prefix + "\u0001".repeat(remaining / 6) + "a".repeat(remaining % 6);
        String overBody = exactBody + "a";
        assertThat(overBody.length()).isLessThanOrEqualTo(50_000);
        assertThat(new RevisionCreateRequest("5", " 제목 ", exactBody).toCommand().body()).isEqualTo(exactBody);
        assertThat(new RevisionCreateRequest("5", " 제목 ", overBody).toCommand().body()).isEqualTo(overBody);

        var exact = ContentReviewSnapshot.of(document, storedManual(document, exactBody), inputs);
        assertThat(bytes(exact.canonicalJson())).isEqualTo(262_144);
        assertThat(ContentReviewSnapshot.parse(exact.canonicalJson())).isEqualTo(exact);
        String overJson = new ContentReviewSnapshot(exact.target(),
                new ContentReviewSnapshot.Text(104, 4, RevisionSourceType.MANUAL_EDIT, " 제목 ", overBody),
                inputs, exact.inputHash()).canonicalJson();
        assertThat(bytes(overJson)).isEqualTo(262_145);
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> ContentReviewSnapshot.of(document, storedManual(document, overBody), inputs))
                .satisfies(e -> assertThat(e.code()).isEqualTo(ErrorCode.INPUT_TOO_LARGE));
        assertThatIllegalStateException().isThrownBy(() -> ContentReviewSnapshot.parse(overJson))
                .withMessageContaining("262145");
    }

    /** 직렬화 자체가 실패한 원문은 크기 초과 API 오류로 바뀌지 않는다. */
    @Test void capturePreservesNonSizeSerializationErrors() {
        var document = persistedDocument();
        var invalidRevision = storedManual(document, "본문\uD800");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ContentReviewSnapshot.of(document, invalidRevision, inputs(MATERIAL)))
                .withMessageContaining("unpaired surrogates");
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    /** DB가 부여하는 ID와 JPA version을 갖춘 W1 문서로 용량 테스트의 고정 대상을 만든다. */
    private static ContentDocument persistedDocument() {
        var document = mock(ContentDocument.class);
        when(document.isWorkProductDescription()).thenReturn(true);
        when(document.getContentDocumentId()).thenReturn(20L);
        when(document.getWorkProjectId()).thenReturn(31L);
        when(document.getProductId()).thenReturn(12L);
        when(document.getVersion()).thenReturn(5L);
        return document;
    }

    /** W1 원문 엔티티에 저장 시 부여되는 버전 ID를 채운다. */
    private static ContentRevision storedManual(ContentDocument document, String body) {
        var revision = ContentRevision.manualEdit(document, 4, " 제목 ", body, Instant.EPOCH);
        ReflectionTestUtils.setField(revision, "contentRevisionId", 104L);
        return revision;
    }

    /** 문서 20·작업 31·상품 12, 문서 version 5, 원문 104(번호 4)의 정상 스냅샷. */
    private static ContentReviewSnapshot snapshot(RevisionSourceType type, String body) {
        ProductDescriptionInputs inputs = inputs(MATERIAL);
        return new ContentReviewSnapshot(new ContentReviewSnapshot.Target(20, 31, 12, 5, 104),
                new ContentReviewSnapshot.Text(104, 4, type, " 제목 ", body), inputs, inputs.inputHash());
    }

    /** B13.5 계약 필드 순서의 출처 값. 빈 값(null)과 정수 활동 연수를 함께 담는다. */
    private static ProductDescriptionInputs inputs(String material) {
        Map<String, Object> product = new LinkedHashMap<>();
        product.put("name", "유기 그릇");
        product.put("material", material);
        product.put("sizeDescription", null);
        product.put("price", "38000");
        product.put("productionMethod", "방짜");
        product.put("description", null);
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("workshopName", "놋 공방");
        profile.put("creatorName", "김유기");
        profile.put("workField", "유기");
        profile.put("representativeWorks", null);
        profile.put("productionMethod", null);
        profile.put("region", null);
        profile.put("activityYears", 30);
        Map<String, Object> work = new LinkedHashMap<>();
        work.put("workType", "DETAIL_PAGE");
        work.put("title", "유기 그릇 상세페이지");
        work.put("context", "선물용");
        work.put("concept", "단정함");
        return new ProductDescriptionInputs(new Source(12, 7, product), new Source(1, 5, profile),
                new Source(31, 4, work), new BrandResult(88, 2, "브랜드 본문"));
    }

    /** 정상 스냅샷 트리를 {@code change}로 고쳐 거절되는지, 오류 문구에 원문·작가 값이 없는지 본다. */
    private static void assertInvalid(String label, Consumer<ObjectNode> change) {
        ObjectNode tree = tree(snapshot(RevisionSourceType.MANUAL_EDIT, BODY).canonicalJson());
        change.accept(tree);
        assertInvalidText(label, tree.toString());
    }

    private static void assertInvalidText(String label, String json) {
        assertThatIllegalStateException().as(label).isThrownBy(() -> ContentReviewSnapshot.parse(json))
                .withMessageStartingWith("invalid content review snapshot")
                .withMessageNotContaining("첫 문장").withMessageNotContaining(MATERIAL).withMessageNotContaining("놋 공방");
    }

    private static ObjectNode tree(String json) {
        return (ObjectNode) JSON.readTree(json);
    }

    private static ObjectNode target(ObjectNode root) {
        return (ObjectNode) root.get("target");
    }

    private static ObjectNode text(ObjectNode root) {
        return (ObjectNode) root.get("text");
    }

    private static ObjectNode values(ObjectNode root, String source) {
        return (ObjectNode) root.get("sources").get(source).get("values");
    }

    private static int bytes(String json) {
        return json.getBytes(StandardCharsets.UTF_8).length;
    }
}
