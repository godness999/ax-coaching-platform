package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.global.text.BlankText;
import java.nio.charset.StandardCharsets;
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
 * W2-3-2(API B14.5 결과 검증 1번 "형식"): 검토 모델의 메시지 본문을 {@link ContentReviewOutput}으로 엄격히 읽는다.
 *
 * <ul>
 *   <li>본문 전체가 JSON 객체 하나여야 한다. 빈 응답·공백만 있는 응답·잘못된 JSON·최상위 배열이나 값, 뒤따르는 토큰,
 *   Markdown 코드 펜스·설명문은 거절한다. 검토는 엄격 JSON Schema 구조화 출력을 요청하므로(B14.5 "제공자") W1 상품 소개글
 *   파서({@code BazeProductDescriptionOutput})와 달리 코드 펜스를 벗겨 주지 않는다.</li>
 *   <li>최상위는 정확히 {@code summary}·{@code missingInformation}·{@code factsToVerify}·{@code suggestions} 네 키, 제안은
 *   정확히 {@code originalText}·{@code replacementText}·{@code reason} 세 키다. 키 누락·추가 키(위치·순번·결정·version 같은
 *   서버 관리 필드 포함)·중복 키(모든 깊이)를 거절한다.</li>
 *   <li>{@code summary}와 제안의 세 필드는 JSON 문자열만, {@code missingInformation}·{@code factsToVerify}는 키가 반드시 있고 값은
 *   문자열 또는 {@code null}이다. 숫자·boolean·객체·배열을 문자열로 바꿔 받지 않는다. {@code suggestions}는 배열만(null 불가),
 *   원소는 객체만(null·값 불가) 받는다.</li>
 * </ul>
 *
 * <p>여기서는 형식만 본다. 개수·길이·빈 값·서로게이트·원문 위치·겹침·금지 표현은 mock 경로와 같은 규칙인
 * {@link ValidatedContentReview#validate}가 판정한다. 문자열은 그대로 옮기며 자르거나 정규화하지 않는다.
 *
 * <p>실패는 모두 {@code FAILED/INVALID_AI_OUTPUT}({@link AiJobFailure})이며 HTTP 요청 DTO의
 * 400·422({@code ApiException})와 섞지 않는다. 오류 문구는 고정 문장이고 모델 응답·원문을 싣지 않는다.
 *
 * <p>BAZE HTTP 응답 envelope의 책임(전체 본문 1 MiB 초과, {@code finish_reason=length}, {@code refusal}, 메시지 본문 없음)은
 * 공통 {@code BazeChatClient}가 이 파서보다 먼저 맡는다(W2-3-4에서 연결). 그래도 이 파서를 직접 부르는 경로가 같은 상한을
 * 넘지 않도록 본문 1 MiB 상한을 한 번 더 둔다.
 */
final class ContentReviewOutputParser {
    /** API 4.2 "응답 본문 1 MiB". 메시지 본문만으로 이 상한을 넘으면 읽지 않고 거절한다. */
    static final int MAX_CONTENT_BYTES = 1024 * 1024;
    /** 같은 키가 두 번 나오거나 객체 뒤에 토큰이 더 있으면 오류를 내는 엄격 파서(검토 스냅샷 파서와 같은 설정). */
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    /** B14.5 최상위 키. */
    static final Set<String> ROOT_KEYS = Set.of("summary", "missingInformation", "factsToVerify", "suggestions");
    /** B14.5 제안 키. 위치·순번은 서버가 계산하므로 들어 있으면 거절한다. */
    static final Set<String> SUGGESTION_KEYS = Set.of("originalText", "replacementText", "reason");

    private ContentReviewOutputParser() {}

    /**
     * 모델 메시지 본문을 검증 전 출력으로 읽는다.
     *
     * @throws AiJobFailure 형식이 B14.5와 다르면 {@code INVALID_AI_OUTPUT}
     */
    static ContentReviewOutput parse(String content) {
        if (content == null || BlankText.isBlank(content)) throw ValidatedContentReview.invalid(ValidatedContentReview.EMPTY_RESPONSE);
        if (tooLarge(content)) throw ValidatedContentReview.invalid(ValidatedContentReview.TOO_LARGE);
        JsonNode root;
        try {
            root = JSON.readTree(content);
        } catch (JacksonException e) {
            // 원인 문구에는 응답 일부가 들어갈 수 있으므로 고정 문장만 남긴다.
            throw format();
        }
        requireKeys(root, ROOT_KEYS);
        String summary = string(root.get("summary"));
        String missingInformation = nullableString(root.get("missingInformation"));
        String factsToVerify = nullableString(root.get("factsToVerify"));
        JsonNode array = root.get("suggestions");
        if (!array.isArray()) throw format();
        List<ContentReviewOutput.Suggestion> suggestions = new ArrayList<>(array.size());
        for (JsonNode node : array) {
            requireKeys(node, SUGGESTION_KEYS);
            suggestions.add(new ContentReviewOutput.Suggestion(string(node.get("originalText")),
                    string(node.get("replacementText")), string(node.get("reason"))));
        }
        return new ContentReviewOutput(summary, missingInformation, factsToVerify, suggestions);
    }

    /** UTF-16 코드 단위 하나는 UTF-8 1바이트 이상이므로 길이로 먼저 거르고, 그 안이면 실제 바이트 수를 잰다. */
    private static boolean tooLarge(String content) {
        return content.length() > MAX_CONTENT_BYTES
                || content.getBytes(StandardCharsets.UTF_8).length > MAX_CONTENT_BYTES;
    }

    /** 객체이고 키 집합이 정확히 {@code keys}인지 확인한다(누락·추가 모두 거절). */
    private static void requireKeys(JsonNode node, Set<String> keys) {
        if (node == null || !node.isObject()) throw format();
        Set<String> present = new HashSet<>();
        node.propertyNames().forEach(present::add);
        if (!present.equals(keys)) throw format();
    }

    /** JSON 문자열만 받는다(null·숫자·boolean·객체·배열 거절). */
    private static String string(JsonNode node) {
        if (node == null || !node.isString()) throw format();
        return node.asString();
    }

    /** 키는 이미 있음을 확인했으므로 JSON {@code null}이면 null, 문자열이면 그대로, 그 밖의 형식은 거절한다. */
    private static String nullableString(JsonNode node) {
        if (node != null && node.isNull()) return null;
        return string(node);
    }

    /** 형식 오류의 고정 실패. */
    private static AiJobFailure format() {
        return ValidatedContentReview.invalid(ValidatedContentReview.FORMAT);
    }
}
