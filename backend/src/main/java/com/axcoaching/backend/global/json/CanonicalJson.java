package com.axcoaching.backend.global.json;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * API 3.6 / 8.3 canonical JSON: object keys in ascending order (UTF-16 code units, as JavaScript sorts),
 * no whitespace, UTF-8, and its SHA-256 as 64 lowercase hex characters. Used for request hashes
 * ({@code requestHash}) and server-side input hashes (basis/input hash, checkpoint signatures).
 *
 * <p>Deliberately small and deterministic: only null, String, Boolean, integral numbers
 * (Byte/Short/Integer/Long), {@code Map<String, ?>} and collections are accepted. Fractional numbers
 * are rejected (no float formatting ambiguity); ID/version/money values are passed as their decimal
 * strings, exactly as on the wire. Strings escape {@code "}, {@code \} and control characters
 * (U+0000~U+001F, short forms where JSON has them, otherwise a lowercase four-hex-digit "backslash u"
 * escape); all other characters are
 * written as-is. A string with an unpaired surrogate is rejected because it has no UTF-8 encoding.
 */
public final class CanonicalJson {
    private CanonicalJson() {}

    public static String write(Object value) {
        StringBuilder out = new StringBuilder();
        append(out, value);
        return out.toString();
    }

    public static String sha256Hex(Object value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(write(value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", e);
        }
    }

    private static void append(StringBuilder out, Object value) {
        switch (value) {
            case null -> out.append("null");
            case String text -> appendString(out, text);
            case Boolean bool -> out.append(bool);
            case Byte n -> out.append(n);
            case Short n -> out.append(n);
            case Integer n -> out.append(n);
            case Long n -> out.append(n);
            case Map<?, ?> map -> appendObject(out, map);
            case Collection<?> list -> {
                out.append('[');
                boolean first = true;
                for (Object element : list) {
                    if (!first) out.append(',');
                    append(out, element);
                    first = false;
                }
                out.append(']');
            }
            default -> throw new IllegalArgumentException("Unsupported canonical JSON value: " + value.getClass());
        }
    }

    private static void appendObject(StringBuilder out, Map<?, ?> map) {
        TreeMap<String, Object> sorted = new TreeMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException("Canonical JSON object keys must be strings");
            }
            sorted.put(key, entry.getValue());
        }
        out.append('{');
        boolean first = true;
        for (Map.Entry<String, Object> entry : sorted.entrySet()) {
            if (!first) out.append(',');
            appendString(out, entry.getKey());
            out.append(':');
            append(out, entry.getValue());
            first = false;
        }
        out.append('}');
    }

    private static void appendString(StringBuilder out, String text) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(i + 1))) throw unpaired();
                out.append(c).append(text.charAt(++i));
                continue;
            }
            if (Character.isLowSurrogate(c)) throw unpaired();
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        out.append('"');
    }

    private static IllegalArgumentException unpaired() {
        return new IllegalArgumentException("Canonical JSON strings must not contain unpaired surrogates");
    }
}
