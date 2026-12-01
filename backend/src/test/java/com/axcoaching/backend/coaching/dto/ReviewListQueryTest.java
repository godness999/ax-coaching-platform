package com.axcoaching.backend.coaching.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.writing.dto.RevisionListQuery;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * W2-2-2(API B14.3 EP-RV-02, 3.3절 목록 query 공통 규칙): {@link ReviewListQuery}의 기본값·허용값과 400·422 판정 순서를
 * DB·Spring 문맥 없이 검증한다. page·size 판정은 W1 EP-WR-06({@link RevisionListQuery})과 같은 공통 파서의 결과와 대조한다.
 */
class ReviewListQueryTest {

    /** 파라미터가 없으면 page 0·size 20·필터 없음이고, 경계 안의 값은 그대로 받는다. 정렬은 저장소가 정한다. */
    @Test void defaultsAndAcceptedValues() {
        assertThat(query(Map.of())).isEqualTo(new ReviewListQuery(0, 20, null));
        for (int size : new int[] {1, 20, 100}) {
            assertThat(query(Map.of("page", "0", "size", String.valueOf(size)))).isEqualTo(new ReviewListQuery(0, size, null));
        }
        assertThat(query(Map.of("contentRevisionId", "11"))).isEqualTo(new ReviewListQuery(0, 20, 11L));
        assertThat(query(Map.of("contentRevisionId", "1", "page", "3", "size", "5"))).isEqualTo(new ReviewListQuery(3, 5, 1L));
        assertThat(query(Map.of("contentRevisionId", "9223372036854775807")).contentRevisionId())
                .as("Long 최댓값까지 정상 ID").isEqualTo(Long.MAX_VALUE);
        var pageable = query(Map.of("page", "2", "size", "5")).pageable();
        assertThat(pageable.getPageNumber()).isEqualTo(2);
        assertThat(pageable.getPageSize()).isEqualTo(5);
        assertThat(pageable.getSort().isUnsorted()).as("정렬은 저장소 쿼리가 고정한다").isTrue();
    }

    /** 시작 위치 page × size가 Integer.MAX_VALUE 이하면 200 범위, 넘으면 page 하나의 422(details 비어 있음)다. */
    @Test void startOffsetLimitAtIntegerMaxValue() {
        assertThat(query(Map.of("page", "2147483647", "size", "1")).page()).isEqualTo(Integer.MAX_VALUE);
        assertThat(query(Map.of("page", "21474836", "size", "100")).page()).as("시작 위치 2147483600").isEqualTo(21474836);
        assertThat(query(Map.of("page", "107374182")).page()).as("기본 size 20: 2147483640").isEqualTo(107374182);

        for (Map<String, String> over : List.of(Map.of("page", "21474837", "size", "100"), Map.of("page", "107374183"),
                Map.of("page", "2147483647", "size", "2"), Map.of("page", "2147483647", "size", "100"))) {
            ApiException error = failure(() -> query(over));
            assertThat(error.code()).as(over.toString()).isEqualTo(ErrorCode.VALIDATION_FAILED);
            assertThat(error.fieldErrors()).hasSize(1);
            assertThat(error.fieldErrors().get(0).field()).isEqualTo("page");
            assertThat(error.fieldErrors().get(0).code()).isEqualTo("VALIDATION_FAILED");
            assertThat(error.fieldErrors().get(0).message())
                    .isEqualTo("조회할 수 없는 페이지 번호예요. 더 작은 페이지 번호를 입력해 주세요.");
            assertThat(error.details()).isEmpty();
        }
    }

    /** 정수 형식이 아닌 page·size는 400이다(부호·선행 0·소수·지수·빈 값·앞뒤 공백·문자). */
    @Test void malformedPageOrSizeIs400() {
        for (String bad : new String[] {"", " 1", "1 ", "01", "+1", "-0", "1.0", "1e2", "abc", "0x1"}) {
            assertThat(code(() -> query(Map.of("page", bad)))).as("page '" + bad + "'").isEqualTo(ErrorCode.INVALID_REQUEST);
            assertThat(code(() -> query(Map.of("size", bad)))).as("size '" + bad + "'").isEqualTo(ErrorCode.INVALID_REQUEST);
        }
    }

    /** 범위를 벗어난 정수는 422이며 벗어난 필드를 모두 모은다. 메시지는 3.3절 문구다. */
    @Test void outOfRangePageOrSizeIs422WithEveryField() {
        assertFieldErrors(() -> query(Map.of("page", "-1")), "page");
        assertFieldErrors(() -> query(Map.of("page", "2147483648")), "page");
        assertFieldErrors(() -> query(Map.of("size", "0")), "size");
        assertFieldErrors(() -> query(Map.of("size", "101")), "size");
        assertFieldErrors(() -> query(Map.of("page", "-1", "size", "101")), "page", "size");
        assertFieldErrors(() -> query(Map.of("page", "99999999999999999999", "size", "-5")), "page", "size");
        ApiException error = failure(() -> query(Map.of("page", "-1", "size", "0")));
        assertThat(error.fieldErrors()).extracting(e -> e.message())
                .containsExactly("0 이상의 페이지 번호를 입력해 주세요.", "1~100 사이의 개수를 입력해 주세요.");
    }

