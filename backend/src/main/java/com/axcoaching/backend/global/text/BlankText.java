package com.axcoaching.backend.global.text;

/**
 * API.md 3.7 "공백만 있는 nullable 텍스트는 null". "공백" is the set removed by ECMAScript
 * {@code String.prototype.trim} (the frontend's {@code trim()} used for readiness checks):
 * TAB, VT, FF, SPACE, NBSP, ZWNBSP (U+FEFF), every Unicode Zs character, LF, CR, U+2028, U+2029.
 * Java's {@code isBlank()} differs (it misses NBSP and U+FEFF), so it is not used.
 *
 * <p>Only blank-to-null is applied; non-blank values are returned unchanged, including leading or
 * trailing whitespace. Not for fields whose empty string has its own meaning (e.g. candidate
 * {@code editedText}, where {@code ""} is a deliberate empty edit).
 */
public final class BlankText {
    private BlankText() {}

    public static boolean isBlank(String value) {
        if (value == null) return true;
        for (int i = 0; i < value.length(); i++) {
            if (!isJsWhitespace(value.charAt(i))) return false;
        }
        return true;
    }

    public static String blankToNull(String value) {
        return isBlank(value) ? null : value;
    }

    /** ECMAScript WhiteSpace or LineTerminator (all are BMP code units). */
    static boolean isJsWhitespace(char c) {
        return switch (c) {
            case '\t', '\u000B', '\f', ' ', ' ', '﻿', '\n', '\r', ' ', ' ' -> true;
            default -> Character.getType(c) == Character.SPACE_SEPARATOR;
        };
    }
}
