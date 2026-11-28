package com.axcoaching.backend.work.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.global.web.IdempotencyKeys;
import com.axcoaching.backend.work.dto.WorkCreateRequest;
import com.axcoaching.backend.work.dto.WorkListQuery;
import com.axcoaching.backend.work.dto.WorkPatchRequest;
import com.axcoaching.backend.work.dto.WorkProjectResponse;
import com.axcoaching.backend.work.service.WorkProjectService;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D-WK-01~04 (API.md 6.8). Binding, stateless validation ({@code toCommand()}/{@code parse()}) and one
 * service call per request; every response is built after the service's transaction committed. Other
 * methods on these paths are not registered (404, API 1).
 */
@RestController
@RequestMapping(path = WorkProjectController.PATH, produces = MediaType.APPLICATION_JSON_VALUE)
public class WorkProjectController {
    static final String PATH = "/api/work-projects";
    private final WorkProjectService service;

    public WorkProjectController(WorkProjectService service) {
        this.service = service;
    }

    /** D-WK-01: 200 {@code Page<WorkProject>}; an empty list is {@code items: []}, never an error stand-in. */
    @GetMapping
    public ApiSuccess<PageResponse<WorkProjectResponse>> list(Principal principal, HttpServletRequest request) {
        return ApiSuccess.of(service.list(AuthPrincipal.requireProfileId(principal), WorkListQuery.parse(request.getParameterMap())));
    }

    /**
     * D-WK-02: 201 with {@code Location} for a new draft; 200 with {@code meta.replayed=true} and the current
     * state for a same-key, same-request resend. The key header is checked before the body.
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiSuccess<WorkProjectResponse>> create(
            Principal principal,
            @RequestHeader(name = IdempotencyKeys.HEADER, required = false) String idempotencyKey,
            @RequestBody WorkCreateRequest request) {
        String key = IdempotencyKeys.require(idempotencyKey);
        var result = service.create(AuthPrincipal.requireProfileId(principal), key, request.toCommand());
        if (result.replayed()) {
            return ResponseEntity.ok(ApiSuccess.of(result.workProject(), true));
        }
        return ResponseEntity.created(URI.create(PATH + "/" + result.workProject().workProjectId()))
                .body(ApiSuccess.of(result.workProject()));
    }

    /** D-WK-03: 200 WorkProject; malformed ID 400, unknown ID 404. */
    @GetMapping("/{workProjectId}")
    public ApiSuccess<WorkProjectResponse> get(Principal principal, @PathVariable("workProjectId") String workProjectId) {
        return ApiSuccess.of(service.get(AuthPrincipal.requireProfileId(principal), DecimalStrings.id(workProjectId)));
    }

    /** D-WK-04: 200 WorkProject (also for a no-op); 400/404/409/415/422 per API.md 3.4. */
    @PatchMapping(path = "/{workProjectId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<WorkProjectResponse> update(Principal principal, @PathVariable("workProjectId") String workProjectId,
            @RequestBody WorkPatchRequest request) {
        long id = DecimalStrings.id(workProjectId);
        return ApiSuccess.of(service.update(AuthPrincipal.requireProfileId(principal), id, request.toCommand()));
    }
}
