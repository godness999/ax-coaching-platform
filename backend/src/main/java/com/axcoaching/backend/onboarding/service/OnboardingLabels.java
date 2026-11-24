package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import java.util.List;

/**
 * The fixed screen labels the server templates use (API 8.1: the server owns only the composition templates
 * {@code result-v1}/{@code checkpoint-v1}). Copied verbatim from the frontend {@code app/questionContent.js}
 * ({@code brandLayerNames}, {@code brandFriendly}, {@code designLayerNames}, {@code designFriendly},
 * {@code storyQuestions[].summaryLabel}, {@code checkpointMeta[].label}); a wording change there is a template
 * change here (bump the template version).
 */
final class OnboardingLabels {
    private OnboardingLabels() {}

    /** BRAND 0~6 area names (영역 이름). */
    static final List<String> BRAND_LAYER_NAMES = List.of("미션·비전·가치", "에센스·퍼스널리티", "브랜드 스토리",
            "타깃·제공 가치", "포지셔닝", "말투·슬로건", "시각 방향");
    /** BRAND 0~6 plain names (쉬운 이름). */
    static final List<String> BRAND_FRIENDLY = List.of("브랜드의 약속", "브랜드의 성격", "시작한 이야기",
            "고객과 전할 가치", "우리 작품을 고를 이유", "말투와 문장", "눈에 보이는 인상");
    /** DESIGN 0~4 item names (항목 이름). */
    static final List<String> DESIGN_LAYER_NAMES = List.of("컬러 팔레트", "서체 조합", "로고", "채널별 판형", "스타일 시트");
    /** DESIGN 0~4 plain names used in the DESIGN summary. */
    static final List<String> DESIGN_FRIENDLY = List.of("색", "타이포그래피", "이름·로고", "사용할 곳", "한눈에 보는 스타일");
    /** Story answers 0~4 summary labels. */
    static final List<String> STORY_SUMMARY_LABELS = List.of("시작한 계기", "지키는 생각", "떠올린 고객", "바라는 인상",
            "이번 달 목표");
    /** Workshop name used in titles when none is entered (the app never invents a name). */
    static final String DEFAULT_WORKSHOP = "우리 공방";

    /** Stage summary label ({@code checkpointMeta[stage].label}). */
    static String stageLabel(CheckpointStage stage) {
        return switch (stage) {
            case ABOUT -> "작가님 소개";
            case START -> "처음 이야기";
            case BRAND -> "브랜드 정리";
            case PRODUCTS -> "상품·사진";
            case DESIGN -> "디자인";
        };
    }
}
