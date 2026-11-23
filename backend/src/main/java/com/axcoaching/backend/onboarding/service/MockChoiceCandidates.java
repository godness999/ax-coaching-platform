package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The in-server mock provider's templates ({@code modelName = depth-template-v1}, API 4.1): the same rules
 * as the frontend {@code onboardingMockService.js} ({@code firstDirections}, {@code brandCandidates},
 * {@code designCandidates}). It only rearranges the user's own inputs and fixed sentences; it never invents
 * titles, awards, history, effects or material ratios, and inputs that are skipped or too short are
 * already "" (API 8.3), giving the fact-free fallback sentences.
 *
 * <p>Server differences, both for safe storage: {@code evidence_text} stores the 100-character excerpt
 * (the frontend kept the full answer for DIRECTION, which could exceed VARCHAR(500)), and the excerpt
 * never ends in half of a surrogate pair (JS {@code slice(0, 100)} could).
 */
public final class MockChoiceCandidates {
    public static final String MODEL_NAME = "depth-template-v1";
    public static final String PROMPT_VERSION = "depth-template-v1";
    static final int EXCERPT_LENGTH = 100;

    private static final String[][][] BRAND_SETS = {
            {{"제작의 약속", "작품을 만들 때 지키는 기준을 먼저 전합니다."}, {"고객과의 약속", "고객이 작품을 이해할 수 있게 제작 과정을 설명합니다."}, {"오래 지킬 기준", "어떤 작품에도 같은 제작 기준을 적용합니다."}},
            {{"차분한 성격", "차분하게 작품의 이야기를 들려줍니다."}, {"가까운 성격", "가까운 말로 작업과 사용법을 전합니다."}, {"진솔한 성격", "과장 없이 작가의 말로 설명합니다."}},
            {{"시작의 순간", "작업을 시작한 계기부터 이야기합니다."}, {"계속한 이유", "지금도 작업을 이어가는 이유를 전합니다."}, {"처음과 지금", "처음의 생각이 지금의 작품으로 이어집니다."}},
            {{"고객을 먼저", "작품이 필요한 사람에게 쓰임을 설명합니다."}, {"사용할 때를 먼저", "작품을 만나는 생활 장면을 보여줍니다."}, {"관계를 먼저", "고객과 이어가고 싶은 관계를 이야기합니다."}},
            {{"소재와 기법", "소재와 만드는 방식을 먼저 보여줍니다."}, {"사용 경험", "사용하는 동안 느낄 점을 구체적으로 설명합니다."}, {"제작 기준", "작품의 형태와 제작 기준을 확인할 수 있게 합니다."}},
            {{"간결한 말투", "핵심을 짧고 분명하게 말합니다."}, {"친근한 말투", "편안한 존댓말로 답합니다."}, {"작가의 말투", "작가가 직접 말하듯 전합니다."}},
            {{"여백 있는 인상", "여백과 차분한 색으로 작품을 보여줍니다."}, {"소재의 인상", "재료의 색과 질감을 앞에 둡니다."}, {"작품 중심 인상", "사진과 간결한 글을 중심에 둡니다."}},
    };
    private static final String[] BRAND_REASONS = {"핵심을 먼저 전하는 방향", "사용할 장면을 생각한 방향", "만드는 사람의 시선을 담은 방향"};

    private MockChoiceCandidates() {}

    public static List<GeneratedCandidate> generate(ChoiceItemKey key, ChoiceInputs inputs) {
        return switch (key.getGroup()) {
            case DIRECTION -> directions(inputs);
            case BRAND -> brand(key.getSortOrder(), inputs);
            case DESIGN -> design(key, inputs);
        };
    }

