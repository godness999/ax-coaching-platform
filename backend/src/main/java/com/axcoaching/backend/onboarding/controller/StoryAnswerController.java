package com.axcoaching.backend.onboarding.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.onboarding.dto.StoryAnswerPatchRequest;
import com.axcoaching.backend.onboarding.dto.StoryAnswerResponse;
import com.axcoaching.backend.onboarding.dto.StoryAnswerResult;
import com.axcoaching.backend.onboarding.dto.StoryQuestionCode;
import com.axcoaching.backend.onboarding.dto.VersionRequest;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.onboarding.service.StoryAnswerService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D-ST-01 / D-ST-02 / D-ST-03 (API.md 6.3). Binding, stateless validation and the service call only; each
 * call is one transaction, so 200 is written only after commit. Request order: body parsing 400 (by the
 * converter) → path code 400 → expectedVersion 400/422 → field rules 422 → [D-ST-01: no field 422
 * EMPTY_PATCH] → [D-ST-03: unsupported followup question 422] → service (503 → 409 → 422 → no-op).
 * Deterministic, no ai_job, no idempotency header.
 */
@RestController
@RequestMapping(path = "/api/onboarding/story-answers/{questionKey}", produces = MediaType.APPLICATION_JSON_VALUE)
public class StoryAnswerController {
    private final StoryAnswerService service;

    public StoryAnswerController(StoryAnswerService service) {
        this.service = service;
    }

    /**
     * D-ST-01: 200 StoryAnswerResult {storyAnswer, directionItem}. {@code directionItem} is the DIRECTION
     * item when this save released its approval (same transaction), otherwise null; a no-op is 200 too.
     */
    @PatchMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<StoryAnswerResult> patch(Principal principal, @PathVariable("questionKey") String questionKey,
                                               @RequestBody StoryAnswerPatchRequest request) {
        return ApiSuccess.of(service.patch(AuthPrincipal.requireProfileId(principal), request.toCommand(questionKey)).toResult());
    }

    /** D-ST-02: 200 StoryAnswer (also for the same summary); 422 when the answer is not valid. */
    @PostMapping(path = "/summary", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<StoryAnswerResponse> summarize(Principal principal, @PathVariable("questionKey") String questionKey,
                                                     @RequestBody VersionRequest request) {
        StoryQuestionKey key = StoryQuestionCode.parse(questionKey);
        return ApiSuccess.of(service.summarize(AuthPrincipal.requireProfileId(principal), key, request.toVersion()));
    }

    /** D-ST-03: 200 StoryAnswer; ORIGIN/PRINCIPLE/CUSTOMER only (others 422). */
    @PostMapping(path = "/followup", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<StoryAnswerResponse> recordFollowup(Principal principal, @PathVariable("questionKey") String questionKey,
                                                          @RequestBody VersionRequest request) {
        StoryQuestionCode.parse(questionKey);
        long expectedVersion = request.toVersion();
        return ApiSuccess.of(service.recordFollowup(AuthPrincipal.requireProfileId(principal), StoryQuestionCode.parseFollowup(questionKey), expectedVersion));
    }
}
