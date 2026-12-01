package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.writing.service.ProductDescriptionOutputRules;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * W2-3-2(API B14.5 결과 검증 1~7번·B14.5.1): 모든 검토 제공자(mock·BAZE)에 공통인 결과 검증을 통과한 <b>검증 완료</b> 검토.
 *
 * <p>이 클래스의 인스턴스는 {@link #validate}·{@link #validateJson} 두 정적 팩터리로만 만들어진다(생성자는 private). 그래서
 * 결과 적용(W2-3-5)이 이 타입을 받으면 mock이 직접 만든 출력이든 BAZE 응답이든 같은 규칙을 반드시 거쳤다. 만든 뒤에는 필드와
 * 제안 목록을 바꿀 수 없다.
 *
 * <p>규칙(하나라도 어기면 결과 전체가 {@code FAILED/INVALID_AI_OUTPUT}, 아무것도 고치거나 버리지 않음, RU-02):
 * <ol>
 *   <li>형식: {@code suggestions}는 null이 아닌 목록, 원소는 null이 아니다(JSON 경로는 {@link ContentReviewOutputParser}가 키·형식을
 *   먼저 본다). 제안은 0~{@value #MAX_SUGGESTIONS}개.</li>
 *   <li>모든 문자열에 짝 없는 UTF-16 서로게이트가 없어야 한다({@link ProductDescriptionOutputRules#hasUnpairedSurrogate}).</li>
 *   <li>필수 문구({@code summary}·{@code originalText}·{@code replacementText}·{@code reason}): null 불가, ECMAScript trim 뒤
 *   비어 있지 않음({@link BlankText}). 선택 문구({@code missingInformation}·{@code factsToVerify}): null 허용, 공백만이면 null로
 *   정규화(API 3.7). 길이는 trim 뒤 빈 값을 판정한 다음 <b>저장할 원래 문자열</b>로 {@value #TEXT_MAX_LENGTH} UTF-16 코드 단위와
 *   UTF-8 {@value #TEXT_MAX_UTF8_BYTES}바이트 이하인지 잰다(B14.5.1). 앞뒤 공백·줄바꿈은 그대로 저장한다.</li>
 *   <li>{@code replacementText}는 {@code originalText}와 정확히 같으면 안 된다. 빈 대체 문장(삭제 제안)은 3번에서 거절된다(RU-03).</li>
 *   <li>위치: {@code originalText}가 스냅샷 {@code text.body}에 겹치는 출현까지 세어 정확히 한 번 나와야 하며, 그 위치가
 *   {@code [startOffset, endOffset)}(0 기반 UTF-16, 끝 제외)다. NFC·trim·대소문자·줄바꿈 정규화 없이 저장 문자열 그대로 비교한다.</li>
 *   <li>제안 범위가 서로 겹치면(같은 범위·일부 겹침·포함) 실패, 맞닿음({@code 앞.end == 뒤.start})은 허용한다.</li>
 *   <li>{@code sequenceNo}는 모델 순서가 아니라 {@code startOffset} 오름차순으로 서버가 1부터 매긴다.</li>
 *   <li>금지 표현: {@link ProductDescriptionOutputRules#GUARDED_TERMS} 가운데 {@code replacementText}에 든 표현은 그 제안의
 *   {@code originalText}나 스냅샷 출처 값·{@code brandDocument.body}({@link ProductDescriptionOutputRules#sources}, W1과 같은 근거
 *   범위·NFC 비교) 가운데 하나에 있어야 한다. 같은 본문의 다른 문장, 검토 원문 제목, 출처의 키·ID·version·해시는 근거가 아니다.
 *   {@code summary}·{@code missingInformation}·{@code factsToVerify}·{@code reason}에는 이 검사를 하지 않는다(사실 확인을 요청하는
 *   문장, B14.5 7번). 이 검사는 최소 방어선이며 통과가 사실 확인을 뜻하지 않는다.</li>
 * </ol>
 *
 * <p>실패 문구는 {@code ai_job.error_message}에 저장될 고정 문장이며 원문·AI 출력·작가 값을 싣지 않는다. 스냅샷이 없거나
 * 서버가 계산한 위치가 서로게이트 쌍을 가르는 등 출력이 아닌 서버 쪽 결함은 {@code INVALID_AI_OUTPUT}으로 바꾸지 않고
 * {@link NullPointerException}·{@link IllegalStateException}으로 둔다.
 */
public final class ValidatedContentReview {
    /** B14.5.1 제안 수 상한(스키마 {@code maxItems: 3}, DB 순번 CHECK 1~3). */
    public static final int MAX_SUGGESTIONS = 3;
    /** B14.5.1 검토 문구 하나의 UTF-16 코드 단위 상한. */
    public static final int TEXT_MAX_LENGTH = 5_000;
    /** B14.5.1 검토 문구 하나의 UTF-8 바이트 상한. */
    public static final int TEXT_MAX_UTF8_BYTES = 60_000;

    /** 실패 문구: JSON·키·형식 오류, null 필드·원소, 짝 없는 서로게이트. */
    static final String FORMAT = "AI 검토 결과 형식이 맞지 않아요.";
    /** 실패 문구: 빈 응답. */
    static final String EMPTY_RESPONSE = "AI 검토 결과가 비어 있어요.";
    /** 실패 문구: 메시지 본문 1 MiB 초과. */
    static final String TOO_LARGE = "AI 검토 결과가 너무 커요.";
    /** 실패 문구: 필수 문구가 trim 뒤 비어 있음(빈 대체 문장 포함). */
    static final String BLANK = "AI 검토 문구가 비어 있어요.";
    /** 실패 문구: 길이·바이트 상한 초과. */
    static final String TOO_LONG = "AI 검토 문구가 너무 길어요.";
    /** 실패 문구: 제안 4개 이상. */
    static final String TOO_MANY = "AI 검토 제안이 너무 많아요.";
    /** 실패 문구: 바꾸지 않는 제안. */
    static final String UNCHANGED = "AI 검토 제안이 원문과 같아요.";
    /** 실패 문구: 원문에 없거나 두 번 이상 나오는 {@code originalText}. */
    static final String NOT_LOCATED = "AI 검토 제안이 원문과 맞지 않아요.";
    /** 실패 문구: 제안 범위 겹침. */
    static final String OVERLAP = "AI 검토 제안끼리 원문 범위가 겹쳐요.";
    /** 실패 문구: 근거 없는 금지 표현. W1 문구와 같은 안내. */
    static final String UNGROUNDED = "작가님 자료에 없는 표현(명장·수상·인증·효능·비율 등)이 검토 제안에 들어 있어요.";

    private final String summary;
    private final String missingInformation;
    private final String factsToVerify;
    private final List<Suggestion> suggestions;

    /**
     * 검증 완료 제안 하나. 순번과 위치는 서버가 계산한 값이며 모델이 정하지 않는다.
     *
     * @param sequenceNo 원문 위치 순 1부터의 순번
     * @param originalText 원문 부분(저장 문자열 그대로)
     * @param replacementText 대체 문장(그대로)
     * @param reason 이유(그대로)
     * @param startOffset 원문 본문의 0 기반 UTF-16 시작(포함)
     * @param endOffset 원문 본문의 0 기반 UTF-16 끝(제외)
     */
    public record Suggestion(int sequenceNo, String originalText, String replacementText, String reason,
                             int startOffset, int endOffset) {
        /** 위치·순번의 기본 불변조건. 위반은 서버 결함이므로 {@link IllegalArgumentException}이다. */
        public Suggestion {
            Objects.requireNonNull(originalText, "originalText");
            Objects.requireNonNull(replacementText, "replacementText");
            Objects.requireNonNull(reason, "reason");
            if (sequenceNo < 1 || sequenceNo > MAX_SUGGESTIONS) throw new IllegalArgumentException("sequenceNo");
            if (startOffset < 0 || endOffset <= startOffset || endOffset - startOffset != originalText.length()) {
                throw new IllegalArgumentException("offsets");
            }
        }

        /** 로그·예외에 원문과 AI 문장이 남지 않도록 순번과 위치만 싣는다. */
        @Override
        public String toString() {
            return "ValidatedContentReview.Suggestion[sequenceNo=" + sequenceNo + ", startOffset=" + startOffset
                    + ", endOffset=" + endOffset + ", text omitted]";
        }
    }

    /** {@link #validate}만 부른다. 제안 목록은 변경 불가 복사본으로 고정한다. */
    private ValidatedContentReview(String summary, String missingInformation, String factsToVerify,
                                   List<Suggestion> suggestions) {
        this.summary = summary;
        this.missingInformation = missingInformation;
        this.factsToVerify = factsToVerify;
        this.suggestions = List.copyOf(suggestions);
    }

    /**
     * BAZE 경로: 모델 메시지 본문을 엄격히 읽은 뒤({@link ContentReviewOutputParser}) mock과 같은 {@link #validate}를 적용한다.
     *
     * @throws AiJobFailure 형식이나 규칙을 어기면 {@code INVALID_AI_OUTPUT}
     * @throws NullPointerException 스냅샷이 없을 때(서버 결함)
     */
    public static ValidatedContentReview validateJson(ContentReviewSnapshot snapshot, String content) {
        Objects.requireNonNull(snapshot, "snapshot");
        return validate(snapshot, ContentReviewOutputParser.parse(content));
    }

    /**
     * 모든 제공자 공통: 검증 전 출력을 스냅샷 원문·출처와 대조해 검증 완료 결과를 만든다(클래스 설명의 규칙).
     *
     * @param snapshot 접수 때 고정한 검토 스냅샷. 위치는 이 스냅샷의 {@code text.body}로만 계산한다(지금 DB 본문이 아님)
     * @param output 제공자 출력. null은 빈 응답으로 본다
     * @throws AiJobFailure 규칙을 하나라도 어기면 {@code INVALID_AI_OUTPUT}(결과 전체 거절)
     * @throws NullPointerException 스냅샷이 없을 때(서버 결함)
     */
    public static ValidatedContentReview validate(ContentReviewSnapshot snapshot, ContentReviewOutput output) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (output == null) throw invalid(EMPTY_RESPONSE);
        List<ContentReviewOutput.Suggestion> proposed = output.suggestions();
        if (proposed == null) throw invalid(FORMAT);
        if (proposed.size() > MAX_SUGGESTIONS) throw invalid(TOO_MANY);

        String summary = required(output.summary());
        String missingInformation = optional(output.missingInformation());
        String factsToVerify = optional(output.factsToVerify());

        String body = snapshot.text().body();
        Grounds grounds = new Grounds(snapshot);
        List<Located> located = new ArrayList<>(proposed.size());
        for (ContentReviewOutput.Suggestion suggestion : proposed) {
            if (suggestion == null) throw invalid(FORMAT);
            String original = required(suggestion.originalText());
            String replacement = required(suggestion.replacementText());
            String reason = required(suggestion.reason());
            if (replacement.equals(original)) throw invalid(UNCHANGED);
            int start = locateOnce(body, original);
            grounds.requireGrounded(original, replacement);
            located.add(new Located(original, replacement, reason, start, start + original.length()));
        }
        return new ValidatedContentReview(summary, missingInformation, factsToVerify, ordered(located));
    }

    /** 모델 순서와 관계없이 시작 위치 순으로 정렬하고, 겹침을 거절한 뒤 1부터 순번을 매긴다. */
    private static List<Suggestion> ordered(List<Located> located) {
        List<Located> sorted = new ArrayList<>(located);
        sorted.sort(Comparator.comparingInt(Located::start));
        List<Suggestion> suggestions = new ArrayList<>(sorted.size());
        int previousEnd = -1;
        for (Located item : sorted) {
            // 정렬 뒤에는 바로 앞 범위와만 비교하면 된다: 같은 범위·일부 겹침·포함은 모두 start < 앞 end, 맞닿음은 start == 앞 end.
            if (item.start() < previousEnd) throw invalid(OVERLAP);
            previousEnd = item.end();
            suggestions.add(new Suggestion(suggestions.size() + 1, item.original(), item.replacement(), item.reason(),
                    item.start(), item.end()));
        }
        return suggestions;
    }

    /**
     * {@code original}이 {@code body}에 정확히 한 번 나오는 시작 위치. 두 번째 출현은 첫 출현 바로 다음 코드 단위부터 찾으므로
     * 겹치는 출현({@code "aaaa"}의 {@code "aa"})도 센다.
     */
    private static int locateOnce(String body, String original) {
        int start = body.indexOf(original);
        if (start < 0 || body.indexOf(original, start + 1) >= 0) throw invalid(NOT_LOCATED);
        int end = start + original.length();
        // original에는 짝 없는 서로게이트가 없으므로(앞에서 확인) 정확히 일치한 범위가 쌍을 가를 수 없다. 갈랐다면 저장 본문이
        // 손상된 것이므로 AI 출력 오류로 바꾸지 않는다.
        if (splitsPair(body, start) || splitsPair(body, end)) {
            throw new IllegalStateException("computed review offset splits a surrogate pair");
        }
        return start;
    }

    /** {@code index}가 상위·하위 서로게이트 쌍 사이에 있으면 true. */
    private static boolean splitsPair(String text, int index) {
        return index > 0 && index < text.length()
                && Character.isHighSurrogate(text.charAt(index - 1)) && Character.isLowSurrogate(text.charAt(index));
    }

    /** 필수 문구: null·짝 없는 서로게이트·공백만·상한 초과를 거절하고 원래 문자열을 그대로 돌려준다. */
    private static String required(String value) {
        if (value == null || ProductDescriptionOutputRules.hasUnpairedSurrogate(value)) throw invalid(FORMAT);
        if (BlankText.isBlank(value)) throw invalid(BLANK);
        return withinLimits(value);
    }

    /** 선택 문구: null과 공백만은 null, 그 밖에는 필수 문구와 같은 상한으로 원래 문자열을 그대로 돌려준다. */
    private static String optional(String value) {
        if (value == null) return null;
        if (ProductDescriptionOutputRules.hasUnpairedSurrogate(value)) throw invalid(FORMAT);
        if (BlankText.isBlank(value)) return null;
        return withinLimits(value);
    }

    /** B14.5.1: trim하지 않은 저장 값의 UTF-16 길이와 UTF-8 바이트. */
    private static String withinLimits(String value) {
        if (value.length() > TEXT_MAX_LENGTH || value.getBytes(StandardCharsets.UTF_8).length > TEXT_MAX_UTF8_BYTES) {
            throw invalid(TOO_LONG);
        }
        return value;
    }

    /** {@code INVALID_AI_OUTPUT} 실패. 문구는 위 고정 문장만 쓴다. */
    static AiJobFailure invalid(String message) {
        return new AiJobFailure(AiJobErrorCode.INVALID_AI_OUTPUT, message);
    }

    /** 위치를 계산했지만 아직 순번을 매기지 않은 제안. */
    private record Located(String original, String replacement, String reason, int start, int end) {}

    /** 금지 표현의 근거 판정. 스냅샷 출처 목록은 금지 표현이 처음 필요할 때 한 번만 만든다. */
    private static final class Grounds {
        private final ContentReviewSnapshot snapshot;
        private List<String> sources;

        private Grounds(ContentReviewSnapshot snapshot) {
            this.snapshot = snapshot;
        }

        /** 대체 문장의 금지 표현마다 그 제안의 원문 부분이나 출처 값 하나에 같은 표현이 있는지 NFC로 확인한다. */
        private void requireGrounded(String original, String replacement) {
            String normalReplacement = ProductDescriptionOutputRules.nfc(replacement);
            String normalOriginal = null;
            for (String term : ProductDescriptionOutputRules.GUARDED_TERMS) {
                if (!normalReplacement.contains(term)) continue;
                if (normalOriginal == null) normalOriginal = ProductDescriptionOutputRules.nfc(original);
                if (normalOriginal.contains(term)) continue;
                if (sources == null) sources = ProductDescriptionOutputRules.sources(snapshot.inputs());
                if (sources.stream().noneMatch(source -> source.contains(term))) throw invalid(UNGROUNDED);
            }
        }
    }

    /** 검토 요약(필수, 저장 문자열 그대로). */
    public String summary() {
        return summary;
    }

    /** 알려 주면 좋은 정보. 없거나 공백만이었으면 null. */
    public String missingInformation() {
        return missingInformation;
    }

    /** 작가가 확인할 사실. 없거나 공백만이었으면 null. */
    public String factsToVerify() {
        return factsToVerify;
    }

    /** 원문 위치 순(순번 1부터)의 변경 불가 제안 목록. 0~3개. */
    public List<Suggestion> suggestions() {
        return suggestions;
    }

    /** 같은 값의 검증 결과는 같다(테스트·중복 판정용). */
    @Override
    public boolean equals(Object other) {
        return other instanceof ValidatedContentReview that && summary.equals(that.summary)
                && Objects.equals(missingInformation, that.missingInformation)
                && Objects.equals(factsToVerify, that.factsToVerify) && suggestions.equals(that.suggestions);
    }

    /** {@link #equals}와 같은 필드로 계산한다. */
    @Override
    public int hashCode() {
        return Objects.hash(summary, missingInformation, factsToVerify, suggestions);
    }

    /** 로그·예외에 검토 문구가 남지 않도록 제안 수만 싣는다. */
    @Override
    public String toString() {
        return "ValidatedContentReview[suggestions=" + suggestions.size() + ", text omitted]";
    }
}
