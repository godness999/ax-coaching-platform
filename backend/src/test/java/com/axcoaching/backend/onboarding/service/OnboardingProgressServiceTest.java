package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.onboarding.dto.ProgressUpdateCommand;
import com.axcoaching.backend.onboarding.entity.OnboardingProgress;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.onboarding.repository.StoryAnswerRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import static com.axcoaching.backend.onboarding.service.OnboardingTestEntities.CREATED;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Mock unit tests for D-ON-02 decisions; locks/commit/rollback are in OnboardingServiceMysqlTest. */
class OnboardingProgressServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-23T09:00:00.123456789Z");
    private static final Instant STORED_NOW = Instant.parse("2026-11-23T09:00:00.123456Z");

    private OnboardingProgressRepository progress;
    private StoryAnswerRepository answers;
    private OnboardingProgressService service;

    @BeforeEach void setUp() {
        progress = mock(OnboardingProgressRepository.class);
        answers = mock(StoryAnswerRepository.class);
        service = new OnboardingProgressService(progress, answers, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static ProgressUpdateCommand command(String path, Map<String, String> positions, Boolean intro) {
        return new ProgressUpdateCommand(path == null ? PatchValue.absent() : PatchValue.supplied(path), positions,
                intro == null ? PatchValue.absent() : PatchValue.supplied(intro));
    }

    private OnboardingProgress stored() {
        OnboardingProgress root = OnboardingTestEntities.root();
        root.recordProgress("/questions/about?step=2", "?step=2", "?q=1", "?item=0&view=choose", null, false, CREATED);
        when(progress.findSingletonForUpdate()).thenReturn(Optional.of(root));
        return root;
    }

    @Test void missingRootIs503AndNothingIsWritten() {
        when(progress.findSingletonForUpdate()).thenReturn(Optional.empty());
        var thrown = catchThrowableOfType(ApiException.class,
                () -> service.update(command("/questions/start", Map.of(), null)));
        assertThat(thrown.code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        verify(progress, never()).flush();
    }

    @Test void partialUpdateKeepsOmittedPositionsAndStampsMicroseconds() {
        stored();
        var saved = service.update(command("/questions/start?q=2", Map.of("START", "?q=2"), null));
        assertThat(saved.lastQuestionPath()).isEqualTo("/questions/start?q=2");
        assertThat(saved.positions().start()).isEqualTo("?q=2");
        assertThat(saved.positions().about()).as("omitted kept").isEqualTo("?step=2");
        assertThat(saved.positions().brand()).isEqualTo("?item=0&view=choose");
        assertThat(saved.positions().design()).isNull();
        assertThat(saved.brandIntroSeen()).isFalse();
        assertThat(saved.positionUpdatedAt()).isEqualTo("2026-11-23T09:00:00.123456Z");
        verify(progress).flush();
    }

    @Test void sameValuesAreANoOpWithoutFlushOrTimestampChange() {
        OnboardingProgress root = stored();
        var saved = service.update(command("/questions/about?step=2", Map.of("ABOUT", "?step=2", "START", "?q=1"), null));
        assertThat(saved.positionUpdatedAt()).isEqualTo("2026-11-23T00:00:00.000000Z");
        assertThat(root.getUpdatedAt()).isEqualTo(CREATED);
        verify(progress, never()).flush();
    }

    @Test void introConfirmationIsMonotonicAndDoesNotTouchPositionTimestamp() {
        OnboardingProgress root = stored();
        var saved = service.update(command(null, Map.of(), true));
        assertThat(saved.brandIntroSeen()).isTrue();
        assertThat(saved.positionUpdatedAt()).as("only positions move this").isEqualTo("2026-11-23T00:00:00.000000Z");
        assertThat(root.getUpdatedAt()).isEqualTo(STORED_NOW);

        var again = service.update(command(null, Map.of(), true));
        assertThat(again).isEqualTo(saved);
        var pathOnly = service.update(command("/questions/brand?item=1", Map.of(), null));
        assertThat(pathOnly.brandIntroSeen()).as("omitting the flag never resets it").isTrue();
        verify(progress, times(2)).flush();
    }

    @Test void initializationInsertsRootBeforeAnswersWithTheServerClock() {
        service.ensureInitialRows();
        InOrder order = inOrder(progress, answers);
        order.verify(progress).insertInitialRowIfAbsent(NOW);
        order.verify(answers).insertInitialRowsIfAbsent(NOW);
    }
}
