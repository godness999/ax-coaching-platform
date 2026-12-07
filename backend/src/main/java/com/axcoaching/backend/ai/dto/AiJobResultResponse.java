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

    /**
     * W1 product description draft {@code {contentDocumentId, contentRevisionId}} (API B13.6). Whether the draft
     * became the current text is not part of the link: the client compares EP-WR-03's {@code currentRevisionId}.
     */
    public record ContentRevisionIds(String contentDocumentId, String contentRevisionId) {}

    public static AiJobResultResponse contentRevision(long contentDocumentId, long contentRevisionId) {
        String documentId = DecimalStrings.id(contentDocumentId);
        String revisionId = DecimalStrings.id(contentRevisionId);
        return new AiJobResultResponse("CONTENT_REVISION", new ContentRevisionIds(documentId, revisionId),
                "/api/documents/" + documentId + "/revisions/" + revisionId);
    }

    /** W2 검토와 그 원문을 식별하는 10진 문자열 ID(API B14.6). */
    public record ContentReviewIds(String contentReviewId, String contentDocumentId, String contentRevisionId) {}

    /** 성공한 W2 검토의 상세 조회 링크를 만든다. */
    public static AiJobResultResponse contentReview(long contentReviewId, long contentDocumentId, long contentRevisionId) {
        String reviewId = DecimalStrings.id(contentReviewId);
        return new AiJobResultResponse("CONTENT_REVIEW", new ContentReviewIds(reviewId,
                DecimalStrings.id(contentDocumentId), DecimalStrings.id(contentRevisionId)), "/api/reviews/" + reviewId);
    }

    /** W3-1 구성 제안 후보 묶음을 식별하는 10진 문자열 ID(API B15). */
    public record WorkCompositionIds(String workProjectId, String aiJobId) {}

    /** 성공한 구성 제안 작업의 후보 조회 링크. 후보는 EP-WC-02에서 같은 작업 ID로 읽는다. */
    public static AiJobResultResponse workComposition(long workProjectId, long aiJobId) {
        String workId = DecimalStrings.id(workProjectId);
        return new AiJobResultResponse("WORK_COMPOSITION", new WorkCompositionIds(workId, DecimalStrings.id(aiJobId)),
                "/api/work-projects/" + workId + "/composition-suggestions");
    }
}
