package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates generated candidates before anything is stored (API 4.2, ERD 4.25). Any violation is
 * FAILED/INVALID_AI_OUTPUT and the existing bundle, selection, edits and approval stay as they were:
 * <ul>
 *   <li>exactly 3 candidates; title 1~100 and original text 1~2,000 characters (not blank); summary and
 *   reason ≤ 300, evidence ≤ 500; no unpaired surrogates (utf8mb4);</li>
 *   <li>DESIGN attributes follow the per-item schema exactly (no other keys); DIRECTION/BRAND have none.</li>
 * </ul>
 * Messages are fixed, client-safe sentences; generated text is never echoed.
 */
public final class ChoiceCandidateValidator {
    private static final Pattern COLOR = Pattern.compile("#[0-9A-F]{6}");

    private ChoiceCandidateValidator() {}

    public static void validate(ChoiceItemKey key, List<GeneratedCandidate> candidates) {
        if (candidates == null || candidates.size() != 3) throw invalid("후보가 3개가 아니에요.");
        for (GeneratedCandidate c : candidates) {
            if (c == null) throw invalid("빈 후보가 있어요.");
            requireText(c.title(), 100, "후보 이름이 비었거나 너무 길어요.");
            requireText(c.text(), 2_000, "후보 문장이 비었거나 너무 길어요.");
            optionalText(c.summary(), 300, "후보 요약이 너무 길어요.");
            optionalText(c.reason(), 300, "후보 이유가 너무 길어요.");
            optionalText(c.evidence(), 500, "후보 근거가 너무 길어요.");
            if (key.getGroup() == ChoiceItemGroup.DESIGN) {
                if (c.attributes() == null || !validAttributes(key, c.attributes())) {
                    throw invalid("디자인 후보의 속성이 맞지 않아요.");
                }
            } else if (c.attributes() != null) {
                throw invalid("이 항목의 후보에는 속성이 없어야 해요.");
            }
        }
    }

    private static boolean validAttributes(ChoiceItemKey key, Map<String, Object> a) {
        return switch (key) {
            case DESIGN_PALETTE -> a.keySet().equals(Set.of("swatches"))
                    && a.get("swatches") instanceof List<?> swatches && swatches.size() >= 2 && swatches.size() <= 6
                    && swatches.stream().allMatch(s -> s instanceof String color && COLOR.matcher(color).matches());
            case DESIGN_TYPOGRAPHY -> a.keySet().equals(Set.of("typeFamily", "typeDetail"))
                    && oneOf(a.get("typeFamily"), "sans", "bold", "serif") && shortText(a.get("typeDetail"));
            case DESIGN_LOGO -> a.keySet().equals(Set.of("symbol", "symbolDetail"))
                    && oneOf(a.get("symbol"), "orbit", "frame", "stack") && shortText(a.get("symbolDetail"));
            case DESIGN_FORMAT -> a.keySet().equals(Set.of("ratioPreview", "layout"))
                    && shortText(a.get("ratioPreview")) && intIn(a.get("layout"), 0, 2);
            case DESIGN_STYLE -> a.keySet().equals(Set.of("style")) && a.get("style") instanceof Map<?, ?> style
                    && style.keySet().equals(Set.of("radius", "gap", "padding"))
                    && intIn(style.get("radius"), 0, 64) && intIn(style.get("gap"), 0, 64)
                    && intIn(style.get("padding"), 0, 96);
            default -> false;
        };
    }

    private static boolean oneOf(Object value, String... allowed) {
        return value instanceof String s && List.of(allowed).contains(s);
    }

    private static boolean shortText(Object value) {
        return value instanceof String s && !s.isEmpty() && s.length() <= 100 && !hasUnpairedSurrogate(s);
    }

    private static boolean intIn(Object value, long min, long max) {
        long n;
        if (value instanceof Integer i) n = i;
        else if (value instanceof Long l) n = l;
        else return false;
        return n >= min && n <= max;
    }

    private static void requireText(String value, int max, String message) {
        if (value == null || BlankText.isBlank(value) || value.length() > max || hasUnpairedSurrogate(value)) {
            throw invalid(message);
        }
    }

    private static void optionalText(String value, int max, String message) {
        if (value != null && (value.length() > max || hasUnpairedSurrogate(value))) throw invalid(message);
    }

    static boolean hasUnpairedSurrogate(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(++i))) return true;
            } else if (Character.isLowSurrogate(c)) return true;
        }
        return false;
    }

    private static AiJobFailure invalid(String message) {
        return new AiJobFailure(AiJobErrorCode.INVALID_AI_OUTPUT, message);
    }
}