    private static List<GeneratedCandidate> directions(ChoiceInputs in) {
        List<String> e = in.evidence();
        String shop = in.workshopName().isEmpty() ? "우리 공방" : in.workshopName();
        return List.of(
                direction("시작한 이유를 먼저", e.get(0), shop + "의 시작: ", "작업을 시작한 이야기를 중심으로 소개해요.",
                        "작가의 출발점부터 전하기"),
                direction("만나는 사람을 먼저", e.get(2), subject(shop) + " 만날 사람: ",
                        "이 작품을 만나는 사람과 장면을 중심으로 소개해요.", "고객이 작품을 만나는 장면부터 전하기"),
                direction("지키는 기준을 먼저", e.get(1), subject(shop) + " 지킬 기준: ",
                        "작품을 만들며 지키고 싶은 기준부터 소개해요.", "제작의 약속부터 전하기"));
    }

    private static GeneratedCandidate direction(String title, String evidence, String prefix, String fallback,
                                                String reason) {
        String excerpt = excerpt(evidence);
        return new GeneratedCandidate(title, null, evidence.isEmpty() ? fallback : prefix + excerpt, reason,
                emptyToNull(excerpt), null);
    }

    private static List<GeneratedCandidate> brand(int index, ChoiceInputs in) {
        String brief = excerpt(in.brief(index));
        List<GeneratedCandidate> result = new ArrayList<>();
        for (int j = 0; j < 3; j++) {
            String title = BRAND_SETS[index][j][0];
            String summary = BRAND_SETS[index][j][1];
            result.add(new GeneratedCandidate(title, summary, brief.isEmpty() ? summary : summary + "\n" + brief,
                    BRAND_REASONS[j], emptyToNull(brief), null));
        }
        return result;
    }

    private static List<GeneratedCandidate> design(ChoiceItemKey key, ChoiceInputs in) {
        return switch (key) {
            case DESIGN_PALETTE -> List.of(
                    designed("차분한 Sage·Forest", "주색 #818E88 / 글자 #30302C / 깊은 강조 #000C00 / 면 #FFFFFF",
                            "원본 색과 형태가 잘 보이는 조합", Map.of("swatches", List.of("#818E88", "#30302C", "#000C00", "#FFFFFF"))),
                    designed("따뜻한 Brown·White", "주색 #635043 / 글자 #30302C / 면 #FFFFFF / 보조 #F4F0EC",
                            "재료의 온기를 살리는 조합", Map.of("swatches", List.of("#635043", "#30302C", "#FFFFFF", "#F4F0EC"))),
                    designed("작품에 집중한 Charcoal", "주색 #30302C / 면 #FFFFFF / 선택 #E7ECE9 / 보조 #818E88",
                            "사진과 정보를 선명하게 보여주는 조합", Map.of("swatches", List.of("#30302C", "#FFFFFF", "#E7ECE9", "#818E88"))));
            case DESIGN_TYPOGRAPHY -> List.of(
                    designed("단정한 기본형", "SUITE 산세리프 · 제목 600 · 본문 400 · 본문 16px · 행간 1.6. 제목은 한 단계 크게, 버튼은 500으로.",
                            "읽기 쉬운 기본 위계", Map.of("typeFamily", "sans", "typeDetail", "SUITE · 제목 600 / 본문 400")),
                    designed("선명한 강조형", "SUITE 산세리프 · 제목 800 · 본문 400 · 본문 16px · 행간 1.5. 제목 대비를 키우고 나머지는 절제.",
                            "제목을 먼저 보여주는 위계", Map.of("typeFamily", "bold", "typeDetail", "SUITE · 제목 800 / 본문 400")),
                    designed("차분한 세리프형", "세리프 제목 · 산세리프 본문. 제목 500 · 본문 400 · 본문 16px · 행간 1.7. 한글 명조 계열 대체 서체 사용.",
                            "작품 이야기를 차분하게 전하는 조합", Map.of("typeFamily", "serif", "typeDetail", "세리프 제목 500 / SUITE 본문 400")));
            case DESIGN_LOGO -> {
                String name = in.workshopName().isEmpty() ? "작가님의 공방" : in.workshopName();
                yield List.of(
                        designed("동심원 심벌", name + "의 심벌을 세 개의 동심원과 중심 점으로 구성합니다. 이름은 심벌 옆에 별도로 표기합니다.",
                                "작은 프로필에서도 형태가 남아요", Map.of("symbol", "orbit", "symbolDetail", "원 세 개와 중심 점")),
                        designed("겹친 프레임 심벌", "같은 중심의 둥근 사각형을 겹쳐 " + name + "의 손작업과 쌓이는 시간을 표현합니다.",
                                "라벨과 도장에 쓰기 좋아요", Map.of("symbol", "frame", "symbolDetail", "둥근 사각형 세 겹")),
                        designed("포개진 원 심벌", "원을 세 줄로 포개어 만드는 과정의 층을 표현합니다. 단색에서도 사용할 수 있어요.",
                                "작품 태그에 단순하게 적용해요", Map.of("symbol", "stack", "symbolDetail", "원 세 개의 반복")));
            }
            case DESIGN_FORMAT -> List.of(
                    designed("SNS 먼저", "피드 1:1 · 스토리 9:16. 사진 → 제목 → 짧은 설명 순서.", "짧은 피드와 세로 화면에 맞는 배치",
                            Map.of("ratioPreview", "피드 1:1 · 스토리 9:16", "layout", 0)),
                    designed("상품 소개 먼저", "상품 대표 사진 1:1 · 상세 설명 연속 영역. 소재·규격·가격·사용 안내 포함.",
                            "상품 상세 정보를 먼저 보여주는 배치", Map.of("ratioPreview", "사진 · 정보 · 설명", "layout", 1)),
                    designed("인쇄와 행사 먼저", "소개 카드 A5 · 명함 90×50mm. 수령 일정과 인쇄 사양 확인.", "인쇄물에서 읽기 쉬운 배치",
                            Map.of("ratioPreview", "소개 카드 · 명함", "layout", 2)));
            case DESIGN_STYLE -> List.of(
                    designed("단정하고 촘촘하게", "모서리 8px · 간격 12/20px · 여백 24px. 정보가 많은 영역에 맞는 규칙.",
                            "작은 화면에서도 간결한 규칙", Map.of("style", Map.of("radius", 8, "gap", 12, "padding", 24))),
                    designed("균형 있게", "모서리 12px · 간격 16/24px · 여백 32px. 글과 이미지에 고르게 적용하는 규칙.",
                            "정보와 여백을 균형 있게", Map.of("style", Map.of("radius", 12, "gap", 16, "padding", 32))),
                    designed("넉넉하고 부드럽게", "모서리 20px · 간격 20/32px · 여백 40px. 이야기와 작품에 숨 쉴 공간을 주는 규칙.",
                            "작품과 문장을 여유 있게", Map.of("style", Map.of("radius", 20, "gap", 20, "padding", 40))));
            default -> throw new IllegalArgumentException("not a design item: " + key);
        };
    }

