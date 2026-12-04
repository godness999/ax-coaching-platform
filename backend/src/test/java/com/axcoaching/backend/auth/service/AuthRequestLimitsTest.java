package com.axcoaching.backend.auth.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthRequestLimitsTest {
    @Test
    void limitsSignupByAddressAndLoginByAddressAndAccountUntilNextWindow() {
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(Instant.ofEpochSecond(105));
        var limits = new AuthRequestLimits(clock);
        for (int attempt = 0; attempt < 5; attempt++) {
            limits.signup("192.0.2.1");
            limits.account("artist");
        }
        for (int attempt = 0; attempt < 10; attempt++) {
            limits.login("192.0.2.1");
        }
        blocked(() -> limits.signup("192.0.2.1"));
        blocked(() -> limits.login("192.0.2.1"));
        blocked(() -> limits.account("artist"));
        limits.signup("192.0.2.2");
        when(clock.instant()).thenReturn(Instant.ofEpochSecond(120));
        limits.signup("192.0.2.1");
        limits.login("192.0.2.1");
        limits.account("artist");
    }

    private static void blocked(Runnable call) {
        assertThatExceptionOfType(ApiException.class).isThrownBy(call::run).satisfies(error -> {
            assertThat(error.code()).isEqualTo(ErrorCode.AUTH_RATE_LIMITED);
            assertThat(error.details()).containsEntry("retryAfterSeconds", "15");
        });
    }
}
