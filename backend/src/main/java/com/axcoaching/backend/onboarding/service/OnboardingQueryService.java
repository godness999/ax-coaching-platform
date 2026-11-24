package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.dto.OnboardingProgressResponse;
import com.axcoaching.backend.onboarding.dto.OnboardingStateResponse;
import com.axcoaching.backend.onboarding.dto.StoryAnswerResponse;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.entity.OnboardingCheckpoint;
import com.axcoaching.backend.onboarding.entity.OnboardingProgress;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.onboarding.repository.ChoiceCandidateRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.ItemCandidate;
import com.axcoaching.backend.onboarding.repository.OnboardingCheckpointRepository;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.onboarding.repository.StoryAnswerRepository;
import com.axcoaching.backend.product.dto.ProductResponse;
import com.axcoaching.backend.product.service.ProductQueryService;
import com.axcoaching.backend.profile.dto.CreatorProfileResponse;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.writing.dto.ResultHeadResponse;
import com.axcoaching.backend.writing.service.ResultQueryService;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-ON-01 {@code GET /api/onboarding} (API 6.1, 7.1, 8.2~8.7; ERD 8.8): every onboarding value, the products
 * with their photos, the result heads and the completion status, computed from stored values on every read.
 *
 * <p><b>Order</b> (one read-only REPEATABLE READ transaction, so every part comes from one snapshot; plain reads
 * only, no {@code FOR UPDATE}/{@code FOR SHARE}, so it never waits for or blocks a writer and cannot deadlock with
 * the write lock order of API 8.9):
 * root → profile → 5 answers → 13 items → their current bundles (one query) → 5 summaries — each missing startup
 * row is 503 INITIALIZATION_REQUIRED, checked before anything else is read, and never replaced by an empty value —
 * → generation inputs (candidate staleness, API 8.3) → the inputs of each stage (readiness, API 8.2, and the current
 * signature hash, API 8.4; the same {@link CheckpointInputReader} the D-CP-01/02 writes use) → products with photos
 * (product domain) → result heads (writing domain) → derived response.
 *
 * <p><b>No change</b>: nothing is written, flushed or initialized (Hibernate read-only session, read-only
 * connection); a new user is the startup rows only and reads as the empty state with {@code complete=false}.
 * Missing or partial startup rows are 503, never a padded state.
 *
 * <p><b>Consistency</b>: every derived value uses the rule the writes use — {@code valid}/{@code summaryCurrent}
 * ({@link StoryAnswerRules}), {@code candidatesStale} ({@link ChoiceInputs#candidatesStale}), summary status
 * ({@link CheckpointService#response}), stage readiness ({@link CheckpointTemplates}), products
 * ({@link ProductQueryService}). The PRODUCTS readiness of the stage inputs and the listed products must agree
 * (both read in the same snapshot), otherwise the read fails loudly instead of showing a contradiction.
 */
@Service
public class OnboardingQueryService {
    private final OnboardingProgressRepository progress;
    private final CreatorProfileRepository profiles;
    private final StoryAnswerRepository answers;
    private final ChoiceItemRepository items;
    private final ChoiceCandidateRepository candidates;
    private final OnboardingCheckpointRepository checkpoints;
    private final ChoiceInputReader choiceInputs;
    private final CheckpointInputReader stageInputs;
    private final ProductQueryService products;
    private final ResultQueryService results;

    public OnboardingQueryService(OnboardingProgressRepository progress, CreatorProfileRepository profiles,
                                  StoryAnswerRepository answers, ChoiceItemRepository items,
                                  ChoiceCandidateRepository candidates, OnboardingCheckpointRepository checkpoints,
                                  ChoiceInputReader choiceInputs, CheckpointInputReader stageInputs,
                                  ProductQueryService products, ResultQueryService results) {
        this.progress = progress;
        this.profiles = profiles;
        this.answers = answers;
        this.items = items;
        this.candidates = candidates;
        this.checkpoints = checkpoints;
        this.choiceInputs = choiceInputs;
        this.stageInputs = stageInputs;
        this.products = products;
        this.results = results;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OnboardingStateResponse read() {
        OnboardingProgress root = progress.findSingleton().orElseThrow(OnboardingQueryService::notInitialized);
        CreatorProfile profile = profiles.findById(CreatorProfile.SINGLETON_ID)
                .orElseThrow(OnboardingQueryService::notInitialized);
        List<StoryAnswer> story = requireSize(answers.findByProfileOrderBySortOrder(CreatorProfile.SINGLETON_ID),
                StoryQuestionKey.values().length);
        List<ChoiceItem> itemRows = requireSize(items.findAllByProfileInDisplayOrder(CreatorProfile.SINGLETON_ID),
                ChoiceItemKey.values().length);
        Map<Long, List<ChoiceCandidate>> bundles = new HashMap<>();
        for (ItemCandidate row : candidates.findCurrentBundlesByProfile(CreatorProfile.SINGLETON_ID)) {
            bundles.computeIfAbsent(row.choiceItemId(), id -> new ArrayList<>()).add(row.candidate());
        }
        List<OnboardingCheckpoint> summaries = requireSize(
                checkpoints.findAllByProfileInStageOrder(CreatorProfile.SINGLETON_ID), CheckpointStage.values().length);

        ChoiceInputs inputs = choiceInputs.read().inputs();
        Map<CheckpointStage, CheckpointTemplates.StageInputs> stages = new EnumMap<>(CheckpointStage.class);
        for (CheckpointStage stage : CheckpointStage.values()) stages.put(stage, stageInputs.read(stage));
        List<ProductResponse> productList = products.listForProfile();
        List<ResultHeadResponse> heads = results.heads();

        boolean anyBasicReady = productList.stream().anyMatch(ProductResponse::basicReady);
        if (stages.get(CheckpointStage.PRODUCTS).ready() != anyBasicReady) {
            throw new IllegalStateException("PRODUCTS readiness disagrees with the listed products");
        }
        Map<CheckpointStage, Boolean> ready = new EnumMap<>(CheckpointStage.class);
        stages.forEach((stage, stageInput) -> ready.put(stage, stageInput.ready()));

        return OnboardingStateResponse.of(
                CreatorProfileResponse.from(profile),
                OnboardingProgressResponse.from(root),
                story.stream().map(answer -> StoryAnswerResponse.from(answer, StoryAnswerRules.valid(answer),
                        StoryAnswerRules.summaryCurrent(answer))).toList(),
                itemRows.stream().map(item -> ChoiceItemResponse.from(item,
                        bundles.getOrDefault(item.getChoiceItemId(), List.of()), inputs.candidatesStale(item))).toList(),
                summaries.stream().map(summary -> CheckpointService.response(summary,
                        stages.get(summary.getStageKey()).inputHash())).toList(),
                productList, heads, ready);
    }

    /** Fixed startup rows (API 9.1): fewer is missing initialization (503), never an empty value. */
    private static <T> List<T> requireSize(List<T> rows, int size) {
        if (rows.size() != size) throw notInitialized();
        return rows;
    }

    private static ApiException notInitialized() {
        return new ApiException(ErrorCode.INITIALIZATION_REQUIRED);
    }
}
