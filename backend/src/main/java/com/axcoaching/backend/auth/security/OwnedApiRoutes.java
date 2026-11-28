package com.axcoaching.backend.auth.security;

import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

final class OwnedApiRoutes {
    private static final String CHOICE = "/api/onboarding/choice-items/{itemKey:[A-Z_]+}";
    private static final String STORY = "/api/onboarding/story-answers/{questionKey:[A-Z_]+}";
    private static final String CHECKPOINT = "/api/onboarding/checkpoints/{stageKey:[A-Z_]+}";
    private static final String PRODUCT = "/api/products/{productId:[0-9]+}";
    private static final String IMAGE = PRODUCT + "/images/{imageId:[0-9]+}";
    private static final String JOB = "/api/ai-jobs/{jobId:[0-9]+}";
    private static final String WORK = "/api/work-projects/{workProjectId:[0-9]+}";
    private static final String DOCUMENT = "/api/documents/{documentId:[0-9]+}";
    private static final String REVISIONS = DOCUMENT + "/revisions";

    private OwnedApiRoutes() {}

    static RequestMatcher[] matchers(PathPatternRequestMatcher.Builder paths) {
        var result = new ArrayList<RequestMatcher>();
        add(result, paths, HttpMethod.GET, "/api/creator-profile", "/api/onboarding", IMAGE + "/file", JOB,
                "/api/work-projects", WORK, WORK + "/document", DOCUMENT, REVISIONS,
                REVISIONS + "/{revisionId:[0-9]+}", "/api/results");
        add(result, paths, HttpMethod.POST, STORY + "/summary", STORY + "/followup", CHOICE + "/generations",
                CHOICE + "/approval", CHECKPOINT + "/build", CHECKPOINT + "/acceptance", "/api/products",
                PRODUCT + "/images", IMAGE + "/cutout-request", IMAGE + "/composition-requests",
                IMAGE + "/review-approval", JOB + "/cancellation", "/api/work-projects", WORK + "/document",
                REVISIONS, DOCUMENT + "/generations");
        add(result, paths, HttpMethod.PUT, "/api/onboarding/progress", CHOICE + "/selection",
                CHOICE + "/candidates/{candidateId:[0-9]+}/edit", IMAGE + "/file", DOCUMENT + "/confirmation",
                DOCUMENT + "/current-revision");
        add(result, paths, HttpMethod.PATCH, "/api/creator-profile", STORY, PRODUCT, IMAGE, WORK);
        return result.toArray(RequestMatcher[]::new);
    }

    private static void add(List<RequestMatcher> result, PathPatternRequestMatcher.Builder paths,
                            HttpMethod method, String... patterns) {
        for (String pattern : patterns) result.add(paths.matcher(method, pattern));
    }
}
