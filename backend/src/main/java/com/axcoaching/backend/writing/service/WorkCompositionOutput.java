package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.writing.entity.WorkCompositionCandidate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W3-1 구성 제안의 출력 읽기와 공통 결과 검증(API B15.5 "결과 검증"). 위반은 결과 전체가
 * {@code FAILED/INVALID_AI_OUTPUT}이며 고정 문구만 남긴다(생성 문장은 메시지·로그에 넣지 않는다). 저장할 값은 앞뒤 공백을
 * 뺀 값이다.
 * <ul>
 *   <li>후보는 정확히 {@value #COUNT}개, 각 후보는 {@code title}·{@code text}·{@code reason} 문자열(짝 없는 서로게이트 금지);</li>
 *   <li>trim 뒤 제목 1~{@value WorkCompositionCandidate#TITLE_MAX}자, 본문 1~{@value #TEXT_MAX}자, 이유 0~
 *   {@value WorkCompositionCandidate#REASON_MAX}자(빈 이유는 null로 저장);</li>
 *   <li>세 본문은 서로 달라야 한다(같은 방향을 세 번 주지 않음);</li>
 *   <li>W1과 같은 금지 표현({@link ProductDescriptionOutputRules#GUARDED_TERMS})은 스냅샷 값·브랜드 문서에 그대로 있을 때만
 *   허용한다(NFC 비교).</li>
 * </ul>
 */
final class WorkCompositionOutput {
    static final int COUNT = 3;
    static final int TEXT_MAX = 1_000;
    private static final String FORMAT = "AI 응답 형식이 맞지 않아요.";
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final Set<String> CANDIDATE_KEYS = Set.of("title", "text", "reason");

    private WorkCompositionOutput() {}

    /** 검증을 통과한 저장용 후보(trim 완료, 빈 이유는 null). */
    record Validated(List<WorkCompositionProvider.Candidate> candidates, AiJobUsage usage) {}

    /**
     * BAZE 응답 본문: 정확히 키 {@code candidates} 하나인 JSON 객체, 그 값은 객체 배열이며 각 객체는 정확히 {@code title}·
     * {@code text}·{@code reason} 문자열이다. 전체를 감싼 코드 블록 하나는 허용한다(W1과 같은 규칙).
     */
    static WorkCompositionProvider.Result parse(String content, AiJobUsage usage) {
        if (content == null) throw ProductDescriptionOutputRules.invalid(FORMAT);
        JsonNode root;
        try {
            root = JSON.readTree(BazeProductDescriptionOutput.stripFence(content));
        } catch (JacksonException e) {
            throw ProductDescriptionOutputRules.invalid(FORMAT);
        }
        if (root == null || !root.isObject() || !keys(root).equals(Set.of("candidates"))
                || !root.get("candidates").isArray()) {
            throw ProductDescriptionOutputRules.invalid(FORMAT);
        }
        List<WorkCompositionProvider.Candidate> candidates = new ArrayList<>();
        for (JsonNode node : root.get("candidates")) {
            if (!node.isObject() || !keys(node).equals(CANDIDATE_KEYS) || !node.get("title").isString()
                    || !node.get("text").isString() || !node.get("reason").isString()) {
                throw ProductDescriptionOutputRules.invalid(FORMAT);
            }
            candidates.add(new WorkCompositionProvider.Candidate(node.get("title").asString(),
                    node.get("text").asString(), node.get("reason").asString()));
        }
        return new WorkCompositionProvider.Result(candidates, usage);
    }

    /** 모든 제공자 결과의 마지막 확인. */
    static Validated validate(ProductDescriptionInputs inputs, WorkCompositionProvider.Result result) {
        if (result == null || result.candidates() == null || result.candidates().size() != COUNT) {
            throw ProductDescriptionOutputRules.invalid("구성 후보는 3개여야 해요.");
        }
        List<WorkCompositionProvider.Candidate> cleaned = new ArrayList<>(COUNT);
        Set<String> texts = new HashSet<>();
        List<String> sources = null;
        for (WorkCompositionProvider.Candidate candidate : result.candidates()) {
            if (candidate == null || candidate.title() == null || candidate.text() == null) {
                throw ProductDescriptionOutputRules.invalid(FORMAT);
            }
            String title = BlankText.trim(candidate.title());
            String text = BlankText.trim(candidate.text());
            String reason = BlankText.blankToNull(BlankText.trim(candidate.reason()));
            if (ProductDescriptionOutputRules.hasUnpairedSurrogate(title)
                    || ProductDescriptionOutputRules.hasUnpairedSurrogate(text)
                    || (reason != null && ProductDescriptionOutputRules.hasUnpairedSurrogate(reason))) {
                throw ProductDescriptionOutputRules.invalid(FORMAT);
            }
            if (title.isEmpty() || text.isEmpty()) throw ProductDescriptionOutputRules.invalid("구성 후보가 비어 있어요.");
            if (title.length() > WorkCompositionCandidate.TITLE_MAX || text.length() > TEXT_MAX
                    || (reason != null && reason.length() > WorkCompositionCandidate.REASON_MAX)) {
                throw ProductDescriptionOutputRules.invalid("구성 후보가 너무 길어요.");
            }
            if (!texts.add(text)) throw ProductDescriptionOutputRules.invalid("서로 다른 구성 후보가 필요해요.");
            for (String term : ProductDescriptionOutputRules.GUARDED_TERMS) {
                boolean used = ProductDescriptionOutputRules.nfc(title).contains(term)
                        || ProductDescriptionOutputRules.nfc(text).contains(term)
                        || (reason != null && ProductDescriptionOutputRules.nfc(reason).contains(term));
                if (!used) continue;
                if (sources == null) sources = ProductDescriptionOutputRules.sources(inputs);
                if (sources.stream().noneMatch(source -> source.contains(term))) {
                    throw ProductDescriptionOutputRules.invalid("작가님 자료에 없는 표현(명장·수상·인증·효능·비율 등)이 들어 있어요.");
                }
            }
            cleaned.add(new WorkCompositionProvider.Candidate(title, text, reason));
        }
        return new Validated(List.copyOf(cleaned), result.usage());
    }

    private static Set<String> keys(JsonNode node) {
        Set<String> keys = new HashSet<>();
        node.propertyNames().forEach(keys::add);
        return keys;
    }
}