    private static GeneratedCandidate designed(String title, String text, String reason, Map<String, Object> attributes) {
        return new GeneratedCandidate(title, null, text, reason, null, attributes);
    }

    /**
     * Frontend {@code short()}: whitespace runs (the JS trim set) collapse to one space, trimmed, first 100
     * UTF-16 code units — without leaving half of a surrogate pair at the cut.
     */
    static String excerpt(String value) {
        var collapsed = new StringBuilder(value.length());
        boolean inSpace = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (BlankText.isBlank(String.valueOf(c))) {
                if (!inSpace) collapsed.append(' ');
                inSpace = true;
            } else {
                collapsed.append(c);
                inSpace = false;
            }
        }
        String trimmed = BlankText.trim(collapsed.toString());
        if (trimmed.length() <= EXCERPT_LENGTH) return trimmed;
        int end = Character.isHighSurrogate(trimmed.charAt(EXCERPT_LENGTH - 1)) ? EXCERPT_LENGTH - 1 : EXCERPT_LENGTH;
        return trimmed.substring(0, end);
    }

    /** Korean subject particle: 이 after a final consonant, otherwise 가 (frontend {@code subject}). */
    static String subject(String word) {
        int code = word.charAt(word.length() - 1) - 0xAC00;
        return word + (code >= 0 && code <= 11171 && code % 28 != 0 ? "이" : "가");
    }

    private static String emptyToNull(String value) {
        return value.isEmpty() ? null : value;
    }
}
