package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.BrandResult;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * W1-3-2 DB-free rules of the {@code PRODUCT_DESCRIPTION} input snapshot (API B13.5): the contract value fields,
 * the {@code inputHash} input (values + brand result ID only), determinism, and strict parsing of a stored
 * snapshot. Reading from MySQL and {@code sourceChanged} on the endpoints are the MySQL tests.
 */
class ProductDescriptionSnapshotTest {
    private static final Instant T0 = Instant.parse("2026-11-27T01:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // ---- values ----------------------------------------------------------------------------------------

    @Test void valuesAreExactlyTheContractFieldsWithMoneyAsDecimalStringAndBlankAsNull() {
        ProductDescriptionInputs inputs = inputs(fixture());

        assertThat(inputs.product().values()).containsExactly(
                Map.entry("name", "유기 그릇"), Map.entry("material", "놋쇠"), entry("sizeDescription", null),
                Map.entry("price", "38000"), Map.entry("productionMethod", "방짜"), entry("description", null));
        assertThat(inputs.product().id()).isEqualTo(12L);
        assertThat(inputs.product().version()).isEqualTo(7L);
        assertThat(inputs.creatorProfile().values()).containsExactly(
                Map.entry("workshopName", " 놋 공방 "), Map.entry("creatorName", "김유기"), Map.entry("workField", "유기"),
                Map.entry("representativeWorks", "반상기"), entry("productionMethod", null), entry("region", null),
                Map.entry("activityYears", 30));
        assertThat(inputs.creatorProfile().values().get("workshopName")).as("non-blank text kept untrimmed")
                .isEqualTo(" 놋 공방 ");
        assertThat(inputs.workProject().values()).containsExactly(Map.entry("workType", "DETAIL_PAGE"),
                Map.entry("title", "상세페이지"), Map.entry("context", "선물용"), Map.entry("concept", "단정함"));
        assertThat(inputs.workProject().values()).doesNotContainKeys("step", "status");
        assertThat(inputs.product().values()).doesNotContainKeys("features", "careInstructions", "verificationStatus");
        assertThat(inputs.creatorProfile().values())
                .doesNotContainKeys("regionCode", "referenceLink", "careerDescription", "introduction");
    }

    @Test void optionalNullsAndNoBrandResultAreValidInputs() {
        Fixture f = fixture();
        ReflectionTestUtils.setField(f.profile, "activityYears", null);
        ReflectionTestUtils.setField(f.profile, "workshopName", null);
        ReflectionTestUtils.setField(f.work, "concept", null);
        ProductDescriptionInputs inputs = new ProductDescriptionInputs(ProductDescriptionInputs.product(f.product),
                ProductDescriptionInputs.creatorProfile(f.profile), ProductDescriptionInputs.workProject(f.work), null);

        assertThat(inputs.creatorProfile().values()).containsEntry("activityYears", null).containsEntry("workshopName", null);
        assertThat(inputs.brandDocument()).isNull();
        assertThat(inputs.inputHash()).matches("[0-9a-f]{64}");
        ProductDescriptionSnapshot parsed = ProductDescriptionSnapshot.parse(snapshot(f, inputs).write());
        assertThat(parsed.inputs().brandDocument()).isNull();
        assertThat(parsed.inputHash()).isEqualTo(inputs.inputHash());
    }

    // ---- inputHash -------------------------------------------------------------------------------------

    @Test void sameValuesGiveTheSameHashAndTheHashIsTheCanonicalJsonOfValuesAndBrandIdOnly() {
        ProductDescriptionInputs a = inputs(fixture());
        ProductDescriptionInputs b = inputs(fixture());
        assertThat(a.inputHash()).isEqualTo(b.inputHash()).matches("[0-9a-f]{64}");

        Map<String, Object> reordered = new LinkedHashMap<>();   // keys in reverse order: canonical JSON sorts them
        reordered.put("workProject", Map.of("values", reverse(a.workProject().values())));
        reordered.put("product", Map.of("values", reverse(a.product().values())));
        reordered.put("creatorProfile", Map.of("values", reverse(a.creatorProfile().values())));
        reordered.put("brandDocument", Map.of("resultId", "88"));
        assertThat(CanonicalJson.sha256Hex(reordered)).as("documented hash input, any key order").isEqualTo(a.inputHash());
    }

    @Test void changedValuesChangeTheHash() {
        String base = inputs(fixture()).inputHash();
        assertThat(hashWith(f -> ReflectionTestUtils.setField(f.product, "material", "청동"))).as("material").isNotEqualTo(base);
        assertThat(hashWith(f -> ReflectionTestUtils.setField(f.work, "context", "혼수용"))).as("work context").isNotEqualTo(base);
        assertThat(hashWith(f -> ReflectionTestUtils.setField(f.profile, "workshopName", "새 공방"))).as("workshop").isNotEqualTo(base);
        assertThat(hashWith(f -> f.brand = new BrandResult(89L, 3, "브랜드 문서 본문"))).as("brand result ID").isNotEqualTo(base);
        assertThat(hashWith(f -> f.brand = null)).as("brand result removed").isNotEqualTo(base);
        assertThat(hashWith(f -> ReflectionTestUtils.setField(f.product, "price", new BigDecimal("38001")))).isNotEqualTo(base);
        assertThat(hashWith(f -> ReflectionTestUtils.setField(f.profile, "activityYears", 31))).isNotEqualTo(base);
        assertThat(hashWith(f -> ReflectionTestUtils.setField(f.product, "sizeDescription", "지름 15cm"))).isNotEqualTo(base);
    }

    @Test void versionsStepStatusAndExcludedFieldsDoNotChangeTheHash() {
        String base = inputs(fixture()).inputHash();
        assertThat(hashWith(f -> ReflectionTestUtils.setField(f.product, "version", 99L))).as("product version").isEqualTo(base);
        assertThat(hashWith(f -> ReflectionTestUtils.setField(f.profile, "version", 99L))).as("profile version").isEqualTo(base);
        assertThat(hashWith(f -> {
            ReflectionTestUtils.setField(f.work, "version", 99L);
            ReflectionTestUtils.setField(f.work, "step", 1);
            ReflectionTestUtils.setField(f.work, "status", WorkProject.Status.values()[WorkProject.Status.values().length - 1]);
        })).as("work version, step, status").isEqualTo(base);
        assertThat(hashWith(f -> f.brand = new BrandResult(88L, 9, "다른 본문"))).as("same result ID").isEqualTo(base);
        assertThat(hashWith(f -> {
            ReflectionTestUtils.setField(f.product, "features", "특징");
            ReflectionTestUtils.setField(f.product, "careInstructions", "관리");
            ReflectionTestUtils.setField(f.profile, "regionCode", "11");
            ReflectionTestUtils.setField(f.profile, "referenceLink", "https://example.invalid");
            ReflectionTestUtils.setField(f.profile, "careerDescription", "경력");
            ReflectionTestUtils.setField(f.profile, "introduction", "소개");
        })).as("fields outside the contract").isEqualTo(base);
        assertThat(hashWith(f -> ReflectionTestUtils.setField(f.profile, "region", "   "))).as("blank is null").isEqualTo(base);
    }

    // ---- snapshot JSON ---------------------------------------------------------------------------------

    @Test void writtenSnapshotHasTheB135ShapeAndParsesBack() {
        Fixture f = fixture();
        ProductDescriptionInputs inputs = inputs(f);
        ProductDescriptionSnapshot snapshot = snapshot(f, inputs);
        JsonNode root = JSON.readTree(snapshot.write());

        assertThat(root.get("schemaVersion").intValue()).isEqualTo(1);
        assertThat(root.get("purpose").asString()).isEqualTo("PRODUCT_DESCRIPTION");
        assertThat(root.get("target").toString()).isEqualTo("{\"contentDocumentId\":\"20\",\"currentRevisionId\":\"100\","
                + "\"expectedDocumentVersion\":\"3\",\"productId\":\"12\",\"workProjectId\":\"31\"}");
        assertThat(root.at("/sources/product/id").asString()).isEqualTo("12");
        assertThat(root.at("/sources/product/version").asString()).isEqualTo("7");
        assertThat(root.at("/sources/product/values/price").asString()).isEqualTo("38000");
        assertThat(root.at("/sources/creatorProfile/values/activityYears").isIntegralNumber()).isTrue();
        assertThat(root.at("/sources/workProject/version").asString()).isEqualTo("4");
        assertThat(root.at("/sources/brandDocument").toString()).isEqualTo("{\"body\":\"브랜드 문서 본문\",\"resultId\":\"88\",\"version\":2}");
        assertThat(root.get("inputHash").asString()).isEqualTo(inputs.inputHash());

        ProductDescriptionSnapshot parsed = ProductDescriptionSnapshot.parse(snapshot.write());
        assertThat(parsed).isEqualTo(snapshot);
    }

    @Test void emptyDocumentHasNoCurrentRevision() {
        Fixture f = fixture();
        ReflectionTestUtils.setField(f.document, "currentRevisionId", null);
        ReflectionTestUtils.setField(f.document, "version", 0L);
        ProductDescriptionSnapshot snapshot = snapshot(f, inputs(f));
        assertThat(JSON.readTree(snapshot.write()).at("/target/currentRevisionId").isNull()).isTrue();
        assertThat(ProductDescriptionSnapshot.parse(snapshot.write()).target().currentRevisionId()).isNull();
    }

    /** MySQL stores JSON with its own key order and spacing; the values, and so the hash, are unchanged. */
    @Test void reformattedStoredJsonParsesToTheSameSnapshot() {
        Fixture f = fixture();
        ProductDescriptionSnapshot snapshot = snapshot(f, inputs(f));
        String pretty = JSON.writerWithDefaultPrettyPrinter().writeValueAsString(reverseTree(JSON.readTree(snapshot.write())));
        assertThat(pretty).isNotEqualTo(snapshot.write());
        assertThat(ProductDescriptionSnapshot.parse(pretty)).isEqualTo(snapshot);
    }

    @Test void snapshotOfAnotherProductOrWorkIsRejected() {
        Fixture f = fixture();
        ProductDescriptionInputs inputs = inputs(f);
        Product other = new Product(f.profile, f.product.content(), "snapshot-test-product-02", "a".repeat(64), T0);
        ReflectionTestUtils.setField(other, "productId", 13L);
        ReflectionTestUtils.setField(other, "version", 0L);
        ProductDescriptionInputs otherProduct = new ProductDescriptionInputs(ProductDescriptionInputs.product(other),
                inputs.creatorProfile(), inputs.workProject(), inputs.brandDocument());
        assertThatIllegalArgumentException().isThrownBy(() -> ProductDescriptionSnapshot.of(f.document, otherProduct));
        ProductDescriptionInputs otherWork = new ProductDescriptionInputs(inputs.product(), inputs.creatorProfile(),
                new ProductDescriptionInputs.Source(32L, 0L, inputs.workProject().values()), inputs.brandDocument());
        assertThatIllegalArgumentException().isThrownBy(() -> ProductDescriptionSnapshot.of(f.document, otherWork));
        assertThat(ProductDescriptionSnapshot.of(f.document, inputs).target().productId()).isEqualTo(12L);
    }

    @Test void damagedOrUnsupportedSnapshotsAreNeverReadAsValid() {
        Fixture f = fixture();
        String valid = snapshot(f, inputs(f)).write();

        rejects("not JSON", "{\"schemaVersion\":1,");
        rejects("JSON array", "[]");
        rejects("other schema version", edit(valid, root -> root.put("schemaVersion", 2)));
        rejects("schema version as text", edit(valid, root -> root.put("schemaVersion", "1")));
        rejects("other purpose", edit(valid, root -> root.put("purpose", "FUNDING_STORY")));
        rejects("missing key", edit(valid, root -> root.remove("inputHash")));
        rejects("extra key", edit(valid, root -> root.put("additionalInstruction", "x")));
        rejects("missing value field", edit(valid, root -> ((ObjectNode) root.at("/sources/product/values")).remove("material")));
        rejects("extra value field", edit(valid, root -> ((ObjectNode) root.at("/sources/product/values")).put("features", "x")));
        rejects("number as text", edit(valid, root -> ((ObjectNode) root.at("/sources/creatorProfile/values")).put("activityYears", "30")));
        rejects("text as number", edit(valid, root -> ((ObjectNode) root.at("/sources/product/values")).put("name", 1)));
        rejects("price not a decimal string", edit(valid, root -> ((ObjectNode) root.at("/sources/product/values")).put("price", "38,000")));
        rejects("ID with leading zero", edit(valid, root -> ((ObjectNode) root.get("target")).put("contentDocumentId", "020")));
        rejects("target product differs", edit(valid, root -> ((ObjectNode) root.get("target")).put("productId", "13")));
        rejects("brand version 0", edit(valid, root -> ((ObjectNode) root.at("/sources/brandDocument")).put("version", 0)));
        rejects("value changed, hash kept", edit(valid, root -> ((ObjectNode) root.at("/sources/product/values")).put("material", "청동")));
        rejects("hash in upper case", edit(valid, root -> root.put("inputHash", root.get("inputHash").asString().toUpperCase())));
        rejects("hash of other values", edit(valid, root -> root.put("inputHash", "0".repeat(64))));
        rejects("null", "null");
    }

    @Test void parseFailuresDoNotEchoTheSnapshotText() {
        String secretLike = "{\"schemaVersion\":1,\"purpose\":\"작가 원문 문장\"}";
        assertThatIllegalStateException().isThrownBy(() -> ProductDescriptionSnapshot.parse(secretLike))
                .withMessageNotContaining("작가 원문 문장");
        assertThatIllegalStateException().isThrownBy(() -> ProductDescriptionSnapshot.parse("{\"작가 원문\""))
                .withMessageNotContaining("작가 원문");
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    private static final class Fixture {
        final CreatorProfile profile;
        final Product product;
        final WorkProject work;
        final ContentDocument document;
        BrandResult brand = new BrandResult(88L, 2, "브랜드 문서 본문");

        Fixture() {
            profile = instance(CreatorProfile.class);
            ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
            ReflectionTestUtils.setField(profile, "workshopName", " 놋 공방 ");
            ReflectionTestUtils.setField(profile, "creatorName", "김유기");
            ReflectionTestUtils.setField(profile, "workField", "유기");
            ReflectionTestUtils.setField(profile, "representativeWorks", "반상기");
            ReflectionTestUtils.setField(profile, "productionMethod", "  ");
            ReflectionTestUtils.setField(profile, "activityYears", 30);
            ReflectionTestUtils.setField(profile, "version", 5L);
            product = new Product(profile, new Product.Content("유기 그릇", "놋쇠", new BigDecimal("38000"), null, "방짜", null),
                    "snapshot-test-product-01", "a".repeat(64), T0);
            ReflectionTestUtils.setField(product, "productId", 12L);
            ReflectionTestUtils.setField(product, "version", 7L);
            work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "상세페이지",
                    "snapshot-test-work-0001", "b".repeat(64), T0);
            ReflectionTestUtils.setField(work, "workProjectId", 31L);
            ReflectionTestUtils.setField(work, "context", "선물용");
            ReflectionTestUtils.setField(work, "concept", "단정함");
            ReflectionTestUtils.setField(work, "step", 3);
            ReflectionTestUtils.setField(work, "version", 4L);
            document = ContentDocument.forProductDescription(work, product, T0);
            ReflectionTestUtils.setField(document, "contentDocumentId", 20L);
            ReflectionTestUtils.setField(document, "currentRevisionId", 100L);
            ReflectionTestUtils.setField(document, "version", 3L);
        }
    }

    private static Fixture fixture() {
        return new Fixture();
    }

    private static ProductDescriptionInputs inputs(Fixture f) {
        return new ProductDescriptionInputs(ProductDescriptionInputs.product(f.product),
                ProductDescriptionInputs.creatorProfile(f.profile), ProductDescriptionInputs.workProject(f.work), f.brand);
    }

    private static ProductDescriptionSnapshot snapshot(Fixture f, ProductDescriptionInputs inputs) {
        return ProductDescriptionSnapshot.of(f.document, inputs);
    }

    private static String hashWith(Consumer<Fixture> change) {
        Fixture f = fixture();
        change.accept(f);
        return inputs(f).inputHash();
    }

    private static void rejects(String what, String json) {
        assertThatIllegalStateException().as(what).isThrownBy(() -> ProductDescriptionSnapshot.parse(json));
    }

    private static String edit(String json, Consumer<ObjectNode> change) {
        ObjectNode root = (ObjectNode) JSON.readTree(json);
        change.accept(root);
        return JSON.writeValueAsString(root);
    }

    private static JsonNode reverseTree(JsonNode node) {
        if (!node.isObject()) return node;
        ObjectNode out = JSON.createObjectNode();
        List<String> names = new java.util.ArrayList<>();
        node.propertyNames().forEach(names::add);
        java.util.Collections.reverse(names);
        for (String name : names) out.set(name, reverseTree(node.get(name)));
        return out;
    }

    private static Map<String, Object> reverse(Map<String, Object> values) {
        List<String> keys = new java.util.ArrayList<>(values.keySet());
        java.util.Collections.reverse(keys);
        Map<String, Object> out = new LinkedHashMap<>();
        for (String key : keys) out.put(key, values.get(key));
        return out;
    }

    private static Map.Entry<String, Object> entry(String key, Object value) {
        return new java.util.AbstractMap.SimpleEntry<>(key, value);
    }

    private static <T> T instance(Class<T> type) {
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
