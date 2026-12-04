package com.axcoaching.backend.global;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** W2-4-1(API B14.4): EP-RV-04·05 오류 코드 3개의 상태·문구와 공통 오류 envelope 변환을 라우트 없이 확인한다. */
class ReviewApplicationErrorCodeTest {

    /** 코드·HTTP 상태·문구(API.md 예시)가 계약과 같다. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "REVIEW_SOURCE_CHANGED|409|검토한 뒤 상품·공방 정보가 바뀌었어요. 다시 검토를 받아 주세요.",
            "SUGGESTION_ALREADY_APPLIED|409|이미 반영한 제안이 있어요. 검토 내용을 다시 확인해 주세요.",
            "SUGGESTION_RANGE_INVALID|422|제안이 원문과 맞지 않아 반영하지 못했어요."})
    void definesStatusAndMessage(String name, int status, String message) {
        ErrorCode code = ErrorCode.valueOf(name);

        assertThat(code.status).isEqualTo(status);
        assertThat(code.message).isEqualTo(message);
    }

    /** 전역 처리기는 새 코드를 같은 envelope(코드명·문구·상태·JSON)로 바꾼다. */
    @ParameterizedTest
    @CsvSource({"REVIEW_SOURCE_CHANGED,409", "SUGGESTION_ALREADY_APPLIED,409", "SUGGESTION_RANGE_INVALID,422"})
    void handlerMapsToCommonEnvelope(String name, int status) {
        ErrorCode code = ErrorCode.valueOf(name);

        ResponseEntity<ApiError> response = new ApiExceptionHandler().business(new ApiException(code));

        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        ApiError.Error error = response.getBody().error();
        assertThat(error.code()).isEqualTo(name);
        assertThat(error.message()).isEqualTo(code.message);
        assertThat(error.fieldErrors()).isEmpty();
        assertThat(error.details()).isEmpty();
        assertThat(response.getBody().meta().replayed()).isFalse();
    }

    /** 기존 코드의 상태·문구는 바뀌지 않았고, 이름은 겹치지 않는다. */
    @Test void keepsExistingCodesUntouched() {
        assertThat(ErrorCode.CURRENT_REVISION_CHANGED.status).isEqualTo(409);
        assertThat(ErrorCode.VERSION_CONFLICT.message).isEqualTo("다른 곳에서 먼저 저장했어요. 최신 내용을 확인해 주세요.");
        assertThat(ErrorCode.EMPTY_PATCH.status).isEqualTo(422);
        assertThat(ErrorCode.REVISION_NOT_AI_GENERATED.status).isEqualTo(422);
        assertThat(ErrorCode.AI_RATE_LIMITED.status).isEqualTo(429);
        assertThat(ErrorCode.values()).extracting(ErrorCode::name).doesNotHaveDuplicates()
                .contains("REVIEW_SOURCE_CHANGED", "SUGGESTION_ALREADY_APPLIED", "SUGGESTION_RANGE_INVALID");
    }
}
