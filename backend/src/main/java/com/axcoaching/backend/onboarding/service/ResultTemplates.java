package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.dto.CheckpointSection;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.repository.ChoiceSelection;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code result-v1} (API 8.5): deterministic title/body of the onboarding result versions, the same strings
 * the frontend {@code recordResult} calls build today. Only confirmed user inputs are joined; nothing is
 * generated, no AI is called. Text is kept as given (no trimming of the sentences).
 */
final class ResultTemplates {
    static final String VERSION = "result-v1";

    private ResultTemplates() {}

    /** Title and body of one result version. */
    record Composed(String title, String body) {}

    /** BRAND_FIRST_DOCUMENT: {@code {공방명 또는 '우리 공방'} 첫 브랜드 문서} · the DIRECTION text. */
    static Composed firstDocument(String workshopName, String directionText) {
        return new Composed(workshop(workshopName) + " 첫 브랜드 문서", directionText);
    }

    /** BRAND_DOCUMENT: {@code ‘쉬운 이름 (영역 이름)\n문장’} of the 7 areas joined with a blank line. */
    static Composed brandDocument(String workshopName, List<ChoiceSelection> brand) {
        requireSize(brand, 7);
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            parts.add(OnboardingLabels.BRAND_FRIENDLY.get(i) + " (" + OnboardingLabels.BRAND_LAYER_NAMES.get(i) + ")\n"
                    + brand.get(i).text());
        }
        return new Composed(workshop(workshopName) + " 브랜드 문서", String.join("\n\n", parts));
    }

    /** DESIGN_SYSTEM: {@code ‘항목 이름 · 후보 제목\n문장’} of the 5 items joined with a blank line. */
    static Composed designSystem(String workshopName, List<ChoiceSelection> design) {
        requireSize(design, 5);
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ChoiceSelection item = design.get(i);
            parts.add(OnboardingLabels.DESIGN_LAYER_NAMES.get(i) + " · "
                    + (item.selectedTitle() == null ? "" : item.selectedTitle()) + "\n" + item.text());
        }
        return new Composed(workshop(workshopName) + " 디자인 자산", String.join("\n\n", parts));
    }

    /** CHECKPOINT_{STAGE}: {@code {단계 이름} 정리 문서} · {@code ‘제목\n내용’} of the accepted sections. */
    static Composed checkpoint(CheckpointStage stage, List<CheckpointSection> sections) {
        List<String> parts = sections.stream().map(s -> s.heading() + "\n" + s.body()).toList();
        return new Composed(OnboardingLabels.stageLabel(stage) + " 정리 문서", String.join("\n\n", parts));
    }

    /** The trimmed workshop name, or '우리 공방' when none is entered. */
    static String workshop(String workshopName) {
        String name = workshopName == null ? "" : BlankText.trim(workshopName);
        return name.isEmpty() ? OnboardingLabels.DEFAULT_WORKSHOP : name;
    }

    private static void requireSize(List<ChoiceSelection> group, int size) {
        if (group.size() != size) throw new IllegalStateException("group must have " + size + " items: " + group.size());
    }
}
