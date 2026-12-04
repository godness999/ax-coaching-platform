package com.axcoaching.backend.coaching.service;

import static com.axcoaching.backend.coaching.service.ContentReviewOutputFixtures.assertInvalid;
import static com.axcoaching.backend.coaching.service.ContentReviewOutputFixtures.snapshot;
import static com.axcoaching.backend.coaching.service.ContentReviewOutputFixtures.suggestion;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.global.error.ApiException;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * W2-3-2(API B14.5 결과 검증 1번 "형식"): {@link ContentReviewOutputParser}가 검토 모델 응답 JSON을 엄격히 읽는지, 그리고 JSON
 * 경로({@link ValidatedContentReview#validateJson})와 구조화 결과 경로({@link ValidatedContentReview#validate})가 같은 규칙·
 * 같은 결과를 내는지 DB 없이 검증한다. 형식 오류는 HTTP 요청 오류({@link ApiException})가 아니라 {@code INVALID_AI_OUTPUT}이다.
 */
class ContentReviewOutputParserTest {
    private static final String BODY = "첫 문장입니다.\n둘째 문장입니다.\n셋째 문장입니다.";
    private static final ContentReviewSnapshot SNAPSHOT = snapshot(BODY);
    /** 제안 하나가 든 정상 응답. 나머지 시험은 이 문자열을 고쳐 만든다. */
    private static final String VALID = """
            {"summary":"요약","missingInformation":null,"factsToVerify":"확인할 사실",
             "suggestions":[{"originalText":"둘째 문장입니다.","replacementText":"두 번째 문장이에요.","reason":"말투"}]}""";

    // ── 정상 응답 ────────────────────────────────────────────────

    /** 정상 응답을 값 그대로(이스케이프 해석 외에 trim·정규화 없이) 읽는다. */
    @Test void parsesTheContractShapeExactly() {
        ContentReviewOutput output = ContentReviewOutputParser.parse("""
                {"summary":"  요약\\n","missingInformation":" 부족 ","factsToVerify":null,
                 "suggestions":[{"originalText":"\\r\\n둘째","replacementText":"😀 \\u0041","reason":"이유\\t"}]}""");

        assertThat(output.summary()).isEqualTo("  요약\n");
        assertThat(output.missingInformation()).isEqualTo(" 부족 ");
        assertThat(output.factsToVerify()).isNull();
        assertThat(output.suggestions()).containsExactly(suggestion("\r\n둘째", "😀 A", "이유\t"));
    }

    /** JSON 공백(스페이스·탭·줄바꿈)으로 둘러싼 객체는 받는다. JSON 문법이 허용하는 범위다. */
    @Test void surroundingJsonWhitespaceIsAllowed() {
        assertThat(ContentReviewOutputParser.parse("\n\t " + VALID + " \r\n").summary()).isEqualTo("요약");
    }

    /** 제안 0개·1개·3개를 읽고, 4개도 형식으로는 읽은 뒤 공통 규칙이 개수로 거절한다. */
    @Test void suggestionCountIsJudgedByTheSharedRules() {
        assertThat(ContentReviewOutputParser.parse(json(0)).suggestions()).isEmpty();
        assertThat(ContentReviewOutputParser.parse(json(1)).suggestions()).hasSize(1);
        assertThat(ContentReviewOutputParser.parse(json(3)).suggestions()).hasSize(3);
        assertThat(ContentReviewOutputParser.parse(json(4)).suggestions()).hasSize(4);

        assertThat(ValidatedContentReview.validateJson(SNAPSHOT, json(0)).suggestions()).isEmpty();
        assertThat(ValidatedContentReview.validateJson(SNAPSHOT, json(3)).suggestions()).hasSize(3);
        assertInvalid("제안 4개", ValidatedContentReview.TOO_MANY, () -> ValidatedContentReview.validateJson(SNAPSHOT, json(4)));
    }

    // ── 키 ─────────────────────────────────────────────────────

    /** 최상위 네 키는 하나라도 빠지면 거절한다. 선택 문구도 키 자체는 필수다(명시적 null과 누락을 구분). */
    @Test void everyRootKeyIsRequiredIncludingTheNullableOnes() {
        for (String key : List.of("summary", "missingInformation", "factsToVerify", "suggestions")) {
            String without = switch (key) {
                case "summary" -> VALID.replace("\"summary\":\"요약\",", "");
                case "missingInformation" -> VALID.replace("\"missingInformation\":null,", "");
                case "factsToVerify" -> VALID.replace("\"factsToVerify\":\"확인할 사실\",", "");
                default -> "{\"summary\":\"요약\",\"missingInformation\":null,\"factsToVerify\":null}";
            };
            assertThat(without).doesNotContain("\"" + key + "\"");
            assertInvalid(key + " 누락", ValidatedContentReview.FORMAT, () -> ContentReviewOutputParser.parse(without));
        }
        assertThat(ContentReviewOutputParser.parse(VALID).missingInformation()).as("명시적 null은 받음").isNull();
    }

    /** 최상위·제안의 추가 키를 거절한다. 서버가 정하는 위치·순번·결정·version 필드도 모델이 줄 수 없다. */
    @Test void extraKeysIncludingServerManagedFieldsAreRejected() {
        assertInvalid("최상위 추가 키", ValidatedContentReview.FORMAT,
                () -> ContentReviewOutputParser.parse(VALID.replace("{\"summary\"", "{\"note\":\"x\",\"summary\"")));
        for (String field : List.of("\"startOffset\":9", "\"endOffset\":18", "\"sequenceNo\":1", "\"decision\":\"APPLIED\"",
                "\"version\":\"0\"", "\"contentReviewSuggestionId\":\"1\"")) {
            assertInvalid("제안의 " + field, ValidatedContentReview.FORMAT,
                    () -> ContentReviewOutputParser.parse(VALID.replace("\"reason\":\"말투\"", "\"reason\":\"말투\"," + field)));
        }
        assertInvalid("최상위 version", ValidatedContentReview.FORMAT,
                () -> ContentReviewOutputParser.parse(VALID.replace("{\"summary\"", "{\"version\":\"0\",\"summary\"")));
    }

    /** 제안의 세 키도 하나라도 빠지면 거절한다. */
    @Test void everySuggestionKeyIsRequired() {
        assertInvalid("원문 누락", ValidatedContentReview.FORMAT,
                () -> ContentReviewOutputParser.parse(VALID.replace("\"originalText\":\"둘째 문장입니다.\",", "")));
        assertInvalid("대체 누락", ValidatedContentReview.FORMAT,
                () -> ContentReviewOutputParser.parse(VALID.replace("\"replacementText\":\"두 번째 문장이에요.\",", "")));
        assertInvalid("이유 누락", ValidatedContentReview.FORMAT,
                () -> ContentReviewOutputParser.parse(VALID.replace(",\"reason\":\"말투\"", "")));
        assertInvalid("빈 제안 객체", ValidatedContentReview.FORMAT, () -> ContentReviewOutputParser.parse(json(0).replace("[]", "[{}]")));
    }

    /** 최상위와 제안 객체의 중복 키를 거절한다(같은 값이어도). */
    @Test void duplicateKeysAreRejectedAtEveryLevel() {
        assertInvalid("최상위 중복", ValidatedContentReview.FORMAT,
                () -> ContentReviewOutputParser.parse(VALID.replace("{\"summary\":\"요약\",", "{\"summary\":\"요약\",\"summary\":\"요약\",")));
        assertInvalid("제안 중복", ValidatedContentReview.FORMAT,
                () -> ContentReviewOutputParser.parse(VALID.replace("\"reason\":\"말투\"", "\"reason\":\"말투\",\"reason\":\"말투\"")));
    }

    // ── 문법과 뒤따르는 토큰 ────────────────────────────────────────

    /** 객체 뒤의 토큰(다른 객체·값·닫는 괄호)을 거절한다. */
    @Test void trailingTokensAreRejected() {
        for (String tail : List.of(" {}", "{}", " 1", " x", "]", " \"설명\"", ",")) {
            assertInvalid("뒤 " + tail, ValidatedContentReview.FORMAT, () -> ContentReviewOutputParser.parse(VALID + tail));
        }
    }

    /** 빈 응답·공백만은 빈 응답, null도 같다. */
    @Test void emptyContentIsRejected() {
        for (String empty : new String[] {null, "", "   ", "\n\t", " "}) {
            assertInvalid("빈 응답", ValidatedContentReview.EMPTY_RESPONSE, () -> ContentReviewOutputParser.parse(empty));
        }
    }

    /** Markdown 코드 펜스·설명문·JSON 아닌 문장·최상위 배열과 값·깨진 JSON을 거절한다(W1과 달리 펜스를 벗겨 주지 않음). */
    @Test void fencesProseAndNonObjectsAreRejected() {
        for (String content : List.of("```json\n" + VALID + "\n```", "```\n" + VALID + "\n```", "검토 결과입니다.\n" + VALID,
                "검토할 내용이 없어요.", "[" + VALID + "]", "\"요약\"", "null", "42", "true", "{", VALID.substring(0, VALID.length() - 2),
                "{'summary':'요약'}", VALID.replace("\"요약\"", "\"요약\" // 주석"))) {
            assertInvalid("형식", ValidatedContentReview.FORMAT, () -> ContentReviewOutputParser.parse(content), "요약");
        }
    }

    /** 메시지 본문만으로 1 MiB를 넘으면 읽지 않고 거절한다. */
    @Test void contentOverOneMebibyteIsRejected() {
        String padding = " ".repeat(ContentReviewOutputParser.MAX_CONTENT_BYTES);
        assertInvalid("1 MiB 초과", ValidatedContentReview.TOO_LARGE, () -> ContentReviewOutputParser.parse(VALID + padding));
        // 한글 3바이트: 코드 단위로는 상한 안이어도 바이트로 넘는다.
        String hangul = "가".repeat(ContentReviewOutputParser.MAX_CONTENT_BYTES / 3 + 1);
        assertInvalid("바이트 초과", ValidatedContentReview.TOO_LARGE,
                () -> ContentReviewOutputParser.parse(VALID.replace("\"요약\"", "\"" + hangul + "\"")));
    }

    // ── 자료형 ───────────────────────────────────────────────────

    /** 문자열 필드에 숫자·boolean·객체·배열·null을 넣으면 문자열로 바꾸지 않고 거절한다. */
    @Test void stringFieldsAcceptOnlyJsonStrings() {
        for (String wrong : List.of("1", "1.5", "true", "{}", "[]", "[\"요약\"]", "null")) {
            assertInvalid("요약 " + wrong, ValidatedContentReview.FORMAT,
                    () -> ContentReviewOutputParser.parse(VALID.replace("\"summary\":\"요약\"", "\"summary\":" + wrong)));
            assertInvalid("원문 " + wrong, ValidatedContentReview.FORMAT, () -> ContentReviewOutputParser.parse(
                    VALID.replace("\"originalText\":\"둘째 문장입니다.\"", "\"originalText\":" + wrong)));
            assertInvalid("대체 " + wrong, ValidatedContentReview.FORMAT, () -> ContentReviewOutputParser.parse(
                    VALID.replace("\"replacementText\":\"두 번째 문장이에요.\"", "\"replacementText\":" + wrong)));
            assertInvalid("이유 " + wrong, ValidatedContentReview.FORMAT,
                    () -> ContentReviewOutputParser.parse(VALID.replace("\"reason\":\"말투\"", "\"reason\":" + wrong)));
        }
    }

    /** 선택 문구는 문자열 또는 null만 받는다. */
    @Test void nullableFieldsAcceptOnlyStringOrNull() {
        for (String wrong : List.of("0", "false", "{}", "[]")) {
            assertInvalid("부족한 정보 " + wrong, ValidatedContentReview.FORMAT, () -> ContentReviewOutputParser.parse(
                    VALID.replace("\"missingInformation\":null", "\"missingInformation\":" + wrong)));
            assertInvalid("확인할 사실 " + wrong, ValidatedContentReview.FORMAT, () -> ContentReviewOutputParser.parse(
                    VALID.replace("\"factsToVerify\":\"확인할 사실\"", "\"factsToVerify\":" + wrong)));
        }
    }

    /** {@code suggestions}는 배열만(null·객체·문자열·숫자 불가), 원소는 객체만(null·값·배열 불가) 받는다. */
    @Test void suggestionsMustBeAnArrayOfObjects() {
        for (String wrong : List.of("null", "{}", "\"제안\"", "1", "true")) {
            assertInvalid("목록 " + wrong, ValidatedContentReview.FORMAT,
                    () -> ContentReviewOutputParser.parse(json(0).replace("[]", wrong)));
        }
        for (String element : List.of("null", "1", "\"제안\"", "[]", "true")) {
            assertInvalid("원소 " + element, ValidatedContentReview.FORMAT,
                    () -> ContentReviewOutputParser.parse(json(1).replace("[{", "[" + element + ",{")));
        }
    }

    // ── 두 경로의 규칙 일치 ─────────────────────────────────────────

    /** 같은 내용이면 JSON 경로와 구조화 결과 경로가 같은 검증 결과를 낸다. */
    @Test void jsonAndStructuredPathsProduceTheSameResult() {
        ContentReviewOutput structured = new ContentReviewOutput("요약", null, "확인할 사실",
                List.of(suggestion("둘째 문장입니다.", "두 번째 문장이에요.", "말투")));
        assertThat(ContentReviewOutputParser.parse(VALID)).isEqualTo(structured);
        assertThat(ValidatedContentReview.validateJson(SNAPSHOT, VALID)).isEqualTo(ValidatedContentReview.validate(SNAPSHOT, structured));
    }

    /** 형식이 맞은 JSON의 내용 오류는 구조화 결과와 같은 규칙·같은 문구로 거절된다. */
    @Test void contentRulesAreSharedByBothPaths() {
        record Case(String label, String json, ContentReviewOutput structured, String message) {}
        List<Case> cases = List.of(
                new Case("빈 요약", VALID.replace("\"요약\"", "\"  \""),
                        new ContentReviewOutput("  ", null, "확인할 사실", List.of(suggestion("둘째 문장입니다.", "두 번째 문장이에요.", "말투"))),
                        ValidatedContentReview.BLANK),
                new Case("짝 없는 서로게이트", VALID.replace("\"요약\"", "\"요약\\ud800\""),
                        new ContentReviewOutput("요약\uD800", null, "확인할 사실", List.of(suggestion("둘째 문장입니다.", "두 번째 문장이에요.", "말투"))),
                        ValidatedContentReview.FORMAT),
                new Case("원문 불일치", VALID.replace("둘째 문장입니다.", "넷째 문장입니다."),
                        new ContentReviewOutput("요약", null, "확인할 사실", List.of(suggestion("넷째 문장입니다.", "두 번째 문장이에요.", "말투"))),
                        ValidatedContentReview.NOT_LOCATED),
                new Case("금지 표현", VALID.replace("두 번째 문장이에요.", "명장의 문장이에요."),
                        new ContentReviewOutput("요약", null, "확인할 사실", List.of(suggestion("둘째 문장입니다.", "명장의 문장이에요.", "말투"))),
                        ValidatedContentReview.UNGROUNDED),
                new Case("바꾸지 않음", VALID.replace("두 번째 문장이에요.", "둘째 문장입니다."),
                        new ContentReviewOutput("요약", null, "확인할 사실", List.of(suggestion("둘째 문장입니다.", "둘째 문장입니다.", "말투"))),
                        ValidatedContentReview.UNCHANGED));
        for (Case c : cases) {
            assertInvalid(c.label() + " JSON", c.message(), () -> ValidatedContentReview.validateJson(SNAPSHOT, c.json()));
            assertInvalid(c.label() + " 구조화", c.message(), () -> ValidatedContentReview.validate(SNAPSHOT, c.structured()));
        }
    }

    /** 형식 오류는 AI 작업 실패이며 HTTP 요청 오류(400·422의 ApiException)로 나가지 않는다. */
    @Test void formatErrorsAreAiJobFailuresNotRequestErrors() {
        Throwable thrown = catchThrowable(() -> ContentReviewOutputParser.parse("{\"summary\":1}"));
        assertThat(thrown).isInstanceOf(AiJobFailure.class).isNotInstanceOf(ApiException.class);
    }

    /** {@code count}개의 서로 겹치지 않는 제안을 담은 정상 형식 응답(원문 위치 순서가 아닌 역순). */
    private static String json(int count) {
        List<String> originals = List.of("셋째 문장입니다.", "둘째 문장입니다.", "첫 문장입니다.", "\n둘째");
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) items.append(',');
            items.append("{\"originalText\":\"").append(originals.get(i).replace("\n", "\\n"))
                    .append("\",\"replacementText\":\"바꾼 문장 ").append(i).append("\",\"reason\":\"이유\"}");
        }
        return "{\"summary\":\"요약\",\"missingInformation\":null,\"factsToVerify\":null,\"suggestions\":[" + items + "]}";
    }
}
