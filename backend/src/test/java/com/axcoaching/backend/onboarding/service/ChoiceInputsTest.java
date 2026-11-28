package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.StoryAnswerRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** API 8.3 evidence/basis, the generation input hash and the job snapshot — DB-free. */
class ChoiceInputsTest {

    private static ChoiceInputs with(List<String> evidence, String shop, String works, String brandText, boolean approved) {
        return new ChoiceInputs(evidence, shop, works, ChoiceTestFixtures.BRAND_KEYS.stream()
                .map(k -> new ChoiceInputs.BrandLine(k, brandText, approved)).toList());
    }

    @Test void basisFollowsApi83() {
        ChoiceInputs in = ChoiceTestFixtures.inputs();
        List<String> e = ChoiceTestFixtures.EVIDENCE;
        assertThat(in.basis(ChoiceItemKey.DIRECTION)).isEqualTo(List.of(e, "새벽공방"));
        assertThat(CanonicalJson.write(in.basis(ChoiceItemKey.DIRECTION))).as("nested like the frontend")
                .startsWith("[[\"처음 배운 날의 기억이에요\",");
        assertThat(in.basis(ChoiceItemKey.BRAND_MISSION)).isEqualTo(e.get(1));
        assertThat(in.basis(ChoiceItemKey.BRAND_ESSENCE)).isEqualTo(e.get(3));
        assertThat(in.basis(ChoiceItemKey.BRAND_STORY)).isEqualTo(e.get(0));
        assertThat(in.basis(ChoiceItemKey.BRAND_TARGET)).isEqualTo(e.get(2));
        assertThat(in.basis(ChoiceItemKey.BRAND_POSITIONING)).isEqualTo("그릇 · 물레 성형");
        assertThat(in.basis(ChoiceItemKey.BRAND_VOICE)).isEqualTo("");
        assertThat(in.basis(ChoiceItemKey.BRAND_VISUAL)).isEqualTo(e.get(3));
        assertThat(in.basis(ChoiceItemKey.DESIGN_LOGO)).isEqualTo("새벽공방");
        assertThat(in.basis(ChoiceItemKey.DESIGN_PALETTE)).isEqualTo("");
        assertThat(in.basisHash(ChoiceItemKey.DESIGN_PALETTE)).isEqualTo(CanonicalJson.sha256Hex(""));
    }

    @Test void inputHashCoversWhatEachPurposeUses() {
        List<String> changedEvidence = new ArrayList<>(ChoiceTestFixtures.EVIDENCE);
        changedEvidence.set(4, "5");
        ChoiceInputs base = with(ChoiceTestFixtures.EVIDENCE, "새벽공방", "그릇", "문장입니다", true);
        ChoiceInputs evidence = with(changedEvidence, "새벽공방", "그릇", "문장입니다", true);
        ChoiceInputs shop = with(ChoiceTestFixtures.EVIDENCE, "아침공방", "그릇", "문장입니다", true);
        ChoiceInputs works = with(ChoiceTestFixtures.EVIDENCE, "새벽공방", "컵", "문장입니다", true);
        ChoiceInputs brandText = with(ChoiceTestFixtures.EVIDENCE, "새벽공방", "그릇", "다른 문장입니다", true);
        ChoiceInputs brandApproval = with(ChoiceTestFixtures.EVIDENCE, "새벽공방", "그릇", "문장입니다", false);

        for (ChoiceItemKey key : ChoiceItemKey.values()) {
            String hash = base.inputHash(key);
            assertThat(evidence.inputHash(key)).as(key + " evidence").isNotEqualTo(hash);
            assertThat(shop.inputHash(key)).as(key + " workshop").isNotEqualTo(hash);
            boolean brand = key.getGroup() == ChoiceItemGroup.BRAND;
            boolean design = key.getGroup() == ChoiceItemGroup.DESIGN;
            assertThat(works.inputHash(key).equals(hash)).as(key + " works").isEqualTo(!brand);
            assertThat(brandText.inputHash(key).equals(hash)).as(key + " brand text").isEqualTo(!design);
            assertThat(brandApproval.inputHash(key).equals(hash)).as(key + " brand approval").isEqualTo(!design);
            assertThat(base.inputHash(key)).as("deterministic").isEqualTo(hash);
        }
        assertThat(base.inputHash(ChoiceItemKey.BRAND_MISSION)).as("item key is part of the input")
                .isNotEqualTo(base.inputHash(ChoiceItemKey.BRAND_ESSENCE));
    }

