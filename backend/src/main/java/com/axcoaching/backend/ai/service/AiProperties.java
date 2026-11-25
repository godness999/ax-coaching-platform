package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.entity.AiJob;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code ai.*} settings (API 4.1, 4.2 "운영 기본값"). The provider must be selected explicitly:
 * {@code ai.provider=mock} (in-server templates, no external call, no billing) or {@code ai.provider=baze}
 * (BAZE Gateway Chat Completions, {@code ai.baze.*}). Anything else — or {@code baze} without a key or model,
 * with an invalid URL or with a call timeout that is not below the running timeout — means "not configured":
 * new generations get 503 AI_NOT_CONFIGURED and nothing ever falls back to mock. Limits default to the
 * documented values; there is no automatic retry setting (always 0).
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
    private final Baze baze = new Baze();

    /** True only when the explicitly selected provider is one this server can run with its current settings. */
    public boolean providerConfigured() {
        if (AiJob.MOCK_PROVIDER.equals(provider)) return true;
        return AiJob.BAZE_PROVIDER.equals(provider) && bazeProblems().isEmpty();
    }

    /**
     * Why the BAZE provider cannot run (setting names only, never values); empty when it can. The whole external
     * call is bounded by {@code ai.baze.request-timeout}, which must stay below {@code ai.running-timeout} so the
     * recovery pass never closes a job whose call is still allowed to run.
     */
    public List<String> bazeProblems() {
        List<String> problems = new ArrayList<>();
        if (baze.apiKey == null || baze.apiKey.isBlank()) problems.add("ai.baze.api-key (BAZE_API_KEY) is empty");
        if (baze.model == null || !Baze.MODEL.matcher(baze.model).matches()) {
            problems.add("ai.baze.model (BAZE_MODEL) is empty or not a model ID");
        }
        if (!Baze.validBaseUrl(baze.baseUrl)) problems.add("ai.baze.base-url (BAZE_BASE_URL) must be an https URL");
        if (baze.requestTimeout.compareTo(runningTimeout) >= 0) {
            problems.add("ai.baze.request-timeout must be shorter than ai.running-timeout");
        }
        if (baze.connectTimeout.compareTo(baze.requestTimeout) > 0) {
            problems.add("ai.baze.connect-timeout must not exceed ai.baze.request-timeout");
        }
        return problems;
    }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider == null ? null : provider.trim(); }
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
    public Baze getBaze() { return baze; }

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

    /**
     * {@code ai.baze.*}: BAZE Gateway (OpenAI-compatible Chat Completions). The key is read only from server
     * configuration ({@code BAZE_API_KEY}) and is never returned, logged or sent anywhere but the gateway. There
     * is no default model: the ID must be one listed by the gateway's {@code GET /models/}.
     *
     * <p>A key only works on the gateway of the environment that issued it, so {@code BAZE_BASE_URL} must be that
     * environment's base URL (e.g. {@code https://api.baze.co/v1/gateway}, or
     * {@code https://factchat-cloud.mindlogic.ai/v1/gateway} from the Mindlogic docs); a key from another
     * environment answers 401. The default is the base URL verified with this project's key.
     */
    public static class Baze {
        public static final String DEFAULT_BASE_URL = "https://api.baze.co/v1/gateway";
        static final Pattern MODEL = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,99}");

        private String baseUrl = DEFAULT_BASE_URL;
        private String apiKey;
        private String model;
        private Duration connectTimeout = Duration.ofSeconds(10);
        /** Whole call, connect through the last response byte (API 4.2 "외부 호출 제한 90초"). */
        private Duration requestTimeout = Duration.ofSeconds(90);
        /** Output budget per call ({@code max_tokens}); reasoning models spend part of it on reasoning. */
        private int maxTokens = 4096;
        /** Send {@code response_format: json_schema} (strict). Turn off only for a model that rejects it. */
        private boolean structuredOutput = true;
        /** Largest response body read from the gateway; a bigger one is INVALID_AI_OUTPUT. */
        private int maxResponseBytes = 1024 * 1024;

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl == null ? null : baseUrl.trim(); }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey == null ? null : apiKey.trim(); }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model == null ? null : model.trim(); }
        public Duration getConnectTimeout() { return connectTimeout; }
        public void setConnectTimeout(Duration value) { this.connectTimeout = positive(value, "baze.connect-timeout"); }
        public Duration getRequestTimeout() { return requestTimeout; }
        public void setRequestTimeout(Duration value) { this.requestTimeout = positive(value, "baze.request-timeout"); }
        public int getMaxTokens() { return maxTokens; }
        public void setMaxTokens(int maxTokens) { this.maxTokens = positive(maxTokens, "baze.max-tokens"); }
        public boolean isStructuredOutput() { return structuredOutput; }
        public void setStructuredOutput(boolean structuredOutput) { this.structuredOutput = structuredOutput; }
        public int getMaxResponseBytes() { return maxResponseBytes; }
        public void setMaxResponseBytes(int value) { this.maxResponseBytes = positive(value, "baze.max-response-bytes"); }

        /** https only; plain http is accepted for loopback hosts, which only local tests use. */
        static boolean validBaseUrl(String value) {
            if (value == null || value.isBlank()) return false;
            try {
                URI uri = URI.create(value);
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
                String host = uri.getHost();
                if (host == null || uri.getRawQuery() != null || uri.getRawFragment() != null
                        || uri.getRawUserInfo() != null) {
                    return false;
                }
                return scheme.equals("https")
                        || (scheme.equals("http") && (host.equals("127.0.0.1") || host.equals("localhost")));
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        /** Never prints the key. */
        @Override
        public String toString() {
            boolean keySet = apiKey != null && !apiKey.isBlank();
            return "Baze[baseUrl=" + baseUrl + ", model=" + model + ", apiKey=" + (keySet ? "<set>" : "<empty>") + "]";
        }
    }
}
