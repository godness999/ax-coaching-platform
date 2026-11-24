package com.axcoaching.backend.onboarding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.axcoaching.backend.onboarding.dto.CheckpointSection;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.onboarding.repository.ChoiceSelection;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * DB-free checkpoint-v1 readiness, signature hash and section text (API 8.2, 8.4; frontend
 * {@code stageReady}/{@code checkpointSignature}/{@code buildCheckpointSections}), result-v1 bodies (API 8.5)
 * and the stored sections JSON contract (ERD 4.26, body ≤ 60,000).
 */
class CheckpointTemplatesTest {
    private static final Instant AT = Instant.parse("2026-11-24T08:00:00Z");
    private static final String MISSING = "아직 적지 않으셨어요.";

    private static CreatorProfile profile(String name, String field, String works, String method, String workshop,
                                          Integer years, String region, String regionCode, String link) {
        CreatorProfile profile = OnboardingTestEntities.instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorName", name);
        ReflectionTestUtils.setField(profile, "workField", field);
        ReflectionTestUtils.setField(profile, "representativeWorks", works);
        ReflectionTestUtils.setField(profile, "productionMethod", method);
        ReflectionTestUtils.setField(profile, "workshopName", workshop);
        ReflectionTestUtils.setField(profile, "activityYears", years);
        ReflectionTestUtils.setField(profile, "region", region);
        ReflectionTestUtils.setField(profile, "regionCode", regionCode);
        ReflectionTestUtils.setField(profile, "referenceLink", link);
        return profile;
    }

    private static ChoiceSelection selection(ChoiceItemKey key, boolean approved, String text, Integer no, String title) {
        return new ChoiceSelection(key, key.getSortOrder(), approved ? AT : null, no == null ? null : 100L + no,
                no == null ? null : 1, text, null, no, title);
    }

    private static List<ChoiceSelection> group(String prefix, boolean approved, String text) {
        return Arrays.stream(ChoiceItemKey.values()).filter(k -> k.name().startsWith(prefix))
                .map(k -> selection(k, approved, text + " " + k.getSortOrder(), 0, "후보 " + k.getSortOrder())).toList();
    }

    private static List<StoryAnswer> answers(String... texts) {
        List<StoryAnswer> list = new ArrayList<>();
        StoryQuestionKey[] keys = StoryQuestionKey.values();
        for (int i = 0; i < 5; i++) list.add(OnboardingTestEntities.answer(keys[i], 1, texts[i], null, false));
        return list;
    }

    // --- ABOUT -------------------------------------------------------------------------------------------

    @Test void aboutSectionsReadinessAndSignature() {
        var full = CheckpointTemplates.about(profile(" 예시 작가 ", "도자", "그릇", "물레", "새벽공방", 12, "서울 마포구", "A",
                "@example"));
        assertThat(full.ready()).isTrue();
        assertThat(full.sections()).extracting(CheckpointSection::heading)
                .containsExactly("작가님과 작업", "재료와 활동", "공방과 작업 장소");
        assertThat(full.sections().get(0).body()).isEqualTo("작가님: 예시 작가\n작업 분야: 도자\n주요 작품: 그릇");
        assertThat(full.sections().get(1).body()).isEqualTo("재료·기법: 물레\n작업 기간: 12년");
        assertThat(full.sections().get(2).body()).isEqualTo("공방·브랜드: 새벽공방\n작업 지역: 서울 마포구\n작품을 볼 수 있는 곳: @example");

        var empty = CheckpointTemplates.about(profile("작가", "  ", null, null, null, null, null, null, null));
        assertThat(empty.ready()).as("workField blank").isFalse();
        assertThat(empty.sections().get(1).body()).isEqualTo("재료·기법: " + MISSING + "\n작업 기간: " + MISSING);
        assertThat(empty.sections().get(2).body()).startsWith("공방·브랜드: 아직 정하지 않으셨어요.\n");

        String hash = full.inputHash();
        assertThat(hash).matches("[0-9a-f]{64}");
        assertThat(CheckpointTemplates.about(profile("예시 작가", "도자", "그릇", "물레", "새벽공방", 12, "서울 마포구", "Q",
                "@example ")).inputHash()).as("trim and region code are not part of the signature").isEqualTo(hash);
        assertThat(CheckpointTemplates.about(profile("예시 작가", "도자", "그릇", "물레", "새벽공방", 13, "서울 마포구", "A",
                "@example")).inputHash()).as("activity years").isNotEqualTo(hash);
    }

