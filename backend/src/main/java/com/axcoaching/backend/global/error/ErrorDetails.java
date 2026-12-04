package com.axcoaching.backend.global.error;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 공통 오류 응답 {@code error.details}의 값 검사와 방어적 복사를 맡는다({@link ApiException}과 {@link ApiError.Error}가
 * 같은 규칙을 쓴다).
 *
 * <p>허용하는 값은 계약이 정의한 것뿐이다.
 * <ul>
 *   <li>{@link String}: ID·version·금액 같은 10진 문자열과 {@code resourceType} 등. JSON 숫자로 바꾸지 않는다.</li>
 *   <li>{@code null}: 계약이 비어 있을 수 있다고 정한 값(예: {@code WORK_PRODUCT_CHANGED.details.workProductId}). JSON
 *       {@code null}로 직렬화한다.</li>
 *   <li>{@code List<String>}: 문자열 배열(예: {@code SUGGESTION_ALREADY_APPLIED.details.suggestionIds}). 원소는 null이
 *       아닌 문자열이며 JSON 배열로 직렬화한다. 쉼표로 이은 문자열이나 이중 직렬화를 쓰지 않는다.</li>
 * </ul>
 * 그 밖의 값(숫자·Entity·예외·중첩 Map·문자열이 아닌 원소가 든 목록)은 응답에 실리기 전에 {@link IllegalArgumentException}으로
 * 거절한다. 거절 문구에는 키 이름만 쓰고 값은 싣지 않는다(응답·로그로 새지 않게 함).
 *
 * <p>복사본은 항상 새 {@link LinkedHashMap}(키 삽입 순서 보존, null 값 허용 — {@code Map.copyOf}는 null을 거절하므로 쓰지
 * 않는다)을 변경 불가로 감싼 것이고, 목록 값도 변경 불가 복사본이다. 호출자가 나중에 원본 Map·List를 바꿔도 저장된 오류 응답은
 * 바뀌지 않는다.
 */
final class ErrorDetails {
    private ErrorDetails() {}

    /**
     * {@code source}를 검사해 변경 불가 복사본으로 만든다. 입력 타입이 {@code Map<String,?>}라 기존 {@code Map<String,String>}
     * 호출부를 그대로 받는다.
     *
     * @throws NullPointerException     {@code source} 또는 키가 null
     * @throws IllegalArgumentException 허용하지 않는 값 타입, 또는 null·문자열이 아닌 원소가 든 목록
     */
    static Map<String, Object> copyOf(Map<String, ?> source) {
        Objects.requireNonNull(source, "details");
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> copy.put(Objects.requireNonNull(key, "detail key"), safeValue(key, value)));
        return Collections.unmodifiableMap(copy);
    }

    /** 값 하나를 검사한다. 문자열·null은 그대로, 목록은 문자열 원소만 든 변경 불가 복사본으로 돌려준다. */
    private static Object safeValue(String key, Object value) {
        if (value == null || value instanceof String) {
            return value;
        }
        if (value instanceof List<?> list) {
            List<String> items = new ArrayList<>(list.size());
            for (Object item : list) {
                if (!(item instanceof String text)) {
                    throw new IllegalArgumentException("detail '" + key + "' must hold only non-null strings");
                }
                items.add(text);
            }
            return Collections.unmodifiableList(items);
        }
        throw new IllegalArgumentException("detail '" + key + "' must be a string, null or a list of strings");
    }
}
