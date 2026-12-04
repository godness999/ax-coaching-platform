package com.axcoaching.backend.onboarding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.dto.CheckpointSection;
import com.axcoaching.backend.onboarding.dto.OnboardingStateResponse;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.entity.OnboardingCheckpoint;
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
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.writing.dto.ResultHeadResponse;
import com.axcoaching.backend.writing.service.ResultQueryService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-ON-01 service with mocked repositories, readers and the product/result read contracts: decision order and
 * 503 for missing startup rows, mapping of every part, staleness, readiness and summary status, the consistency
 * guard, and that it never locks, writes or initializes. Real snapshot reads, the whole flow and DB non-change:
 * OnboardingQueryServiceMysqlTest.
 */
class OnboardingQueryServiceTest {
    private static final Instant AT = Instant.parse("2026-11-24T09:00:00Z");
    private static final String SECTIONS = "[{\"heading\":\"제목\",\"body\":\"내용\"}]";

    private OnboardingProgressRepository progress;
    private CreatorProfileRepository profiles;
    private StoryAnswerRepository answers;
    private ChoiceItemRepository items;
    private ChoiceCandidateRepository candidates;
    private OnboardingCheckpointRepository checkpoints;
    private ChoiceInputReader choiceInputs;
    private CheckpointInputReader stageInputs;
    private ProductQueryService products;
    private ResultQueryService results;
    private OnboardingQueryService service;
    private final Map<CheckpointStage, Boolean> ready = new EnumMap<>(CheckpointStage.class);

    @BeforeEach void setUp() {
        progress = mock(OnboardingProgressRepository.class);
        profiles = mock(CreatorProfileRepository.class);
        answers = mock(StoryAnswerRepository.class);
        items = mock(ChoiceItemRepository.class);
        candidates = mock(ChoiceCandidateRepository.class);
        checkpoints = mock(OnboardingCheckpointRepository.class);
        choiceInputs = mock(ChoiceInputReader.class);
        stageInputs = mock(CheckpointInputReader.class);
        products = mock(ProductQueryService.class);
        results = mock(ResultQueryService.class);
        service = new OnboardingQueryService(progress, profiles, answers, items, candidates, checkpoints, choiceInputs,
                stageInputs, products, results);

        // New user: startup rows only.
        when(progress.findByProfileId(1L)).thenReturn(Optional.of(OnboardingTestEntities.root()));
        when(profiles.findById(1L)).thenReturn(Optional.of(profile()));
        when(answers.findByProfileOrderBySortOrder(1L)).thenReturn(answers());
        when(items.findAllByProfileInDisplayOrder(1L)).thenReturn(items());
        when(candidates.findCurrentBundlesByProfile(1L)).thenReturn(List.of());
        when(checkpoints.findAllByProfileInStageOrder(1L)).thenReturn(summaries());
        when(choiceInputs.read(1L)).thenReturn(ChoiceTestFixtures.snapshot(ChoiceTestFixtures.inputs(), false,
                ChoiceTestFixtures.brandSelections(false, "")));
        for (CheckpointStage stage : CheckpointStage.values()) ready.put(stage, false);
        when(stageInputs.read(org.mockito.ArgumentMatchers.eq(1L), any())).thenAnswer(call -> stage(call.getArgument(1)));
        when(products.listForProfile(1L)).thenReturn(List.of());
        when(results.heads(1L)).thenReturn(List.of());
    }

    // ---- fixtures ----

    private static CreatorProfile profile() {
        CreatorProfile profile = OnboardingTestEntities.instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
        ReflectionTestUtils.setField(profile, "version", 0L);
        ReflectionTestUtils.setField(profile, "createdAt", AT);
        ReflectionTestUtils.setField(profile, "updatedAt", AT);
        return profile;
    }

    private static List<StoryAnswer> answers() {
        return Arrays.stream(StoryQuestionKey.values())
                .map(key -> OnboardingTestEntities.answer(key, 0, null, null, false)).toList();
    }

    private static List<ChoiceItem> items() {
        return Arrays.stream(ChoiceItemKey.values())
                .map(key -> ChoiceTestFixtures.item(key, 21 + key.ordinal(), 0)).toList();
    }

