package com.axcoaching.backend.onboarding.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.onboarding.dto.OnboardingProgressResponse;
import com.axcoaching.backend.onboarding.dto.ProgressUpdateRequest;
import com.axcoaching.backend.onboarding.service.OnboardingProgressService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D-ON-02 (API.md 6.1). Binding, stateless validation ({@code toCommand()}) and the service call only.
 * The service call is its own transaction, so the 200 body is written only after commit; failures go
 * through ApiExceptionHandler. No version, no idempotency header (last write wins, API 3.5).
 * D-ON-01 ({@code GET /api/onboarding}) is intentionally not registered before unit 6 (API 6.1).
 */
@RestController
@RequestMapping(path = "/api/onboarding/progress", produces = MediaType.APPLICATION_JSON_VALUE)
public class OnboardingProgressController {
    private final OnboardingProgressService service;

    public OnboardingProgressController(OnboardingProgressService service) {
        this.service = service;
    }

    /** D-ON-02: 200 OnboardingProgress (also for a no-op); 400/415/422/503 per API.md 3.4. */
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<OnboardingProgressResponse> update(Principal principal, @RequestBody ProgressUpdateRequest request) {
        return ApiSuccess.of(service.update(AuthPrincipal.requireProfileId(principal), request.toCommand()));
    }
}
