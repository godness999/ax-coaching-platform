package com.axcoaching.backend.onboarding.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.CheckpointStatus;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.product.dto.ProductResponse;
import com.axcoaching.backend.profile.dto.CreatorProfileResponse;
import com.axcoaching.backend.writing.dto.ResultHeadResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * D-ON-01 response shape and derivations (API 6.1, 7.1, 8.2, 8.7): OnboardingState / OnboardingStatus
 * serialization, completion and first-blocked rules, the representative product, and the shape invariants the
 * factory enforces. No Spring context or database; the shared strict JSON customizer. Reading the stored values,
 * stage readiness from them, and 503 for missing startup rows are service checks.
 */
class OnboardingStateDtoTest {
    private static final String TS = "2026-11-24T08:00:00.123456Z";
    private static final String HASH = "a".repeat(64);
    private static final List<String> STATE_FIELDS = List.of("profile", "progress", "storyAnswers", "choiceItems",
            "checkpoints", "products", "primaryProductId", "resultHeads", "status");
    private final JsonMapper mapper;

    OnboardingStateDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    private static List<String> fieldNames(JsonNode node) {
        return StreamSupport.stream(node.propertyNames().spliterator(), false).toList();
    }

    // ---- fixtures: API values as the service would map them (no entities) ----

    private static CreatorProfileResponse profile(String name, String field) {
        return new CreatorProfileResponse("1", name, field, null, null, null, null, null, null, null, null, null,
                "0", TS, TS);
    }

    private static OnboardingProgressResponse progress() {
        return new OnboardingProgressResponse(null, new OnboardingProgressResponse.Positions(null, null, null, null),
                false, null);
    }

    private static List<StoryAnswerResponse> answers() {
        return Arrays.stream(StoryQuestionKey.values()).map(key -> new StoryAnswerResponse(
                String.valueOf(11 + key.getSortOrder()), key.name(), key.getSortOrder(), null, null, false, null, null,
                null, false, false, "0", TS)).toList();
    }

    private static List<ChoiceItemResponse> items() {
        return Arrays.stream(ChoiceItemKey.values()).map(key -> new ChoiceItemResponse(
                String.valueOf(21 + key.ordinal()), key.getGroup().name(), key.name(), key.getSortOrder(), null,
                List.of(), null, "", false, null, false, null, "0", TS)).toList();
    }

    private static CheckpointResponse checkpoint(CheckpointStage stage, CheckpointStatus status) {
        boolean built = status != CheckpointStatus.NOT_BUILT;
        boolean accepted = status == CheckpointStatus.ACCEPTED || status == CheckpointStatus.NEEDS_RECHECK;
        return new CheckpointResponse(stage.name(), built ? List.of(new CheckpointSection("제목", "내용")) : null,
                built ? HASH : null, built ? TS : null, accepted ? TS : null, accepted ? "71" : null, HASH,
                status.name(), "0");
    }

    private static List<CheckpointResponse> checkpoints(CheckpointStatus... statuses) {
        List<CheckpointResponse> list = new ArrayList<>();
        for (CheckpointStage stage : CheckpointStage.values()) list.add(checkpoint(stage, statuses[stage.ordinal()]));
        return list;
    }

    private static List<CheckpointResponse> allCheckpoints(CheckpointStatus status) {
        CheckpointStatus[] statuses = new CheckpointStatus[5];
        Arrays.fill(statuses, status);
        return checkpoints(statuses);
    }

    private static Map<CheckpointStage, Boolean> ready(boolean... ready) {
        var map = new EnumMap<CheckpointStage, Boolean>(CheckpointStage.class);
        for (CheckpointStage stage : CheckpointStage.values()) map.put(stage, ready[stage.ordinal()]);
        return map;
    }

    private static ProductResponse product(String id, String createdAt, boolean basicReady) {
        return new ProductResponse(id, basicReady ? "유기 그릇" : null, basicReady ? "놋쇠" : null, null,
                basicReady ? "120000" : null, null, null, null, null, "UNCONFIRMED", null, null, basicReady, null,
                List.of(), "0", createdAt, createdAt);
    }

