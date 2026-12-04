package com.axcoaching.backend.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.SmartRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 실제 보안 필터 체인을 거치는 MockMvc 시험의 로그인 세션(AUTH-1-2B). 실제 인증 API로 CSRF 조회 → 로그인(세션 ID 교체) →
 * CSRF 재조회를 하고, {@link #auth()}가 그 세션과 {@code X-Session-Context}·{@code X-CSRF-TOKEN}을 요청에 붙인다.
 * 인증 객체를 직접 만들어 넣지 않는다({@code AuthControllerTest}와 같은 흐름).
 */
public record AuthMockMvc(MockHttpSession session, String context, String csrf, long profileId) {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static AuthMockMvc login(MockMvc mvc, String loginId, String password) throws Exception {
        MvcResult first = mvc.perform(get("/api/auth/csrf")).andReturn();
        if (first.getResponse().getStatus() != 200) {
            throw new AssertionError("csrf failed: " + first.getResponse().getStatus());
        }
        MockHttpSession anonymous = (MockHttpSession) first.getRequest().getSession(false);
        String token = token(first);
        MvcResult login = mvc.perform(post("/api/auth/login").session(anonymous)
                .header(AuthHttpSession.CSRF_HEADER, token).contentType("application/json")
                .content(JSON.writeValueAsString(java.util.Map.of("loginId", loginId, "password", password)))
                .with(request -> {
                    request.setRequestedSessionId(anonymous.getId());
                    request.setRequestedSessionIdValid(true);
                    request.setRequestedSessionIdFromCookie(true);
                    return request;
                })).andReturn();
        if (login.getResponse().getStatus() != 200) {
            throw new AssertionError("login failed: " + login.getResponse().getStatus() + " "
                    + login.getResponse().getContentAsString());
        }
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        JsonNode data = JSON.readTree(login.getResponse().getContentAsString()).path("data");
        MvcResult renewed = mvc.perform(get("/api/auth/csrf").session(session)).andReturn();
        return new AuthMockMvc(session, data.path("sessionContext").asString(), token(renewed),
                Long.parseLong(data.path("creatorProfileId").asString()));
    }

    /** 이 세션·문맥·CSRF 헤더를 붙인다(GET에도 붙지만 서버는 변경 요청에서만 CSRF를 검사한다). */
    public RequestPostProcessor auth() {
        return request -> {
            request.setSession(session);
            request.addHeader(AuthHttpSession.CONTEXT_HEADER, context);
            request.addHeader(AuthHttpSession.CSRF_HEADER, csrf);
            return request;
        };
    }

    /** 어떤 요청 빌더든 그 빌더의 후처리 뒤에 이 세션의 인증을 덧붙인다(공통 오류 검사 도우미가 받는 {@link RequestBuilder}용). */
    public RequestBuilder on(RequestBuilder builder) {
        RequestPostProcessor auth = auth();
        return new SmartRequestBuilder() {
            @Override public MockHttpServletRequest buildRequest(jakarta.servlet.ServletContext context) {
                return builder.buildRequest(context);
            }

            @Override public MockHttpServletRequest postProcessRequest(MockHttpServletRequest request) {
                MockHttpServletRequest processed = builder instanceof SmartRequestBuilder smart
                        ? smart.postProcessRequest(request) : request;
                return auth.postProcessRequest(processed);
            }
        };
    }

    private static String token(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsString()).path("data").path("token").asString();
    }
}
