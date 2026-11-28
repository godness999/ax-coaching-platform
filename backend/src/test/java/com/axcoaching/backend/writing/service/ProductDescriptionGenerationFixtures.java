package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.BrandResult;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.Source;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * DB-free inputs and jobs for the W1-3-3 generator tests. The values are test text written for these tests, not a
 * real creator's data.
 */
final class ProductDescriptionGenerationFixtures {
    static final Instant T0 = Instant.parse("2026-11-26T03:00:00Z");
    static final long JOB_ID = 701L;

    private ProductDescriptionGenerationFixtures() {}

    static Map<String, Object> product() {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("name", "유기 반상기");
        v.put("material", "놋쇠");
        v.put("sizeDescription", "지름 12cm");
        v.put("price", "38000");
        v.put("productionMethod", "방짜 기법으로 두드려 만듭니다");
        v.put("description", "매일 쓰는 밥그릇과 국그릇입니다.");
        return v;
    }

    static Map<String, Object> profile() {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("workshopName", "놋결 공방");
        v.put("creatorName", "김유기");
        v.put("workField", "유기");
        v.put("representativeWorks", "반상기, 수저");
        v.put("productionMethod", "방짜");
        v.put("region", "경기 안성");
        v.put("activityYears", 30);
        return v;
    }

    static Map<String, Object> work() {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("workType", "DETAIL_PAGE");
        v.put("title", "반상기 상세페이지");
        v.put("context", "명절 선물을 찾는 분들께");
        v.put("concept", "단정하고 차분하게");
        return v;
    }

    /** Only the name and the material; every optional value and the brand result are null. */
    static ProductDescriptionInputs minimal() {
        Map<String, Object> p = product();
        p.replaceAll((k, v) -> null);
        p.put("name", "유기 반상기");
        p.put("material", "놋쇠");
        Map<String, Object> c = profile();
        c.replaceAll((k, v) -> null);
        Map<String, Object> w = work();
        w.replaceAll((k, v) -> k.equals("workType") ? v : null);
        return inputs(p, c, w, null);
    }

    static ProductDescriptionInputs inputs() {
        return inputs(product(), profile(), work(), new BrandResult(88L, 2, "차분한 말투로 작품의 쓰임을 전합니다."));
    }

    static ProductDescriptionInputs inputs(Map<String, Object> product, Map<String, Object> profile,
                                           Map<String, Object> work, BrandResult brand) {
        return new ProductDescriptionInputs(new Source(12L, 7L, product), new Source(1L, 5L, profile),
                new Source(31L, 4L, work), brand);
    }

    static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
        Map<String, Object> copy = new LinkedHashMap<>(base);
        if (!copy.containsKey(key)) throw new IllegalArgumentException(key);
        copy.put(key, value);
        return copy;
    }

    static String snapshotJson(ProductDescriptionInputs inputs) {
        var target = new ProductDescriptionSnapshot.Target(20L, inputs.workProject().id(), inputs.product().id(), 3L, 100L);
        return new ProductDescriptionSnapshot(target, inputs, inputs.inputHash()).write();
    }

    static AiJob job(ProductDescriptionInputs inputs, String provider, String promptVersion, String model) {
        AiJob job = AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, inputs.product().id(),
                "019a52d0-0000-7000-8000-000000000701", "b".repeat(64), snapshotJson(inputs),
                ProductDescriptionSnapshot.SCHEMA_VERSION, promptVersion, provider, model, T0);
        ReflectionTestUtils.setField(job, "aiJobId", JOB_ID);
        return job;
    }
}