    private static ResultHeadResponse head(String source, String type, String id, int version) {
        return new ResultHeadResponse(source, type, id, version, TS);
    }

    private static OnboardingStateResponse state(List<CheckpointResponse> checkpoints, Map<CheckpointStage, Boolean> ready,
                                                 List<ProductResponse> products, List<ResultHeadResponse> heads) {
        return OnboardingStateResponse.of(profile(null, null), progress(), answers(), items(), checkpoints, products,
                heads, ready);
    }

    private static OnboardingStatusResponse status(Map<CheckpointStage, Boolean> ready, CheckpointStatus... statuses) {
        return state(checkpoints(statuses), ready, List.of(), List.of()).status();
    }

    // ---- serialization ----

    /** New user: 200 shape with every field, JSON nulls kept, empty lists, decimal-string IDs/versions. */
    @Test void newUserStateSerializesEveryFieldWithNullsAndEmptyCollections() {
        var state = state(allCheckpoints(CheckpointStatus.NOT_BUILT), ready(false, false, false, false, false),
                List.of(), List.of());
        JsonNode body = json(ApiSuccess.of(state));
        JsonNode data = body.get("data");

        assertThat(fieldNames(data)).containsExactlyElementsOf(STATE_FIELDS);
        assertThat(body.get("meta").get("replayed").asBoolean()).isFalse();
        assertThat(data.get("profile").get("creatorProfileId").isString()).isTrue();
        assertThat(data.get("profile").get("creatorName").isNull()).isTrue();
        assertThat(data.get("profile").get("version").asString()).isEqualTo("0");
        assertThat(data.get("progress").get("lastQuestionPath").isNull()).as("new user: introduction").isTrue();
        assertThat(fieldNames(data.get("progress").get("positions"))).containsExactly("ABOUT", "START", "BRAND", "DESIGN");
        assertThat(data.get("storyAnswers")).hasSize(5);
        assertThat(data.get("storyAnswers").get(0).get("storyAnswerId").isString()).isTrue();
        assertThat(data.get("storyAnswers").get(0).get("answerText").isNull()).isTrue();
        assertThat(data.get("choiceItems")).hasSize(13);
        assertThat(data.get("choiceItems").get(0).get("generationNo").isNull()).isTrue();
        assertThat(data.get("choiceItems").get(0).get("candidates").isArray()).isTrue();
        assertThat(data.get("choiceItems").get(0).get("candidates")).isEmpty();
        assertThat(data.get("choiceItems").get(0).get("text").asString()).isEmpty();
        assertThat(data.get("checkpoints")).hasSize(5);
        assertThat(data.get("checkpoints").get(0).get("sections").isNull()).isTrue();
        assertThat(data.get("products").isArray()).isTrue();
        assertThat(data.get("products")).isEmpty();
        assertThat(data.has("primaryProductId")).isTrue();
        assertThat(data.get("primaryProductId").isNull()).isTrue();
        assertThat(data.get("resultHeads").isArray()).isTrue();
        assertThat(data.get("resultHeads")).isEmpty();

        JsonNode status = data.get("status");
        assertThat(fieldNames(status)).containsExactly("complete", "firstBlocked", "stages");
        assertThat(status.get("complete").asBoolean()).isFalse();
        assertThat(status.get("firstBlocked").get("stageKey").asString()).isEqualTo("ABOUT");
        assertThat(status.get("firstBlocked").get("reason").asString()).isEqualTo("NOT_READY");
        assertThat(status.get("stages")).hasSize(5);
        assertThat(fieldNames(status.get("stages").get(0))).containsExactly("stageKey", "ready", "checkpointStatus");
        assertThat(status.get("stages").get(0).get("ready").isBoolean()).isTrue();
        assertThat(status.get("stages").get(4).get("checkpointStatus").asString()).isEqualTo("NOT_BUILT");
    }