    /** contentRevisionId는 경로 ID와 같은 규칙이다: 0·선행 0·부호·공백·빈 값·숫자 아님·Long 범위 초과는 400. */
    @Test void malformedContentRevisionIdIs400() {
        for (String bad : new String[] {"0", "00", "01", "+1", "-1", " 1", "1 ", "", "abc", "1.0", "1e2", "١",
                "9223372036854775808", "99999999999999999999"}) {
            assertThat(code(() -> query(Map.of("contentRevisionId", bad)))).as("contentRevisionId '" + bad + "'")
                    .isEqualTo(ErrorCode.INVALID_REQUEST);
        }
    }

    /** 계약에 없는 파라미터(정렬·W1 필터·문서 ID 등)와 같은 파라미터 반복은 400이다. */
    @Test void unknownOrRepeatedParametersAre400() {
        for (String unknown : new String[] {"sort", "confirmedOnly", "documentId", "decision", "Page", "contentrevisionid"}) {
            assertThat(code(() -> query(Map.of(unknown, "1")))).as(unknown).isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        for (String name : new String[] {"page", "size", "contentRevisionId"}) {
            Map<String, String[]> repeated = Map.of(name, new String[] {"1", "1"});
            assertThat(code(() -> ReviewListQuery.parse(repeated))).as(name + " 반복").isEqualTo(ErrorCode.INVALID_REQUEST);
        }
    }

    /**
     * 판정 순서(3.3절): 알 수 없는·반복 파라미터 400 → contentRevisionId 형식 400 → page·size 형식 400 → 범위 422 → 시작 위치
     * 422. 앞 단계가 실패하면 뒤 단계의 오류는 나오지 않는다.
     */
    @Test void decisionOrderIsKeptWhenFormatAndRangeErrorsAreMixed() {
        Map<String, String> unknownAndRange = new LinkedHashMap<>(Map.of("size", "101", "sort", "createdAt"));
        assertThat(code(() -> query(unknownAndRange))).as("알 수 없는 파라미터 400 > 범위 422").isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(code(() -> query(Map.of("contentRevisionId", "0", "size", "101")))).as("ID 형식 400 > 범위 422")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(code(() -> query(Map.of("contentRevisionId", "01", "page", "21474837", "size", "100"))))
                .as("ID 형식 400 > 시작 위치 422").isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(code(() -> query(Map.of("page", "abc", "size", "101")))).as("page 형식 400 > size 범위 422")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(code(() -> query(Map.of("page", "-1", "size", "1.0")))).as("size 형식 400 > page 범위 422")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
        assertFieldErrors(() -> query(Map.of("contentRevisionId", "11", "page", "-1", "size", "101")), "page", "size");
        ApiException rangeFirst = failure(() -> query(Map.of("page", "2147483647", "size", "101")));
        assertThat(rangeFirst.fieldErrors()).as("범위 422가 시작 위치 422보다 먼저").extracting(e -> e.field())
                .containsExactly("size");
        assertThat(rangeFirst.fieldErrors().get(0).message()).isEqualTo("1~100 사이의 개수를 입력해 주세요.");
    }

    /** page·size만 주면 W1 EP-WR-06과 같은 공통 파서이므로 모든 입력의 결과(값 또는 오류 코드·필드)가 같다. */
    @Test void pageRulesMatchTheW1RevisionList() {
        for (String value : new String[] {"0", "1", "20", "100", "101", "-1", "", "01", "1.0", " 1",
                "2147483647", "2147483648", "21474837", "99999999999999999999"}) {
            for (String name : new String[] {"page", "size"}) {
                Map<String, String> input = Map.of(name, value);
                Object reviews = outcome(() -> List.of(query(input).page(), query(input).size()));
                Object revisions = outcome(() -> List.of(RevisionListQuery.parse(params(input)).page(),
                        RevisionListQuery.parse(params(input)).size()));
                assertThat(reviews).as(name + "=" + value).isEqualTo(revisions);
            }
        }
    }

    // ---- helpers ---------------------------------------------------------------------------------------

    /** HttpServletRequest#getParameterMap()과 같은 형태(파라미터마다 값 배열 하나)로 바꿔 파싱한다. */
    private static ReviewListQuery query(Map<String, String> values) {
        return ReviewListQuery.parse(params(values));
    }

    private static Map<String, String[]> params(Map<String, String> values) {
        Map<String, String[]> parameters = new HashMap<>();
        values.forEach((k, v) -> parameters.put(k, new String[] {v}));
        return parameters;
    }

    /** 성공이면 값, 실패면 오류 코드와 필드 목록을 문자열로 돌려줘 두 파서의 결과를 비교한다. */
    private static Object outcome(Supplier<Object> call) {
        try {
            return call.get();
        } catch (ApiException e) {
            return e.code() + " " + e.fieldErrors().stream().map(f -> f.field()).toList();
        }
    }

    private static ApiException failure(Runnable call) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    private static ErrorCode code(Runnable call) {
        return failure(call).code();
    }

    /** 422 VALIDATION_FAILED이고 fieldErrors가 정확히 주어진 필드 순서이며 details가 비어 있는지 본다. */
    private static void assertFieldErrors(Runnable call, String... fields) {
        ApiException error = failure(call);
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).extracting(e -> e.field()).containsExactly(fields);
        assertThat(error.fieldErrors()).allSatisfy(e -> assertThat(e.code()).isEqualTo("VALIDATION_FAILED"));
        assertThat(error.details()).isEmpty();
    }
}
