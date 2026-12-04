package com.axcoaching.backend.ai.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.ai.dto.AiJobResponse;
import com.axcoaching.backend.ai.service.AiJobService;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.response.ApiSuccess;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D-AI-01 / D-AI-02 (API 6.10). The job ID is a decimal-string path value (malformed → 400, unknown → 404).
 * D-AI-02 takes no request body (API "요청: 없음"): any body byte is 400 rather than silently ignored.
 * Cancellation stops applying the result; it does not interrupt a provider call already in flight.
 */
@RestController
@RequestMapping(path = "/api/ai-jobs/{jobId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class AiJobController {
    private final AiJobService service;

    public AiJobController(AiJobService service) {
        this.service = service;
    }

    /** D-AI-01: 200 AiJob for every status (failures and cancellations included). */
    @GetMapping
    public ApiSuccess<AiJobResponse> get(Principal principal, @PathVariable("jobId") String jobId) {
        return ApiSuccess.of(service.get(AuthPrincipal.requireProfileId(principal), DecimalStrings.id(jobId)));
    }

    /** D-AI-02: 200 AiJob; an already finished job is returned unchanged. */
    @PostMapping("/cancellation")
    public ApiSuccess<AiJobResponse> cancel(Principal principal, @PathVariable("jobId") String jobId, HttpServletRequest request)
            throws IOException {
        long id = DecimalStrings.id(jobId);
        if (request.getInputStream().read() != -1) throw new ApiException(ErrorCode.INVALID_REQUEST);
        return ApiSuccess.of(service.cancel(AuthPrincipal.requireProfileId(principal), id));
    }
}
