package com.axcoaching.backend.onboarding.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.global.web.IdempotencyKeys;
import com.axcoaching.backend.onboarding.dto.CandidateEditRequest;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationRequest;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResult;
import com.axcoaching.backend.onboarding.dto.SelectionRequest;
import com.axcoaching.backend.onboarding.dto.VersionRequest;
import com.axcoaching.backend.onboarding.service.ChoiceApprovalService;
import com.axcoaching.backend.onboarding.service.ChoiceGenerationService;
import com.axcoaching.backend.onboarding.service.ChoiceItemService;
import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D-CH-02~05 (API 6.4). Binding, stateless validation (request DTOs) and one service call per request;
 * each service call is one transaction, so a success status is written only after commit (a commit
 * failure surfaces as 500/503 through the global handler, never as success).
 *
 * <p>D-CH-02 answers <b>202</b> with {@code Location: /api/ai-jobs/{id}} both for a new acceptance and for
 * a same-key replay; only {@code data.replayed}/{@code meta.replayed} tell them apart. Request order:
 * JSON parsing 400 (converter) → item code 400 → {@code Idempotency-Key} 400 → body rules 400/422 →
 * service. D-CH-03~05 answer 200 {@code ChoiceItemResult}; only D-CH-05 can carry recorded result versions
 * ({@code results}, the versions this approval newly recorded; a repeat or an unchanged body answers []).
 */
@RestController
@RequestMapping(path = "/api/onboarding/choice-items/{itemKey}", produces = MediaType.APPLICATION_JSON_VALUE)
public class ChoiceItemController {
    private final ChoiceGenerationService generation;
    private final ChoiceItemService choices;
    private final ChoiceApprovalService approvals;

    public ChoiceItemController(ChoiceGenerationService generation, ChoiceItemService choices,
                                ChoiceApprovalService approvals) {
        this.generation = generation;
        this.choices = choices;
        this.approvals = approvals;
    }

    /** D-CH-02: 202 AiJobAccepted (new or replayed); the job runs after commit. */
    @PostMapping(path = "/generations", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiSuccess<AiJobAcceptedResponse>> generate(
            Principal principal,
            @PathVariable("itemKey") String itemKey,
            @RequestHeader(value = IdempotencyKeys.HEADER, required = false) String idempotencyKey,
            @RequestBody ChoiceGenerationRequest request) {
        AiJobAcceptedResponse accepted = generation.accept(AuthPrincipal.requireProfileId(principal), request.toCommand(itemKey, idempotencyKey));
        return ResponseEntity.accepted().location(URI.create(accepted.statusUrl()))
                .body(ApiSuccess.of(accepted, accepted.replayed()));
    }

    /** D-CH-03: 200 ChoiceItemResult {choiceItem, results: []}. */
    @PutMapping(path = "/selection", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<ChoiceItemResult> select(Principal principal, @PathVariable("itemKey") String itemKey,
                                               @RequestBody SelectionRequest request) {
        return ApiSuccess.of(choices.select(AuthPrincipal.requireProfileId(principal), request.toCommand(itemKey)));
    }

    /** D-CH-04: 200 ChoiceItemResult {choiceItem, results: []}. */
    @PutMapping(path = "/candidates/{candidateId}/edit", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<ChoiceItemResult> edit(Principal principal, @PathVariable("itemKey") String itemKey,
                                             @PathVariable("candidateId") String candidateId,
                                             @RequestBody CandidateEditRequest request) {
        return ApiSuccess.of(choices.edit(AuthPrincipal.requireProfileId(principal), request.toCommand(itemKey, candidateId)));
    }

    /**
     * D-CH-05: 200 ChoiceItemResult {choiceItem, results: versions newly recorded by this approval}. The item
     * approval and its result versions commit together (one service transaction); a resend after a lost
     * response carries the old version and gets 409, so it never records twice.
     */
    @PostMapping(path = "/approval", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<ChoiceItemResult> approve(Principal principal, @PathVariable("itemKey") String itemKey,
                                                @RequestBody VersionRequest request) {
        return ApiSuccess.of(approvals.approve(AuthPrincipal.requireProfileId(principal), request.toApprovalCommand(itemKey)));
    }
}
