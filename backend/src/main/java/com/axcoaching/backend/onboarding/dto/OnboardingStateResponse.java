package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.CheckpointStatus;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.product.dto.ProductResponse;
import com.axcoaching.backend.profile.dto.CreatorProfileResponse;
import com.axcoaching.backend.writing.dto.ResultHeadResponse;
import com.axcoaching.backend.writing.entity.ResultSource;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * D-ON-01 response, API 7.1 {@code OnboardingState}: every onboarding value, the products with their photos,
 * the result heads and the derived completion status, all from one read snapshot. Every field is always
 * serialized; {@code primaryProductId} and {@code status.firstBlocked} are JSON null when absent, and empty
 * collections are {@code []}. The new user (startup rows only) is a normal 200 with empty answers, no candidates,
 * no products, no result heads and {@code complete=false}; missing startup rows are the service's 503, never an
 * empty state built here.
 *
 * <p>Derived here so the payload is self-consistent:
 * <ul>
 *   <li>{@code primaryProductId} (API 8.7): the first {@code basicReady} product in creation order, else the
 *   first product, else null;</li>
 *   <li>{@code status} from the given per-stage readiness and the {@code status} of the listed checkpoints, so
 *   {@code status.stages[i].checkpointStatus} always equals {@code checkpoints[i].status}.</li>
 * </ul>
 * The factory fails loudly (500) when the given parts break the shape the contract fixes (5 answers, 13 items
 * and 5 summaries in API order, products in creation order, one head per source in code order): the service
 * must have reported missing startup rows as 503 before, so a broken shape is a programming error.
 */
public record OnboardingStateResponse(CreatorProfileResponse profile, OnboardingProgressResponse progress,
        List<StoryAnswerResponse> storyAnswers, List<ChoiceItemResponse> choiceItems,
        List<CheckpointResponse> checkpoints, List<ProductResponse> products, String primaryProductId,
        List<ResultHeadResponse> resultHeads, OnboardingStatusResponse status) {

    /**
     * @param products   in creation order ({@code createdAt ASC, productId ASC}), each with its current photos
     * @param stageReady API 8.2 readiness of each of the five stages
     */
    public static OnboardingStateResponse of(CreatorProfileResponse profile, OnboardingProgressResponse progress,
            List<StoryAnswerResponse> storyAnswers, List<ChoiceItemResponse> choiceItems,
            List<CheckpointResponse> checkpoints, List<ProductResponse> products,
            List<ResultHeadResponse> resultHeads, Map<CheckpointStage, Boolean> stageReady) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(progress, "progress");
        requireOrder("storyAnswers", storyAnswers.stream().map(StoryAnswerResponse::questionKey).toList(),
                names(StoryQuestionKey.values()));
        requireOrder("choiceItems", choiceItems.stream().map(ChoiceItemResponse::itemKey).toList(),
                names(ChoiceItemKey.values()));
        requireOrder("checkpoints", checkpoints.stream().map(CheckpointResponse::stageKey).toList(),
                names(CheckpointStage.values()));
        requireCreationOrder(products);
        requireHeadOrder(resultHeads);

        List<OnboardingStatusResponse.Stage> stages = checkpoints.stream().map(checkpoint -> {
            CheckpointStage stage = CheckpointStage.valueOf(checkpoint.stageKey());
            Boolean ready = stageReady.get(stage);
            if (ready == null) throw new IllegalStateException("readiness of " + stage + " is missing");
            return new OnboardingStatusResponse.Stage(stage, ready, CheckpointStatus.valueOf(checkpoint.status()));
        }).toList();

        return new OnboardingStateResponse(profile, progress, List.copyOf(storyAnswers), List.copyOf(choiceItems),
                List.copyOf(checkpoints), List.copyOf(products), primaryProductId(products),
                List.copyOf(resultHeads), OnboardingStatusResponse.from(stages));
    }

    /** API 8.7: first basicReady product in creation order, else the first product, else null. */
    static String primaryProductId(List<ProductResponse> products) {
        return products.stream().filter(ProductResponse::basicReady).findFirst()
                .or(() -> products.stream().findFirst())
                .map(ProductResponse::productId).orElse(null);
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }

    private static void requireOrder(String field, List<String> actual, List<String> expected) {
        if (!actual.equals(expected)) {
            throw new IllegalStateException(field + " must be " + expected + " but was " + actual);
        }
    }

    /** {@code createdAt ASC, productId ASC}; createdAt is the fixed-width UTC wire format, so text order is time order. */
    private static void requireCreationOrder(List<ProductResponse> products) {
        for (int i = 1; i < products.size(); i++) {
            ProductResponse before = products.get(i - 1);
            ProductResponse after = products.get(i);
            int byTime = before.createdAt().compareTo(after.createdAt());
            if (byTime > 0 || byTime == 0
                    && DecimalStrings.id(before.productId()) >= DecimalStrings.id(after.productId())) {
                throw new IllegalStateException("products are not in creation order at " + after.productId());
            }
        }
    }

    /** At most one head per source, in source code order (API 7.3). */
    private static void requireHeadOrder(List<ResultHeadResponse> heads) {
        for (int i = 1; i < heads.size(); i++) {
            if (ResultSource.valueOf(heads.get(i - 1).resultSource()).ordinal()
                    >= ResultSource.valueOf(heads.get(i).resultSource()).ordinal()) {
                throw new IllegalStateException("result heads are not one per source in code order");
            }
        }
    }
}
