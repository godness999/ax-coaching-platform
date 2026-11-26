package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * W1-3 (API B13.5): the stored values a product description draft is generated from, i.e. {@code sources} of
 * the {@code PRODUCT_DESCRIPTION} input snapshot, and their {@code inputHash}.
 *
 * <p>Each source carries its ID and version (recorded in the snapshot for tracing) and its {@code values}: exactly
 * the contract fields, in contract order, as decimal strings for money and as stored text otherwise. Blank-only
 * text is null (API 3.7; the write paths already store it so, {@link BlankText#blankToNull} only makes the rule
 * hold for every row); any other text is kept exactly, without trimming. Fields the contract leaves out
 * ({@code features}, {@code careInstructions}, {@code verificationStatus}, {@code regionCode},
 * {@code referenceLink}, {@code careerDescription}, {@code introduction}, {@code step}, {@code status}) are never
 * read into a value map.
 *
 * <p>{@link #inputHash()} is the SHA-256 of the canonical JSON (API 3.6: sorted keys, no whitespace, UTF-8,
 * {@code null} literal) of exactly
 * <pre>{"brandDocument":{"resultId":"88"|null},"creatorProfile":{"values":{…}},"product":{"values":{…}},
 * "workProject":{"values":{…}}}</pre>
 * IDs, versions (source, document and result version numbers), the brand body, timestamps and job state are not
 * in it: a save that changes none of the values keeps the hash, and the brand body is identified by its
 * immutable result version ID. This one method is the comparison base of {@code ContentRevision.sourceChanged}
 * and, later, of {@code AiJob.sourceChanged} and the result-apply check (B13.6).
 */
public record ProductDescriptionInputs(Source product, Source creatorProfile, Source workProject,
                                       BrandResult brandDocument) {
    /** B13.5 {@code product} value fields, in contract order. */
    public static final List<String> PRODUCT_FIELDS = List.of("name", "material", "sizeDescription", "price",
            "productionMethod", "description");
    /** B13.5 {@code creatorProfile} value fields, in contract order. */
    public static final List<String> PROFILE_FIELDS = List.of("workshopName", "creatorName", "workField",
            "representativeWorks", "productionMethod", "region", "activityYears");
    /** B13.5 {@code workProject} value fields, in contract order. */
    public static final List<String> WORK_FIELDS = List.of("workType", "title", "context", "concept");

    public ProductDescriptionInputs {
        Objects.requireNonNull(product, "product");
        Objects.requireNonNull(creatorProfile, "creatorProfile");
        Objects.requireNonNull(workProject, "workProject");
        requireFields(product, PRODUCT_FIELDS, "product");
        requireFields(creatorProfile, PROFILE_FIELDS, "creatorProfile");
        requireFields(workProject, WORK_FIELDS, "workProject");
    }

    /**
     * One source row: ID, version and the contract values (unmodifiable, insertion order kept, null allowed).
     * Value types are String or null, plus Integer or null for {@code activityYears}.
     */
    public record Source(long id, long version, Map<String, Object> values) {
        public Source {
            if (id < 1) throw new IllegalArgumentException("source ID must be >= 1");
            if (version < 0) throw new IllegalArgumentException("source version must be >= 0");
            values = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(values, "values")));
        }
    }

    /**
     * The latest confirmed {@code BRAND_DOCUMENT} result version (the document's confirmed pointer target, not
     * the highest number): its {@code resultId} (content_revision ID), result version number and body.
     */
    public record BrandResult(long resultId, int version, String body) {
        public BrandResult {
            if (resultId < 1) throw new IllegalArgumentException("result ID must be >= 1");
            if (version < 1) throw new IllegalArgumentException("result version must be >= 1");
            Objects.requireNonNull(body, "body");
        }
    }

    /** {@code sources.product} from the product row (its current stored content). */
    public static Source product(Product product) {
        Product.Content content = product.content();
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", text(content.name()));
        values.put("material", text(content.material()));
        values.put("sizeDescription", text(content.sizeDescription()));
        values.put("price", DecimalStrings.money(content.price()));
        values.put("productionMethod", text(content.productionMethod()));
        values.put("description", text(content.description()));
        return new Source(product.getProductId(), product.getVersion(), values);
    }

    /** {@code sources.creatorProfile}: the 7 contract fields; {@code activityYears} is the stored integer. */
    public static Source creatorProfile(CreatorProfile profile) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("workshopName", text(profile.getWorkshopName()));
        values.put("creatorName", text(profile.getCreatorName()));
        values.put("workField", text(profile.getWorkField()));
        values.put("representativeWorks", text(profile.getRepresentativeWorks()));
        values.put("productionMethod", text(profile.getProductionMethod()));
        values.put("region", text(profile.getRegion()));
        values.put("activityYears", profile.getActivityYears());
        return new Source(profile.getCreatorProfileId(), profile.getVersion(), values);
    }

    /** {@code sources.workProject}: type and the author's text, never {@code step}/{@code status}. */
    public static Source workProject(WorkProject work) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("workType", work.getWorkType().name());
        values.put("title", text(work.getTitle()));
        values.put("context", text(work.getContext()));
        values.put("concept", text(work.getConcept()));
        return new Source(work.getWorkProjectId(), work.getVersion(), values);
    }

    /** B13.5 {@code inputHash}: 64 lowercase hex characters (see the class comment for the exact input). */
    public String inputHash() {
        Map<String, Object> brand = new LinkedHashMap<>();
        brand.put("resultId", brandDocument == null ? null : DecimalStrings.id(brandDocument.resultId()));
        return CanonicalJson.sha256Hex(Map.of(
                "product", Map.of("values", product.values()),
                "creatorProfile", Map.of("values", creatorProfile.values()),
                "workProject", Map.of("values", workProject.values()),
                "brandDocument", brand));
    }

    private static String text(String stored) {
        return BlankText.blankToNull(stored);
    }

    private static void requireFields(Source source, List<String> fields, String name) {
        if (!source.values().keySet().equals(new LinkedHashSet<>(fields))) {
            throw new IllegalArgumentException(name + " values must be exactly " + fields);
        }
    }
}
