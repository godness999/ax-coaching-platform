package com.axcoaching.backend.profile.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.profile.dto.ProfilePatchCommand;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.entity.CreatorProfileContent;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Mock unit tests: decision order and branches only (root lock → profile lock → version → no-op).
 * Transactions, row locks, @Version flush, CHECK constraints and concurrency are verified in
 * CreatorProfileServiceMysqlTest and ProfileOnboardingLockMysqlTest.
 */
class CreatorProfileServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-23T09:00:00.123456789Z");
    private static final Instant CREATED = Instant.parse("2026-11-23T00:00:00Z");
    private static final Instant EARLIER = Instant.parse("2026-11-23T01:00:00Z");

    private CreatorProfileRepository repository;
    private ProfileWriteLock writeLock;
    private CreatorProfileService service;

    @BeforeEach void setUp() {
        repository = mock(CreatorProfileRepository.class);
        writeLock = mock(ProfileWriteLock.class);
        service = new CreatorProfileService(repository, writeLock, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    static CreatorProfile profile(long version, String creatorName) throws Exception {
        var constructor = CreatorProfile.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        CreatorProfile profile = constructor.newInstance();
        ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
        ReflectionTestUtils.setField(profile, "createdAt", CREATED);
        ReflectionTestUtils.setField(profile, "updatedAt", CREATED);
        profile.changeContent(new CreatorProfileContent(creatorName, "칠보", null, null, null, null, null, null,
                null, null, null), EARLIER);
        ReflectionTestUtils.setField(profile, "version", version);
        return profile;
    }

    static ProfilePatchCommand creatorName(long expectedVersion, String value) {
        PatchValue<String> keep = PatchValue.absent();
        return new ProfilePatchCommand(expectedVersion, PatchValue.supplied(value), keep, keep, keep, keep,
                PatchValue.absent(), keep, keep, keep, keep, keep);
    }

    private static ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    @Test void getReturnsProfileAndMissingRowIs503() throws Exception {
        when(repository.findById(1L)).thenReturn(Optional.of(profile(2, "유기")));
        var response = service.get(1L);
        assertThat(response.creatorProfileId()).isEqualTo("1");
        assertThat(response.version()).isEqualTo("2");
        assertThat(response.creatorName()).isEqualTo("유기");

        when(repository.findById(1L)).thenReturn(Optional.empty());
        assertThat(apiError(() -> service.get(1L)).code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        verify(repository, never()).insertInitialRowIfAbsent(any());
    }

    @Test void updateLocksOnboardingRootBeforeProfileRow() throws Exception {
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(profile(3, "유기")));
        service.update(1L, creatorName(3, "새 이름"));
        var order = inOrder(writeLock, repository);
        order.verify(writeLock).acquire(1L);
        order.verify(repository).findByIdForUpdate(1L);
        order.verify(repository).flush();
        verify(repository, never()).findById(any());
    }

    @Test void rootLockFailureStopsBeforeTheProfileIsReadOrLocked() {
        doThrow(new ApiException(ErrorCode.INITIALIZATION_REQUIRED)).when(writeLock).acquire(1L);
        assertThat(apiError(() -> service.update(1L, creatorName(0, "유기"))).code())
                .isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        verify(repository, never()).findByIdForUpdate(any());
        verify(repository, never()).findById(any());
        verify(repository, never()).flush();
        verify(repository, never()).insertInitialRowIfAbsent(any());

        var timeout = new PessimisticLockingFailureException("lock wait timeout");
        doThrow(timeout).when(writeLock).acquire(1L);
        assertThat(catchThrowable(() -> service.update(1L, creatorName(0, "유기")))).isSameAs(timeout);
        verify(repository, never()).findByIdForUpdate(any());
    }

    @Test void readAndInitializationTakeNoWriteLock() throws Exception {
        when(repository.findById(1L)).thenReturn(Optional.of(profile(0, null)));
        service.get(1L);
        service.ensureInitialRow();
        verifyNoInteractions(writeLock);
    }

    @Test void updateOnMissingRowIs503AndCreatesNothing() {
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.empty());
        assertThat(apiError(() -> service.update(1L, creatorName(0, "유기"))).code())
                .isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        verify(repository, never()).insertInitialRowIfAbsent(any());
        verify(repository, never()).flush();
    }

    @Test void staleVersionIs409WithCurrentVersionAndLeavesEntityUntouched() throws Exception {
        var current = profile(5, "유기");
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(current));
        var error = apiError(() -> service.update(1L, creatorName(4, "다른 이름")));
        assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(error.details()).containsEntry("currentVersion", "5")
                .containsEntry("resourceType", "CREATOR_PROFILE").containsEntry("resourceId", "1");
        assertThat(current.getCreatorName()).isEqualTo("유기");
        assertThat(current.getUpdatedAt()).isEqualTo(EARLIER);
        verify(repository, never()).flush();
    }

    @Test void versionIsCheckedBeforeNoOp() throws Exception {
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(profile(3, "유기")));
        assertThat(apiError(() -> service.update(1L, creatorName(2, "유기"))).code())
                .isEqualTo(ErrorCode.VERSION_CONFLICT);
    }

    @Test void noOpKeepsVersionAndUpdatedAtWithoutFlush() throws Exception {
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(profile(3, "유기")));
        var response = service.update(1L, creatorName(3, "유기"));
        assertThat(response.version()).isEqualTo("3");
        assertThat(response.updatedAt()).isEqualTo("2026-11-23T01:00:00.000000Z");
        verify(repository, never()).flush();
    }

    @Test void changeAppliesMergedValuesAtClockTimeAndFlushes() throws Exception {
        var current = profile(3, "유기");
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(current));
        var response = service.update(1L, creatorName(3, null));
        assertThat(response.creatorName()).as("temporary save allows null required value").isNull();
        assertThat(response.workField()).as("omitted field kept").isEqualTo("칠보");
        assertThat(response.updatedAt()).isEqualTo("2026-11-23T09:00:00.123456Z");
        assertThat(response.createdAt()).isEqualTo("2026-11-23T00:00:00.000000Z");
        verify(repository).flush();
    }

    @Test void profilesAreReadUsingTheAuthenticatedOwner() {
        CreatorProfile first = mock(CreatorProfile.class);
        CreatorProfile second = mock(CreatorProfile.class);
        when(first.getCreatorProfileId()).thenReturn(11L);
        when(second.getCreatorProfileId()).thenReturn(22L);
        when(first.getVersion()).thenReturn(0L);
        when(second.getVersion()).thenReturn(0L);
        when(first.getCreatedAt()).thenReturn(CREATED);
        when(first.getUpdatedAt()).thenReturn(CREATED);
        when(second.getCreatedAt()).thenReturn(CREATED);
        when(second.getUpdatedAt()).thenReturn(CREATED);
        when(repository.findById(11L)).thenReturn(Optional.of(first));
        when(repository.findById(22L)).thenReturn(Optional.of(second));
        assertThat(service.get(11L).creatorProfileId()).isEqualTo("11");
        assertThat(service.get(22L).creatorProfileId()).isEqualTo("22");
    }

    @Test void initializationUsesServerClock() {
        service.ensureInitialRow();
        verify(repository).insertInitialRowIfAbsent(NOW);
    }
}
