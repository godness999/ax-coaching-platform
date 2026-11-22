package com.axcoaching.backend.global.json;

/** Initialize DTO fields with absent(); an explicit @JsonSetter assigns supplied(value), even null.
 * Keep this holder internal to request DTOs (no getter exposed to Jackson).
 * Validate nullable/required rules and the merged state in the domain service.
 */
public record PatchValue<T>(boolean present, T value) {
    public PatchValue {
        if (!present && value != null) throw new IllegalArgumentException("Absent patch has no value");
    }
    public static <T> PatchValue<T> absent() { return new PatchValue<>(false, null); }
    public static <T> PatchValue<T> supplied(T value) { return new PatchValue<>(true, value); }
    public T orExisting(T existing) { return present ? value : existing; }
}
