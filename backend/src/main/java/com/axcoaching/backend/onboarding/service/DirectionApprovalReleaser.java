package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The {@link DirectionApprovalRelease} of D-ST-01 (API 6.3, 8.6, 8.9; ERD 8.7).
 *
 * <p>{@link Propagation#MANDATORY}: it only joins the caller's D-ST-01 transaction (which already holds the
 * onboarding root and the story_answer row), so the answer change and the release commit or roll back
 * together; called without a transaction it fails instead of committing on its own.
 *
 * <p>Lock order root → story_answer → DIRECTION choice_item, the same order every other onboarding write
 * uses after the root (8.9). A missing DIRECTION row is 503 INITIALIZATION_REQUIRED and rolls the answer
 * back. Only {@code approved_at} (and through {@code @Version} the item version) changes; the current
 * bundle, the selection, per-candidate edits, the pending job pointer, other items and result versions
 * stay as they are.
 */
@Component
public class DirectionApprovalReleaser implements DirectionApprovalRelease {
    private final ChoiceItemRepository items;
    private final ChoiceItemService choices;

    public DirectionApprovalReleaser(ChoiceItemRepository items, ChoiceItemService choices) {
        this.items = items;
        this.choices = choices;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ChoiceItemResponse> releaseApproval(Instant changedAt) {
        ChoiceItem direction = items.findByProfileAndItemKeyForUpdate(CreatorProfile.SINGLETON_ID,
                        ChoiceItemKey.DIRECTION)
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        if (!direction.releaseApproval(changedAt)) return Optional.empty();
        items.flush();
        return Optional.of(choices.view(direction));
    }
}
