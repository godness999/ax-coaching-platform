package com.axcoaching.backend.onboarding.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.onboarding.dto.OnboardingStateResponse;
import com.axcoaching.backend.onboarding.service.OnboardingQueryService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D-ON-01 {@code GET /api/onboarding} (API 6.1): the whole onboarding state and its completion status. Only the
 * service call: no path, query or body parameters (a query string is ignored, like D-PF-01), no idempotency header,
 * nothing written. 200 {@code OnboardingState} in the shared success envelope (a new user is a normal 200 with the
 * empty state); 503 INITIALIZATION_REQUIRED for missing startup rows and 503 SERVICE_UNAVAILABLE / 500 for database
 * failures through ApiExceptionHandler, never an empty state. Other methods on this path are 404 and a non-JSON
 * {@code Accept} is 400 (API 3.4).
 */
@RestController
@RequestMapping(path = "/api/onboarding", produces = MediaType.APPLICATION_JSON_VALUE)
public class OnboardingStateController {
    private final OnboardingQueryService service;

    public OnboardingStateController(OnboardingQueryService service) {
        this.service = service;
    }

    @GetMapping
    public ApiSuccess<OnboardingStateResponse> get(Principal principal) {
        return ApiSuccess.of(service.read(AuthPrincipal.requireProfileId(principal)));
    }
}
