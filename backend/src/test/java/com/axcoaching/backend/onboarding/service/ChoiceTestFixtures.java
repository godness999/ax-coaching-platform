package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceSelection;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.springframework.test.util.ReflectionTestUtils;

/** Detached choice entities and inputs for mock unit tests (DB-free). */
final class ChoiceTestFixtures {
    static final Instant UPDATED = Instant.parse("2026-11-23T08:00:00Z");
    static final List<String> EVIDENCE = List.of("처음 배운 날의 기억이에요", "좋은 재료만 고릅니다", "선물할 사람을 떠올려요",
            "따뜻한 인상을 바라요", "3");
    static final List<ChoiceItemKey> BRAND_KEYS = Arrays.stream(ChoiceItemKey.values())
            .filter(k -> k.getGroup() == com.axcoaching.backend.onboarding.entity.ChoiceItemGroup.BRAND).toList();

    private ChoiceTestFixtures() {}

    static ChoiceItem item(ChoiceItemKey key, long id, long version) {
        ChoiceItem item = OnboardingTestEntities.instance(ChoiceItem.class);
        ReflectionTestUtils.setField(item, "choiceItemId", id);
        ReflectionTestUtils.setField(item, "itemGroup", key.getGroup());
        ReflectionTestUtils.setField(item, "itemKey", key);
        ReflectionTestUtils.setField(item, "sortOrder", key.getSortOrder());
        ReflectionTestUtils.setField(item, "version", version);
        ReflectionTestUtils.setField(item, "createdAt", UPDATED);
        ReflectionTestUtils.setField(item, "updatedAt", UPDATED);
        return item;
    }

    /** An item showing bundle {@code generation} (basis hash given), optionally with a selection/approval. */
    static ChoiceItem itemWithBundle(ChoiceItemKey key, long id, long version, int generation, String basisHash,
                                     Long selected, boolean approved) {
        ChoiceItem item = item(key, id, version);
        ReflectionTestUtils.setField(item, "currentGenerationNo", generation);
        ReflectionTestUtils.setField(item, "basisHash", basisHash);
        ReflectionTestUtils.setField(item, "selectedCandidateId", selected);
        ReflectionTestUtils.setField(item, "approvedAt", approved ? UPDATED : null);
        return item;
    }

    static ChoiceCandidate candidate(ChoiceItem item, int generation, int no, long id) {
        ChoiceCandidate c = ChoiceCandidate.generated(item, generation, no, "후보 " + id, null, "원문 " + id, "이유",
                null, null, 7L, UPDATED);
        ReflectionTestUtils.setField(c, "choiceCandidateId", id);
        return c;
    }

    static ChoiceInputs inputs(List<String> evidence, String workshopName, String works) {
        return new ChoiceInputs(evidence, workshopName, works,
                BRAND_KEYS.stream().map(k -> new ChoiceInputs.BrandLine(k, "브랜드 문장 " + k.getSortOrder(), true)).toList());
    }

    static ChoiceInputs inputs() {
        return inputs(EVIDENCE, "새벽공방", "그릇 · 물레 성형");
    }

    static List<ChoiceSelection> brandSelections(boolean approved, String text) {
        return BRAND_KEYS.stream().map(k -> new ChoiceSelection(k, k.getSortOrder(), approved ? UPDATED : null,
                100L + k.getSortOrder(), 1, text, null, 0, "후보")).toList();
    }

    static ChoiceInputReader.Snapshot snapshot(ChoiceInputs inputs, boolean aboutReady, List<ChoiceSelection> brand) {
        return new ChoiceInputReader.Snapshot(inputs, aboutReady, brand, 3L, List.of(1L, 1L, 2L, 0L, 4L));
    }
}