    private static OnboardingCheckpoint summary(CheckpointStage stage) {
        OnboardingCheckpoint summary = OnboardingTestEntities.instance(OnboardingCheckpoint.class);
        ReflectionTestUtils.setField(summary, "onboardingCheckpointId", 31L + stage.ordinal());
        ReflectionTestUtils.setField(summary, "stageKey", stage);
        ReflectionTestUtils.setField(summary, "sortOrder", stage.getSortOrder());
        ReflectionTestUtils.setField(summary, "signatureVersion", 1);
        ReflectionTestUtils.setField(summary, "version", 0L);
        ReflectionTestUtils.setField(summary, "createdAt", AT);
        ReflectionTestUtils.setField(summary, "updatedAt", AT);
        return summary;
    }

    private static List<OnboardingCheckpoint> summaries() {
        return Arrays.stream(CheckpointStage.values()).map(OnboardingQueryServiceTest::summary).toList();
    }

    /** Built (and optionally accepted) for the given input hash. */
    private static OnboardingCheckpoint built(CheckpointStage stage, String hash, boolean accepted) {
        OnboardingCheckpoint summary = summary(stage);
        ReflectionTestUtils.setField(summary, "sections", SECTIONS);
        ReflectionTestUtils.setField(summary, "inputHash", hash);
        ReflectionTestUtils.setField(summary, "builtAt", AT);
        if (accepted) {
            ReflectionTestUtils.setField(summary, "acceptedAt", AT);
            ReflectionTestUtils.setField(summary, "acceptedRevisionId", 70L + stage.ordinal());
        }
        return summary;
    }

    /** Stage inputs whose signature is the stage name, so the current hash is fixed per stage. */
    private CheckpointTemplates.StageInputs stage(CheckpointStage stage) {
        return new CheckpointTemplates.StageInputs(stage, ready.get(stage), List.of(stage.name()),
                List.of(new CheckpointSection("제목", "내용")));
    }

    private String currentHash(CheckpointStage stage) {
        return stage(stage).inputHash();
    }

    private static ProductResponse product(String id, boolean basicReady) {
        return new ProductResponse(id, "유기 그릇", "놋쇠", null, basicReady ? "120000" : null, null, null, null, null,
                "UNCONFIRMED", null, null, basicReady, null, List.of(), "0", "2026-11-24T09:00:00.000000Z",
                "2026-11-24T09:00:00.000000Z");
    }

    private void assertNoLocksOrWrites() {
        verify(progress, never()).findByProfileIdForUpdate(1L);
        verify(progress, never()).flush();
        verify(profiles, never()).findByIdForUpdate(anyLong());
        verify(answers, never()).findByProfileAndQuestionKeyForUpdate(anyLong(), any());
        verify(answers, never()).flush();
        verify(items, never()).findByProfileAndItemKeyForUpdate(anyLong(), any());
        verify(items, never()).findGroupForUpdate(anyLong(), any());
        verify(items, never()).flush();
        verify(candidates, never()).findByItemAndIdForUpdate(anyLong(), anyLong());
        verify(checkpoints, never()).findByProfileAndStageForUpdate(anyLong(), any());
        verify(checkpoints, never()).flush();
        verify(progress, never()).insertInitialRowIfAbsent(any());
        verify(answers, never()).insertInitialRowsIfAbsent(any());
        verify(items, never()).insertInitialRowsIfAbsent(any());
        verify(checkpoints, never()).insertInitialRowsIfAbsent(any());
    }

    // ---- tests ----

    /** Startup rows only → 200 empty state, ABOUT NOT_READY; nothing locked, written or initialized. */
    @Test void newUserReadsAsTheEmptyStateWithoutLocksOrWrites() {
        OnboardingStateResponse state = service.read(1L);

        assertThat(state.profile().creatorProfileId()).isEqualTo("1");
        assertThat(state.progress().lastQuestionPath()).isNull();
        assertThat(state.storyAnswers()).hasSize(5).allSatisfy(a -> {
            assertThat(a.valid()).isFalse();
            assertThat(a.summaryCurrent()).isFalse();
        });
        assertThat(state.choiceItems()).hasSize(13).allSatisfy(item -> {
            assertThat(item.candidates()).isEmpty();
            assertThat(item.candidatesStale()).as("no bundle is never stale").isFalse();
            assertThat(item.text()).isEmpty();
        });
        assertThat(state.checkpoints()).extracting(c -> c.status()).containsOnly("NOT_BUILT");
        assertThat(state.checkpoints()).extracting(c -> c.currentInputHash())
                .containsExactlyElementsOf(Arrays.stream(CheckpointStage.values()).map(this::currentHash).toList());
        assertThat(state.products()).isEmpty();
        assertThat(state.primaryProductId()).isNull();
        assertThat(state.resultHeads()).isEmpty();
        assertThat(state.status().complete()).isFalse();
        assertThat(state.status().firstBlocked().stageKey()).isEqualTo("ABOUT");
        assertThat(state.status().firstBlocked().reason()).isEqualTo("NOT_READY");
        assertNoLocksOrWrites();
    }