    /** API order of the fixed collections, and of products and heads as given. */
    @Test void collectionsKeepApiOrderAndHeadsUseIntegerVersions() {
        var heads = List.of(head("BRAND_FIRST_DOCUMENT", "BRAND_DOCUMENT", "71", 3),
                head("CHECKPOINT_ABOUT", "STAGE_SUMMARY", "9223372036854775807", 1));
        var products = List.of(product("5", TS, false), product("12", TS, true));
        JsonNode data = json(state(allCheckpoints(CheckpointStatus.NOT_BUILT), ready(false, false, false, true, false),
                products, heads));

        assertThat(StreamSupport.stream(data.get("storyAnswers").spliterator(), false).map(n -> n.get("questionKey").asString()))
                .containsExactly("ORIGIN", "PRINCIPLE", "CUSTOMER", "IMPRESSION", "MONTHLY_GOAL");
        assertThat(StreamSupport.stream(data.get("choiceItems").spliterator(), false).map(n -> n.get("itemKey").asString()))
                .containsExactly(Arrays.stream(ChoiceItemKey.values()).map(Enum::name).toArray(String[]::new));
        assertThat(StreamSupport.stream(data.get("checkpoints").spliterator(), false).map(n -> n.get("stageKey").asString()))
                .containsExactly("ABOUT", "START", "BRAND", "PRODUCTS", "DESIGN");
        assertThat(data.get("products").get(1).get("price").asString()).as("money as decimal string").isEqualTo("120000");
        assertThat(data.get("products").get(1).get("productId").isString()).isTrue();
        assertThat(data.get("primaryProductId").asString()).isEqualTo("12");

        JsonNode first = data.get("resultHeads").get(0);
        assertThat(fieldNames(first))
                .containsExactly("resultSource", "documentType", "latestResultId", "latestVersion", "confirmedAt");
        assertThat(first.get("latestResultId").isString()).isTrue();
        assertThat(first.get("latestVersion").isInt()).as("revision number is a JSON integer").isTrue();
        assertThat(first.get("latestVersion").asInt()).isEqualTo(3);
        assertThat(data.get("resultHeads").get(1).get("latestResultId").asString()).isEqualTo("9223372036854775807");
    }

    /** Complete: firstBlocked is serialized as JSON null, not omitted. */
    @Test void completeStateSerializesFirstBlockedAsNull() {
        JsonNode status = json(state(allCheckpoints(CheckpointStatus.ACCEPTED), ready(true, true, true, true, true),
                List.of(product("5", TS, true)), List.of())).get("status");
        assertThat(status.get("complete").asBoolean()).isTrue();
        assertThat(status.has("firstBlocked")).isTrue();
        assertThat(status.get("firstBlocked").isNull()).isTrue();
    }

    // ---- status derivation (API 8.2) ----

    @Test void statusFollowsReadinessFirstThenAcceptanceFromAbout() {
        var none = CheckpointStatus.NOT_BUILT;
        var ok = CheckpointStatus.ACCEPTED;
        // Ready but no summary yet → NOT_ACCEPTED at that stage.
        assertBlocked(status(ready(true, false, false, false, false), none, none, none, none, none), "ABOUT", "NOT_ACCEPTED");
        // Summary built for current inputs but not confirmed.
        assertBlocked(status(ready(true, true, false, false, false), ok, CheckpointStatus.READY, none, none, none),
                "START", "NOT_ACCEPTED");
        // Built for other inputs and not confirmed.
        assertBlocked(status(ready(true, true, true, false, false), ok, ok, CheckpointStatus.STALE, none, none),
                "BRAND", "NOT_ACCEPTED");
        // Not ready outranks a later stage and the stage's own summary status.
        assertBlocked(status(ready(true, true, true, false, true), ok, ok, ok, none, ok), "PRODUCTS", "NOT_READY");
        // Only the first blocked stage is reported.
        assertBlocked(status(ready(false, false, false, false, false), none, none, none, none, none), "ABOUT", "NOT_READY");

        OnboardingStatusResponse complete = status(ready(true, true, true, true, true), ok, ok, ok, ok, ok);
        assertThat(complete.complete()).isTrue();
        assertThat(complete.firstBlocked()).isNull();
    }

