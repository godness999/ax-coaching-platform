package com.axcoaching.backend.coaching.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** DB 연결 없이 검토 팩터리의 참조 ID, 문구 보존 및 시각 규칙을 검사한다. */
class ContentReviewTest {
    private static final Instant CREATED_AT = Instant.parse("2026-11-30T01:02:03.123456789Z");

    /** 현재 글이 바뀌더라도 당시의 원문 버전과 검토 문구를 그대로 읽을 수 있다. */
    @Test
    void createsReviewForSpecificRevisionAndJob() {
        ContentReview review = ContentReview.create(11L, 23L, " 요약\n", " 소재 설명\n", " 확인할 주장 ", CREATED_AT);

        assertThat(review.getContentReviewId()).isNull();
        assertThat(review.getContentRevisionId()).isEqualTo(11L);
        assertThat(review.getAiJobId()).isEqualTo(23L);
        assertThat(review.getSummary()).isEqualTo(" 요약\n");
        assertThat(review.getMissingInformation()).isEqualTo(" 소재 설명\n");
        assertThat(review.getFactsToVerify()).isEqualTo(" 확인할 주장 ");
        assertThat(review.getCreatedAt()).isEqualTo(Instant.parse("2026-11-30T01:02:03.123456Z"));
    }

    /** 작업·원문을 식별하거나 저장 시각을 남길 수 없는 결과는 만들 수 없다. */
    @Test
    void rejectsMissingReferencesAndTime() {
        assertThatNullPointerException().isThrownBy(() -> ContentReview.create(null, 23L, "요약", null, null, CREATED_AT));
        assertThatNullPointerException().isThrownBy(() -> ContentReview.create(11L, null, "요약", null, null, CREATED_AT));
        assertThatNullPointerException().isThrownBy(() -> ContentReview.create(11L, 23L, "요약", null, null, null));
    }

    /** 두 참조 ID 모두 저장된 행을 가리킬 수 있는 양수여야 한다. */
    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void rejectsNonPositiveReferences(long invalidId) {
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(invalidId, 23L, "요약", null, null, CREATED_AT));
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, invalidId, "요약", null, null, CREATED_AT));
    }

    /** 검토를 대표하는 요약은 화면의 trim과 같은 공백 규칙으로 검사한다. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t\n", "\u00a0\ufeff"})
    void rejectsMissingOrBlankSummary(String summary) {
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, 23L, summary, null, null, CREATED_AT));
    }

    /** 부족한 정보와 확인할 사실이 없으면 각각 null로 보관한다. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t\n", "\u00a0\ufeff"})
    void normalizesOptionalBlankTextToNull(String optionalText) {
        ContentReview review = ContentReview.create(11L, 23L, "요", optionalText, optionalText, CREATED_AT);

        assertThat(review.getSummary()).isEqualTo("요");
        assertThat(review.getMissingInformation()).isNull();
        assertThat(review.getFactsToVerify()).isNull();
    }

    /** 앞뒤 공백과 보조 평면 문자를 포함한 저장 문자열 전체를 UTF-16 코드 단위로 센다. */
    @Test
    void appliesUtf16LimitToAllReviewFields() {
        String atLimit = " " + "🪴".repeat(2_499) + "\n";
        String aboveLimit = atLimit + " ";
        ContentReview review = ContentReview.create(11L, 23L, atLimit, atLimit, atLimit, CREATED_AT);

        assertThat(review.getSummary()).isEqualTo(atLimit);
        assertThat(review.getMissingInformation()).isEqualTo(atLimit);
        assertThat(review.getFactsToVerify()).isEqualTo(atLimit);
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, 23L, aboveLimit, null, null, CREATED_AT)).withMessageContaining("UTF-16");
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, 23L, "요약", aboveLimit, null, CREATED_AT)).withMessageContaining("UTF-16");
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, 23L, "요약", null, aboveLimit, CREATED_AT)).withMessageContaining("UTF-16");
    }

    /** 60,000바이트에서는 UTF-16 상한이 적용되고 60,001바이트에서는 UTF-8 상한도 위반한다. */
    @Test
    void rejectsTextAboveUtf8ByteLimit() {
        String atByteLimit = "한".repeat(20_000);
        String aboveByteLimit = atByteLimit + "a";

        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, 23L, atByteLimit, null, null, CREATED_AT)).withMessageContaining("UTF-16");
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, 23L, aboveByteLimit, null, null, CREATED_AT)).withMessageContaining("UTF-8");
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, 23L, "요약", aboveByteLimit, null, CREATED_AT)).withMessageContaining("UTF-8");
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, 23L, "요약", null, aboveByteLimit, CREATED_AT)).withMessageContaining("UTF-8");
    }

    /** 잘못된 UTF-16을 UTF-8로 인코딩하며 다른 문자로 바꿔 저장하지 않는다. */
    @ParameterizedTest
    @ValueSource(strings = {"\uD83E원문", "원문\uDEB4"})
    void rejectsUnpairedSurrogates(String invalidText) {
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, 23L, invalidText, null, null, CREATED_AT));
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, 23L, "요약", invalidText, null, CREATED_AT));
        assertThatIllegalArgumentException().isThrownBy(
                () -> ContentReview.create(11L, 23L, "요약", null, invalidText, CREATED_AT));
    }
}
