package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.writing.entity.ContentRevision;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * API B13.5 "결과 검증", the one final check of every product description draft (mock and BAZE alike, applied by
 * {@link ProductDescriptionGenerators#generate}). A violation is {@code FAILED/INVALID_AI_OUTPUT} with a fixed,
 * client-safe message; the generated text is never echoed or logged.
 * <ul>
 *   <li>title and body are strings without unpaired surrogates (utf8mb4 could not store them);</li>
 *   <li>after ECMAScript {@code trim} ({@link BlankText#trim}, the frontend rule) the title is 1~{@value #TITLE_MAX}
 *   and the body 1~{@value #BODY_MAX} UTF-16 code units; the stored draft stays exactly as generated — trimming is
 *   only for measuring — so the untrimmed title must also fit {@code content_revision.title}
 *   ({@value ContentRevision#TITLE_MAX_LENGTH});</li>
 *   <li>each {@linkplain #GUARDED_TERMS guarded term} found in the title or body must occur verbatim in at least one
 *   snapshot {@code values} text or the {@code brandDocument.body}. Text is compared in Unicode NFC so a decomposed
 *   Hangul spelling neither slips through nor counts as missing. This is the contract's minimum defence: a term
 *   found in the input proves nothing about its truth, and the author still reviews the draft before confirming.</li>
 * </ul>
 *
 * <p>W2-3-2(API B14.5 "{@code GUARDED_TERMS}·NFC 대조 방식은 재사용한다"): coaching의 검토 결과 검증이 같은 금지 표현
 * 목록·근거 범위·NFC 비교·서로게이트 판정을 쓰도록 {@link #GUARDED_TERMS}, {@link #sources}, {@link #nfc},
 * {@link #hasUnpairedSurrogate}만 공개한다. 상품 소개글 검증({@link #validate})과 그 상한·문구는 공개하지 않으며 W1 동작은
 * 바뀌지 않는다(의존 방향 coaching → writing).
 */
public final class ProductDescriptionOutputRules {
    static final int TITLE_MAX = 100;
    static final int BODY_MAX = 3_000;
    /**
     * Exactly the B13.5 list (WU-04); changing it is a contract change and a new prompt version.
     * 검토(B14.5 7번)도 같은 목록을 쓰므로 공개한다(목록을 바꾸면 생성·검토 프롬프트 버전을 함께 올린다, B14.5.1).
     */
    public static final List<String> GUARDED_TERMS = List.of("명장", "무형문화재", "수상", "특허", "인증", "효능", "%");

    private ProductDescriptionOutputRules() {}

    /**
     * Returns {@code draft} unchanged when it passes every rule.
     *
     * @throws AiJobFailure INVALID_AI_OUTPUT otherwise
     */
    static GeneratedProductDescription validate(ProductDescriptionInputs inputs, GeneratedProductDescription draft) {
        if (draft == null) throw invalid("AI 응답 형식이 맞지 않아요.");
        String title = draft.title();
        String body = draft.body();
        if (hasUnpairedSurrogate(title) || hasUnpairedSurrogate(body)) throw invalid("AI 응답 형식이 맞지 않아요.");

        int titleLength = BlankText.trim(title).length();
        if (titleLength == 0) throw invalid("소개글 제목이 비어 있어요.");
        if (titleLength > TITLE_MAX || title.length() > ContentRevision.TITLE_MAX_LENGTH) {
            throw invalid("소개글 제목이 너무 길어요.");
        }
        int bodyLength = BlankText.trim(body).length();
        if (bodyLength == 0) throw invalid("소개글 본문이 비어 있어요.");
        if (bodyLength > BODY_MAX) throw invalid("소개글 본문이 너무 길어요.");

        requireGroundedTerms(inputs, title, body);
        return draft;
    }

    private static void requireGroundedTerms(ProductDescriptionInputs inputs, String title, String body) {
        // title and body are checked separately so a term is never formed across their boundary
        String normalTitle = nfc(title);
        String normalBody = nfc(body);
        List<String> sources = null;
        for (String term : GUARDED_TERMS) {
            if (!normalTitle.contains(term) && !normalBody.contains(term)) continue;
            if (sources == null) sources = sources(inputs);
            if (sources.stream().noneMatch(source -> source.contains(term))) {
                throw invalid("작가님 자료에 없는 표현(명장·수상·인증·효능·비율 등)이 들어 있어요.");
            }
        }
    }

    /**
     * Every snapshot {@code values} text and the brand result body, NFC; each compared on its own.
     * 출처 행의 ID·version·결과 ID·해시와 JSON 키는 넣지 않는다(문자열 값과 브랜드 본문만 근거). 검토 검증이 같은 근거 범위를
     * 쓰도록 공개하며, 호출자가 바꾸지 못하게 변경 불가 목록을 돌려준다.
     */
    public static List<String> sources(ProductDescriptionInputs inputs) {
        List<String> sources = new ArrayList<>();
        addValues(sources, inputs.product().values());
        addValues(sources, inputs.creatorProfile().values());
        addValues(sources, inputs.workProject().values());
        if (inputs.brandDocument() != null) sources.add(nfc(inputs.brandDocument().body()));
        return List.copyOf(sources);
    }

    private static void addValues(List<String> sources, Map<String, Object> values) {
        for (Object value : values.values()) {
            if (value instanceof String text) sources.add(nfc(text));
        }
    }

    /** 금지 표현 비교 전용 NFC 정규화. 저장 문자열·원문 위치에는 쓰지 않는다(검토 검증과 공유하려고 공개). */
    public static String nfc(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC);
    }

    /** 짝 없는 UTF-16 상위·하위 서로게이트가 있으면 true(utf8mb4로 저장할 수 없음). 검토 검증과 공유하려고 공개한다. */
    public static boolean hasUnpairedSurrogate(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(++i))) return true;
            } else if (Character.isLowSurrogate(c)) {
                return true;
            }
        }
        return false;
    }

    static AiJobFailure invalid(String message) {
        return new AiJobFailure(AiJobErrorCode.INVALID_AI_OUTPUT, message);
    }
}
