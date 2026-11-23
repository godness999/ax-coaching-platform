package com.axcoaching.backend.onboarding.controller;

import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.onboarding.dto.StoryAnswerResponse;
import com.axcoaching.backend.onboarding.dto.StoryQuestionCode;
import com.axcoaching.backend.onboarding.dto.VersionRequest;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.onboarding.service.StoryAnswerService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D-ST-02 / D-ST-03 (API.md 6.3). Binding, stateless validation and the service call only; each call is
 * one transaction, so 200 is written only after commit. Request order: body parsing 400 (by the
 * converter) → path code 400 → expectedVersion 400/422 → unsupported followup question 422 →
 * service (503 → 409 → 422 → no-op). Deterministic, no ai_job, no idempotency header.
 *
 * <p><b>D-ST-01 ({@code PATCH /{questionKey}}) is deliberately not registered (404).</b> Its contract
 * response {@code StoryAnswerResult {storyAnswer, directionItem}} needs the DIRECTION choice_item and its
 * ChoiceItem DTO (unit 4 candidate structure), and the service refuses to save without the DIRECTION
 * release. Register it together with that integration (API.md 1: unimplemented routes are 404, no
 * dummy responses).
 */
@RestController
@RequestMapping(path = "/api/onboarding/story-answers/{questionKey}", produces = MediaType.APPLICATION_JSON_VALUE)
public class StoryAnswerController {
    private final StoryAnswerService service;

    public StoryAnswerController(StoryAnswerService service) {
        this.service = service;
    }

    /** D-ST-02: 200 StoryAnswer (also for the same summary); 422 when the answer is not valid. */
    @PostMapping(path = "/summary", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<StoryAnswerResponse> summarize(@PathVariable("questionKey") String questionKey,
                                                     @RequestBody VersionRequest request) {
        StoryQuestionKey key = StoryQuestionCode.parse(questionKey);
        return ApiSuccess.of(service.summarize(key, request.toVersion()));
    }

    /** D-ST-03: 200 StoryAnswer; ORIGIN/PRINCIPLE/CUSTOMER only (others 422). */
    @PostMapping(path = "/followup", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<StoryAnswerResponse> recordFollowup(@PathVariable("questionKey") String questionKey,
                                                          @RequestBody VersionRequest request) {
        StoryQuestionCode.parse(questionKey);
        long expectedVersion = request.toVersion();
        return ApiSuccess.of(service.recordFollowup(StoryQuestionCode.parseFollowup(questionKey), expectedVersion));
    }
}
