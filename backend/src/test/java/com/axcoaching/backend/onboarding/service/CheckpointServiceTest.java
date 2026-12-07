package com.axcoaching.backend.onboarding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.CheckpointAcceptCommand;
import com.axcoaching.backend.onboarding.dto.CheckpointSection;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.OnboardingCheckpoint;
import com.axcoaching.backend.onboarding.repository.OnboardingCheckpointRepository;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.RecordedResult;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * D-CP-01/02 decision order with mocked collaborators (API 6.5; decisions of 2026-11-24): build 422 / no-op /
 * rebuild; accept 409 NOT_BUILT → repeat 200 before the version → 409 version → 409 input changed → 422 not
 * ready → record and link. Transactions, locks and rollback are verified by the isolated MySQL tests.
 */
class CheckpointServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-24T11:00:00Z");
    private static final Instant EARLIER = Instant.parse("2026-11-24T10:00:00Z");
    private static final List<CheckpointSection> SECTIONS = List.of(new CheckpointSection("작가님과 작업", "작가님: 예시"));

    private OnboardingProgressRepository progress;
    private OnboardingCheckpointRepository checkpoints;
    private CheckpointInputReader inputs;
    private ResultRecorder results;
    private CheckpointService service;
    private OnboardingCheckpoint checkpoint;

    @BeforeEach void setUp() {
        progress = mock(OnboardingProgressRepository.class);
        checkpoints = mock(OnboardingCheckpointRepository.class);
        inputs = mock(CheckpointInputReader.class);
        results = mock(ResultRecorder.class);
        when(progress.findByProfileIdForUpdate(1L)).thenReturn(Optional.of(OnboardingTestEntities.root()));
        checkpoint = OnboardingTestEntities.instance(OnboardingCheckpoint.class);
        ReflectionTestUtils.setField(checkpoint, "onboardingCheckpointId", 3L);
        ReflectionTestUtils.setField(checkpoint, "stageKey", CheckpointStage.ABOUT);
        ReflectionTestUtils.setField(checkpoint, "sortOrder", 0);
        ReflectionTestUtils.setField(checkpoint, "signatureVersion", 1);
        ReflectionTestUtils.setField(checkpoint, "version", 2L);
        when(checkpoints.findByProfileAndStageForUpdate(1L, CheckpointStage.ABOUT)).thenReturn(Optional.of(checkpoint));
        when(results.recordComposed(org.mockito.ArgumentMatchers.eq(1L), any(), any(), any(), any(), any())).thenReturn(new RecordedResult(71L, true, version(71L)));
        when(results.confirmedVersion(1L, 71L)).thenReturn(version(71L));
        service = new CheckpointService(progress, checkpoints, inputs, results, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static ResultVersionResponse version(long id) {
        return new ResultVersionResponse(Long.toString(id), "9", "CHECKPOINT_ABOUT", "STAGE_SUMMARY", "작가님 소개 정리 문서",
                1, "작가님과 작업\n작가님: 예시", "2026-11-24T11:00:00.000000Z",
            "COMPOSED", null, null, true);
    }

    /** Current inputs whose hash is determined by {@code marker}. */
    private CheckpointTemplates.StageInputs current(boolean ready, String marker) {
        var stage = new CheckpointTemplates.StageInputs(CheckpointStage.ABOUT, ready, List.of(marker), SECTIONS);
        when(inputs.read(1L, CheckpointStage.ABOUT)).thenReturn(stage);
        return stage;
    }

    private String builtFrom(String marker) {
        String hash = new CheckpointTemplates.StageInputs(CheckpointStage.ABOUT, true, List.of(marker), SECTIONS).inputHash();
        checkpoint.build(CheckpointSectionsCodec.encode(SECTIONS), hash, 1, EARLIER);
        return hash;
    }

    private static ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    // --- D-CP-01 -----------------------------------------------------------------------------------------

    @Test void buildNeedsAReadyStage() {
        current(false, "a");
        var error = apiError(() -> service.build(1L, CheckpointStage.ABOUT));
        assertThat(error.code()).isEqualTo(ErrorCode.STAGE_NOT_READY);
        assertThat(error.details()).containsEntry("stageKey", "ABOUT");
        assertThat(checkpoint.isBuilt()).isFalse();
    }

    @Test void buildStoresSectionsAndClearsAnEarlierAcceptance() {
        builtFrom("old");
        checkpoint.accept(70L, EARLIER);
        var stage = current(true, "new");
        var result = service.build(1L, CheckpointStage.ABOUT);
        assertThat(result.result()).isNull();
        assertThat(result.checkpoint().status()).isEqualTo("READY");
        assertThat(result.checkpoint().inputHash()).isEqualTo(stage.inputHash());
        assertThat(result.checkpoint().sections()).isEqualTo(SECTIONS);
        assertThat(result.checkpoint().acceptedResultId()).isNull();
        assertThat(checkpoint.getBuiltAt()).isEqualTo(NOW);
        verify(checkpoints).flush();
    }

    @Test void buildWithUnchangedInputsIsANoOpThatKeepsTheAcceptance() {
        builtFrom("same");
        checkpoint.accept(70L, EARLIER);
        current(true, "same");
        var result = service.build(1L, CheckpointStage.ABOUT);
        assertThat(result.checkpoint().status()).isEqualTo("ACCEPTED");
        assertThat(result.checkpoint().acceptedResultId()).isEqualTo("70");
        assertThat(checkpoint.getBuiltAt()).isEqualTo(EARLIER);
        verify(checkpoints, never()).flush();
    }

    // --- D-CP-02 -----------------------------------------------------------------------------------------

    @Test void acceptanceOfAnUnbuiltSummaryIs409EvenWithAWrongVersion() {
        current(true, "a");
        var error = apiError(() -> service.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT, 99, "a".repeat(64))));
        assertThat(error.code()).isEqualTo(ErrorCode.CHECKPOINT_NOT_BUILT);
    }

    /** Decision: a repeated acceptance with the same hashes is 200 before the version check. */
    @Test void repeatedAcceptanceReturnsTheLinkedVersionBeforeTheVersionCheck() {
        String hash = builtFrom("same");
        checkpoint.accept(71L, EARLIER);
        current(true, "same");
        var result = service.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT, 0, hash));
        assertThat(result.result().resultId()).isEqualTo("71");
        assertThat(result.checkpoint().status()).isEqualTo("ACCEPTED");
        assertThat(checkpoint.getAcceptedAt()).isEqualTo(EARLIER);
        verify(results, never()).recordComposed(org.mockito.ArgumentMatchers.eq(1L), any(), any(), any(), any(), any());
        verify(checkpoints, never()).flush();
    }

    @Test void versionConflictComesBeforeTheHashComparison() {
        builtFrom("old");
        current(true, "new");
        var error = apiError(() -> service.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT, 1, "f".repeat(64))));
        assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(error.details()).containsEntry("resourceType", "ONBOARDING_CHECKPOINT")
                .containsEntry("resourceId", "3").containsEntry("currentVersion", "2");
    }

    @Test void changedInputsAre409WithTheCurrentHash() {
        String old = builtFrom("old");
        var stage = current(true, "new");
        var error = apiError(() -> service.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT, 2, old)));
        assertThat(error.code()).isEqualTo(ErrorCode.CHECKPOINT_INPUT_CHANGED);
        assertThat(error.details()).containsEntry("currentInputHash", stage.inputHash());

        String now = builtFrom("new");
        var shown = apiError(() -> service.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT, 2, old)));
        assertThat(shown.code()).as("the summary the user saw is not the stored one").isEqualTo(ErrorCode.CHECKPOINT_INPUT_CHANGED);
        assertThat(now).isEqualTo(stage.inputHash());
        assertThat(checkpoint.isAccepted()).isFalse();
    }

    /** Decision: the signature does not carry every readiness input, so acceptance checks readiness too. */
    @Test void acceptanceNeedsAReadyStage() {
        String hash = builtFrom("same");
        current(false, "same");
        var error = apiError(() -> service.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT, 2, hash)));
        assertThat(error.code()).isEqualTo(ErrorCode.STAGE_NOT_READY);
        verify(results, never()).recordComposed(org.mockito.ArgumentMatchers.eq(1L), any(), any(), any(), any(), any());
        assertThat(checkpoint.isAccepted()).isFalse();
    }

    @Test void acceptanceRecordsTheStoredSectionsAndLinksTheVersion() {
        String hash = builtFrom("same");
        current(true, "same");
        var result = service.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT, 2, hash));
        verify(results).recordComposed(1L, ResultSource.CHECKPOINT_ABOUT, "작가님 소개 정리 문서", "작가님과 작업\n작가님: 예시",
                "result-v1", NOW);
        assertThat(checkpoint.getAcceptedRevisionId()).isEqualTo(71L);
        assertThat(checkpoint.getAcceptedAt()).isEqualTo(NOW);
        assertThat(result.result().resultId()).isEqualTo("71");
        assertThat(result.checkpoint().status()).isEqualTo("ACCEPTED");
        verify(checkpoints).flush();
    }
}
