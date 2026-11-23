package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceSelection;
import com.axcoaching.backend.onboarding.repository.StoryAnswerRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.util.List;
import java.util.StringJoiner;
import org.springframework.stereotype.Component;

/**
 * Reads the current generation inputs (profile, 5 story answers, brand selections) with plain reads.
 * Call only after the onboarding root lock in a write transaction (so the values cannot change before
 * commit and the read view starts after the lock), or in a read-only transaction. Missing initial rows are
 * 503 INITIALIZATION_REQUIRED, never empty defaults. Three queries, no per-item loading.
 */
@Component
public class ChoiceInputReader {
    private final CreatorProfileRepository profiles;
    private final StoryAnswerRepository answers;
    private final ChoiceItemRepository items;

    public ChoiceInputReader(CreatorProfileRepository profiles, StoryAnswerRepository answers,
                             ChoiceItemRepository items) {
        this.profiles = profiles;
        this.answers = answers;
        this.items = items;
    }

    public Snapshot read() {
        CreatorProfile profile = profiles.findById(CreatorProfile.SINGLETON_ID)
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        List<StoryAnswer> story = answers.findByProfileOrderBySortOrder(CreatorProfile.SINGLETON_ID);
        if (story.size() != 5) throw new ApiException(ErrorCode.INITIALIZATION_REQUIRED);
        List<ChoiceSelection> brand = items.findSelectionsByGroup(CreatorProfile.SINGLETON_ID, ChoiceItemGroup.BRAND);
        if (brand.size() != 7) throw new ApiException(ErrorCode.INITIALIZATION_REQUIRED);

        List<String> evidence = story.stream().map(ChoiceInputReader::evidence).toList();
        var works = new StringJoiner(" · ");
        String representativeWorks = BlankText.trim(nullToEmpty(profile.getRepresentativeWorks()));
        String productionMethod = BlankText.trim(nullToEmpty(profile.getProductionMethod()));
        if (!representativeWorks.isEmpty()) works.add(representativeWorks);
        if (!productionMethod.isEmpty()) works.add(productionMethod);
        var inputs = new ChoiceInputs(evidence, BlankText.trim(nullToEmpty(profile.getWorkshopName())), works.toString(),
                brand.stream().map(s -> new ChoiceInputs.BrandLine(s.itemKey(), s.text(), s.approved())).toList());
        boolean aboutReady = !BlankText.isBlank(profile.getCreatorName()) && !BlankText.isBlank(profile.getWorkField());
        return new Snapshot(inputs, aboutReady, brand, profile.getVersion(),
                story.stream().map(StoryAnswer::getVersion).toList());
    }

    /** API 8.3 evidence: "" for skipped or invalid answers. */
    static String evidence(StoryAnswer answer) {
        if (answer.isSkipped() || !StoryAnswerRules.valid(answer)) return "";
        return StoryAnswerRules.summary(answer.getAnswerText(), answer.getDetailText());
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /**
     * Current inputs plus what prerequisites and the snapshot's source record need.
     *
     * @param aboutReady API 8.2 ABOUT: creatorName and workField not blank
     */
    public record Snapshot(ChoiceInputs inputs, boolean aboutReady, List<ChoiceSelection> brandSelections,
                           long profileVersion, List<Long> answerVersions) {}
}
