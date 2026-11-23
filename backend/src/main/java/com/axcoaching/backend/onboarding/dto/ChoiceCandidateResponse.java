package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.fasterxml.jackson.annotation.JsonRawValue;

/**
 * API 7.1 {@code ChoiceCandidate}. All fields are always present (nullable ones as null).
 * {@code editedText}: null = no edit, {@code ""} = kept empty edit. {@code attributes} is the stored
 * JSON object written as-is (DESIGN only; null for DIRECTION/BRAND); the DB JSON type guarantees it is
 * valid JSON and the service validated its schema before storing it.
 */
public record ChoiceCandidateResponse(String choiceCandidateId, int candidateNo, String title, String summary,
        String originalText, String editedText, String reason, String evidenceText,
        @JsonRawValue String attributes, String editedAt, String createdAt) {

    public static ChoiceCandidateResponse from(ChoiceCandidate candidate) {
        return new ChoiceCandidateResponse(DecimalStrings.id(candidate.getChoiceCandidateId()),
                candidate.getCandidateNo(), candidate.getTitle(), candidate.getSummary(),
                candidate.getOriginalText(), candidate.getEditedText(), candidate.getReason(),
                candidate.getEvidenceText(), candidate.getAttributes(),
                UtcTimestamps.formatNullable(candidate.getEditedAt()), UtcTimestamps.format(candidate.getCreatedAt()));
    }
}
