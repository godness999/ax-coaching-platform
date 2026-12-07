package com.axcoaching.backend.auth.security;

import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

final class OwnedApiRoutes {
    /*
     * 경로 변수는 한 세그먼트만 받고 숫자·코드 정규식을 두지 않는다(W2는 AUTH-1-2B, 나머지는 AUTH-2-2). API 3.4는 형식이
     * 잘못된 ID·경로 코드(abc, -1, 01, 범위 밖, 소문자 코드)를 400 INVALID_REQUEST로 정하고, 그 판정은 컨트롤러가 한다
     * (DecimalStrings.id, StoryQuestionCode·CheckpointStageCode·선택 항목 키 파서). 정규식을 두면 인증된 요청이 등록된
     * 경로인데도 403 OWNERSHIP_CHECK_REQUIRED가 된다. 메서드와 경로 모양은 각각 명시하며 하위 경로나 와일드카드는 열지 않는다.
     */
    private static final String CHOICE = "/api/onboarding/choice-items/{itemKey}";
    private static final String STORY = "/api/onboarding/story-answers/{questionKey}";
    private static final String CHECKPOINT = "/api/onboarding/checkpoints/{stageKey}";
    private static final String PRODUCT = "/api/products/{productId}";
    private static final String IMAGE = PRODUCT + "/images/{imageId}";
    private static final String JOB = "/api/ai-jobs/{jobId}";
    private static final String WORK = "/api/work-projects/{workProjectId}";
    private static final String DOCUMENT = "/api/documents/{documentId}";
    private static final String REVISIONS = DOCUMENT + "/revisions";
    private static final String DOCUMENT_REVIEWS = DOCUMENT + "/reviews";
    private static final String REVIEW = "/api/reviews/{reviewId}";

    private OwnedApiRoutes() {}

    static RequestMatcher[] matchers(PathPatternRequestMatcher.Builder paths) {
        var result = new ArrayList<RequestMatcher>();
        add(result, paths, HttpMethod.GET, "/api/creator-profile", "/api/onboarding", IMAGE + "/file", JOB,
                "/api/work-projects", WORK, WORK + "/document", DOCUMENT, REVISIONS,
                REVISIONS + "/{revisionId}", "/api/results", DOCUMENT_REVIEWS, REVIEW, WORK + "/composition-suggestions");
        add(result, paths, HttpMethod.POST, STORY + "/summary", STORY + "/followup", CHOICE + "/generations",
                CHOICE + "/approval", CHECKPOINT + "/build", CHECKPOINT + "/acceptance", "/api/products",
                PRODUCT + "/images", IMAGE + "/cutout-request", IMAGE + "/composition-requests",
                IMAGE + "/review-approval", JOB + "/cancellation", "/api/work-projects", WORK + "/document",
                REVISIONS, DOCUMENT + "/generations", DOCUMENT_REVIEWS, REVIEW + "/apply",
                WORK + "/composition-generations");
        add(result, paths, HttpMethod.PUT, "/api/onboarding/progress", CHOICE + "/selection",
                CHOICE + "/candidates/{candidateId}/edit", IMAGE + "/file", DOCUMENT + "/confirmation",
                DOCUMENT + "/current-revision", WORK + "/composition-selection");
        add(result, paths, HttpMethod.PATCH, "/api/creator-profile", STORY, PRODUCT, IMAGE, WORK,
                REVIEW + "/suggestions/{suggestionId}");
        return result.toArray(RequestMatcher[]::new);
    }

    private static void add(List<RequestMatcher> result, PathPatternRequestMatcher.Builder paths,
                            HttpMethod method, String... patterns) {
        for (String pattern : patterns) result.add(paths.matcher(method, pattern));
    }
}
