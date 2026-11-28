package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.dto.ApprovalCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResult;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceSelection;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.RecordedResult;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-CH-05 item approval (API 6.4, 8.5; ERD 8.7 step 7, 8.9). One transaction, decision order:
 * <ol>
 *   <li>onboarding root lock (503 when missing) → the item's whole group locked in sort order (503 when rows
 *   are missing);</li>
 *   <li>expectedVersion 409 VERSION_CONFLICT (a resent request after a lost response carries the old version
 *   and gets 409, so it never records a second version);</li>
 *   <li>already approved with that version → 200 repeat, {@code results: []}, nothing written;</li>
 *   <li>prerequisites 422 PREREQUISITE_NOT_READY (same as D-CH-02, {@link ChoicePrerequisites});</li>
 *   <li>no selected candidate 422 CHOICE_NOT_SELECTED → text 422 VALIDATION_FAILED {@code fieldErrors[text]}
 *   (BRAND: ≥ 5 after trim; DIRECTION/DESIGN: not blank);</li>
 *   <li>approve (item version +1) → result versions in the same transaction: DIRECTION →
 *   BRAND_FIRST_DOCUMENT; BRAND/DESIGN → BRAND_DOCUMENT/DESIGN_SYSTEM whenever this approval leaves the whole
 *   group approved (also when an earlier item is re-approved, U-05). An unchanged body reuses the previous
 *   confirmed version and is not reported in {@code results}.</li>
 * </ol>
 * Any failure rolls back the approval and the result version together. A pending generation job is not
 * blocked: the approval bumps the item version, so that job's late result is not applied (API 4.2).
 */
@Service
public class ChoiceApprovalService {
    private final OnboardingProgressRepository progress;
    private final ChoiceItemRepository items;
    private final ChoiceInputReader reader;
    private final OnboardingProductReadiness products;
    private final ChoiceItemService choices;
    private final ResultRecorder results;
    private final Clock clock;

    public ChoiceApprovalService(OnboardingProgressRepository progress, ChoiceItemRepository items,
                                 ChoiceInputReader reader, OnboardingProductReadiness products,
                                 ChoiceItemService choices, ResultRecorder results, Clock clock) {
        this.progress = progress;
        this.items = items;
        this.reader = reader;
        this.products = products;
        this.choices = choices;
        this.results = results;
        this.clock = clock;
    }

    @Transactional
    public ChoiceItemResult approve(long profileId, ApprovalCommand command) {
        OnboardingRoot.lock(profileId, progress);
        ChoiceItemKey key = command.itemKey();
        List<ChoiceItem> group = items.findGroupForUpdate(profileId, key.getGroup());
        ChoiceItem item = group.stream().filter(i -> i.getItemKey() == key).findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        if (group.size() != groupSize(key.getGroup())) throw new ApiException(ErrorCode.INITIALIZATION_REQUIRED);
        ChoiceItemChecks.requireVersion(item, command.expectedVersion());
        if (item.isApproved()) return ChoiceItemResult.withoutResults(choices.view(profileId, item));

        ChoiceInputReader.Snapshot current = reader.read(profileId);
        ChoicePrerequisites.require(profileId, key, current, items, products);

        List<ChoiceSelection> selections = items.findSelectionsByGroup(profileId, key.getGroup());
        ChoiceSelection selection = selections.stream().filter(s -> s.itemKey() == key).findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        if (selection.selectedCandidateId() == null) throw new ApiException(ErrorCode.CHOICE_NOT_SELECTED);
        if (!Objects.equals(selection.selectedGenerationNo(), item.getCurrentGenerationNo())) {
            throw new IllegalStateException("selected candidate of " + key + " is not in the current bundle");
        }
        requireText(key, selection.text());

        Instant now = clock.instant();
        item.approve(now);
        items.flush();

        String workshop = current.inputs().workshopName();
        List<ResultVersionResponse> recorded = switch (key.getGroup()) {
            case DIRECTION -> record(profileId, ResultSource.BRAND_FIRST_DOCUMENT,
                    ResultTemplates.firstDocument(workshop, selection.text()), now);
            case BRAND -> allApprovedAfter(selections, key)
                    ? record(profileId, ResultSource.BRAND_DOCUMENT, ResultTemplates.brandDocument(workshop, selections), now)
                    : List.of();
            case DESIGN -> allApprovedAfter(selections, key)
                    ? record(profileId, ResultSource.DESIGN_SYSTEM, ResultTemplates.designSystem(workshop, selections), now)
                    : List.of();
        };
        return ChoiceItemResult.withResults(choices.view(profileId, item), recorded);
    }

    /** Every item of the group is approved once {@code approved} (this request's item) is. */
    private static boolean allApprovedAfter(List<ChoiceSelection> group, ChoiceItemKey approved) {
        return group.stream().allMatch(s -> s.itemKey() == approved || s.approved());
    }

    private List<ResultVersionResponse> record(long profileId, ResultSource source, ResultTemplates.Composed composed, Instant now) {
        RecordedResult result = results.recordComposed(profileId, source, composed.title(), composed.body(),
                ResultTemplates.VERSION, now);
        return result.created() ? List.of(result.version()) : List.of();
    }

    private static void requireText(ChoiceItemKey key, String text) {
        String trimmed = BlankText.trim(text);
        boolean valid = key.getGroup() == ChoiceItemGroup.BRAND ? trimmed.length() >= 5 : !trimmed.isEmpty();
        if (!valid) {
            String message = key.getGroup() == ChoiceItemGroup.BRAND
                    ? "확정할 문장을 5자 이상 적어 주세요." : "확정할 문장을 적어 주세요.";
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    List.of(new ApiError.FieldError("text", ErrorCode.VALIDATION_FAILED.name(), message)), Map.of());
        }
    }

    private static int groupSize(ChoiceItemGroup group) {
        return switch (group) {
            case DIRECTION -> 1;
            case BRAND -> 7;
            case DESIGN -> 5;
        };
    }
}
