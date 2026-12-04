package com.axcoaching.backend.global;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * W2-4-2A: {@link ApiException}·{@link ApiError.Error}의 {@code details} 값 범위(문자열·null·문자열 배열)와 방어적 복사,
 * 기존 {@code Map<String,String>} 호출부 호환을 Spring 문맥 없이 검증한다. 실제 JSON 타입은
 * {@code ApiErrorDetailsHttpTest}가 확인한다.
 */
class ApiExceptionDetailsTest {

    /** 기존 문자열 details는 값·키 순서가 그대로이고, 타입이 {@code Map<String,String>}인 변수도 그대로 받는다. */
    @Test void keepsExistingStringDetailsAndAcceptsTypedStringMaps() {
        Map<String, String> typed = new LinkedHashMap<>();
        typed.put("resourceType", "CONTENT_DOCUMENT");
        typed.put("resourceId", "9223372036854775807");
        typed.put("currentVersion", "0");

        ApiException fromTyped = new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), typed);
        ApiException fromLiteral = new ApiException(ErrorCode.VERSION_CONFLICT, List.of(),
                Map.of("currentVersion", "9223372036854775807"));

        assertThat(fromTyped.details()).containsExactly(Map.entry("resourceType", "CONTENT_DOCUMENT"),
                Map.entry("resourceId", "9223372036854775807"), Map.entry("currentVersion", "0"));
        assertThat(fromLiteral.details()).containsExactly(Map.entry("currentVersion", "9223372036854775807"));
        assertThat(fromTyped.details().get("currentVersion")).isInstanceOf(String.class);
    }

    /** null 값은 계약이 허용하므로 키와 함께 보존한다(Map.copyOf였다면 거절됐을 값). */
    @Test void keepsNullValuesAndTheirKeys() {
        Map<String, String> typed = new LinkedHashMap<>();
        typed.put("documentProductId", "12");
        typed.put("workProductId", null);

        ApiException error = new ApiException(ErrorCode.WORK_PRODUCT_CHANGED, List.of(), typed);

        assertThat(error.details()).containsOnlyKeys("documentProductId", "workProductId");
        assertThat(error.details()).containsEntry("documentProductId", "12").containsEntry("workProductId", null);
        assertThat(List.copyOf(error.details().keySet())).containsExactly("documentProductId", "workProductId");
    }

    /** details가 없거나 비어 있으면 비어 있는 변경 불가 Map이다. */
    @Test void emptyDetailsStayEmpty() {
        assertThat(new ApiException(ErrorCode.EMPTY_PATCH).details()).isEmpty();
        assertThat(new ApiException(ErrorCode.EMPTY_PATCH, List.of(), Map.of()).details()).isEmpty();
        assertThatThrownBy(() -> new ApiException(ErrorCode.EMPTY_PATCH).details().put("a", "b"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    /** 문자열 배열(단일·복수·빈 배열)과 문자열·null이 한 details에 섞여도 순서와 값이 보존된다. */
    @Test void acceptsStringListsAlongsideStringsAndNulls() {
        Map<String, Object> mixed = new LinkedHashMap<>();
        mixed.put("suggestionIds", List.of("12", "13"));
        mixed.put("note", "text");
        mixed.put("appliedRevisionIds", List.of("8"));
        mixed.put("missing", null);
        mixed.put("none", List.of());

        ApiException error = new ApiException(ErrorCode.SUGGESTION_ALREADY_APPLIED, List.of(), mixed);

        assertThat(List.copyOf(error.details().keySet()))
                .containsExactly("suggestionIds", "note", "appliedRevisionIds", "missing", "none");
        assertThat(error.details().get("suggestionIds")).isEqualTo(List.of("12", "13"));
        assertThat(error.details().get("appliedRevisionIds")).as("단일 원소도 목록").isEqualTo(List.of("8"));
        assertThat(error.details().get("none")).isEqualTo(List.of());
        assertThat(error.details()).containsEntry("note", "text").containsEntry("missing", null);
    }

    /** null 키는 거절한다(기존 규칙). 메시지에 값이 없다. */
    @Test void rejectsNullKeys() {
        Map<String, Object> withNullKey = new HashMap<>();
        withNullKey.put(null, "x");

        assertThatNullPointerException().isThrownBy(() -> new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), withNullKey))
                .withMessageContaining("detail key");
        assertThatNullPointerException().isThrownBy(() -> new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), null));
    }

    /** 계약 밖 값(숫자·불리언·객체·Entity성 객체·예외·중첩 Map·집합·배열)은 거절한다. 거절 메시지에 값을 싣지 않는다. */
    @Test void rejectsValuesOutsideTheContract() {
        Object secret = new Object() { @Override public String toString() { return "SECRET-VALUE"; } };
        for (Object bad : new Object[] {1, 1L, 1.5, true, secret, new IllegalStateException("SECRET-VALUE"),
                Map.of("a", "b"), Set.of("a"), new String[] {"a"}, 'c'}) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("key", bad);
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .as(bad.getClass().getName())
                    .isThrownBy(() -> new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), details))
                    .withMessageContaining("'key'")
                    .satisfies(e -> assertThat(e.getMessage()).doesNotContain("SECRET"));
        }
    }

    /** 목록의 null 원소와 문자열이 아닌 원소(숫자·객체·중첩 목록)는 거절한다. */
    @Test void rejectsListsWithNullOrNonStringElements() {
        List<Object> withNull = new ArrayList<>();
        withNull.add("12");
        withNull.add(null);
        for (List<?> bad : List.of(withNull, List.of(12), List.of("12", 13L), List.of(Map.of("a", "b")),
                List.of(List.of("12")), List.of(true))) {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .as(bad.toString())
                    .isThrownBy(() -> new ApiException(ErrorCode.SUGGESTION_ALREADY_APPLIED, List.of(),
                            Map.of("suggestionIds", bad)))
                    .withMessageContaining("'suggestionIds'")
                    .satisfies(e -> assertThat(e.getMessage()).doesNotContain("12"));
        }
    }

    /** 입력 Map·List를 나중에 바꿔도 이미 만든 예외의 details는 변하지 않는다(방어적 복사). */
    @Test void copiesInputMapsAndListsDefensively() {
        List<String> ids = new ArrayList<>(List.of("12", "13"));
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("suggestionIds", ids);
        input.put("resourceType", "CONTENT_REVIEW_SUGGESTION");

        ApiException error = new ApiException(ErrorCode.SUGGESTION_ALREADY_APPLIED, List.of(), input);
        ids.add("14");
        ids.set(0, "99");
        input.put("added", "later");
        input.remove("resourceType");

        assertThat(error.details()).containsOnlyKeys("suggestionIds", "resourceType");
        assertThat(error.details().get("suggestionIds")).isEqualTo(List.of("12", "13"));
        assertThat(error.details()).containsEntry("resourceType", "CONTENT_REVIEW_SUGGESTION");
    }

    /** 반환한 Map과 목록은 변경할 수 없고, 변경 시도는 저장된 값을 바꾸지 않는다. */
    @Test void returnedMapsAndListsAreUnmodifiable() {
        ApiException error = new ApiException(ErrorCode.SUGGESTION_ALREADY_APPLIED, List.of(),
                Map.of("suggestionIds", List.of("12", "13")));
        Map<String, Object> details = error.details();
        @SuppressWarnings("unchecked")
        List<Object> ids = (List<Object>) details.get("suggestionIds");

        assertThatThrownBy(() -> details.put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> details.remove("suggestionIds")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> details.clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ids.add("14")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ids.set(0, "99")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ids.remove(0)).isInstanceOf(UnsupportedOperationException.class);
        assertThat(error.details().get("suggestionIds")).isEqualTo(List.of("12", "13"));
    }

    /** fieldErrors의 방어적 복사와 변경 불가는 그대로다. */
    @Test void keepsDefensiveCopyOfFieldErrors() {
        List<ApiError.FieldError> fields = new ArrayList<>(
                List.of(new ApiError.FieldError("suggestions", "VALIDATION_FAILED", "메시지")));
        ApiException error = new ApiException(ErrorCode.VALIDATION_FAILED, fields, Map.of());
        fields.clear();

        assertThat(error.fieldErrors()).hasSize(1);
        assertThatThrownBy(() -> error.fieldErrors().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(error.getMessage()).isEqualTo(ErrorCode.VALIDATION_FAILED.message);
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    /** 응답 본문 레코드도 직접 만들어도 같은 검사와 방어적 복사를 거친다. */
    @Test void errorBodyRecordAppliesTheSameRules() {
        List<String> ids = new ArrayList<>(List.of("12"));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("suggestionIds", ids);
        details.put("workProductId", null);

        var body = new ApiError.Error("SUGGESTION_ALREADY_APPLIED", "메시지", List.of(), details);
        ids.add("13");
        details.put("later", "x");

        assertThat(body.details()).containsOnlyKeys("suggestionIds", "workProductId");
        assertThat(body.details().get("suggestionIds")).isEqualTo(List.of("12"));
        assertThatThrownBy(() -> body.details().put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
        assertThatExceptionOfType(IllegalArgumentException.class).isThrownBy(
                () -> new ApiError.Error("X", "m", List.of(), Map.of("n", 1)));
        assertThatNullPointerException().isThrownBy(() -> new ApiError.Error("X", "m", List.of(), null));
    }
}
