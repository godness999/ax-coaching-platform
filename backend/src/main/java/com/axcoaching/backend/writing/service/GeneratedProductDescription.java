package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.service.AiJobUsage;
import java.util.Objects;

/**
 * W1-3 (API B13.5): one generated product description draft — title and body exactly as the provider returned
 * them (never trimmed, cut or rewritten; {@link ProductDescriptionOutputRules} only measures the trimmed text) —
 * and the provider's token counts ({@link AiJobUsage#NONE} for the mock). This is the result
 * {@code AiJobTarget.execute} hands to {@code apply} and {@code usage} (W1-3-4).
 */
record GeneratedProductDescription(String title, String body, AiJobUsage usage) {
    GeneratedProductDescription {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(body, "body");
        usage = usage == null ? AiJobUsage.NONE : usage;
    }
}