    /** A change after completion: complete=false at once, earlier stages stay as they are. */
    @Test void changesAfterCompletionReopenTheFirstAffectedStage() {
        var ok = CheckpointStatus.ACCEPTED;
        // Story answer changed: DIRECTION released (START not ready) and its summary needs a recheck.
        assertBlocked(status(ready(true, false, true, true, true), ok, CheckpointStatus.NEEDS_RECHECK, ok, ok, ok),
                "START", "NOT_READY");
        // DIRECTION released while its text (the START signature) is unchanged: summary still ACCEPTED, still blocked.
        var released = status(ready(true, false, true, true, true), ok, ok, ok, ok, ok);
        assertBlocked(released, "START", "NOT_READY");
        assertThat(released.stages().get(1).checkpointStatus()).isEqualTo("ACCEPTED");
        // Representative product changed after acceptance: ready, but the summary needs a recheck.
        assertBlocked(status(ready(true, true, true, true, true), ok, ok, ok, CheckpointStatus.NEEDS_RECHECK, ok),
                "PRODUCTS", "NOT_ACCEPTED");
        // Profile changed: ABOUT needs a recheck even though every later stage is accepted.
        assertBlocked(status(ready(true, true, true, true, true), CheckpointStatus.NEEDS_RECHECK, ok, ok, ok, ok),
                "ABOUT", "NOT_ACCEPTED");
    }

    /** status.stages mirrors the listed checkpoints and the given readiness, stage by stage. */
    @Test void stagesMirrorCheckpointStatusesAndReadiness() {
        var state = state(checkpoints(CheckpointStatus.ACCEPTED, CheckpointStatus.NEEDS_RECHECK, CheckpointStatus.STALE,
                CheckpointStatus.READY, CheckpointStatus.NOT_BUILT), ready(true, false, true, true, false), List.of(), List.of());
        assertThat(state.status().stages()).extracting(OnboardingStatusResponse.StageStatus::checkpointStatus)
                .containsExactlyElementsOf(state.checkpoints().stream().map(CheckpointResponse::status).toList());
        assertThat(state.status().stages()).extracting(OnboardingStatusResponse.StageStatus::ready)
                .containsExactly(true, false, true, true, false);
        assertThat(state.status().stages()).extracting(OnboardingStatusResponse.StageStatus::stageKey)
                .containsExactly("ABOUT", "START", "BRAND", "PRODUCTS", "DESIGN");
    }

    private static void assertBlocked(OnboardingStatusResponse status, String stage, String reason) {
        assertThat(status.complete()).isFalse();
        assertThat(status.firstBlocked()).isEqualTo(new OnboardingStatusResponse.FirstBlocked(stage, reason));
    }

    // ---- representative product (API 8.7) ----

    @Test void primaryProductIsTheFirstBasicReadyElseTheFirstElseNull() {
        assertThat(OnboardingStateResponse.primaryProductId(List.of())).isNull();
        assertThat(OnboardingStateResponse.primaryProductId(List.of(product("5", TS, false), product("6", TS, false))))
                .isEqualTo("5");
        assertThat(OnboardingStateResponse.primaryProductId(List.of(product("5", TS, false), product("6", TS, true),
                product("7", TS, true)))).isEqualTo("6");
    }

    // ---- shape invariants (programming errors → 500, never a padded or reordered state) ----