    /** Each missing startup piece is 503 before stage inputs, products and results are read; nothing is created. */
    @Test void missingStartupRowsAre503AndStopBeforeTheRest() {
        List<Consumer<OnboardingQueryServiceTest>> breaks = List.of(
                t -> when(t.progress.findByProfileId(1L)).thenReturn(Optional.empty()),
                t -> when(t.profiles.findById(1L)).thenReturn(Optional.empty()),
                t -> when(t.answers.findByProfileOrderBySortOrder(1L)).thenReturn(answers().subList(0, 4)),
                t -> when(t.answers.findByProfileOrderBySortOrder(1L)).thenReturn(List.of()),
                t -> when(t.items.findAllByProfileInDisplayOrder(1L)).thenReturn(items().subList(0, 12)),
                t -> when(t.checkpoints.findAllByProfileInStageOrder(1L)).thenReturn(summaries().subList(0, 4)));
        for (var breakIt : breaks) {
            setUp();
            breakIt.accept(this);
            Throwable thrown = catchThrowable(() -> service.read(1L));
            assertThat(thrown).isInstanceOfSatisfying(ApiException.class,
                    e -> assertThat(e.code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED));
            verifyNoInteractions(choiceInputs, stageInputs, products, results);
            assertNoLocksOrWrites();
        }
    }

