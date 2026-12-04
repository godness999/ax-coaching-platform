package com.axcoaching.backend.writing.service;

import static com.axcoaching.backend.writing.service.ProductDescriptionGenerationFixtures.inputs;
import static com.axcoaching.backend.writing.service.ProductDescriptionGenerationFixtures.product;
import static com.axcoaching.backend.writing.service.ProductDescriptionGenerationFixtures.profile;
import static com.axcoaching.backend.writing.service.ProductDescriptionGenerationFixtures.with;
import static com.axcoaching.backend.writing.service.ProductDescriptionGenerationFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.BrandResult;
import java.text.Normalizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * API B13.5 "결과 검증", the shared final rules of mock and BAZE drafts: blank, length (trimmed, UTF-16), storage
 * capacity, unpaired surrogates and the guarded terms grounded in snapshot values / the brand body. A passing draft
 * is returned unchanged (not trimmed or cut).
 */
class ProductDescriptionOutputRulesTest {
    private static final ProductDescriptionInputs INPUTS = inputs();

    private static GeneratedProductDescription draft(String title, String body) {
        return new GeneratedProductDescription(title, body, AiJobUsage.NONE);
    }

    private static AiJobFailure rejected(ProductDescriptionInputs inputs, String title, String body) {
        Throwable thrown = catchThrowable(() -> ProductDescriptionOutputRules.validate(inputs, draft(title, body)));
        assertThat(thrown).isInstanceOf(AiJobFailure.class);
        AiJobFailure failure = (AiJobFailure) thrown;
        assertThat(failure.code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        if (body.length() > 3) {
            assertThat(failure.getMessage()).as("fixed message, generated text never echoed").doesNotContain(body);
        }
        return failure;
    }

    @Test void validDraftIsReturnedExactlyAsGenerated() {
        var draft = new GeneratedProductDescription("  유기 반상기 \n", "\n본문입니다.  ", new AiJobUsage(10L, 20L));
        assertThat(ProductDescriptionOutputRules.validate(INPUTS, draft)).isSameAs(draft);
        assertThat(draft.title()).isEqualTo("  유기 반상기 \n");
        assertThat(draft.body()).isEqualTo("\n본문입니다.  ");
    }

    @Test void titleIsOneToHundredUtf16UnitsAfterTrim() {
        ProductDescriptionOutputRules.validate(INPUTS, draft("가".repeat(100), "본문"));
        ProductDescriptionOutputRules.validate(INPUTS, draft("가", "본문"));
        ProductDescriptionOutputRules.validate(INPUTS, draft("  " + "가".repeat(100) + " \n", "본문"));
        assertThat(rejected(INPUTS, "가".repeat(101), "본문").getMessage()).isEqualTo("소개글 제목이 너무 길어요.");
        // an emoji is two UTF-16 code units: 50 fit, 51 do not
        ProductDescriptionOutputRules.validate(INPUTS, draft("😀".repeat(50), "본문"));
        rejected(INPUTS, "😀".repeat(50) + "가", "본문");
    }

    @Test void bodyIsOneToThreeThousandUtf16UnitsAfterTrim() {
        ProductDescriptionOutputRules.validate(INPUTS, draft("제목", "가".repeat(3_000)));
        ProductDescriptionOutputRules.validate(INPUTS, draft("제목", "\n\n" + "가".repeat(3_000) + "\n\n"));
        assertThat(rejected(INPUTS, "제목", "가".repeat(3_001)).getMessage()).isEqualTo("소개글 본문이 너무 길어요.");
    }

    @Test void untrimmedTitleMustStillFitTheStorageColumn() {
        String padded = " ".repeat(201) + "가".repeat(100);   // 100 after trim, 301 stored
        assertThat(rejected(INPUTS, padded, "본문").getMessage()).isEqualTo("소개글 제목이 너무 길어요.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\n\t", " ", "﻿", "　", " "})
    void blankOnlyTitleOrBodyIsRejected(String blank) {
        assertThat(rejected(INPUTS, blank, "본문").getMessage()).isEqualTo("소개글 제목이 비어 있어요.");
        assertThat(rejected(INPUTS, "제목", blank).getMessage()).isEqualTo("소개글 본문이 비어 있어요.");
    }

    @Test void unpairedSurrogatesAreRejected() {
        rejected(INPUTS, "제목\uD800", "본문");
        rejected(INPUTS, "제목", "\uDC00본문");
    }

    @Test void missingDraftIsRejected() {
        Throwable thrown = catchThrowable(() -> ProductDescriptionOutputRules.validate(INPUTS, null));
        assertThat(((AiJobFailure) thrown).code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"명장", "무형문화재", "수상", "특허", "인증", "효능", "%"})
    void guardedTermWithoutGroundIsRejectedInTitleOrBody(String term) {
        assertThat(rejected(INPUTS, "유기 반상기 " + term, "본문").getMessage())
                .isEqualTo("작가님 자료에 없는 표현(명장·수상·인증·효능·비율 등)이 들어 있어요.");
        rejected(INPUTS, "유기 반상기", "놋쇠로 만든 " + term + " 그릇");
    }

    @Test void guardedTermIsAllowedWhenAnySnapshotValueContainsIt() {
        var product = inputs(with(product(), "material", "구리 78% 주석 22%"), profile(), work(), null);
        ProductDescriptionOutputRules.validate(product, draft("반상기", "소재는 구리 78%와 주석 22%입니다."));

        var profile = inputs(product(), with(profile(), "workField", "국가무형문화재 유기장 전수"), work(), null);
        ProductDescriptionOutputRules.validate(profile, draft("반상기", "무형문화재 유기장 전수를 받은 작가입니다."));

        var work = inputs(product(), profile(), with(work(), "concept", "공모전 수상 이력 강조"), null);
        ProductDescriptionOutputRules.validate(work, draft("반상기", "공모전 수상 이력이 있습니다."));
    }

    @Test void guardedTermIsAllowedWhenTheBrandBodyContainsIt() {
        var brand = inputs(product(), profile(), work(), new BrandResult(88L, 2, "특허받은 손잡이 구조를 소개합니다."));
        ProductDescriptionOutputRules.validate(brand, draft("반상기", "특허받은 손잡이 구조입니다."));
        rejected(inputs(product(), profile(), work(), null), "반상기", "특허받은 손잡이 구조입니다.");
    }

    @Test void eachGroundIsOneValueAndTermsAreNotJoinedAcrossValuesOrTitleAndBody() {
        // "…수" + "상…" in two different values is not a ground for "수상"
        var split = inputs(with(product(), "name", "그릇 수"), with(profile(), "region", "상주"), work(), null);
        rejected(split, "그릇 수", "수상한 그릇");
        // title ending in "인" and body starting with "증" does not form "인증"
        ProductDescriptionOutputRules.validate(INPUTS, draft("반상기 인", "증정용 포장입니다."));
    }

    @Test void onlyTheGuardedListIsCheckedAndGroundingIsPerTerm() {
        // words outside the B13.5 list are left to the author's review (no new forbidden words)
        ProductDescriptionOutputRules.validate(INPUTS, draft("최고의 반상기", "전통 방식의 그릇입니다."));
        // one grounded term does not ground another
        var material = inputs(with(product(), "material", "구리 78%"), profile(), work(), null);
        rejected(material, "반상기", "구리 78%로 만든 인증 제품입니다.");
    }

    @Test void decomposedHangulNeitherSlipsThroughNorCountsAsMissing() {
        String decomposed = Normalizer.normalize("명장", Normalizer.Form.NFD);
        assertThat(decomposed).isNotEqualTo("명장");
        rejected(INPUTS, "반상기", decomposed + "의 그릇");
        var grounded = inputs(with(product(), "description", decomposed + "이 만든 그릇"), profile(), work(), null);
        ProductDescriptionOutputRules.validate(grounded, draft("반상기", "명장이 만든 그릇입니다."));
    }

    /**
     * W2-3-2: 검토 검증과 공유하려고 공개한 근거 목록은 출처의 문자열 값(NFC)과 브랜드 본문뿐이며(키·ID·version·정수 값 없음)
     * 호출자가 바꿀 수 없다. W1 판정은 같은 목록으로 그대로다.
     */
    @Test void publicSourcesAreUnmodifiableNfcStringValuesOnly() {
        String decomposed = Normalizer.normalize("명장 공방", Normalizer.Form.NFD);
        var in = inputs(with(product(), "description", decomposed), profile(), work(), new BrandResult(88L, 2, "브랜드 본문"));
        var sources = ProductDescriptionOutputRules.sources(in);

        assertThat(sources).contains("명장 공방", "브랜드 본문").doesNotContain(decomposed, "88", "description");
        assertThat(sources).allSatisfy(source -> assertThat(Normalizer.isNormalized(source, Normalizer.Form.NFC)).isTrue());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> sources.add("명장"))
                .isInstanceOf(UnsupportedOperationException.class);
        ProductDescriptionOutputRules.validate(in, draft("반상기", "명장 공방의 그릇입니다."));
    }
}
