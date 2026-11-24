package com.axcoaching.backend.onboarding.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.entity.OnboardingCheckpoint;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * D-CH-05 / D-CP-01 / D-CP-02 request parsing and Checkpoint/CheckpointResult/ChoiceItemResult
 * serialization (API 6.4, 6.5, 7.1~7.3). No Spring context or database; the shared strict JSON customizer.
 * Built/accepted state, hash comparisons, versions and repeats are service checks.
 */
class CheckpointDtoTest {
    private static final Instant BUILT = Instant.parse("2026-11-24T07:00:00.123456789Z");
    private static final Instant ACCEPTED = Instant.parse("2026-11-24T07:01:00Z");
    private static final String H1 = "a".repeat(64);
    private static final String H2 = "b".repeat(64);
    private static final List<CheckpointSection> SECTIONS = List.of(
            new CheckpointSection("작가님과 작업", "작가님: 예시 작가\n작업 분야: 아직 적지 않으셨어요."),
            new CheckpointSection("재료와 활동", ""));
    private final JsonMapper mapper;

    CheckpointDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    private CheckpointAcceptCommand accept(String json, String stage) {
        return mapper.readValue(json, CheckpointAcceptRequest.class).toCommand(stage);
    }

    private void rejected(Runnable action, ErrorCode code, String... fields) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo(code);
            assertThat(e.fieldErrors()).extracting(f -> f.field()).containsExactlyInAnyOrder(fields);
        });
    }

    private void unreadable(String json, Class<?> type) {
        assertThatThrownBy(() -> mapper.readValue(json, type)).as(json)
                .isInstanceOf(RuntimeException.class).isNotInstanceOf(ApiException.class);
    }

    private static <T> T instance(Class<T> type) {
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static OnboardingCheckpoint checkpoint(CheckpointStage stage, long version) {
        OnboardingCheckpoint checkpoint = instance(OnboardingCheckpoint.class);
        ReflectionTestUtils.setField(checkpoint, "stageKey", stage);
        ReflectionTestUtils.setField(checkpoint, "sortOrder", stage.getSortOrder());
        ReflectionTestUtils.setField(checkpoint, "signatureVersion", 1);
        ReflectionTestUtils.setField(checkpoint, "version", version);
        return checkpoint;
    }

    private static ResultVersionResponse result(long id) {
        ContentDocument document = ContentDocument.forResult(instance(CreatorProfile.class), ResultSource.CHECKPOINT_ABOUT, ACCEPTED);
        ReflectionTestUtils.setField(document, "contentDocumentId", 9L);
        ContentRevision revision = ContentRevision.composed(document, 1, "작가님 소개 정리 문서",
                "작가님과 작업\n작가님: 예시 작가", "result-v1", ACCEPTED);
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        return ResultVersionResponse.from(revision);
    }

    // --- path codes and requests ------------------------------------------------------------------------

    @Test void stageCodesAreExactUpperCaseNames() {
        for (CheckpointStage stage : CheckpointStage.values()) {
            assertThat(CheckpointStageCode.parse(stage.name())).isEqualTo(stage);
        }
        for (String bad : new String[] {"about", "About", " ABOUT", "ABOUT ", "", "COMPLETE", "0", null}) {
            assertThatThrownBy(() -> CheckpointStageCode.parse(bad)).as(String.valueOf(bad))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.INVALID_REQUEST));
        }
    }

    @Test void acceptanceCarriesStageVersionAndHash() {
        var command = accept("{\"expectedVersion\":\"3\",\"inputHash\":\"" + H1 + "\"}", "PRODUCTS");
        assertThat(command).isEqualTo(new CheckpointAcceptCommand(CheckpointStage.PRODUCTS, 3, H1));
        assertThat(accept("{\"expectedVersion\":\"0\",\"inputHash\":\"" + "0123456789abcdef".repeat(4) + "\"}", "ABOUT")
                .expectedVersion()).isZero();
    }

    @Test void acceptanceMissingOrMalformedFieldsAre422WithEveryField() {
        rejected(() -> accept("{}", "ABOUT"), ErrorCode.VALIDATION_FAILED, "expectedVersion", "inputHash");
        rejected(() -> accept("{\"expectedVersion\":null,\"inputHash\":null}", "ABOUT"), ErrorCode.VALIDATION_FAILED,
                "expectedVersion", "inputHash");
        for (String hash : new String[] {"A".repeat(64), "a".repeat(63), "a".repeat(65), "g".repeat(64), "", " " + "a".repeat(63)}) {
            rejected(() -> accept("{\"expectedVersion\":\"1\",\"inputHash\":\"" + hash + "\"}", "ABOUT"),
                    ErrorCode.VALIDATION_FAILED, "inputHash");
        }
    }

    @Test void acceptanceParseErrorsAre400AndThePathIsCheckedFirst() {
        rejected(() -> accept("{\"expectedVersion\":\"01\",\"inputHash\":\"" + H1 + "\"}", "ABOUT"), ErrorCode.INVALID_REQUEST);
        rejected(() -> accept("{\"expectedVersion\":\"-1\",\"inputHash\":\"" + H1 + "\"}", "ABOUT"), ErrorCode.INVALID_REQUEST);
        rejected(() -> accept("{}", "about"), ErrorCode.INVALID_REQUEST);
        unreadable("{\"expectedVersion\":3,\"inputHash\":\"" + H1 + "\"}", CheckpointAcceptRequest.class);
        unreadable("{\"expectedVersion\":\"3\",\"inputHash\":1}", CheckpointAcceptRequest.class);
        unreadable("{\"expectedVersion\":\"3\",\"inputHash\":\"" + H1 + "\",\"acceptedAt\":null}", CheckpointAcceptRequest.class);
        unreadable("{\"expectedVersion\":\"3\",\"inputHash\":\"" + H1 + "\",\"inputHash\":\"" + H2 + "\"}",
                CheckpointAcceptRequest.class);
        unreadable("{\"expectedVersion\":\"3\",\"stageKey\":\"ABOUT\",\"inputHash\":\"" + H1 + "\"}", CheckpointAcceptRequest.class);
    }

    @Test void approvalReusesVersionRequestAndChecksThePathFirst() {
        var request = mapper.readValue("{\"expectedVersion\":\"6\"}", VersionRequest.class);
        assertThat(request.toApprovalCommand("BRAND_VISUAL")).isEqualTo(new ApprovalCommand(ChoiceItemKey.BRAND_VISUAL, 6));
        var empty = mapper.readValue("{}", VersionRequest.class);
        rejected(() -> empty.toApprovalCommand("BRAND_VISUAL"), ErrorCode.VALIDATION_FAILED, "expectedVersion");
        rejected(() -> empty.toApprovalCommand("brand_visual"), ErrorCode.INVALID_REQUEST);
        unreadable("{\"expectedVersion\":\"6\",\"approved\":true}", VersionRequest.class);
        unreadable("{\"expectedVersion\":\"6\",\"text\":\"문장\"}", VersionRequest.class);
    }

    // --- responses -----------------------------------------------------------------------------------

    @Test void notBuiltCheckpointSerializesEveryFieldWithNulls() {
        JsonNode node = json(CheckpointResponse.from(checkpoint(CheckpointStage.ABOUT, 0), null, H1));
        Set<String> names = new HashSet<>();
        node.propertyNames().forEach(names::add);
        assertThat(names).containsExactlyInAnyOrder("stageKey", "sections", "inputHash", "builtAt", "acceptedAt",
                "acceptedResultId", "currentInputHash", "status", "version");
        assertThat(node.get("stageKey").asString()).isEqualTo("ABOUT");
        for (String nullField : List.of("sections", "inputHash", "builtAt", "acceptedAt", "acceptedResultId")) {
            assertThat(node.get(nullField).isNull()).as(nullField).isTrue();
        }
        assertThat(node.get("currentInputHash").asString()).isEqualTo(H1);
        assertThat(node.get("status").asString()).isEqualTo("NOT_BUILT");
        assertThat(node.get("version").isString()).isTrue();
        assertThat(node.get("version").asString()).isEqualTo("0");
    }

    @Test void builtAndAcceptedCheckpointShowsSectionsAndDerivedStatus() {
        OnboardingCheckpoint checkpoint = checkpoint(CheckpointStage.START, 4);
        checkpoint.build("[]", H1, 1, BUILT);
        JsonNode ready = json(CheckpointResponse.from(checkpoint, SECTIONS, H1));
        assertThat(ready.get("status").asString()).isEqualTo("READY");
        assertThat(ready.get("sections").get(0).get("heading").asString()).isEqualTo("작가님과 작업");
        assertThat(ready.get("sections").get(0).get("body").asString()).isEqualTo("작가님: 예시 작가\n작업 분야: 아직 적지 않으셨어요.");
        assertThat(ready.get("sections").get(1).get("body").asString()).as("empty body kept").isEmpty();
        Set<String> sectionNames = new HashSet<>();
        ready.get("sections").get(0).propertyNames().forEach(sectionNames::add);
        assertThat(sectionNames).containsExactlyInAnyOrder("heading", "body");
        assertThat(ready.get("inputHash").asString()).isEqualTo(H1);
        assertThat(ready.get("builtAt").asString()).isEqualTo("2026-11-24T07:00:00.123456Z");
        assertThat(json(CheckpointResponse.from(checkpoint, SECTIONS, H2)).get("status").asString()).isEqualTo("STALE");

        checkpoint.accept(71L, ACCEPTED);
        JsonNode accepted = json(CheckpointResponse.from(checkpoint, SECTIONS, H1));
        assertThat(accepted.get("status").asString()).isEqualTo("ACCEPTED");
        assertThat(accepted.get("acceptedResultId").asString()).isEqualTo("71");
        assertThat(accepted.get("acceptedAt").asString()).isEqualTo("2026-11-24T07:01:00.000000Z");
        JsonNode recheck = json(CheckpointResponse.from(checkpoint, SECTIONS, H2));
        assertThat(recheck.get("status").asString()).as("input changed after acceptance").isEqualTo("NEEDS_RECHECK");
        assertThat(recheck.get("inputHash").asString()).isEqualTo(H1);
        assertThat(recheck.get("currentInputHash").asString()).isEqualTo(H2);
    }

    @Test void brokenStoredInvariantsFailLoudly() {
        OnboardingCheckpoint fresh = checkpoint(CheckpointStage.BRAND, 0);
        assertThatIllegalStateException().isThrownBy(() -> CheckpointResponse.from(fresh, SECTIONS, H1));
        OnboardingCheckpoint built = checkpoint(CheckpointStage.BRAND, 1);
        built.build("[]", H1, 1, BUILT);
        assertThatIllegalStateException().isThrownBy(() -> CheckpointResponse.from(built, null, H1));
        assertThatIllegalStateException().isThrownBy(() -> CheckpointResponse.from(built, List.of(), H1));
        ReflectionTestUtils.setField(built, "acceptedAt", ACCEPTED);
        assertThatIllegalStateException().as("accepted without a linked result")
                .isThrownBy(() -> CheckpointResponse.from(built, SECTIONS, H1));
    }

    @Test void checkpointResultEnvelopes() {
        OnboardingCheckpoint checkpoint = checkpoint(CheckpointStage.ABOUT, 1);
        checkpoint.build("[]", H1, 1, BUILT);
        JsonNode built = json(ApiSuccess.of(CheckpointResult.built(CheckpointResponse.from(checkpoint, SECTIONS, H1))));
        assertThat(built.get("data").has("result")).isTrue();
        assertThat(built.get("data").get("result").isNull()).as("D-CP-01 result: null").isTrue();
        assertThat(built.get("data").has("status")).as("no completion status in write responses").isFalse();

        checkpoint.accept(71L, ACCEPTED);
        JsonNode accepted = json(ApiSuccess.of(CheckpointResult.accepted(CheckpointResponse.from(checkpoint, SECTIONS, H1), result(71L))));
        assertThat(accepted.get("data").get("result").get("resultId").asString()).isEqualTo("71");
        assertThat(accepted.get("data").get("result").get("resultSource").asString()).isEqualTo("CHECKPOINT_ABOUT");
        assertThat(accepted.get("data").get("result").get("version").asInt()).isEqualTo(1);
        assertThat(accepted.get("data").get("checkpoint").get("acceptedResultId").asString()).isEqualTo("71");
        assertThat(accepted.get("meta").get("replayed").asBoolean()).isFalse();
        assertThatThrownBy(() -> CheckpointResult.accepted(CheckpointResponse.from(checkpoint, SECTIONS, H1), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test void approvalResultListsOnlyNewlyRecordedVersions() {
        var choice = new ChoiceItemResponse("1", "BRAND", "BRAND_VISUAL", 6, 1, List.of(), null, "", true,
                "2026-11-24T07:01:00.000000Z", false, null, "6", "2026-11-24T07:01:00.000000Z");
        JsonNode recorded = json(ChoiceItemResult.withResults(choice, List.of(result(88L))));
        assertThat(recorded.get("results")).hasSize(1);
        assertThat(recorded.get("results").get(0).get("resultId").asString()).isEqualTo("88");
        assertThat(json(ChoiceItemResult.withResults(choice, List.of())).get("results").isArray()).isTrue();
        assertThat(json(ChoiceItemResult.withoutResults(choice)).get("results")).isEmpty();
    }
}