    @Test void brokenShapeFailsLoudlyInsteadOfAPartialState() {
        var ready = ready(false, false, false, false, false);
        var checkpoints = allCheckpoints(CheckpointStatus.NOT_BUILT);

        assertThatIllegalStateException().as("4 answers").isThrownBy(() -> OnboardingStateResponse.of(profile(null, null),
                progress(), answers().subList(0, 4), items(), checkpoints, List.of(), List.of(), ready));
        var swapped = new ArrayList<>(items());
        swapped.add(0, swapped.remove(1));
        assertThatIllegalStateException().as("items out of order").isThrownBy(() -> OnboardingStateResponse.of(
                profile(null, null), progress(), answers(), swapped, checkpoints, List.of(), List.of(), ready));
        assertThatIllegalStateException().as("12 items").isThrownBy(() -> OnboardingStateResponse.of(
                profile(null, null), progress(), answers(), items().subList(0, 12), checkpoints, List.of(), List.of(), ready));
        assertThatIllegalStateException().as("4 summaries").isThrownBy(() -> state(checkpoints.subList(0, 4), ready,
                List.of(), List.of()));
        var missingReady = new EnumMap<>(ready);
        missingReady.remove(CheckpointStage.DESIGN);
        assertThatIllegalStateException().as("readiness missing").isThrownBy(() -> state(checkpoints, missingReady,
                List.of(), List.of()));

        assertThatIllegalStateException().as("later product first").isThrownBy(() -> state(checkpoints, ready,
                List.of(product("5", "2026-11-24T08:00:02.000000Z", false), product("6", "2026-11-24T08:00:01.000000Z", false)),
                List.of()));
        assertThatIllegalStateException().as("same time, higher ID first").isThrownBy(() -> state(checkpoints, ready,
                List.of(product("12", TS, false), product("5", TS, false)), List.of()));
        assertThatIllegalStateException().as("duplicate product").isThrownBy(() -> state(checkpoints, ready,
                List.of(product("5", TS, false), product("5", TS, false)), List.of()));
        // Numeric, not text, ID order at the same time: "5" before "12".
        assertThat(state(checkpoints, ready, List.of(product("5", TS, false), product("12", TS, false)), List.of())
                .products()).hasSize(2);

        assertThatIllegalStateException().as("heads out of code order").isThrownBy(() -> state(checkpoints, ready,
                List.of(), List.of(head("CHECKPOINT_ABOUT", "STAGE_SUMMARY", "1", 1),
                        head("BRAND_DOCUMENT", "BRAND_DOCUMENT", "2", 1))));
        assertThatIllegalStateException().as("two heads of one source").isThrownBy(() -> state(checkpoints, ready,
                List.of(), List.of(head("DESIGN_SYSTEM", "DESIGN_ASSET", "1", 1), head("DESIGN_SYSTEM", "DESIGN_ASSET", "2", 2))));

        assertThatThrownBy(() -> OnboardingStateResponse.of(null, progress(), answers(), items(), checkpoints,
                List.of(), List.of(), ready)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> OnboardingStateResponse.of(profile(null, null), null, answers(), items(), checkpoints,
                List.of(), List.of(), ready)).isInstanceOf(NullPointerException.class);
    }

    @Test void statusNeedsExactlyTheFiveStagesInOrder() {
        var stage = new OnboardingStatusResponse.Stage(CheckpointStage.ABOUT, true, CheckpointStatus.ACCEPTED);
        assertThatIllegalStateException().isThrownBy(() -> OnboardingStatusResponse.from(List.of(stage)));
        var reversed = Arrays.stream(CheckpointStage.values()).map(s ->
                new OnboardingStatusResponse.Stage(s, true, CheckpointStatus.ACCEPTED)).toList().reversed();
        assertThatIllegalStateException().isThrownBy(() -> OnboardingStatusResponse.from(reversed));
        assertThatThrownBy(() -> new OnboardingStatusResponse.Stage(CheckpointStage.ABOUT, true, null))
                .isInstanceOf(NullPointerException.class);
    }

    /** The factory copies its lists: later changes to the caller's lists cannot alter the response. */
    @Test void responseListsAreImmutableCopies() {
        var products = new ArrayList<>(List.of(product("5", TS, true)));
        var state = state(allCheckpoints(CheckpointStatus.NOT_BUILT), ready(false, false, false, true, false), products,
                List.of());
        products.clear();
        assertThat(state.products()).hasSize(1);
        assertThatThrownBy(() -> state.products().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}
