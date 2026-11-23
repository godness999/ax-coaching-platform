package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Mock provider templates (frontend onboardingMockService.js rules) — DB-free. */
class MockChoiceCandidatesTest {
    private static final List<String> EMPTY = List.of("", "", "", "", "");

    @Test void everyItemProducesThreeValidCandidatesWithAndWithoutInputs() {
        for (ChoiceItemKey key : ChoiceItemKey.values()) {
            for (ChoiceInputs in : List.of(ChoiceTestFixtures.inputs(), ChoiceTestFixtures.inputs(EMPTY, "", ""))) {
                var result = MockChoiceCandidates.generate(key, in);
                assertThat(result).as(key.name()).hasSize(3);
                assertThatCode(() -> ChoiceCandidateValidator.validate(key, result)).as(key.name()).doesNotThrowAnyException();
            }
        }
    }

    @Test void directionsUseExcerptsAndTheRightParticle() {
        var result = MockChoiceCandidates.generate(ChoiceItemKey.DIRECTION, ChoiceTestFixtures.inputs());
        assertThat(result).extracting(GeneratedCandidate::title)
                .containsExactly("시작한 이유를 먼저", "만나는 사람을 먼저", "지키는 기준을 먼저");
        assertThat(result).extracting(GeneratedCandidate::text).containsExactly(
                "새벽공방의 시작: 처음 배운 날의 기억이에요", "새벽공방이 만날 사람: 선물할 사람을 떠올려요",
                "새벽공방이 지킬 기준: 좋은 재료만 고릅니다");
        assertThat(result).extracting(GeneratedCandidate::evidence)
                .containsExactly("처음 배운 날의 기억이에요", "선물할 사람을 떠올려요", "좋은 재료만 고릅니다");
        assertThat(result).allSatisfy(c -> assertThat(c.attributes()).isNull());

        var plain = MockChoiceCandidates.generate(ChoiceItemKey.DIRECTION,
                ChoiceTestFixtures.inputs(ChoiceTestFixtures.EVIDENCE, "도예", ""));
        assertThat(plain.get(1).text()).startsWith("도예가 만날 사람: ");
        var noShop = MockChoiceCandidates.generate(ChoiceItemKey.DIRECTION,
                ChoiceTestFixtures.inputs(ChoiceTestFixtures.EVIDENCE, "", ""));
        assertThat(noShop.get(0).text()).startsWith("우리 공방의 시작: ");
        assertThat(noShop.get(1).text()).startsWith("우리 공방이 만날 사람: ");

        var none = MockChoiceCandidates.generate(ChoiceItemKey.DIRECTION, ChoiceTestFixtures.inputs(EMPTY, "새벽공방", ""));
        assertThat(none).extracting(GeneratedCandidate::text).as("no facts invented without evidence").containsExactly(
                "작업을 시작한 이야기를 중심으로 소개해요.", "이 작품을 만나는 사람과 장면을 중심으로 소개해요.",
                "작품을 만들며 지키고 싶은 기준부터 소개해요.");
        assertThat(none).allSatisfy(c -> assertThat(c.evidence()).isNull());
    }

    @Test void brandUsesTheMappedBasisText() {
        var in = ChoiceTestFixtures.inputs();
        var mission = MockChoiceCandidates.generate(ChoiceItemKey.BRAND_MISSION, in);
        assertThat(mission.get(0).title()).isEqualTo("제작의 약속");
        assertThat(mission.get(0).summary()).isEqualTo("작품을 만들 때 지키는 기준을 먼저 전합니다.");
        assertThat(mission.get(0).text()).isEqualTo("작품을 만들 때 지키는 기준을 먼저 전합니다.\n좋은 재료만 고릅니다");
        assertThat(mission).extracting(GeneratedCandidate::reason)
                .containsExactly("핵심을 먼저 전하는 방향", "사용할 장면을 생각한 방향", "만드는 사람의 시선을 담은 방향");
        assertThat(MockChoiceCandidates.generate(ChoiceItemKey.BRAND_ESSENCE, in).get(0).evidence()).isEqualTo("따뜻한 인상을 바라요");
        assertThat(MockChoiceCandidates.generate(ChoiceItemKey.BRAND_STORY, in).get(0).evidence()).isEqualTo("처음 배운 날의 기억이에요");
        assertThat(MockChoiceCandidates.generate(ChoiceItemKey.BRAND_TARGET, in).get(0).evidence()).isEqualTo("선물할 사람을 떠올려요");
        assertThat(MockChoiceCandidates.generate(ChoiceItemKey.BRAND_POSITIONING, in).get(0).evidence()).isEqualTo("그릇 · 물레 성형");
        var voice = MockChoiceCandidates.generate(ChoiceItemKey.BRAND_VOICE, in);
        assertThat(voice.get(0).text()).as("no basis → summary only").isEqualTo("핵심을 짧고 분명하게 말합니다.");
        assertThat(voice.get(0).evidence()).isNull();
        assertThat(MockChoiceCandidates.generate(ChoiceItemKey.BRAND_VISUAL, in).get(0).evidence()).isEqualTo("따뜻한 인상을 바라요");
    }

    @Test void designAttributesAndLogoName() {
        var in = ChoiceTestFixtures.inputs();
        assertThat(MockChoiceCandidates.generate(ChoiceItemKey.DESIGN_PALETTE, in).get(0).attributes())
                .isEqualTo(Map.of("swatches", List.of("#818E88", "#30302C", "#000C00", "#FFFFFF")));
        assertThat(MockChoiceCandidates.generate(ChoiceItemKey.DESIGN_LOGO, in).get(1).text()).contains("새벽공방의 손작업");
        assertThat(MockChoiceCandidates.generate(ChoiceItemKey.DESIGN_LOGO, ChoiceTestFixtures.inputs(EMPTY, "", "")).get(0).text())
                .startsWith("작가님의 공방의 심벌");
        assertThat(MockChoiceCandidates.generate(ChoiceItemKey.DESIGN_FORMAT, in)).extracting(c -> c.attributes().get("layout"))
                .containsExactly(0, 1, 2);
        assertThat(MockChoiceCandidates.generate(ChoiceItemKey.DESIGN_STYLE, in).get(2).attributes())
                .isEqualTo(Map.of("style", Map.of("radius", 20, "gap", 20, "padding", 40)));
    }

    @Test void excerptCollapsesWhitespaceAndNeverSplitsASurrogatePair() {
        assertThat(MockChoiceCandidates.excerpt("  처음\n\t 배운  날  ")).isEqualTo("처음 배운 날");
        assertThat(MockChoiceCandidates.excerpt("가".repeat(150))).hasSize(100);
        assertThat(MockChoiceCandidates.excerpt("a".repeat(99) + "😀")).isEqualTo("a".repeat(99));
        assertThat(MockChoiceCandidates.excerpt("a".repeat(98) + "😀b")).isEqualTo("a".repeat(98) + "😀");
        assertThat(MockChoiceCandidates.excerpt("")).isEmpty();
    }

    @Test void subjectParticleFollowsTheFinalConsonant() {
        assertThat(MockChoiceCandidates.subject("공방")).isEqualTo("공방이");
        assertThat(MockChoiceCandidates.subject("도예")).isEqualTo("도예가");
        assertThat(MockChoiceCandidates.subject("Studio")).isEqualTo("Studio가");
    }
}
