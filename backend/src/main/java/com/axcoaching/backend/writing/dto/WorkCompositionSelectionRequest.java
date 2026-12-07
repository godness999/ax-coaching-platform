package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.error.ApiError;
import java.util.ArrayList;
import java.util.List;

/**
 * W3-1 EP-WC-03 본문 {@code {expectedVersion!, candidateId!}}(API B15.3): 작가가 본 제작 작업 version과 고른 후보.
 * 둘 다 10진 문자열(형식 오류 400, 누락·null 422, 누락 필드를 함께 보고). 모르는 필드·중복 키는 400.
 */
public record WorkCompositionSelectionRequest(String expectedVersion, String candidateId) {

    public Command toCommand() {
        List<ApiError.FieldError> errors = new ArrayList<>();
        long version = WritingDtoValidation.version(expectedVersion, errors);
        long id = WritingDtoValidation.id("candidateId", candidateId, errors);
        WritingDtoValidation.rejectErrors(errors);
        return new Command(version, id);
    }

    /** 검증을 마친 EP-WC-03 입력. */
    public record Command(long expectedVersion, long candidateId) {}
}
