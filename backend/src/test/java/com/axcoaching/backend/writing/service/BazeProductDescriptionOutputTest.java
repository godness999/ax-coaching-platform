package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiJobUsage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Reading the BAZE message content: exactly {@code {"title": string, "body": string}}, kept as generated. */
class BazeProductDescriptionOutputTest {
    private static final AiJobUsage USAGE = new AiJobUsage(812L, 345L);

    @Test void validObjectIsReadExactlyWithUsage() {
        var draft = BazeProductDescriptionOutput.parse("{\"title\":\" 유기 반상기 \",\"body\":\"첫 문단\\n\\n둘째 문단 \"}", USAGE);
        assertThat(draft.title()).isEqualTo(" 유기 반상기 ");
        assertThat(draft.body()).isEqualTo("첫 문단\n\n둘째 문단 ");
        assertThat(draft.usage()).isEqualTo(USAGE);
    }

    @Test void oneSurroundingCodeFenceIsTolerated() {
        assertThat(BazeProductDescriptionOutput.parse("```json\n{\"title\":\"a\",\"body\":\"b\"}\n```", USAGE).title())
                .isEqualTo("a");
        assertThat(BazeProductDescriptionOutput.parse("```\n{\"title\":\"a\",\"body\":\"b\"}\n```", USAGE).body())
                .isEqualTo("b");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "소개글입니다",
            "{\"title\":\"a\",\"body\":\"b\"",                         // cut JSON
            "[{\"title\":\"a\",\"body\":\"b\"}]",                       // not an object
            "\"text\"",
            "null",
            "{\"title\":\"a\"}",                                        // missing body
            "{\"body\":\"b\"}",                                         // missing title
            "{\"title\":\"a\",\"body\":\"b\",\"summary\":\"c\"}",       // extra field
            "{\"title\":\"a\",\"body\":\"b\",\"title\":\"c\"}",         // duplicate key
            "{\"title\":null,\"body\":\"b\"}",
            "{\"title\":\"a\",\"body\":null}",
            "{\"title\":1,\"body\":\"b\"}",
            "{\"title\":\"a\",\"body\":[\"b\"]}",
            "{\"title\":\"a\",\"body\":{\"text\":\"b\"}}",
            "{\"title\":\"a\",\"body\":\"b\"} 추가 설명",               // trailing text
            "{\"title\":\"a\",\"body\":\"b\"}{\"title\":\"c\",\"body\":\"d\"}",
            "```python\n{\"title\":\"a\",\"body\":\"b\"}\n```",          // other fence language
            "설명: ```json\n{\"title\":\"a\",\"body\":\"b\"}\n```"
    })
    void anythingElseIsInvalidOutput(String content) {
        Throwable thrown = catchThrowable(() -> BazeProductDescriptionOutput.parse(content, USAGE));
        assertThat(thrown).isInstanceOf(AiJobFailure.class);
        assertThat(((AiJobFailure) thrown).code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        assertThat(thrown.getMessage()).isEqualTo("AI 응답 형식이 맞지 않아요.");
    }

    @Test void nullContentIsInvalidOutput() {
        Throwable thrown = catchThrowable(() -> BazeProductDescriptionOutput.parse(null, USAGE));
        assertThat(((AiJobFailure) thrown).code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
    }
}
