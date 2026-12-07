package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.global.text.BlankText;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * {@code ai.provider=mock}의 구성 제안(API B15.5): {@code modelName='depth-template-v1'},
 * {@code promptVersion='work-composition-template-v1'}, 외부 호출·과금 없음({@code simulated=true}). 원본 프로토타입의
 * 세 방향(소재와 쓰임·만드는 이야기·쓰는 장면)을 고정 문장으로 만들고, 작가 값은 이름표 뒤에 그대로 인용만 한다. 값이 없으면
 * 그 줄을 빼며 가격·이력·효능 같은 사실은 만들지 않는다. 본문이 1,000자를 넘을 줄은 통째로 뺀다(값을 자르지 않음).
 */
@Component
class MockWorkCompositionProvider implements WorkCompositionProvider {
    static final String MODEL_NAME = "depth-template-v1";
    static final String PROMPT_VERSION = "work-composition-template-v1";

    private final AiProperties properties;

    MockWorkCompositionProvider(AiProperties properties) {
        this.properties = properties;
    }

    @Override public String provider() { return AiJob.MOCK_PROVIDER; }

    @Override public String promptVersion() { return PROMPT_VERSION; }

    @Override public String currentModelName() { return MODEL_NAME; }

    @Override
    public Result compose(ProductDescriptionInputs inputs, String modelName) {
        simulateLatency();
        Map<String, Object> product = inputs.product().values();
        Map<String, Object> profile = inputs.creatorProfile().values();
        Map<String, Object> work = inputs.workProject().values();
        String name = quoted(product.get("name"));
        String subject = name == null ? "이 작품" : "‘" + name + "’";
        String material = quoted(product.get("material"));
        String method = quoted(product.get("productionMethod"));
        String workshop = quoted(profile.get("workshopName"));
        String context = quoted(work.get("context"));
        List<Candidate> candidates = List.of(
                new Candidate("소재와 쓰임을 먼저 보여주는 구성", text(List.of(
                        "상품 소개 → 소재와 만드는 방식 → 쓰임",
                        subject + "의 소재와 쓰임을 먼저 소개하고, 작가님이 적은 사실을 차례로 전합니다."),
                        line("소재", material), line("제작 방식", method), line("전하고 싶은 이야기", context)),
                        "상품의 특징과 사실을 먼저 전달하는 방향"),
                new Candidate("만드는 이야기를 담은 구성", text(List.of(
                        "만드는 과정 → 작가의 이야기 → 상품 소개",
                        "만드는 과정과 이 작품을 만든 이유를 먼저 들려준 뒤 " + subject + "을(를) 소개합니다."),
                        line("공방", workshop), line("제작 방식", method), line("전하고 싶은 이야기", context)),
                        "브랜드 이야기와 제작 과정을 이해시키는 방향"),
                new Candidate("쓰는 장면을 담은 구성", text(List.of(
                        "사용 장면 → 상품 소개 → 활용 제안",
                        subject + "이(가) 놓인 일상의 장면을 먼저 보여주고 상품 정보를 이어서 소개합니다."),
                        line("전하고 싶은 이야기", context)),
                        "고객이 고를 이유와 쓰임을 보여주는 방향"));
        return new Result(candidates, AiJobUsage.NONE);
    }

    private static String text(List<String> fixed, String... optional) {
        StringBuilder out = new StringBuilder(String.join("\n", fixed));
        for (String extra : optional) {
            if (extra == null) continue;
            if (out.length() + 1 + extra.length() > WorkCompositionOutput.TEXT_MAX) continue;
            out.append('\n').append(extra);
        }
        return out.toString();
    }

    private static String line(String label, String value) {
        return value == null ? null : label + ": " + value;
    }

    private static String quoted(Object value) {
        return value instanceof String text ? BlankText.blankToNull(BlankText.trim(text)) : null;
    }

    private void simulateLatency() {
        long millis = properties.getMockDelay().toMillis();
        if (millis <= 0) return;
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiJobFailure(AiJobErrorCode.WORKER_INTERRUPTED, "준비가 중단되었어요. 다시 시도해 주세요.");
        }
    }

}
