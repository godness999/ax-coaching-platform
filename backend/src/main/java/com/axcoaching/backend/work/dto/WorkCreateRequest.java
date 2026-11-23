package com.axcoaching.backend.work.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.work.entity.WorkProject;
import java.util.ArrayList;
import java.util.List;

/**
 * API.md 7.2 WorkCreate {@code {workType!, productId?, title?(≤200, nullable)}}. Unknown fields (status,
 * step, context, version, ...) and duplicate keys are rejected by the shared strict JSON configuration (400).
 * Product existence/archive is a service check (422).
 */
public record WorkCreateRequest(String workType, String productId, String title) {

    /** 400 for a malformed product ID; 422 (all field errors together) for a missing/unknown type or a bad title. */
    public WorkCreateCommand toCommand() {
        Long product = productId == null ? null : DecimalStrings.id(productId);
        List<ApiError.FieldError> errors = new ArrayList<>();
        WorkProject.WorkType type = null;
        if (workType == null) {
            WorkDtoValidation.error(errors, "workType", "필수 항목이에요.");
        } else {
            type = parseType(workType);
            if (type == null) {
                WorkDtoValidation.error(errors, "workType", "허용된 작업 유형을 입력해 주세요.");
            }
        }
        String normalizedTitle = WorkDtoValidation.text(errors, "title", title, WorkDtoValidation.TITLE_LIMIT);
        WorkDtoValidation.rejectErrors(errors);
        return new WorkCreateCommand(type, product, normalizedTitle);
    }

    /** Exact upper-case codes only (API 7.3); {@code valueOf} is case-sensitive. */
    static WorkProject.WorkType parseType(String code) {
        try {
            return WorkProject.WorkType.valueOf(code);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