    /** A 503 from a reused reader (e.g. brand rows missing) propagates unchanged, never an empty value. */
    @Test void readerInitializationFailurePropagates() {
        when(stageInputs.read(1L, CheckpointStage.BRAND)).thenThrow(new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        assertThat(catchThrowable(() -> service.read(1L))).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED));
        verifyNoInteractions(products, results);
    }

    /** Current bundles go to their own item; staleness compares the stored basis with the current inputs. */
    @Test void bundlesAreAttachedToTheirItemsWithSelectionAndStaleness() {
        ChoiceInputs inputs = ChoiceTestFixtures.inputs();
        List<ChoiceItem> rows = new ArrayList<>(items());
        ChoiceItem direction = ChoiceTestFixtures.itemWithBundle(ChoiceItemKey.DIRECTION, 21, 4, 2,
                inputs.basisHash(ChoiceItemKey.DIRECTION), 102L, true);
        ChoiceItem story = ChoiceTestFixtures.itemWithBundle(ChoiceItemKey.BRAND_STORY, 24, 2, 1, "f".repeat(64),
                null, false);
        rows.set(0, direction);
        rows.set(ChoiceItemKey.BRAND_STORY.ordinal(), story);
        when(items.findAllByProfileInDisplayOrder(1L)).thenReturn(rows);
        List<ItemCandidate> bundleRows = new ArrayList<>();
        for (int no = 0; no < 3; no++) {
            ChoiceCandidate c = ChoiceTestFixtures.candidate(story, 1, no, 200 + no);
            bundleRows.add(new ItemCandidate(24L, c));
        }
        for (int no = 0; no < 3; no++) {
            ChoiceCandidate c = ChoiceTestFixtures.candidate(direction, 2, no, 100 + no);
            if (no == 2) c.edit("", AT);
            bundleRows.add(new ItemCandidate(21L, c));
        }
        when(candidates.findCurrentBundlesByProfile(1L)).thenReturn(bundleRows);

        OnboardingStateResponse state = service.read(1L);
        ChoiceItemResponse first = state.choiceItems().getFirst();
        assertThat(first.candidates()).extracting(c -> c.choiceCandidateId()).containsExactly("100", "101", "102");
        assertThat(first.selectedCandidateId()).isEqualTo("102");
        assertThat(first.text()).as("the selected candidate's emptied edit").isEmpty();
        assertThat(first.approved()).isTrue();
        assertThat(first.candidatesStale()).as("basis unchanged").isFalse();
        ChoiceItemResponse brandStory = state.choiceItems().get(ChoiceItemKey.BRAND_STORY.ordinal());
        assertThat(brandStory.candidates()).extracting(c -> c.choiceCandidateId()).containsExactly("200", "201", "202");
        assertThat(brandStory.candidatesStale()).as("basis changed after generation").isTrue();
        assertThat(state.choiceItems()).filteredOn(i -> !List.of("DIRECTION", "BRAND_STORY").contains(i.itemKey()))
                .allSatisfy(i -> assertThat(i.candidates()).isEmpty());
    }

    /** Readiness comes from the stage inputs, summary status from the stored hash vs the current one. */
    @Test void completionFollowsStageInputsAndSummaryHashes() {
        for (CheckpointStage stage : CheckpointStage.values()) ready.put(stage, true);
        List<OnboardingCheckpoint> accepted = Arrays.stream(CheckpointStage.values())
                .map(stage -> built(stage, currentHash(stage), true)).toList();
        when(checkpoints.findAllByProfileInStageOrder(1L)).thenReturn(accepted);
        when(products.listForProfile(1L)).thenReturn(List.of(product("5", false), product("6", true)));
        when(results.heads(1L)).thenReturn(List.of(new ResultHeadResponse("CHECKPOINT_ABOUT", "STAGE_SUMMARY", "70", 1,
                "2026-11-24T09:00:00.000000Z")));

        OnboardingStateResponse complete = service.read(1L);
        assertThat(complete.status().complete()).isTrue();
        assertThat(complete.status().firstBlocked()).isNull();
        assertThat(complete.checkpoints()).extracting(c -> c.status()).containsOnly("ACCEPTED");
        assertThat(complete.checkpoints().getFirst().acceptedResultId()).isEqualTo("70");
        assertThat(complete.primaryProductId()).isEqualTo("6");
        assertThat(complete.resultHeads()).hasSize(1);

        // Inputs changed after acceptance: PRODUCTS summary hash no longer matches → NEEDS_RECHECK.
        List<OnboardingCheckpoint> changed = new ArrayList<>(accepted);
        changed.set(3, built(CheckpointStage.PRODUCTS, "0".repeat(64), true));
        when(checkpoints.findAllByProfileInStageOrder(1L)).thenReturn(changed);
        OnboardingStateResponse reopened = service.read(1L);
        assertThat(reopened.status().complete()).isFalse();
        assertThat(reopened.checkpoints().get(3).status()).isEqualTo("NEEDS_RECHECK");
        assertThat(reopened.status().firstBlocked().stageKey()).isEqualTo("PRODUCTS");
        assertThat(reopened.status().firstBlocked().reason()).isEqualTo("NOT_ACCEPTED");

        // DIRECTION released: START no longer ready although its summary is still accepted.
        ready.put(CheckpointStage.START, false);
        OnboardingStateResponse released = service.read(1L);
        assertThat(released.status().firstBlocked().stageKey()).isEqualTo("START");
        assertThat(released.status().firstBlocked().reason()).isEqualTo("NOT_READY");
        assertNoLocksOrWrites();
    }

    /** Stage inputs and listed products are one snapshot; a contradiction fails loudly instead of being shown. */
    @Test void productsReadinessContradictionFailsLoudly() {
        ready.put(CheckpointStage.PRODUCTS, true);
        assertThatIllegalStateException().isThrownBy(() -> service.read(1L));
        ready.put(CheckpointStage.PRODUCTS, false);
        when(products.listForProfile(1L)).thenReturn(List.of(product("5", true)));
        assertThatIllegalStateException().isThrownBy(() -> service.read(1L));
    }

    /** One read-only REPEATABLE READ transaction: one snapshot, Hibernate read-only session, no flush. */
    @Test void readRunsInOneReadOnlyRepeatableReadTransaction() throws NoSuchMethodException {
        Transactional tx = OnboardingQueryService.class.getMethod("read", long.class).getAnnotation(Transactional.class);
        assertThat(tx).isNotNull();
        assertThat(tx.readOnly()).isTrue();
        assertThat(tx.isolation()).isEqualTo(Isolation.REPEATABLE_READ);
    }
}
