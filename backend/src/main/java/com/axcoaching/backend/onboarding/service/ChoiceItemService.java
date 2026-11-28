package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.CandidateEditCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResult;
import com.axcoaching.backend.onboarding.dto.SelectionCommand;
import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceCandidateRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-CH-03 selection, D-CH-04 per-candidate edit (API 6.4; ERD 8.7 steps 5~6) and the choice_item part of
 * server-start initialization. Each write is one transaction, lock order root → choice_item →
 * choice_candidate, decision order:
 * root (503) → item (503 when missing) → candidate of this item (404 otherwise, also for unknown IDs) →
 * expectedVersion (409) → candidate in the current bundle (409 CANDIDATE_NOT_CURRENT) → [edit: it is the
 * selected candidate (422 CANDIDATE_NOT_SELECTED)] → no-op check → write + flush → response.
 *
 * <p>Selecting another candidate or changing the selected candidate's text releases the item's approval
 * and bumps its version; per-candidate edits of other candidates and earlier bundles are never touched,
 * so A edit → B select → A select shows A's edit again. No idempotency key: a resent request carries a
 * stale version and gets 409 (API 3.6).
 */
@Service
public class ChoiceItemService {
    private final OnboardingProgressRepository progress;
    private final ChoiceItemRepository items;
    private final ChoiceCandidateRepository candidates;
    private final ChoiceInputReader reader;
    private final Clock clock;

    public ChoiceItemService(OnboardingProgressRepository progress, ChoiceItemRepository items,
                             ChoiceCandidateRepository candidates, ChoiceInputReader reader, Clock clock) {
        this.progress = progress;
        this.items = items;
        this.candidates = candidates;
        this.reader = reader;
        this.clock = clock;
    }

    /** D-CH-03: 200 ChoiceItemResult with {@code results: []}; the same candidate again is a no-op. */
    @Transactional
    public ChoiceItemResult select(long profileId, SelectionCommand command) {
        OnboardingRoot.lock(profileId, progress);
        ChoiceItem item = lockItem(profileId, command.itemKey());
        ChoiceCandidate candidate = currentCandidate(item, command.candidateId(), command.expectedVersion());
        if (item.select(candidate.getChoiceCandidateId(), clock.instant())) {
            items.flush();
        }
        return ChoiceItemResult.withoutResults(view(profileId, item));
    }

    /**
     * D-CH-04: stores the selected current candidate's own edit ({@code ""} is a kept empty edit). The same
     * text is a no-op; a change releases the approval and bumps the item version.
     */
    @Transactional
    public ChoiceItemResult edit(long profileId, CandidateEditCommand command) {
        OnboardingRoot.lock(profileId, progress);
        ChoiceItem item = lockItem(profileId, command.itemKey());
        ChoiceCandidate candidate = currentCandidate(item, command.candidateId(), command.expectedVersion());
        if (!candidate.getChoiceCandidateId().equals(item.getSelectedCandidateId())) {
            throw new ApiException(ErrorCode.CANDIDATE_NOT_SELECTED);
        }
        Instant now = clock.instant();
        if (candidate.edit(command.editedText(), now)) {
            item.markCandidateEdited(now);
            candidates.flush();
            items.flush();
        }
        return ChoiceItemResult.withoutResults(view(profileId, item));
    }

    /** Server-start only: adds the 13 missing items; existing rows and state are never overwritten. */
    @Transactional
    public void ensureInitialRows() {
        items.insertInitialRowsIfAbsent(clock.instant());
    }

    /**
     * API 7.1 ChoiceItem of a locked/read item: its current bundle and {@code candidatesStale} (current
     * basis hash ≠ stored basis_hash). Reads current inputs, so call after the root lock.
     */
    ChoiceItemResponse view(long profileId, ChoiceItem item) {
        Integer generation = item.getCurrentGenerationNo();
        List<ChoiceCandidate> bundle = generation == null ? List.of()
                : candidates.findBundle(item.getChoiceItemId(), generation);
        boolean stale = generation != null && reader.read(profileId).inputs().candidatesStale(item);
        return ChoiceItemResponse.from(item, bundle, stale);
    }

    private ChoiceItem lockItem(long profileId, ChoiceItemKey key) {
        return items.findByProfileAndItemKeyForUpdate(profileId, key)
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
    }

    private ChoiceCandidate currentCandidate(ChoiceItem item, long candidateId, long expectedVersion) {
        ChoiceCandidate candidate = candidates.findByItemAndIdForUpdate(item.getChoiceItemId(), candidateId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, List.of(),
                        Map.of("resourceType", "CHOICE_CANDIDATE")));
        ChoiceItemChecks.requireVersion(item, expectedVersion);
        if (!item.isCurrentGeneration(candidate.getGenerationNo())) {
            throw new ApiException(ErrorCode.CANDIDATE_NOT_CURRENT);
        }
        return candidate;
    }
}
