package com.axcoaching.backend.writing.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.writing.dto.ResultListQuery;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.writing.service.ResultQueryService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D-RS-01 (API 6.9): 200 {@code Page<ResultVersion>} of the confirmed onboarding result versions, every past
 * version included, {@code confirmedAt ASC, resultId ASC}. Query rules: {@link ResultListQuery} (unknown or
 * repeated parameters and invalid codes 400, page/size range 422). An empty result is 200 with
 * {@code items: []}; a database failure is 5xx, never an empty list. Exports stay in the browser (no file API).
 */
@RestController
@RequestMapping(path = "/api/results", produces = MediaType.APPLICATION_JSON_VALUE)
public class ResultController {
    private final ResultQueryService service;

    public ResultController(ResultQueryService service) {
        this.service = service;
    }

    @GetMapping
    public ApiSuccess<PageResponse<ResultVersionResponse>> list(Principal principal, HttpServletRequest request) {
        return ApiSuccess.of(service.list(AuthPrincipal.requireProfileId(principal), ResultListQuery.parse(request.getParameterMap())));
    }
}
