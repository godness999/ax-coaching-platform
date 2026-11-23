package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.entity.AiJob;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code ai.*} settings (API 4.1, 4.2 "운영 기본값"). The provider has no default: only the in-server
 * mock exists in this phase and it must be selected explicitly ({@code ai.provider=mock}); anything else
 * means "not configured" and new generations get 503 AI_NOT_CONFIGURED instead of silently using mock.
 * Limits default to the documented values; there is no automatic retry setting (always 0).
 */
@ConfigurationProperties(prefix = "ai")
public class AiProperties {
    private String provider;
    /** Jobs executed at the same time by this server. */
    private int maxRunning = 2;
    /** PENDING + RUNNING jobs; more acceptances get 503 AI_QUEUE_FULL. */
    private int maxUnfinished = 10;
    /** New jobs per {@link #rateWindow}; more get 429 AI_RATE_LIMITED. */
    private int rateLimit = 5;
    private Duration rateWindow = Duration.ofSeconds(60);
    /** Recovery: RUNNING longer than this ends FAILED/WORKER_INTERRUPTED. */
    private Duration runningTimeout = Duration.ofSeconds(180);
    /** Recovery: PENDING longer than this ends FAILED/QUEUE_EXPIRED. */
    private Duration pendingTimeout = Duration.ofSeconds(300);
    /** Simulated latency of the mock provider (demo of progress/cancel); 0 = immediate. */
    private Duration mockDelay = Duration.ZERO;
    /** Background dispatcher/recovery; isolated tests disable it and drive jobs explicitly. */
    private boolean workerEnabled = true;
    private Duration pollInterval = Duration.ofMillis(500);
    private Duration recoveryInterval = Duration.ofSeconds(30);

    /** True only when the explicitly selected provider is one this server can run (mock only for now). */
    public boolean providerConfigured() {
        return AiJob.MOCK_PROVIDER.equals(provider);
    }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public int getMaxRunning() { return maxRunning; }
    public void setMaxRunning(int maxRunning) { this.maxRunning = positive(maxRunning, "max-running"); }
    public int getMaxUnfinished() { return maxUnfinished; }
    public void setMaxUnfinished(int maxUnfinished) { this.maxUnfinished = positive(maxUnfinished, "max-unfinished"); }
    public int getRateLimit() { return rateLimit; }
    public void setRateLimit(int rateLimit) { this.rateLimit = positive(rateLimit, "rate-limit"); }
    public Duration getRateWindow() { return rateWindow; }
    public void setRateWindow(Duration rateWindow) { this.rateWindow = positive(rateWindow, "rate-window"); }
    public Duration getRunningTimeout() { return runningTimeout; }
    public void setRunningTimeout(Duration value) { this.runningTimeout = positive(value, "running-timeout"); }
    public Duration getPendingTimeout() { return pendingTimeout; }
    public void setPendingTimeout(Duration value) { this.pendingTimeout = positive(value, "pending-timeout"); }
    public Duration getMockDelay() { return mockDelay; }
    public void setMockDelay(Duration mockDelay) {
        if (mockDelay == null || mockDelay.isNegative()) throw new IllegalArgumentException("ai.mock-delay must be >= 0");
        this.mockDelay = mockDelay;
    }
    public boolean isWorkerEnabled() { return workerEnabled; }
    public void setWorkerEnabled(boolean workerEnabled) { this.workerEnabled = workerEnabled; }
    public Duration getPollInterval() { return pollInterval; }
    public void setPollInterval(Duration value) { this.pollInterval = positive(value, "poll-interval"); }
    public Duration getRecoveryInterval() { return recoveryInterval; }
    public void setRecoveryInterval(Duration value) { this.recoveryInterval = positive(value, "recovery-interval"); }

    private static int positive(int value, String name) {
        if (value < 1) throw new IllegalArgumentException("ai." + name + " must be >= 1");
        return value;
    }

    private static Duration positive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("ai." + name + " must be positive");
        }
        return value;
    }
}