    // --- START -------------------------------------------------------------------------------------------

    @Test void startSectionsUseAnswersSkipsAndTheDirection() {
        List<StoryAnswer> story = answers(" 처음 배운 날 ", null, "선물할 사람", "따뜻한 인상", "3");
        ReflectionTestUtils.setField(story.get(3), "skipped", true);
        var direction = selection(ChoiceItemKey.DIRECTION, true, "작은 기쁨을 전하는 공방", 1, "방향 B");
        var inputs = CheckpointTemplates.start(story, direction);
        assertThat(inputs.ready()).isTrue();
        assertThat(inputs.sections().get(0).body()).isEqualTo(String.join("\n",
                "시작한 계기: 처음 배운 날", "지키는 생각: " + MISSING, "떠올린 고객: 선물할 사람", "바라는 인상: 나중에 답하기",
                "이번 달 목표: 3점"));
        assertThat(inputs.sections().get(1)).isEqualTo(new CheckpointSection("함께 고른 첫 방향", "작은 기쁨을 전하는 공방"));

        var unapproved = CheckpointTemplates.start(story, selection(ChoiceItemKey.DIRECTION, false, "작은 기쁨을 전하는 공방", 1, "방향 B"));
        assertThat(unapproved.ready()).isFalse();
        assertThat(unapproved.inputHash()).as("approval is not in the START signature (decision: acceptance also checks readiness)")
                .isEqualTo(inputs.inputHash());
        ReflectionTestUtils.setField(story.get(1), "detailText", "보충");
        assertThat(CheckpointTemplates.start(story, direction).inputHash()).as("detail text").isNotEqualTo(inputs.inputHash());
        var none = CheckpointTemplates.start(answers("", "", "", "", ""), selection(ChoiceItemKey.DIRECTION, false, "", null, null));
        assertThat(none.sections().get(1).body()).isEqualTo(MISSING);
    }

    // --- BRAND / DESIGN ---------------------------------------------------------------------------------

    @Test void brandSectionsGroupTheSevenAreas() {
        var inputs = CheckpointTemplates.brand(group("BRAND_", true, "브랜드 문장"));
        assertThat(inputs.ready()).isTrue();
        assertThat(inputs.sections()).extracting(CheckpointSection::heading)
                .containsExactly("브랜드의 중심", "고객과 작품", "말과 이미지의 기준");
        assertThat(inputs.sections().get(0).body()).isEqualTo(String.join("\n",
                "브랜드의 약속 (미션·비전·가치): 브랜드 문장 0", "브랜드의 성격 (에센스·퍼스널리티): 브랜드 문장 1",
                "시작한 이야기 (브랜드 스토리): 브랜드 문장 2"));
        assertThat(inputs.sections().get(2).body()).isEqualTo(
                "말투와 문장 (말투·슬로건): 브랜드 문장 5\n눈에 보이는 인상 (시각 방향): 브랜드 문장 6");

        List<ChoiceSelection> shortText = new ArrayList<>(group("BRAND_", true, "브랜드 문장"));
        shortText.set(3, selection(ChoiceItemKey.BRAND_TARGET, true, " 넷 ", 0, "후보"));
        assertThat(CheckpointTemplates.brand(shortText).ready()).as("trim length < 5").isFalse();
        assertThat(CheckpointTemplates.brand(group("BRAND_", false, "브랜드 문장")).inputHash())
                .as("approval is part of the BRAND signature").isNotEqualTo(inputs.inputHash());
    }

    @Test void designSectionsShowCandidateTitlesAndTexts() {
        var inputs = CheckpointTemplates.design(group("DESIGN_", true, "디자인 문장"));
        assertThat(inputs.ready()).isTrue();
        assertThat(inputs.sections().get(0).body()).startsWith("색: 후보 0\n  디자인 문장 0\n타이포그래피: 후보 1\n  디자인 문장 1");
        assertThat(inputs.sections().get(1).heading()).isEqualTo("다음에 쓸 곳");

        List<ChoiceSelection> other = new ArrayList<>(group("DESIGN_", true, "디자인 문장"));
        other.set(0, selection(ChoiceItemKey.DESIGN_PALETTE, true, "디자인 문장 0", 2, "후보 0"));
        assertThat(CheckpointTemplates.design(other).inputHash()).as("selected candidate number").isNotEqualTo(inputs.inputHash());
        List<ChoiceSelection> unselected = new ArrayList<>(group("DESIGN_", true, "디자인 문장"));
        unselected.set(4, selection(ChoiceItemKey.DESIGN_STYLE, false, "", null, null));
        var notReady = CheckpointTemplates.design(unselected);
        assertThat(notReady.ready()).isFalse();
        assertThat(notReady.sections().get(0).body()).endsWith("한눈에 보는 스타일: " + MISSING + "\n  " + MISSING);
    }