    @Test void snapshotRoundTripsAndIsCanonical() {
        ChoiceInputs in = ChoiceTestFixtures.inputs();
        var snapshot = ChoiceSnapshot.of(AiJobPurpose.BRAND_LAYER, 12L, ChoiceItemKey.BRAND_STORY, 6L, in);
        String json = snapshot.write(3L, List.of(1L, 1L, 2L, 0L, 4L));
        assertThat(json).isEqualTo(snapshot.write(3L, List.of(1L, 1L, 2L, 0L, 4L)));
        assertThat(json).contains("\"expectedItemVersion\":\"6\"", "\"choiceItemId\":\"12\"", "\"schemaVersion\":1",
                "\"storyAnswerVersions\":[\"1\",\"1\",\"2\",\"0\",\"4\"]");
        var parsed = ChoiceSnapshot.parse(json);
        assertThat(parsed).isEqualTo(snapshot);
        assertThat(parsed.basisHash()).isEqualTo(in.basisHash(ChoiceItemKey.BRAND_STORY));
        assertThat(parsed.inputHash()).isEqualTo(in.inputHash(ChoiceItemKey.BRAND_STORY));
        // MySQL normalizes JSON spacing/key order; values are what matter.
        assertThat(ChoiceSnapshot.parse(json.replace(",", ", ").replace(":", ": "))).isEqualTo(snapshot);
        assertThatIllegalStateException().isThrownBy(() -> ChoiceSnapshot.parse(json.replace("\"schemaVersion\":1", "\"schemaVersion\":2")));
    }

    @Test void readerBuildsEvidenceWorksAndReadiness() {
        var profiles = mock(CreatorProfileRepository.class);
        var answers = mock(StoryAnswerRepository.class);
        var items = mock(ChoiceItemRepository.class);
        CreatorProfile profile = OnboardingTestEntities.instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorName", "작가");
        ReflectionTestUtils.setField(profile, "workField", "   ");
        ReflectionTestUtils.setField(profile, "workshopName", "  새벽공방 ");
        ReflectionTestUtils.setField(profile, "representativeWorks", " 그릇 ");
        ReflectionTestUtils.setField(profile, "version", 9L);
        when(profiles.findById(1L)).thenReturn(Optional.of(profile));
        when(answers.findByProfileOrderBySortOrder(1L)).thenReturn(List.of(
                OnboardingTestEntities.answer(StoryQuestionKey.ORIGIN, 1, "  처음 배운 날 ", " 추가 설명\n", false),
                OnboardingTestEntities.answer(StoryQuestionKey.PRINCIPLE, 1, "좋은 재료만", null, true),
                OnboardingTestEntities.answer(StoryQuestionKey.CUSTOMER, 1, "짧음", "길게 쓴 추가 설명", false),
                OnboardingTestEntities.answer(StoryQuestionKey.IMPRESSION, 1, null, null, false),
                OnboardingTestEntities.answer(StoryQuestionKey.MONTHLY_GOAL, 1, "3", null, false)));
        when(items.findSelectionsByGroup(1L, ChoiceItemGroup.BRAND)).thenReturn(ChoiceTestFixtures.brandSelections(true, "문장입니다"));

        var read = new ChoiceInputReader(profiles, answers, items).read(1L);
        assertThat(read.inputs().evidence()).as("skipped and invalid answers give \"\"")
                .containsExactly("처음 배운 날 \n 추가 설명", "", "", "", "3");
        assertThat(read.inputs().workshopName()).isEqualTo("새벽공방");
        assertThat(read.inputs().works()).isEqualTo("그릇");
        assertThat(read.aboutReady()).as("workField is blank").isFalse();
        assertThat(read.profileVersion()).isEqualTo(9L);
        assertThat(read.inputs().brand()).hasSize(7).allSatisfy(b -> assertThat(b.approved()).isTrue());

        ReflectionTestUtils.setField(profile, "workField", "도자");
        ReflectionTestUtils.setField(profile, "productionMethod", "물레");
        assertThat(new ChoiceInputReader(profiles, answers, items).read(1L).inputs().works()).isEqualTo("그릇 · 물레");

        when(answers.findByProfileOrderBySortOrder(1L)).thenReturn(List.of());
        assertThatThrownBy(() -> new ChoiceInputReader(profiles, answers, items).read(1L))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED));
    }
}
