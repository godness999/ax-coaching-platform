package com.axcoaching.backend.global.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/**
 * API.md 3.3 {@code Page<T>}: {@code {items, page, size, totalElements, totalPages, hasNext}}, used as the
 * {@code data} of {@link ApiSuccess}. {@code totalElements} is a decimal string like other 64-bit counts;
 * page, size and totalPages are JSON integers. An empty list is a normal 200 with {@code items: []}.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record PageResponse<T>(List<T> items, int page, int size, String totalElements, int totalPages,
        boolean hasNext) {

    public PageResponse {
        items = List.copyOf(Objects.requireNonNull(items, "items"));
    }

    /** Maps the repository page; {@code page}/{@code size} echo the request even past the last page. */
    public static <E, T> PageResponse<T> from(Page<E> source, Function<? super E, ? extends T> mapper) {
        List<T> items = source.getContent().stream().<T>map(mapper).toList();
        return new PageResponse<>(items, source.getNumber(), source.getSize(),
                Long.toString(source.getTotalElements()), source.getTotalPages(), source.hasNext());
    }
}
