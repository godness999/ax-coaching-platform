package com.axcoaching.backend.writing.controller;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.auth.security.AuthPrincipal;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.global.web.IdempotencyKeys;
import com.axcoaching.backend.work.dto.WorkProjectResponse;
import com.axcoaching.backend.writing.dto.WorkCompositionGenerationRequest;
import com.axcoaching.backend.writing.dto.WorkCompositionSelectionRequest;
import com.axcoaching.backend.writing.dto.WorkCompositionSuggestionsResponse;
import com.axcoaching.backend.writing.service.WorkCompositionService;
import java.net.URI;
import java.security.Principal;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * W3-1 제작 3단계 AI 구성 제안(API B15): EP-WC-01 접수(202), EP-WC-02 최근 후보(200), EP-WC-03 후보 선택(200). 작업 상태·
 * 취소는 공통 D-AI-01·02({@code /api/ai-jobs/{id}})를 쓴다. 각 경로·메서드는 {@code OwnedApiRoutes}에 개별 등록한다.
 */
@RestController
public class WorkCompositionController {
    static final String WORK_PATH = "/api/work-projects/{workProjectId}";
    static final String GENERATIONS_PATH = WORK_PATH + "/composition-generations";
    static final String SUGGESTIONS_PATH = WORK_PATH + "/composition-suggestions";
    static final String SELECTION_PATH = WORK_PATH + "/composition-selection";

    private final WorkCompositionService service;

    public WorkCompositionController(WorkCompositionService service) {
        this.service = service;
    }

    /**
     * EP-WC-01: 202 {@code AiJobAccepted} + {@code Location: statusUrl}. 같은 키·같은 요청의 재전송은 같은 작업의 현재 상태
     * ({@code replayed=true}). 순서: JSON 400 → 경로 ID 400 → {@code Idempotency-Key} 400 → {@code expectedVersion} 400/422 →
     * 서비스(404, 409, 422, 429, 503).
     */
    @PostMapping(path = GENERATIONS_PATH, consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiSuccess<AiJobAcceptedResponse>> generate(
            Principal principal,
            @PathVariable("workProjectId") String workProjectId,
            @RequestHeader(value = IdempotencyKeys.HEADER, required = false) String idempotencyKey,
            @RequestBody WorkCompositionGenerationRequest request) {
        long id = DecimalStrings.id(workProjectId);
        AiJobAcceptedResponse accepted = service.accept(AuthPrincipal.requireProfileId(principal),
                request.toCommand(id, idempotencyKey));
        return ResponseEntity.accepted().location(URI.create(accepted.statusUrl()))
                .body(ApiSuccess.of(accepted, accepted.replayed()));
    }

    /** EP-WC-02: 200 {@code CompositionSuggestions}; 형식 오류 ID 400, 없는(남의) 작업 404. */
    @GetMapping(path = SUGGESTIONS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<WorkCompositionSuggestionsResponse> suggestions(Principal principal,
                                                                     @PathVariable("workProjectId") String workProjectId) {
        long id = DecimalStrings.id(workProjectId);
        return ApiSuccess.of(service.suggestions(AuthPrincipal.requireProfileId(principal), id));
    }

    /** EP-WC-03: 200 {@code WorkProject}(무변경 포함); 경로 ID 400 → 본문 400/422 → 404, 409. */
    @PutMapping(path = SELECTION_PATH, consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<WorkProjectResponse> select(Principal principal, @PathVariable("workProjectId") String workProjectId,
                                                  @RequestBody WorkCompositionSelectionRequest request) {
        long id = DecimalStrings.id(workProjectId);
        return ApiSuccess.of(service.select(AuthPrincipal.requireProfileId(principal), id, request.toCommand()));
    }
}
