package com.axcoaching.backend.onboarding.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.onboarding.dto.CheckpointAcceptRequest;
import com.axcoaching.backend.onboarding.dto.CheckpointResult;
import com.axcoaching.backend.onboarding.dto.CheckpointStageCode;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.service.CheckpointService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D-CP-01 / D-CP-02 (API 6.5). Binding, stateless validation and one service call per request; each service
 * call is one transaction, so 200 is written only after commit (a commit failure surfaces as 500/503 through
 * the global handler, never as success). Neither response carries the completion status; the client re-reads
 * D-ON-01.
 *
 * <p>D-CP-01 takes no request body (API "요청: 없음"): any body byte is 400 rather than silently ignored, like
 * D-AI-02. Order: stage path code 400 → body 400 → service. D-CP-02: JSON parsing 400 (converter) → stage code
 * 400 → body rules 400/422 → service.
 */
@RestController
@RequestMapping(path = "/api/onboarding/checkpoints/{stageKey}", produces = MediaType.APPLICATION_JSON_VALUE)
public class CheckpointController {
    private final CheckpointService service;

    public CheckpointController(CheckpointService service) {
        this.service = service;
    }

    /** D-CP-01: 200 CheckpointResult {checkpoint, result: null}; unchanged inputs are a no-op. */
    @PostMapping("/build")
    public ApiSuccess<CheckpointResult> build(Principal principal, @PathVariable("stageKey") String stageKey, HttpServletRequest request)
            throws IOException {
        CheckpointStage stage = CheckpointStageCode.parse(stageKey);
        if (request.getInputStream().read() != -1) throw new ApiException(ErrorCode.INVALID_REQUEST);
        return ApiSuccess.of(service.build(AuthPrincipal.requireProfileId(principal), stage));
    }

    /**
     * D-CP-02: 200 CheckpointResult {checkpoint, result: the linked ResultVersion}. A repeated acceptance of the
     * same summary is also 200 with the same version (before the version check, decision 2026-11-24).
     */
    @PostMapping(path = "/acceptance", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<CheckpointResult> accept(Principal principal, @PathVariable("stageKey") String stageKey,
                                               @RequestBody CheckpointAcceptRequest request) {
        return ApiSuccess.of(service.accept(AuthPrincipal.requireProfileId(principal), request.toCommand(stageKey)));
    }
}
