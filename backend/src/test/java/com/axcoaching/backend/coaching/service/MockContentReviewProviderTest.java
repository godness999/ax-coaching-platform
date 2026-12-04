package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs.Source;
import java.text.Normalizer;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 저장 스냅샷만 쓰는 검토 템플릿의 계약, 보수적인 후보 선택, 공통 검증 연결을 DB 없이 확인한다. */
class MockContentReviewProviderTest {
    /** 검토 제공자 공개 계약으로 호출한다. */
    private final ContentReviewProvider provider = new MockContentReviewProvider();

    /** 메타데이터는 접수 형식에 맞으며 모의 표시와 미보고 토큰 사용량은 공통 AI 계약을 따른다. */
    @Test
    void providesMetadataForExistingJobContract() {
        assertThat(provider.provider()).isEqualTo("mock");
        assertThat(provider.currentModelName()).isEqualTo("depth-template-v1");
        assertThat(provider.promptVersion()).isEqualTo("content-review-template-v1");

        ContentReviewSnapshot snapshot = snapshot("유기 그릇입니다.", completeInputs());
        AiJob job = job(snapshot, Instant.EPOCH);
        assertThat(job.isSimulated()).isTrue();
        ContentReviewProvider.Result result = provider.review(snapshot, job.getModelName());
        assertThat(result.review()).isInstanceOf(ValidatedContentReview.class);
        assertThat(result.usage()).isSameAs(AiJobUsage.NONE);
        assertThat(result.usage().inputTokens()).isNull();
        assertThat(result.usage().outputTokens()).isNull();
    }

