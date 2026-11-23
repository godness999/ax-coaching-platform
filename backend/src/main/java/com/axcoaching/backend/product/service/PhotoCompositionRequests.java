package com.axcoaching.backend.product.service;

import com.axcoaching.backend.product.entity.ProductImage.CompositionRequest;
import java.util.List;
import java.util.regex.Pattern;

/** Deterministic photo-request-v1 preview, mirroring the frontend template. */
final class PhotoCompositionRequests {
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Zs}\\u2028\\u2029\\uFEFF]+");

    private PhotoCompositionRequests() {}

    static List<CompositionRequest> build(String prompt) {
        String brief = prompt == null ? "" : WHITESPACE.matcher(prompt).replaceAll(" ").trim();
        if (brief.length() > 100) {
            int end = Character.isHighSurrogate(brief.charAt(99)) ? 99 : 100;
            brief = brief.substring(0, end);
        }
        String wish = brief.isEmpty() ? "" : " 요청: " + brief + ".";
        return List.of(
                new CompositionRequest("정면 스튜디오 · 요청안",
                        "부드러운 정면 빛, 밝은 무채색 배경, 자연스러운 접촉 그림자. 원본 형태·문양·고유색 보존." + wish,
                        "실제 AI 이미지 응답 연결 전의 요청 구성 예시"),
                new CompositionRequest("브랜드 톤 · 요청안",
                        "저채도 세이지 배경, 상품 색은 유지, 빛과 경계가 자연스럽게 이어지도록 합성." + wish,
                        "기존 브랜드 색과 제품을 연결하는 요청"),
                new CompositionRequest("상세 컷 · 요청안",
                        "제품의 세부 문양과 경계를 선명하게. 비율·디테일·고유 색 보존." + wish,
                        "세부 정보 확인을 위한 요청"));
    }
}