    // --- PRODUCTS ----------------------------------------------------------------------------------------

    @Test void productSectionsAndPhotoStorageKeyInTheSignature() {
        var photo = new OnboardingProducts.Photo(31L, "front.jpg", "products/1/a.jpg");
        var product = new OnboardingProducts.Representative(7L, "칠보 팔찌", "순동", new BigDecimal("1234567"), null,
                "유약을 올려 구워요", "작은 선물", List.of(photo));
        var inputs = CheckpointTemplates.products(new OnboardingProducts.Snapshot(true, product));
        assertThat(inputs.ready()).isTrue();
        assertThat(inputs.sections().get(0).body()).isEqualTo("칠보 팔찌 · 순동 · 1,234,567원");
        assertThat(inputs.sections().get(1).body()).isEqualTo("만드는 방식: 유약을 올려 구워요\n소개: 작은 선물");
        assertThat(inputs.sections().get(2).body()).isEqualTo("1장 등록했어요. 원본 사진을 기준으로 확인해 주세요.");

        var replaced = new OnboardingProducts.Representative(7L, "칠보 팔찌", "순동", new BigDecimal("1234567"), null,
                "유약을 올려 구워요", "작은 선물", List.of(new OnboardingProducts.Photo(31L, "front.jpg", "products/1/b.jpg")));
        assertThat(CheckpointTemplates.products(new OnboardingProducts.Snapshot(true, replaced)).inputHash())
                .as("same file name, replaced file").isNotEqualTo(inputs.inputHash());

        var bare = new OnboardingProducts.Representative(8L, "그릇", "흙", new BigDecimal("12000"), null, null, null, List.of());
        var bareInputs = CheckpointTemplates.products(new OnboardingProducts.Snapshot(true, bare));
        assertThat(bareInputs.sections().get(1).body()).isEqualTo("상세 설명은 나중에 보태셔도 돼요.");
        assertThat(bareInputs.sections().get(2).body()).isEqualTo("0장 등록했어요. 사진은 나중에 올려도 돼요.");

        var none = CheckpointTemplates.products(new OnboardingProducts.Snapshot(false, OnboardingProducts.Representative.NONE));
        assertThat(none.ready()).isFalse();
        assertThat(none.sections().get(0).body()).isEqualTo(MISSING + " · " + MISSING + " · " + MISSING);
        assertThat(CheckpointTemplates.won(new BigDecimal("0"))).isEqualTo("0원");
        assertThat(CheckpointTemplates.won(new BigDecimal("999999999999"))).isEqualTo("999,999,999,999원");
    }

    @Test void everyStageHasItsOwnHashForEqualInputs() {
        Set<String> hashes = new HashSet<>();
        hashes.add(CheckpointTemplates.brand(group("BRAND_", true, "x")).inputHash());
        hashes.add(CheckpointTemplates.design(group("DESIGN_", true, "x")).inputHash());
        hashes.add(CheckpointTemplates.products(new OnboardingProducts.Snapshot(false, OnboardingProducts.Representative.NONE)).inputHash());
        hashes.add(CheckpointTemplates.about(profile(null, null, null, null, null, null, null, null, null)).inputHash());
        assertThat(hashes).hasSize(4);
        assertThat(CheckpointTemplates.brand(group("BRAND_", true, "x")).inputHash())
                .as("deterministic").isEqualTo(CheckpointTemplates.brand(group("BRAND_", true, "x")).inputHash());
    }

    // --- body limit and stored JSON -----------------------------------------------------------------------

