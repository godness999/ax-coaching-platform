package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.text.BlankText;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * W1 EP-WR-08 body {@code RevisionCreate {expectedVersion!, title!, body!}} (API B13.4, B13.7, B2.1, 3.7).
 * Unknown fields ({@code expectedCurrentRevisionId}, {@code sourceType}, ...), duplicate keys and non-string
 * values are rejected by the shared strict JSON configuration (400).
 *
 * <p>Title and body are required texts, not nullable ones: they are never blank-normalized to null and are
 * passed on <b>exactly as sent</b> (leading/trailing spaces, line breaks and paragraph gaps kept, API 3.1). The
 * "trim" of the contract is only the emptiness test: a value that is empty after the frontend's {@code trim()}
 * ({@link BlankText}) is 422. The limits apply to the value that will be stored, i.e. the untrimmed text, in
 * UTF-16 code units (the frontend's {@code maxLength}/{@code String.length}): title ≤ 300 (VARCHAR(300) holds
 * 300 characters, and a code point is never more than one character), body ≤ 50,000 and ≤ 200,000 UTF-8 bytes
 * (MEDIUMTEXT holds far more). Unpaired surrogates are 422. Whether the text equals the current version
 * (no-op), the version comparison and the number of the new version are service rules.
 */
public record RevisionCreateRequest(String expectedVersion, String title, String body) {
    public static final int TITLE_MAX_LENGTH = 300;
    public static final int BODY_MAX_LENGTH = 50_000;
    public static final int BODY_MAX_UTF8_BYTES = 200_000;

    /** 400 for a malformed {@code expectedVersion}; otherwise every field error together as 422. */
    public RevisionCreateCommand toCommand() {
        List<ApiError.FieldError> errors = new ArrayList<>();
        long version = WritingDtoValidation.version(expectedVersion, errors);
        if (title == null) {
            WritingDtoValidation.error(errors, "title", "필수 항목이에요.");
        } else if (BlankText.isBlank(title)) {
            WritingDtoValidation.error(errors, "title", "제목을 입력해 주세요.");
        } else if (title.length() > TITLE_MAX_LENGTH || WritingDtoValidation.hasUnpairedSurrogate(title)) {
            WritingDtoValidation.error(errors, "title", "올바른 문자로 300자 이하로 입력해 주세요.");
        }
        if (body == null) {
            WritingDtoValidation.error(errors, "body", "필수 항목이에요.");
        } else if (BlankText.isBlank(body)) {
            WritingDtoValidation.error(errors, "body", "본문을 입력해 주세요.");
        } else if (body.length() > BODY_MAX_LENGTH || WritingDtoValidation.hasUnpairedSurrogate(body)
                || body.getBytes(StandardCharsets.UTF_8).length > BODY_MAX_UTF8_BYTES) {
            WritingDtoValidation.error(errors, "body", "올바른 문자로 50,000자 이하로 입력해 주세요.");
        }
        WritingDtoValidation.rejectErrors(errors);
        return new RevisionCreateCommand(version, title, body);
    }
}
