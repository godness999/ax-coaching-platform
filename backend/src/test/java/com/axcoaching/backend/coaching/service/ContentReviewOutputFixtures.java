package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.BrandResult;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.Source;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * W2-3-2 검토 출력 검증 테스트의 공용 자료. DB 없이 {@link ContentReviewSnapshot} 레코드를 직접 만들고, 실패가
 * {@code INVALID_AI_OUTPUT}·고정 문구이며 원문·AI 문장을 싣지 않는지 확인하는 도우미를 둔다. 값은 시험용이며 실제 작가 자료가
 * 아니다.
 */
final class ContentReviewOutputFixtures {
    /** 기본 출처의 상품 소재. 금지 표현 근거 시험에 쓰는 표현은 기본값에 넣지 않는다. */
    static final String MATERIAL = "놋쇠";
    /** 기본 브랜드 확정 본문. */
    static final String BRAND_BODY = "브랜드 본문";

    private ContentReviewOutputFixtures() {}

    /** 기본 출처와 제목으로 {@code body}를 검토하는 스냅샷. */
    static ContentReviewSnapshot snapshot(String body) {
        return snapshot(" 제목 ", body, inputs(MATERIAL, "놋 공방", BRAND_BODY));
    }

    /** 제목·본문·출처를 정한 스냅샷. 대상과 원문 버전 ID는 고정값이다. */
    static ContentReviewSnapshot snapshot(String title, String body, ProductDescriptionInputs inputs) {
        return new ContentReviewSnapshot(new ContentReviewSnapshot.Target(20, 31, 12, 5, 104),
                new ContentReviewSnapshot.Text(104, 4, RevisionSourceType.MANUAL_EDIT, title, body), inputs,
                inputs.inputHash());
    }

    /** B13.5 계약 필드 순서의 출처. 소재·공방 이름·브랜드 본문(null이면 브랜드 결과 없음)만 바꿀 수 있다. */
    static ProductDescriptionInputs inputs(String material, String workshopName, String brandBody) {
        Map<String, Object> product = new LinkedHashMap<>();
        product.put("name", "유기 그릇");
        product.put("material", material);
        product.put("sizeDescription", null);
        product.put("price", "38000");
        product.put("productionMethod", "방짜");
        product.put("description", null);
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("workshopName", workshopName);
        profile.put("creatorName", "김유기");
        profile.put("workField", "유기");
        profile.put("representativeWorks", null);
        profile.put("productionMethod", null);
        profile.put("region", null);
        profile.put("activityYears", 30);
        Map<String, Object> work = new LinkedHashMap<>();
        work.put("workType", "DETAIL_PAGE");
        work.put("title", "유기 그릇 상세페이지");
        work.put("context", "선물용");
        work.put("concept", "단정함");
        return new ProductDescriptionInputs(new Source(12, 7, product), new Source(1, 5, profile),
                new Source(31, 4, work), brandBody == null ? null : new BrandResult(88, 2, brandBody));
    }

    /** 검증 전 제안 하나. */
    static ContentReviewOutput.Suggestion suggestion(String original, String replacement, String reason) {
        return new ContentReviewOutput.Suggestion(original, replacement, reason);
    }

    /** 이유가 고정된 검증 전 제안 하나. */
    static ContentReviewOutput.Suggestion suggestion(String original, String replacement) {
        return suggestion(original, replacement, "더 읽기 쉬워요.");
    }

    /** 요약만 정하고 선택 문구는 null인 검증 전 출력. */
    static ContentReviewOutput output(ContentReviewOutput.Suggestion... suggestions) {
        return new ContentReviewOutput("요약입니다.", null, null, Arrays.asList(suggestions));
    }

    /**
     * {@code action}이 {@code INVALID_AI_OUTPUT}의 {@code message}로 실패하고, 문구에 {@code secrets}(원문·AI 문장·작가 값)가
     * 하나도 없음을 확인한다.
     */
    static void assertInvalid(String label, String message, Supplier<?> action, String... secrets) {
        Throwable thrown = catchThrowable(action::get);
        assertThat(thrown).as(label).isInstanceOf(AiJobFailure.class);
        AiJobFailure failure = (AiJobFailure) thrown;
        assertThat(failure.code()).as(label).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        assertThat(failure.getMessage()).as(label).isEqualTo(message);
        assertThat(failure.getCause()).as(label + ": 원인 예외(응답 일부를 담을 수 있음)를 붙이지 않음").isNull();
        for (String secret : List.of(secrets)) {
            assertThat(failure.getMessage()).as(label + ": 문구에 원문·AI 문장 없음").doesNotContain(secret);
        }
    }
}
