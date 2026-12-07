package com.axcoaching.backend.auth.controller;

import com.axcoaching.backend.auth.dto.AccountResponse;
import com.axcoaching.backend.auth.dto.SignupRequest;
import com.axcoaching.backend.auth.repository.UserAccountRepository;
import com.axcoaching.backend.auth.security.AuthSecurityConfiguration;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.auth.service.LoginService;
import com.axcoaching.backend.auth.service.SignupService;
import com.axcoaching.backend.auth.entity.UserAccount;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import jakarta.servlet.Filter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitConfig(AuthControllerTest.WebConfig.class)
@WebAppConfiguration
class AuthControllerTest {
    private static final String PASSWORD = "a-long-test-password";
    private static final String CSRF = "X-CSRF-TOKEN";
    private static final String CONTEXT = "X-Session-Context";

    @Autowired WebApplicationContext application;
    @Autowired @Qualifier("springSecurityFilterChain") Filter filter;
    @Autowired UserAccountRepository accounts;
    @Autowired PasswordEncoder encoder;
    @Autowired SignupService signup;
    @Autowired JsonMapper json;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(application).addFilters(filter).build();
        var account = mock(UserAccount.class);
        var profile = mock(CreatorProfile.class);
        when(account.getUserAccountId()).thenReturn(7L);
        when(account.getCreatorProfile()).thenReturn(profile);
        when(profile.getCreatorProfileId()).thenReturn(23L);
        when(account.getLoginId()).thenReturn("artist");
        when(account.getPasswordHash()).thenReturn(encoder.encode(PASSWORD));
        when(accounts.findByLoginId("artist")).thenReturn(Optional.of(account));
        when(accounts.findByLoginId("absent")).thenReturn(Optional.empty());
    }

    @Test
    void loginRotatesSessionAndCsrfAndLogoutInvalidatesSession() throws Exception {
        CsrfSession anonymous = csrf(null);
        String oldId = anonymous.session().getId();
        var body = login(anonymous, " Artist ", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.accountId").value("7"))
                .andExpect(jsonPath("$.data.creatorProfileId").value("23"))
                .andExpect(jsonPath("$.data.loginId").value("artist"))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andReturn();
        MockHttpSession session = (MockHttpSession) body.getRequest().getSession(false);
        assertThat(session.getId()).isNotEqualTo(oldId);
        String context = json.readTree(body.getResponse().getContentAsString()).path("data").path("sessionContext").asString();
        assertThat(context).isNotBlank();

        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.sessionContext").value(context));
        mvc.perform(post("/api/auth/logout").session(session).header(CONTEXT, context).header(CSRF, anonymous.token()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("CSRF_INVALID"));
        CsrfSession authenticated = csrf(session);
        mvc.perform(post("/api/auth/logout").session(session).header(CONTEXT, "previous").header(CSRF, authenticated.token()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("SESSION_CONTEXT_CHANGED"));
        // AUTH-1-2B: W2 경로는 등록한 메서드·경로만 열린다. 등록하지 않은 메서드와 하위 경로는 계속 403이다.
        mvc.perform(get("/api/reviews/23/suggestions/5").session(session).header(CONTEXT, context))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("OWNERSHIP_CHECK_REQUIRED"));
        mvc.perform(get("/api/reviews/23/apply").session(session).header(CONTEXT, context))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("OWNERSHIP_CHECK_REQUIRED"));
        mvc.perform(get("/api/reviews/23/suggestions").session(session).header(CONTEXT, context))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("OWNERSHIP_CHECK_REQUIRED"));
        mvc.perform(multipart("/api/products/23/images").session(session).header(CONTEXT, context)
                        .param("_csrf", authenticated.token()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("CSRF_INVALID"));
        mvc.perform(multipart("/api/products/23/images").session(session).header(CONTEXT, context)
                        .header(CSRF, authenticated.token()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error.code").value("RESOURCE_NOT_FOUND"));
        mvc.perform(post("/api/auth/logout").session(session).header(CONTEXT, context).header(CSRF, authenticated.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.loggedOut").value(true));
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        login(new CsrfSession(csrf(null).session(), authenticated.token()), "artist", PASSWORD)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("CSRF_INVALID"));
    }

    @Test
    void badPasswordAndUnknownAccountHaveSameError() throws Exception {
        var session = csrf(null);
        login(session, "artist", "incorrect-password")
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"));
        login(session, "absent", PASSWORD)
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void onlyTheExactHealthPathIsPublic() throws Exception {
        // DEPLOY-1: GET /actuator/health passes the auth chain without a session (this context has no actuator, so the
        // request reaches MVC and answers 404 instead of 401). Other methods, health groups and other actuator paths stay closed.
        var health = mvc.perform(get("/actuator/health")).andReturn().getResponse();
        assertThat(health.getStatus()).isNotIn(401, 403);
        assertThat(health.getHeader("Set-Cookie")).isNull();
        mvc.perform(get("/actuator/health/db")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTHENTICATION_REQUIRED"));
        mvc.perform(get("/actuator/info")).andExpect(status().isUnauthorized());
        mvc.perform(post("/actuator/health")).andExpect(status().isUnauthorized());
    }

    @Test
    void missingSessionReturnsJsonAndPublicWritesRequireCsrf() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTHENTICATION_REQUIRED"))
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post("/api/auth/logout")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTHENTICATION_REQUIRED"));
        mvc.perform(post("/api/auth/signup").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("CSRF_INVALID"));
    }

    @Test
    void signupReturnsCreatedWithoutAuthenticatingSession() throws Exception {
        var session = csrf(null);
        var input = new SignupRequest("artist", PASSWORD, PASSWORD);
        when(signup.signup(input)).thenReturn(new AccountResponse("7", "artist", "23"));
        mvc.perform(post("/api/auth/signup").session(session.session()).header(CSRF, session.token())
                        .contentType("application/json").content(json.writeValueAsString(input)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.accountId").value("7"))
                .andExpect(jsonPath("$.data.sessionContext").doesNotExist());
        mvc.perform(get("/api/auth/me").session(session.session())).andExpect(status().isUnauthorized());
    }

    private ResultActions login(CsrfSession session, String id, String password) throws Exception {
        String body = json.writeValueAsString(java.util.Map.of("loginId", id, "password", password));
        return mvc.perform(post("/api/auth/login").session(session.session()).header(CSRF, session.token())
                .contentType("application/json").content(body).with(request -> {
                    request.setRequestedSessionId(session.session().getId());
                    request.setRequestedSessionIdValid(true);
                    request.setRequestedSessionIdFromCookie(true);
                    return request;
                }));
    }

    private CsrfSession csrf(MockHttpSession session) throws Exception {
        var request = get("/api/auth/csrf");
        if (session != null) request.session(session);
        var result = mvc.perform(request).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.headerName").value(CSRF)).andReturn();
        String token = json.readTree(result.getResponse().getContentAsString()).path("data").path("token").asString();
        return new CsrfSession((MockHttpSession) result.getRequest().getSession(false), token);
    }

    private record CsrfSession(MockHttpSession session, String token) {}

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({AuthSecurityConfiguration.class, AuthController.class, ApiExceptionHandler.class,
            LoginService.class, AuthRequestLimits.class})
    static class WebConfig {
        @Bean JsonMapper json() { return JsonMapper.builder().build(); }
        @Bean UserAccountRepository accounts() { return mock(UserAccountRepository.class); }
        @Bean SignupService signup() { return mock(SignupService.class); }
        @Bean Clock clock() { return Clock.fixed(Instant.parse("2026-11-28T02:00:00Z"), ZoneOffset.UTC); }
    }
}
