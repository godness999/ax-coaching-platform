package com.axcoaching.backend.ai.dto;

import com.axcoaching.backend.global.json.DecimalStrings;

/**
 * API 4.4 / B 7 {@code JobResult {type, resourceIds, url}}: identifies what a SUCCEEDED job produced.
 * {@code url} is always a same-server {@code /api/} path, never an external URL.
 */
public record AiJobResultResponse(String type, Object resourceIds, String url) {

    /** Onboarding candidate bundle {@code {choiceItemId, generationNo}}; the client re-reads D-ON-01. */
    public record ChoiceCandidateIds(String choiceItemId, int generationNo) {}

    public static AiJobResultResponse choiceCandidates(long choiceItemId, int generationNo) {
        if (generationNo < 1) throw new IllegalArgumentException("generation number must be >= 1");
        return new AiJobResultResponse("CHOICE_CANDIDATES",
                new ChoiceCandidateIds(DecimalStrings.id(choiceItemId), generationNo), "/api/onboarding");
    }
}
