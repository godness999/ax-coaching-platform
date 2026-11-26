package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.global.text.BlankText;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * {@code ai.provider=mock} for product descriptions (API B13.5): {@code modelName='depth-template-v1'},
 * {@code promptVersion='product-description-template-v1'}, no external call and no billing
 * ({@code AiJob.simulated=true}, ‘모의 생성’). {@code ai.mock-delay} adds a simulated latency.
 *
 * <p>The draft is a fixed arrangement of the snapshot values only — nothing is read from the database and no
 * sentence states anything the author did not enter:
 * <ul>
 *   <li>title: the product name (trimmed) when it is 1~{@value ProductDescriptionOutputRules#TITLE_MAX} characters,
 *   otherwise the neutral {@value #FALLBACK_TITLE};</li>
 *   <li>body, in this order: an opening line with the workshop name and product name; the product's material,
 *   production method, size and price; the product description; the work draft's context and concept; the
 *   creator's name, field, representative works, production method, region and activity years. Every value is
 *   quoted verbatim (trimmed) after a fixed label, a null value leaves its line out (no price, size or years are
 *   ever made up), the price is the stored integer with digit grouping and "원", the years the stored integer.</li>
 * </ul>
 * The fixed labels contain none of the guarded terms. When the body would exceed
 * {@value ProductDescriptionOutputRules#BODY_MAX} characters, whole lines that do not fit are left out in the order
 * above (a value is never cut). Author text is only quoted, never interpreted. The work type code, the brand
 * document body (long composed text) and fields outside the snapshot are not used.
 */
@Component
class MockProductDescriptionGenerator implements ProductDescriptionGenerator {
    static final String MODEL_NAME = "depth-template-v1";
    static final String PROMPT_VERSION = "product-description-template-v1";
    static final String FALLBACK_TITLE = "상품 소개";

    private final AiProperties properties;

    MockProductDescriptionGenerator(AiProperties properties) {
        this.properties = properties;
    }

    @Override public String provider() { return AiJob.MOCK_PROVIDER; }

    @Override public String promptVersion() { return PROMPT_VERSION; }

    @Override public String currentModelName() { return MODEL_NAME; }

    @Override
    public GeneratedProductDescription generate(ProductDescriptionInputs inputs, String modelName) {
        simulateLatency();
        return compose(inputs);
    }

    /** The deterministic draft of {@code inputs} (see the class comment). */
    static GeneratedProductDescription compose(ProductDescriptionInputs inputs) {
        Map<String, Object> product = inputs.product().values();
        Map<String, Object> profile = inputs.creatorProfile().values();
        Map<String, Object> work = inputs.workProject().values();
        String name = text(product.get("name"));
        String workshop = text(profile.get("workshopName"));

        Body body = new Body(5);
        if (name != null) body.add(0, workshop == null ? name + "입니다." : workshop + "에서 만든 " + name + "입니다.");
        body.add(1, labeled("소재", product.get("material")));
        body.add(1, labeled("제작 방식", product.get("productionMethod")));
        body.add(1, labeled("크기", product.get("sizeDescription")));
        body.add(1, price(product.get("price")));
        body.add(2, text(product.get("description")));
        body.add(3, labeled("작업 배경", work.get("context")));
        body.add(3, labeled("구성 방향", work.get("concept")));
        body.add(4, labeled("만든 사람", profile.get("creatorName")));
        body.add(4, labeled("작업 분야", profile.get("workField")));
        body.add(4, labeled("대표 작품", profile.get("representativeWorks")));
        body.add(4, labeled("작가의 제작 방식", profile.get("productionMethod")));
        body.add(4, labeled("지역", profile.get("region")));
        body.add(4, profile.get("activityYears") instanceof Integer years ? "활동 기간: " + years + "년" : null);

        String title = name != null && name.length() <= ProductDescriptionOutputRules.TITLE_MAX ? name : FALLBACK_TITLE;
        return new GeneratedProductDescription(title, body.render(), AiJobUsage.NONE);
    }

    private static String labeled(String label, Object value) {
        String text = text(value);
        return text == null ? null : label + ": " + text;
    }

    private static String price(Object value) {
        String text = text(value);
        if (text == null) return null;
        return String.format(Locale.ROOT, "가격: %,d원", new BigDecimal(text).longValueExact());
    }

    /** Trimmed non-blank text, or null. */
    private static String text(Object value) {
        if (!(value instanceof String s)) return null;
        String trimmed = BlankText.trim(s);
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Paragraphs (blank line between) of lines; a line is added only while the whole body stays within the limit. */
    private static final class Body {
        private final List<List<String>> paragraphs = new ArrayList<>();

        Body(int count) {
            for (int i = 0; i < count; i++) paragraphs.add(new ArrayList<>());
        }

        void add(int paragraph, String line) {
            if (line == null) return;
            paragraphs.get(paragraph).add(line);
            if (render().length() > ProductDescriptionOutputRules.BODY_MAX) {
                List<String> lines = paragraphs.get(paragraph);
                lines.remove(lines.size() - 1);
            }
        }

        String render() {
            List<String> blocks = new ArrayList<>();
            for (List<String> lines : paragraphs) {
                if (!lines.isEmpty()) blocks.add(String.join("\n", lines));
            }
            return String.join("\n\n", blocks);
        }
    }

    private void simulateLatency() {
        long millis = properties.getMockDelay().toMillis();
        if (millis <= 0) return;
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiJobFailure(AiJobErrorCode.WORKER_INTERRUPTED, "준비가 중단되었어요. 다시 시도해 주세요.");
        }
    }
}
