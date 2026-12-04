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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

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
    private final TransactionTemplate ownership;
    private final TransactionTemplate write;

    public ChoiceItemService(OnboardingProgressRepository progress, ChoiceItemRepository items,
                             ChoiceCandidateRepository candidates, ChoiceInputReader reader, Clock clock,
                             PlatformTransactionManager transactionManager) {
        this.progress = progress;
        this.items = items;
        this.candidates = candidates;
        this.reader = reader;
        this.clock = clock;
        ownership = new TransactionTemplate(transactionManager);
        ownership.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        ownership.setReadOnly(true);
        write = new TransactionTemplate(transactionManager);
    }

    /** D-CH-03: 200 ChoiceItemResult with {@code results: []}; the same candidate again is a no-op. */
    public ChoiceItemResult select(long profileId, SelectionCommand command) {
        requireOwnedCandidate(profileId, command.itemKey(), command.candidateId());
        return write.execute(status -> {
            OnboardingRoot.lock(profileId, progress);
            ChoiceItem item = lockItem(profileId, command.itemKey());
            ChoiceCandidate candidate = currentCandidate(item, command.candidateId(), command.expectedVersion());
            if (item.select(candidate.getChoiceCandidateId(), clock.instant())) {
                items.flush();
            }
            return ChoiceItemResult.withoutResults(view(profileId, item));
        });
    }

    /**
     * D-CH-04: stores the selected current candidate's own edit ({@code ""} is a kept empty edit). The same
     * text is a no-op; a change releases the approval and bumps the item version.
     */
    public ChoiceItemResult edit(long profileId, CandidateEditCommand command) {
        requireOwnedCandidate(profileId, command.itemKey(), command.candidateId());
        return write.execute(status -> {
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
        });
    }

    /**
     * AUTH-2-2: 잠금 전 소유 확인(별도 읽기 전용 트랜잭션의 일반 조회). 후보가 이 프로필의 그 항목 소속이 아니면(남의 후보·없는
     * 후보) 잠금 없이 404다. 후보 잠금 조회는 PK로 남의 후보 행을 먼저 잠그려다 그 행을 쥔 다른 계정의 쓰기를 기다릴 수
     * 있었다. 후보의 항목·소유자는 바뀌지 않으므로 낡지 않으며, 쓰기 트랜잭션은 기존 순서(루트 → 항목 → 후보)로 다시 확인한다.
     * 오류 본문은 기존 후보 404와 같다. 그 항목 자체가 없으면(초기화 누락) 여기서 거절하지 않고 쓰기 경로가 기존대로 503
     * {@code INITIALIZATION_REQUIRED}를 낸다(자기 루트·항목 잠금만 하므로 남의 행을 기다리지 않는다).
     */
    private void requireOwnedCandidate(long profileId, ChoiceItemKey key, long candidateId) {
        boolean refuse = Boolean.TRUE.equals(ownership.execute(status ->
                !candidates.existsByChoiceCandidateIdAndChoiceItem_CreatorProfile_CreatorProfileIdAndChoiceItem_ItemKey(
                        candidateId, profileId, key)
                        && items.existsByCreatorProfile_CreatorProfileIdAndItemKey(profileId, key)));
        if (refuse) {
            throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, List.of(), Map.of("resourceType", "CHOICE_CANDIDATE"));
        }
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