    /** Decision 2026-11-24: the section body limit holds the longest summary of valid inputs. */
    @Test void longestValidInputsFitTheSectionLimit() {
        String max = "가".repeat(5_000);
        var start = CheckpointTemplates.start(answers(max, max, max, max, "999999"),
                selection(ChoiceItemKey.DIRECTION, true, max, 0, "t"));
        var design = CheckpointTemplates.design(Arrays.stream(ChoiceItemKey.values()).filter(k -> k.name().startsWith("DESIGN_"))
                .map(k -> selection(k, true, max, 2, "t".repeat(100))).toList());
        var brand = CheckpointTemplates.brand(Arrays.stream(ChoiceItemKey.values()).filter(k -> k.name().startsWith("BRAND_"))
                .map(k -> selection(k, true, max, 2, "t")).toList());
        for (var inputs : List.of(start, design, brand)) {
            assertThat(inputs.sections()).as(inputs.stage() + ": the old 5,000 limit would fail")
                    .anySatisfy(s -> assertThat(s.body().length()).isGreaterThan(5_000));
            assertThat(inputs.sections()).allSatisfy(s ->
                    assertThat(s.body().length()).isLessThanOrEqualTo(CheckpointSectionsCodec.MAX_BODY));
            assertThat(CheckpointSectionsCodec.decode(CheckpointSectionsCodec.encode(inputs.sections()))).isEqualTo(inputs.sections());
        }
    }

    @Test void sectionsJsonRoundTripsAndRejectsBrokenShapes() {
        var sections = List.of(new CheckpointSection("제목", "줄1\n  줄2 \"따옴표\""), new CheckpointSection("빈 본문", ""));
        String json = CheckpointSectionsCodec.encode(sections);
        assertThat(CheckpointSectionsCodec.decode(json)).isEqualTo(sections);
        assertThat(CheckpointSectionsCodec.decode("[{\"body\": \"b\", \"heading\": \"h\"}]"))
                .as("MySQL key order/spacing").containsExactly(new CheckpointSection("h", "b"));
        for (String broken : List.of("{}", "[]", "[{\"heading\":\"h\"}]", "[{\"heading\":\"h\",\"body\":1}]",
                "[{\"heading\":\"\",\"body\":\"b\"}]", "[{\"heading\":\"h\",\"body\":\"b\",\"x\":1}]", "not json",
                "[1]")) {
            assertThatIllegalStateException().as(broken).isThrownBy(() -> CheckpointSectionsCodec.decode(broken));
        }
        assertThatIllegalStateException().isThrownBy(() -> CheckpointSectionsCodec.encode(List.of()));
        assertThatIllegalStateException().isThrownBy(() -> CheckpointSectionsCodec.encode(
                List.of(new CheckpointSection("h".repeat(101), "b"))));
        assertThatIllegalStateException().isThrownBy(() -> CheckpointSectionsCodec.encode(
                List.of(new CheckpointSection("h", "b".repeat(60_001)))));
        assertThat(CheckpointSectionsCodec.decode(CheckpointSectionsCodec.encode(
                List.of(new CheckpointSection("h", "b".repeat(60_000)))))).hasSize(1);
    }

    // --- result-v1 ---------------------------------------------------------------------------------------

    @Test void resultBodiesMatchTheFrontendRecordResultStrings() {
        assertThat(ResultTemplates.firstDocument("", "  첫 방향 문장 ")).isEqualTo(
                new ResultTemplates.Composed("우리 공방 첫 브랜드 문서", "  첫 방향 문장 "));
        assertThat(ResultTemplates.firstDocument(" 새벽공방 ", "x").title()).isEqualTo("새벽공방 첫 브랜드 문서");

        var brand = ResultTemplates.brandDocument("새벽공방", group("BRAND_", true, "문장"));
        assertThat(brand.title()).isEqualTo("새벽공방 브랜드 문서");
        assertThat(brand.body()).startsWith("브랜드의 약속 (미션·비전·가치)\n문장 0\n\n브랜드의 성격 (에센스·퍼스널리티)\n문장 1\n\n")
                .endsWith("눈에 보이는 인상 (시각 방향)\n문장 6");

        var design = ResultTemplates.designSystem(null, group("DESIGN_", true, "문장"));
        assertThat(design.title()).isEqualTo("우리 공방 디자인 자산");
        assertThat(design.body()).startsWith("컬러 팔레트 · 후보 0\n문장 0\n\n서체 조합 · 후보 1\n문장 1")
                .endsWith("스타일 시트 · 후보 4\n문장 4");

        var checkpoint = ResultTemplates.checkpoint(CheckpointStage.PRODUCTS,
                List.of(new CheckpointSection("첫 상품", "a"), new CheckpointSection("사진", "b")));
        assertThat(checkpoint).isEqualTo(new ResultTemplates.Composed("상품·사진 정리 문서", "첫 상품\na\n\n사진\nb"));
        assertThat(ResultTemplates.checkpoint(CheckpointStage.ABOUT, List.of(new CheckpointSection("h", "b"))).title())
                .isEqualTo("작가님 소개 정리 문서");
    }
}
