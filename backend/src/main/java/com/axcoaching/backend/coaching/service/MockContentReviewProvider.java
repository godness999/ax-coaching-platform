package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs;
import com.axcoaching.backend.writing.service.ProductDescriptionOutputRules;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** B14.15의 content-review-template-v1 규칙으로 저장 스냅샷만 검토하는 모의 제공자. */
@Component
final class MockContentReviewProvider implements ContentReviewProvider {
    /** 모의 작업에 기록할 기존 DEPTH 템플릿 모델 이름. */
    private static final String MODEL_NAME = "depth-template-v1";
    /** 검토 문구, 후보 선정 순서 및 제외 규칙의 버전. */
    private static final String PROMPT_VERSION = "content-review-template-v1";

    /** B13.5 상품 출처의 보완 안내용 이름. 표시 순서는 PRODUCT_FIELDS를 따른다. */
    private static final Map<String, String> PRODUCT_LABELS = Map.of(
            "name", "상품명", "material", "소재", "sizeDescription", "크기", "price", "가격",
            "productionMethod", "상품 제작 방식", "description", "상품 설명");
    /** B13.5 공방 출처의 보완 안내용 이름. 표시 순서는 PROFILE_FIELDS를 따른다. */
    private static final Map<String, String> PROFILE_LABELS = Map.of(
            "workshopName", "공방명", "creatorName", "작가명", "workField", "작업 분야",
            "representativeWorks", "대표 작품", "productionMethod", "작가의 제작 방식",
            "region", "활동 지역", "activityYears", "활동 기간");

    /** 글자로 시작하고 문장부호로 끝나는 줄. 제어 문자, 문단 구분 문자와 주요 마크업 기호가 있는 줄은 건너뛴다. */
    private static final Pattern PROSE_LINE = Pattern.compile("^\\p{L}[^\\p{Cc}\\p{Zl}\\p{Zp}<>|`*_\\[\\]\\\\]*[.!?。！？]$");
    /** 글자 또는 그 뒤 결합 문자와 다음 글자 사이의 ASCII 공백 두 칸. 결합 문자를 포함한 양옆은 치환하지 않는다. */
    private static final Pattern DOUBLE_SPACE = Pattern.compile("(?<=[\\p{L}\\p{M}]) {2}(?=\\p{L})");
    /** 원문에서 달라지는 부분을 설명하는 고정 이유. */
    private static final String SPACE_REASON = "문장 안의 연속 공백을 한 칸으로 정리해 주세요.";

    /** 모의 제공자 식별자. AiJob이 이 값으로 simulated를 파생한다. */
    @Override
    public String provider() {
        return AiJob.MOCK_PROVIDER;
    }

    /** 현재 결정적 검토 규칙의 버전. */
    @Override
    public String promptVersion() {
        return PROMPT_VERSION;
    }

    /** 새 모의 검토 작업에 기록할 모델 이름. */
    @Override
    public String currentModelName() {
        return MODEL_NAME;
    }

    /** 스냅샷으로 출력 한 건을 만든 뒤 공통 검증을 한 번 적용한다. 이 템플릿은 고정 모델로만 동작한다. */
    @Override
    public Result review(ContentReviewSnapshot snapshot, String modelName) {
        String body = snapshot.text().body();
        String missing = missingInformation(snapshot.inputs());
        String facts = factsToVerify(body);
        List<ContentReviewOutput.Suggestion> suggestions = suggestions(body);
        ContentReviewOutput output = new ContentReviewOutput(
                summary(missing, facts, suggestions.size()), missing, facts, suggestions);
        return new Result(ValidatedContentReview.validate(snapshot, output), AiJobUsage.NONE);
    }

    /** 상품부터 공방까지 계약 순서대로 빈 항목의 이름만 모아 선택적인 보완 안내를 만든다. */
    private static String missingInformation(ProductDescriptionInputs inputs) {
        List<String> missing = new ArrayList<>();
        addMissing(missing, inputs.product(), ProductDescriptionInputs.PRODUCT_FIELDS, PRODUCT_LABELS);
        addMissing(missing, inputs.creatorProfile(), ProductDescriptionInputs.PROFILE_FIELDS, PROFILE_LABELS);
        return missing.isEmpty() ? null : String.join(", ", missing) + " 정보를 알려 주시면 소개글을 보완할 수 있어요.";
    }

    /** W1의 공백 판정과 null을 기준으로 본다. 입력된 활동 기간과 가격은 값이 있으면 그대로 입력된 것으로 본다. */
    private static void addMissing(List<String> missing, ProductDescriptionInputs.Source source,
                                   List<String> fields, Map<String, String> labels) {
        for (String field : fields) {
            Object value = source.values().get(field);
            if (value == null || value instanceof String text && BlankText.isBlank(text)) {
                missing.add(labels.get(field));
            }
        }
    }

    /** 원문 비교에만 NFC를 적용한다. 출처에 있더라도 사실 확인을 요청하며, 각 표현은 목록 순서로 한 번만 안내한다. */
    private static String factsToVerify(String body) {
        String normalized = ProductDescriptionOutputRules.nfc(body);
        List<String> terms = ProductDescriptionOutputRules.GUARDED_TERMS.stream()
                .filter(normalized::contains)
                .map(term -> "‘" + term + "’")
                .toList();
        return terms.isEmpty() ? null : "원문의 " + String.join(", ", terms) + " 표현은 근거와 표기를 확인해 주세요.";
    }

    /** 유일한 문장형 줄 전체를 본문 순서대로 제안한다. 코드 울타리나 HTML 후보가 있으면 본문 서식을 그대로 둔다. */
    private static List<ContentReviewOutput.Suggestion> suggestions(String body) {
        if (body.contains("```") || body.contains("~~~") || body.indexOf('<') >= 0) return List.of();
        List<ContentReviewOutput.Suggestion> suggestions = new ArrayList<>();
        var lines = body.lines().iterator();
        while (lines.hasNext() && suggestions.size() < ValidatedContentReview.MAX_SUGGESTIONS) {
            String line = lines.next();
            if (line.length() > ValidatedContentReview.TEXT_MAX_LENGTH || !line.contains("  ")
                    || line.contains("   ") || !PROSE_LINE.matcher(line).matches()) continue;
            String replacement = DOUBLE_SPACE.matcher(line).replaceAll(" ");
            if (replacement.equals(line) || !occursOnce(body, line)) continue;
            suggestions.add(new ContentReviewOutput.Suggestion(line, replacement, SPACE_REASON));
        }
        return suggestions;
    }

    /** 원문과 정확히 비교하며, 첫 출현 다음 코드 단위부터 다시 찾아 겹치는 출현도 제외한다. */
    private static boolean occursOnce(String body, String line) {
        int first = body.indexOf(line);
        return first >= 0 && body.indexOf(line, first + 1) < 0;
    }

    /** 보완 정보, 사실 확인, 개선 제안 순서로 발견 내용을 요약한다. */
    private static String summary(String missing, String facts, int suggestionCount) {
        List<String> findings = new ArrayList<>();
        if (missing != null) findings.add("보완할 수 있는 정보가 있어요.");
        if (facts != null) findings.add("근거를 확인할 표현이 있어요.");
        if (suggestionCount > 0) findings.add("공백 정리 제안 " + suggestionCount + "개를 찾았어요.");
        return findings.isEmpty() ? "모의 검토 범위에서 보완하거나 확인할 항목을 찾지 못했어요."
                : String.join(" ", findings);
    }
}
