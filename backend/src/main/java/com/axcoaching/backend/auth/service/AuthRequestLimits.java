package com.axcoaching.backend.auth.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class AuthRequestLimits {
    private static final int WINDOW_SECONDS = 60;
    private final Clock clock;
    private final Map<String, Integer> attempts = new HashMap<>();
    private long window = Long.MIN_VALUE;

    public AuthRequestLimits(Clock clock) { this.clock = clock; }

    public void signup(String remoteAddress) {
        reserve("signup:" + remoteAddress, 5);
    }

    public void login(String remoteAddress) {
        reserve("login:" + remoteAddress, 10);
    }

    public void account(String loginId) {
        reserve("account:" + loginId, 5);
    }

    private synchronized void reserve(String key, int limit) {
        long seconds = clock.instant().getEpochSecond();
        long current = Math.floorDiv(seconds, WINDOW_SECONDS);
        if (current != window) {
            window = current;
            attempts.clear();
        }
        int count = attempts.getOrDefault(key, 0);
        int total = attempts.getOrDefault("total", 0);
        boolean newRequest = !key.startsWith("account:");
        if (count >= limit || (newRequest && total >= 60)) {
            throw new ApiException(ErrorCode.AUTH_RATE_LIMITED, List.of(),
                    Map.of("retryAfterSeconds", Long.toString(WINDOW_SECONDS - Math.floorMod(seconds, WINDOW_SECONDS))));
        }
        attempts.put(key, count + 1);
        if (newRequest) attempts.put("total", total + 1);
    }
}
