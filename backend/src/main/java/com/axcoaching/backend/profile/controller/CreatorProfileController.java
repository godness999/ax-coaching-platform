package com.axcoaching.backend.profile.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.profile.dto.CreatorProfileResponse;
import com.axcoaching.backend.profile.dto.ProfilePatchRequest;
import com.axcoaching.backend.profile.service.CreatorProfileService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D-PF-01 / D-PF-02 (API.md 6.2). Binding, stateless validation ({@code toCommand()}) and the service
 * call only. Each service call is its own transaction, so a 200 body is written only after commit;
 * any failure goes through ApiExceptionHandler. No path/query parameters, no idempotency header.
 */
@RestController
@RequestMapping(path = "/api/creator-profile", produces = MediaType.APPLICATION_JSON_VALUE)
public class CreatorProfileController {
    private final CreatorProfileService service;

    public CreatorProfileController(CreatorProfileService service) {
        this.service = service;
    }

    /** D-PF-01: 200 CreatorProfile; 503 INITIALIZATION_REQUIRED when the ID=1 row is missing. */
    @GetMapping
    public ApiSuccess<CreatorProfileResponse> get(Principal principal) {
        return ApiSuccess.of(service.get(AuthPrincipal.requireProfileId(principal)));
    }

    /** D-PF-02: 200 CreatorProfile (also for a no-op); 400/409/415/422/503 per API.md 3.4. */
    @PatchMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<CreatorProfileResponse> update(Principal principal, @RequestBody ProfilePatchRequest request) {
        return ApiSuccess.of(service.update(AuthPrincipal.requireProfileId(principal), request.toCommand()));
    }
}
