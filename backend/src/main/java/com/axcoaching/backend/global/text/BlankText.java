package com.axcoaching.backend.global.text;

/**
 * API.md 3.7 "공백만 있는 nullable 텍스트는 null". "공백" is the set removed by ECMAScript
 * {@code String.prototype.trim} (the frontend's {@code trim()} used for
 * readiness checks):
 * TAB, VT, FF, SPACE, NBSP, ZWNBSP (U+FEFF), every Unicode Zs character, LF,
 * CR, U+2028, U+2029.
 * Java's {@code isBlank()} differs (it misses NBSP and U+FEFF), so it is not
 * used.
 *
 * <p>
 * Only blank-to-null is applied; non-blank values are returned unchanged,
 * including leading or
 * trailing whitespace. Not for fields whose empty string has its own meaning
 * (e.g. candidate
 * {@code editedText}, where {@code ""} is a deliberate empty edit).
 */
public final class BlankText {
    private BlankText() {
    }

    public static boolean isBlank(String value) {
        if (value == null)
            return true;
        for (int i = 0; i < value.length(); i++) {
            if (!isJsWhitespace(value.charAt(i)))
                return false;
        }
        return true;
    }

    public static String blankToNull(String value) {
        return isBlank(value) ? null : value;
    }

    /**
     * ECMAScript {@code String.prototype.trim}: removes the same whitespace set
     * from both ends.
     * For server rules that mirror frontend {@code trim()} (e.g. API 8.3 answer
     * validity, summaries);
     * never applied to stored input. {@code null} stays {@code null}.
     */
    public static String trim(String value) {
        if (value == null)
            return null;
        int start = 0;
        int end = value.length();
        while (start < end && isJsWhitespace(value.charAt(start)))
            start++;
        while (end > start && isJsWhitespace(value.charAt(end - 1)))
            end--;
        return value.substring(start, end);
    }

    /** ECMAScript WhiteSpace or LineTerminator (all are BMP code units). */
    static boolean isJsWhitespace(char c) {
        return switch (c) {
            case '\t', '\f', ' ', '\n', '\r',
                    0x000B, // Vertical Tab
                    0x00A0, // No-Break Space
                    0xFEFF, // Zero Width No-Break Space
                    0x2028, // Line Separator
                    0x2029 // Paragraph Separator
                -> true;
            default -> Character.getType(c) == Character.SPACE_SEPARATOR;
        };
    }
}
