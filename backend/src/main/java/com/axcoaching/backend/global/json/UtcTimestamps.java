package com.axcoaching.backend.global.json;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * API.md 3.1 wire format for server timestamps: UTC, always six fractional digits,
 * e.g. {@code 2026-11-22T05:10:00.000000Z} (DATETIME(6) precision). Like ID/version, response DTOs
 * hold the formatted String; no global Instant serializer is registered. Sub-microsecond digits
 * are truncated, never rounded (entities already store microsecond values).
 */
public final class UtcTimestamps {
    private static final DateTimeFormatter WIRE =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'").withZone(ZoneOffset.UTC);

    private UtcTimestamps() {}

    public static String format(Instant instant) {
        return WIRE.format(Objects.requireNonNull(instant, "instant"));
    }

    /** For nullable timestamps (e.g. approvedAt): null stays null. */
    public static String formatNullable(Instant instant) {
        return instant == null ? null : format(instant);
    }
}