    /** 보관본 재파싱, 실행 간격, 제공자 인스턴스 및 기본 로케일 차이가 결과를 바꾸지 않는다. */
    @Test
    @ResourceLock(Resources.LOCALE)
    void equalSnapshotsProduceEqualResults() {
        ContentReviewSnapshot snapshot = snapshot("특허 근거를  확인해요.", completeInputs());
        ContentReviewProvider.Result first = provider.review(snapshot, job(snapshot, Instant.EPOCH).getModelName());
        assertThat(provider.review(snapshot, provider.currentModelName())).isEqualTo(first);

        Locale previous = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"));
            AiJob later = job(snapshot, Instant.EPOCH.plusSeconds(86_400));
            ContentReviewProvider another = new MockContentReviewProvider();
            assertThat(another.review(ContentReviewSnapshot.parse(later.getInputSnapshot()), later.getModelName()))
                    .isEqualTo(first);
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, previous);
        }
    }

    /** 상품명이 비어도 검토한다. 없는 항목만 계약 순으로 안내하며 저장된 값이나 새 사실을 안내에 넣지 않는다. */
    @Test
    void reportsOnlyMissingProductAndProfileFieldsInOrder() {
        ProductDescriptionInputs complete = completeInputs();
        ProductDescriptionInputs incomplete = new ProductDescriptionInputs(
                changed(complete.product(), "name", null, "material", "\u00A0", "price", null, "description", null),
                changed(complete.creatorProfile(), "workshopName", null, "representativeWorks", null,
                        "region", null, "activityYears", null),
                complete.workProject(), complete.brandDocument());

        ValidatedContentReview result = review(snapshot("유기 그릇입니다.", incomplete));
        assertThat(result.summary()).isEqualTo("보완할 수 있는 정보가 있어요.");
        assertThat(result.missingInformation()).isEqualTo(
                "상품명, 소재, 가격, 상품 설명, 공방명, 대표 작품, 활동 지역, 활동 기간 정보를 알려 주시면 소개글을 보완할 수 있어요.");
        assertThat(result.factsToVerify()).isNull();
        assertThat(result.suggestions()).isEmpty();
        assertThat(result).isNotEqualTo(review(snapshot("유기 그릇입니다.", complete)));
    }

    /** 자료가 채워져 있고 본문에 후보가 없으면 선택 안내는 null이고 제안은 빈 배열이다. */
    @Test
    void returnsNoFindingsForFilledSourcesAndPlainBody() {
        ValidatedContentReview result = review(snapshot("유기 그릇입니다.", completeInputs()));
        assertThat(result.summary()).isEqualTo("모의 검토 범위에서 보완하거나 확인할 항목을 찾지 못했어요.");
        assertThat(result.missingInformation()).isNull();
        assertThat(result.factsToVerify()).isNull();
        assertThat(result.suggestions()).isEmpty();
    }

    /** 확정된 각 표현은 본문에 있을 때 사실 확인을 요청한다. */
    @ParameterizedTest
    @ValueSource(strings = {"명장", "무형문화재", "수상", "특허", "인증", "효능", "%"})
    void asksToVerifyEachGuardedTerm(String term) {
        ValidatedContentReview result = review(snapshot("원문에 " + term + " 표현이 있어요.", completeInputs()));
        assertThat(result.summary()).isEqualTo("근거를 확인할 표현이 있어요.");
        assertThat(result.factsToVerify()).isEqualTo("원문의 ‘" + term + "’ 표현은 근거와 표기를 확인해 주세요.");
        assertThat(result.suggestions()).isEmpty();
    }

    /** NFC로 찾되 중복은 안내 한 번으로 제한한다. 상품·제목에만 있는 표현은 본문 확인 항목이 아니다. */
    @Test
    void detectsDecomposedTermsAndRequestsProofEvenWhenSourceContainsThem() {
        String decomposed = Normalizer.normalize("명장", Normalizer.Form.NFD);
        ProductDescriptionInputs complete = completeInputs();
        ProductDescriptionInputs inputs = new ProductDescriptionInputs(
                changed(complete.product(), "description", "명장, 인증"), complete.creatorProfile(),
                complete.workProject(), complete.brandDocument());
        String body = "수상, " + decomposed + ", %와 수상 표기를 확인해요.";
        ContentReviewSnapshot snapshot = ContentReviewOutputFixtures.snapshot("특허", body, inputs);

        ValidatedContentReview result = review(snapshot);
        assertThat(result.factsToVerify()).isEqualTo("원문의 ‘명장’, ‘수상’, ‘%’ 표현은 근거와 표기를 확인해 주세요.");
        assertThat(result.suggestions()).isEmpty();
        assertThat(snapshot.text().body()).isEqualTo(body);
        assertThat(review(ContentReviewOutputFixtures.snapshot("특허", "유기 그릇입니다.", inputs)).factsToVerify())
                .isNull();
    }

    /** 한 줄 안의 두 칸만 다듬는다. 번호 목록, 탭, 마크업, 구분 공백과 CRLF 및 LF는 유지한다. */
    @Test
    void suggestsOneEditWithoutChangingFormattingOrUnicode() {
        String prefix = "  문단  들여쓰기.\r\n가나다   세 칸.\n가나다  구분\t열.\r\n"
                + "1. 목록  항목.\n항목  구분 | 값.\n줄 끝  \r\n";
        String decomposed = Normalizer.normalize("결", Normalizer.Form.NFD);
        String line = "그릇 🥣의 " + decomposed + "  무늬가  고와요.";
        String suffix = "\r\n\n다음 문단에는 인증 표기가 있어요.";
        String body = prefix + line + suffix;
        ProductDescriptionInputs complete = completeInputs();
        ProductDescriptionInputs inputs = new ProductDescriptionInputs(complete.product(),
                changed(complete.creatorProfile(), "productionMethod", null),
                complete.workProject(), complete.brandDocument());

        ValidatedContentReview result = review(snapshot(body, inputs));
        assertThat(result.missingInformation()).isEqualTo("작가의 제작 방식 정보를 알려 주시면 소개글을 보완할 수 있어요.");
        assertThat(result.summary()).isEqualTo("보완할 수 있는 정보가 있어요. 근거를 확인할 표현이 있어요. 공백 정리 제안 1개를 찾았어요.");
        assertThat(result.suggestions()).singleElement().satisfies(suggestion -> {
            assertThat(suggestion.sequenceNo()).isEqualTo(1);
            assertThat(suggestion.originalText()).isEqualTo(line);
            assertThat(suggestion.replacementText()).isEqualTo("그릇 🥣의 " + decomposed + " 무늬가 고와요.");
            assertThat(suggestion.reason()).isEqualTo("문장 안의 연속 공백을 한 칸으로 정리해 주세요.");
            assertThat(suggestion.startOffset()).isEqualTo(prefix.length());
            assertThat(suggestion.endOffset()).isEqualTo(prefix.length() + line.length());
        });
        ValidatedContentReview.Suggestion suggestion = result.suggestions().getFirst();
        assertThat(body.substring(0, suggestion.startOffset()) + suggestion.replacementText()
                + body.substring(suggestion.endOffset()))
                .isEqualTo(prefix + "그릇 🥣의 " + decomposed + " 무늬가 고와요." + suffix);
    }

    /** 제안 3개를 원문 위치 순서로 받는다. 네 번째 적격 줄은 상한 때문에 선택하지 않는다. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void returnsFirstThreeDistinctCandidatesInBodyOrder(boolean addFourth) {
        String third = "기법을  소개해요.";
        String second = "그릇을  살펴봐요.";
        String first = "형태를  확인해요.";
        String body = String.join("\r\n", first, second, third) + (addFourth ? "\n상품을  소개해요." : "");
        ValidatedContentReview result = review(snapshot(body, completeInputs()));

        assertThat(result.summary()).isEqualTo("공백 정리 제안 3개를 찾았어요.");
        assertThat(result.suggestions())
                .extracting(ValidatedContentReview.Suggestion::sequenceNo, ValidatedContentReview.Suggestion::originalText,
                        ValidatedContentReview.Suggestion::replacementText, ValidatedContentReview.Suggestion::startOffset,
                        ValidatedContentReview.Suggestion::endOffset)
                .containsExactly(tuple(1, first, "형태를 확인해요.", 0, first.length()),
                        tuple(2, second, "그릇을 살펴봐요.", body.indexOf(second), body.indexOf(second) + second.length()),
                        tuple(3, third, "기법을 소개해요.", body.indexOf(third), body.indexOf(third) + third.length()));
    }

    /** 반복 줄과 더 긴 줄에 든 구절, 서로 겹쳐 출현하는 구절을 제외한다. 유일한 긴 줄만 선택할 수 있다. */
    @Test
    void skipsRepeatedAndOverlappingOccurrences() {
        String body = "반복  문장.\n반복  문장.\n공방  안내.\n유기 공방  안내.\n"
                + "가. 나  다 가.\n  가. 나  다 가. 나  다 가.";
        assertThat(review(snapshot(body, completeInputs())).suggestions())
                .extracting(ValidatedContentReview.Suggestion::originalText)
                .containsExactly("유기 공방  안내.");
    }

    /** 코드나 HTML 내부의 표시 공백을 제안으로 만들지 않는다. */
    @ParameterizedTest
    @ValueSource(strings = {"```\n모양이  단정해요.\n```", "~~~\n모양이  단정해요.\n~~~", "<pre>\n모양이  단정해요.\n</pre>"})
    void preservesFormattedBlocks(String body) {
        assertThat(review(snapshot(body, completeInputs())).suggestions()).isEmpty();
    }

    /** 50,000 코드 단위 본문에서 필드 상한을 넘는 줄은 건너뛰고 경계에 맞는 줄 전체를 제안한다. */
    @Test
    void handlesMaximumBodyAndSuggestionLengths() {
        String oversizedLine = "가".repeat(44_995) + "  다.";
        String candidate = "나".repeat(4_996) + "  다.";
        String body = oversizedLine + "\n" + candidate;
        assertThat(body).hasSize(50_000);
        assertThat(review(snapshot(body, completeInputs())).suggestions()).singleElement().satisfies(suggestion -> {
            assertThat(suggestion.originalText()).isEqualTo(candidate).hasSize(5_000);
            assertThat(suggestion.replacementText()).isEqualTo("나".repeat(4_996) + " 다.");
            assertThat(suggestion.startOffset()).isEqualTo(45_000);
            assertThat(suggestion.endOffset()).isEqualTo(50_000);
        });
    }

    /** 손상된 합성 원문으로 공통 검증 실패가 빈 성공이나 대체 출력으로 바뀌지 않는지 확인한다. */
    @Test
    void propagatesInvalidOutputFromSharedValidation() {
        String malformed = "그릇  모양\uD800이 단정해요.";
        ContentReviewOutputFixtures.assertInvalid("짝 없는 서로게이트", ValidatedContentReview.FORMAT,
                () -> review(snapshot(malformed, completeInputs())), malformed);
    }

    /** 테스트 스냅샷에 대한 검증 완료 업무 결과. */
    private ValidatedContentReview review(ContentReviewSnapshot snapshot) {
        return provider.review(snapshot, provider.currentModelName()).review();
    }

    /** 시각이 다른 공통 AI 작업 객체를 메모리에서 만들며 접수·저장을 호출하지 않는다. */
    private AiJob job(ContentReviewSnapshot snapshot, Instant acceptedAt) {
        return AiJob.accept(1L, AiJobPurpose.CONTENT_REVIEW, snapshot.target().productId(), "mock-review-test",
                "0".repeat(64), snapshot.canonicalJson(), ContentReviewSnapshot.SCHEMA_VERSION,
                provider.promptVersion(), provider.provider(), provider.currentModelName(), acceptedAt);
    }

    /** 기본 원문 제목과 지정한 본문·출처로 검토 스냅샷을 만든다. */
    private static ContentReviewSnapshot snapshot(String body, ProductDescriptionInputs inputs) {
        return ContentReviewOutputFixtures.snapshot("상품 소개", body, inputs);
    }

    /** 기존 합성 출처의 비어 있던 계약 필드를 채운다. */
    private static ProductDescriptionInputs completeInputs() {
        ProductDescriptionInputs base = ContentReviewOutputFixtures.inputs("놋쇠", "놋 공방", null);
        return new ProductDescriptionInputs(changed(base.product(), "sizeDescription", "지름 15cm", "description", "유기 그릇"),
                changed(base.creatorProfile(), "representativeWorks", "그릇", "productionMethod", "방짜", "region", "서울"),
                base.workProject(), base.brandDocument());
    }

    /** 출처 ID와 버전을 유지하면서 테스트에 필요한 필드와 값 쌍만 바꾼다. */
    private static Source changed(Source source, Object... entries) {
        Map<String, Object> values = new LinkedHashMap<>(source.values());
        for (int index = 0; index < entries.length; index += 2) {
            values.put((String) entries[index], entries[index + 1]);
        }
        return new Source(source.id(), source.version(), values);
    }
}
