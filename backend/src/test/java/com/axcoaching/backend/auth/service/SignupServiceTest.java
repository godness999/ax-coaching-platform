package com.axcoaching.backend.auth.service;

import com.axcoaching.backend.auth.dto.SignupRequest;
import com.axcoaching.backend.auth.entity.UserAccount;
import com.axcoaching.backend.auth.repository.UserAccountRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.service.SignupOnboardingInitializer;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SignupServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-28T02:00:00Z");
    private static final String PASSWORD = " " + "🌿".repeat(15);
    private final UserAccountRepository accounts = mock(UserAccountRepository.class);
    private final CreatorProfileRepository profiles = mock(CreatorProfileRepository.class);
    private final SignupOnboardingInitializer onboarding = mock(SignupOnboardingInitializer.class);
    private final Argon2PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2);
    private final SignupService service = new SignupService(accounts, profiles, onboarding, encoder,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void signupUsesNewProfileAndStoresSaltedHash() {
        CreatorProfile profile = mock(CreatorProfile.class);
        when(profile.getCreatorProfileId()).thenReturn(15L);
        when(profiles.save(any())).thenReturn(profile);
        UserAccount saved = mock(UserAccount.class);
        when(saved.getUserAccountId()).thenReturn(21L);
        when(saved.getLoginId()).thenReturn("artist");
        when(saved.getCreatorProfile()).thenReturn(profile);
        when(accounts.save(any())).thenReturn(saved);

        var response = service.signup(new SignupRequest(" Artist ", PASSWORD, PASSWORD));
        var persisted = ArgumentCaptor.forClass(UserAccount.class);
        verify(accounts).save(persisted.capture());
        var attempted = persisted.getValue();
        assertThat(attempted.getCreatorProfile()).isSameAs(profile);
        assertThat(attempted.getLoginId()).isEqualTo("artist");
        assertThat(attempted.getPasswordHash()).startsWith("$argon2id$").isNotEqualTo(PASSWORD);
        assertThat(encoder.matches(PASSWORD, attempted.getPasswordHash())).isTrue();
        assertThat(encoder.matches(PASSWORD.strip(), attempted.getPasswordHash())).isFalse();
        assertThat(encoder.encode(PASSWORD)).isNotEqualTo(attempted.getPasswordHash());
        assertThat(response.accountId()).isEqualTo("21");
        assertThat(response.creatorProfileId()).isEqualTo("15");
        verify(onboarding).initialize(15L, NOW);
    }

    @Test
    void rejectsInvalidIdAndPasswordFieldsBeforePersistence() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.signup(new SignupRequest("bad id", "🌿".repeat(14), "different")))
                .satisfies(error -> {
                    assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(error.fieldErrors()).extracting(field -> field.field())
                            .containsExactly("loginId", "password", "passwordConfirmation");
                });
        assertThat(AuthInputs.validPassword("🌿".repeat(128))).isTrue();
        assertThat(AuthInputs.validPassword("🌿".repeat(129))).isFalse();
        verifyNoInteractions(accounts, profiles, onboarding);
    }

    @Test
    void rejectsNormalizedDuplicateBeforeCreatingProfile() {
        when(accounts.existsByLoginId("artist")).thenReturn(true);
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.signup(new SignupRequest("ARTIST", PASSWORD, PASSWORD)))
                .satisfies(error -> assertThat(error.code()).isEqualTo(ErrorCode.LOGIN_ID_TAKEN));
        verifyNoInteractions(profiles, onboarding);
    }

    @Test
    void translatesConcurrentDuplicateFromExactUniqueConstraint() {
        when(profiles.save(any())).thenReturn(mock(CreatorProfile.class));
        when(accounts.save(any())).thenThrow(new DataIntegrityViolationException("constraint failure",
                new ConstraintViolationException("duplicate", new SQLException("duplicate", "23000", 1062),
                        "user_account.uq_user_account_login_id")));
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.signup(new SignupRequest("artist", PASSWORD, PASSWORD)))
                .satisfies(error -> assertThat(error.code()).isEqualTo(ErrorCode.LOGIN_ID_TAKEN));
        verifyNoInteractions(onboarding);
    }
}
