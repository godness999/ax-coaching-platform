package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceSelection;
import com.axcoaching.backend.onboarding.repository.StoryAnswerRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Reads the current inputs of one stage (API 8.4 table) with plain reads and hands them to
 * {@link CheckpointTemplates}. Call after the onboarding root lock in a write transaction (onboarding inputs
 * cannot change before commit; products are not locked, API 8.9), or in a read-only REPEATABLE READ transaction
 * (D-ON-01: every stage read from one snapshot). Missing initial rows are 503
 * INITIALIZATION_REQUIRED, never empty defaults. At most one profile/answer/group query per stage.
 */
@Component
public class CheckpointInputReader {
    private final CreatorProfileRepository profiles;
    private final StoryAnswerRepository answers;
    private final ChoiceItemRepository items;
    private final OnboardingProducts products;

    public CheckpointInputReader(CreatorProfileRepository profiles, StoryAnswerRepository answers,
                                 ChoiceItemRepository items, OnboardingProducts products) {
        this.profiles = profiles;
        this.answers = answers;
        this.items = items;
        this.products = products;
    }

    CheckpointTemplates.StageInputs read(long profileId, CheckpointStage stage) {
        return switch (stage) {
            case ABOUT -> CheckpointTemplates.about(profiles.findById(profileId)
                    .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED)));
            case START -> {
                List<StoryAnswer> story = answers.findByProfileOrderBySortOrder(profileId);
                if (story.size() != 5) throw new ApiException(ErrorCode.INITIALIZATION_REQUIRED);
                yield CheckpointTemplates.start(story, group(profileId, ChoiceItemGroup.DIRECTION, 1).getFirst());
            }
            case BRAND -> CheckpointTemplates.brand(group(profileId, ChoiceItemGroup.BRAND, 7));
            case PRODUCTS -> CheckpointTemplates.products(products.read(profileId));
            case DESIGN -> CheckpointTemplates.design(group(profileId, ChoiceItemGroup.DESIGN, 5));
        };
    }

    private List<ChoiceSelection> group(long profileId, ChoiceItemGroup group, int size) {
        List<ChoiceSelection> selections = items.findSelectionsByGroup(profileId, group);
        if (selections.size() != size) throw new ApiException(ErrorCode.INITIALIZATION_REQUIRED);
        return selections;
    }
}
