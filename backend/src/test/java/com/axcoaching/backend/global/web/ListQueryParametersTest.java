package com.axcoaching.backend.global.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * DB-free boundaries of the shared list query (API 3.3): page/size syntax 400 → page/size range 422 → start
 * offset {@code page × size ≤ Integer.MAX_VALUE} 422 (only when both values are valid), shared by D-WK-01,
 * D-RS-01 and EP-WR-06. Uses the size limits of those endpoints (default 20 or 100, max 100).
 */
class ListQueryParametersTest {
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;
    private static final String OFFSET_MESSAGE = "조회할 수 없는 페이지 번호예요. 더 작은 페이지 번호를 입력해 주세요.";
    private static final String PAGE_RANGE_MESSAGE = "0 이상의 페이지 번호를 입력해 주세요.";

    @Test void defaultsAndOrdinaryValues() {
        assertThat(page()).isEqualTo(new ListQueryParameters.PageSlice(0, DEFAULT_SIZE));
        assertThat(page("page", "0", "size", "20")).isEqualTo(new ListQueryParameters.PageSlice(0, 20));
        assertThat(page("page", "3", "size", "100")).isEqualTo(new ListQueryParameters.PageSlice(3, 100));
    }

    @Test void offsetUpToIntegerMaxValueIsAccepted() {
        assertThat(page("page", "21474836", "size", "100")).as("offset 2147483600")
                .isEqualTo(new ListQueryParameters.PageSlice(21474836, 100));
        assertThat(page("page", "1073741823", "size", "2")).as("offset 2147483646")
                .isEqualTo(new ListQueryParameters.PageSlice(1073741823, 2));
        assertThat(page("page", "2147483647", "size", "1")).as("offset exactly Integer.MAX_VALUE")
                .isEqualTo(new ListQueryParameters.PageSlice(Integer.MAX_VALUE, 1));
        assertThat(page("page", "107374182")).as("default size 20: offset 2147483640")
                .isEqualTo(new ListQueryParameters.PageSlice(107374182, DEFAULT_SIZE));
    }

    @Test void offsetAboveIntegerMaxValueIs422OnPage() {
        assertOffsetRejected("page", "21474837", "size", "100");   // 2147483700
        assertOffsetRejected("page", "1073741824", "size", "2");   // 2147483648
        assertOffsetRejected("page", "2147483647", "size", "100"); // 214748364700
        assertOffsetRejected("page", "107374183");                 // default size 20: 2147483660
        assertOffsetRejected("page", "2147483647", "size", "2");
    }

    /** Values whose int product wraps to a small or negative number must still be rejected. */
    @Test void productIsComputedWithoutIntOverflow() {
        assertThat(1073741824 * 4).as("int arithmetic would wrap to 0").isZero();
        assertOffsetRejected("page", "1073741824", "size", "4");
        assertThat(Integer.MAX_VALUE * 2).as("int arithmetic would wrap to a negative number").isNegative();
        assertOffsetRejected("page", "2147483647", "size", "2");
        assertThat(858993460 * 5).as("int arithmetic would wrap to 4").isEqualTo(4);
        assertOffsetRejected("page", "858993460", "size", "5");
    }

    @Test void pageAndSizeRangeErrorsKeepTheirOwnMessagesAndSkipTheOffsetCheck() {
        var page = rejected422("page", "2147483648");
        assertThat(page).extracting(ApiError.FieldError::field).containsExactly("page");
        assertThat(page.getFirst().message()).isEqualTo(PAGE_RANGE_MESSAGE);
        assertThat(rejected422("page", "2147483648", "size", "100").getFirst().message()).isEqualTo(PAGE_RANGE_MESSAGE);

        assertThat(rejected422("size", "0")).extracting(ApiError.FieldError::field).containsExactly("size");
        assertThat(rejected422("size", "101")).extracting(ApiError.FieldError::field).containsExactly("size");
        assertThat(rejected422("page", "21474837", "size", "101")).as("offset is checked only when size is valid")
                .extracting(ApiError.FieldError::field).containsExactly("size");
        assertThat(rejected422("page", "-1", "size", "0")).extracting(ApiError.FieldError::field)
                .containsExactly("page", "size");
    }

    @Test void syntaxDuplicateAndUnknownParametersStay400BeforeAnyRangeOrOffsetCheck() {
        for (String bad : new String[] {"", "abc", "01", "+1", "1.0", "-0", " 1"}) {
            assertThat(code(() -> page("page", bad))).as("page '" + bad + "'").isEqualTo(ErrorCode.INVALID_REQUEST);
            assertThat(code(() -> page("size", bad))).as("size '" + bad + "'").isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        assertThat(code(() -> page("page", "21474837", "size", "1.0"))).as("size syntax before offset")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(code(() -> page("page", "021474837", "size", "100"))).as("page syntax before offset")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
        Map<String, String[]> repeated = Map.of("page", new String[] {"21474837", "21474837"}, "size", new String[] {"100"});
        assertThat(code(() -> parse(repeated))).as("repeated before offset").isEqualTo(ErrorCode.INVALID_REQUEST);
        Map<String, String[]> unknown = Map.of("page", new String[] {"21474837"}, "size", new String[] {"100"},
                "sort", new String[] {"createdAt"});
        assertThat(code(() -> parse(unknown))).as("unknown before offset").isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(parse(Map.of("page", new String[] {"21474836"}, "size", new String[] {"100"})))
                .isEqualTo(new ListQueryParameters.PageSlice(21474836, 100));
    }

    // ---- helpers ------------------------------------------------------------------------------------

    /** The endpoint parse order: {@code requireOnly} then {@code page}. */
    private static ListQueryParameters.PageSlice parse(Map<String, String[]> parameters) {
        ListQueryParameters.requireOnly(parameters, Set.of("page", "size"));
        return ListQueryParameters.page(parameters, DEFAULT_SIZE, MAX_SIZE);
    }

    private static ListQueryParameters.PageSlice page(String... pairs) {
        Map<String, String[]> parameters = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) parameters.put(pairs[i], new String[] {pairs[i + 1]});
        return parse(parameters);
    }

    private static void assertOffsetRejected(String... pairs) {
        var errors = rejected422(pairs);
        assertThat(errors).as(String.join("=", pairs)).hasSize(1);
        assertThat(errors.getFirst())
                .isEqualTo(new ApiError.FieldError("page", ErrorCode.VALIDATION_FAILED.name(), OFFSET_MESSAGE));
    }

    private static List<ApiError.FieldError> rejected422(String... pairs) {
        var thrown = catchThrowable(() -> page(pairs));
        assertThat(thrown).isInstanceOf(ApiException.class);
        var error = (ApiException) thrown;
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.details()).isEmpty();
        return error.fieldErrors();
    }

    private static ErrorCode code(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return ((ApiException) thrown).code();
    }
}
