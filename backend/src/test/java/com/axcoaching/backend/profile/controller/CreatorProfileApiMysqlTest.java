package com.axcoaching.backend.profile.controller;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.profile.service.CreatorProfileInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Full stack (servlet filter → controller → service → MySQL) against the isolated
 * {@code ax_coaching_isolated_test} schema; run with {@code integrationTest}. Resets rows by DELETE + the real
 * startup initializers (profile and the onboarding root D-PF-02 locks first; dedicated test schema only).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class CreatorProfileApiMysqlTest {
    private static final String PATH = "/api/creator-profile";

    @Autowired MockMvc mvc;

    /** AUTH-FINAL: 시작 초기화가 만든 프로필 1에 붙인 시험 계정의 실제 로그인 세션. 모든 업무 요청에 세션·문맥·CSRF를 붙인다. */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private AuthMockMvc auth;

    /** 행 초기화 뒤 프로필 1에 새 시험 계정을 붙이고 실제 인증 API(CSRF → 로그인 → CSRF 재조회)로 로그인한다. */
    private void loginAsProfileOne() throws Exception {
        TestAccounts.resetLoginLimits(limits);
        auth = AuthMockMvc.login(mvc, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("m1")),
                TestAccounts.PASSWORD);
    }

    /** 이 시험의 로그인 세션으로 요청한다(인증·CSRF 검사를 그대로 거친다). */
    private ResultActions authed(RequestBuilder request) throws Exception {
        return mvc.perform(auth.on(request));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired CreatorProfileInitializer initializer;
    @Autowired OnboardingInitializer onboardingInitializer;

    @BeforeEach void reset() throws Exception {
        IsolatedRows.deleteAll(jdbc);
        onboardingInitializer.afterSingletonsInstantiated();
        loginAsProfileOne();
    }

    private JsonNode getData() throws Exception {
        var body = authed(get(PATH)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("data");
    }

    private JsonNode patchOk(String json) throws Exception {
        var body = authed(patch(PATH).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("data");
    }

    @Test void initialRowIsServedAndInitializerRerunKeepsSavedInput() throws Exception {
        var initial = getData();
        assertThat(initial.get("version").asString()).isEqualTo("0");
        assertThat(initial.get("creatorName").isNull()).isTrue();

        var saved = patchOk("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\",\"activityYears\":30}");
        initializer.afterSingletonsInstantiated();
        initializer.afterSingletonsInstantiated();
        assertThat(getData()).isEqualTo(saved);
    }

    @Test void missingRowIs503AndNeitherApiCreatesIt() throws Exception {
        IsolatedRows.deleteAll(jdbc);
        authed(get(PATH)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"));
        authed(patch(PATH).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM creator_profile", Integer.class)).isZero();
    }

    @Test void missingOnboardingRootIs503AndNothingIsSaved() throws Exception {
        var saved = patchOk("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}");
        IsolatedRows.deleteOnboarding(jdbc);
        authed(patch(PATH).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":\"1\",\"creatorName\":\"바뀌면 안 됨\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"));
        assertThat(getData()).isEqualTo(saved);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM onboarding_progress", Integer.class)).isZero();
    }

    @Test void saveThenReadBackIsIdentical() throws Exception {
        var saved = patchOk("""
                {"expectedVersion":"0","creatorName":null,"workField":" 칠보 ","representativeWorks":"팔찌\\n반지",
                 "productionMethod":"\\u3000","workshopName":"유기공방","activityYears":12,"region":"경기도 안성시",
                 "regionCode":"C","referenceLink":"@yugi","careerDescription":"😀","introduction":null}""");
        assertThat(saved.get("version").asString()).isEqualTo("1");
        assertThat(saved.get("productionMethod").isNull()).isTrue();
        assertThat(saved.get("workField").asString()).isEqualTo(" 칠보 ");
        assertThat(getData()).isEqualTo(saved);
    }

    @Test void sameVersionTwiceSecondIs409AndStoredValueIsTheFirst() throws Exception {
        var first = patchOk("{\"expectedVersion\":\"0\",\"creatorName\":\"첫째 탭\"}");
        authed(patch(PATH).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":\"0\",\"creatorName\":\"둘째 탭\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"))
                .andExpect(jsonPath("$.error.details.currentVersion").value("1"));
        assertThat(getData()).isEqualTo(first);
    }

    @Test void noOpAndRejectedRequestsLeaveStoredStateUntouched() throws Exception {
        var saved = patchOk("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}");
        assertThat(patchOk("{\"expectedVersion\":\"1\",\"creatorName\":\"유기\"}")).isEqualTo(saved);
        authed(patch(PATH).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":\"1\",\"creatorName\":\"바뀌면 안 됨\",\"activityYears\":0}"))
                .andExpect(status().isUnprocessableContent());
        authed(patch(PATH).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":\"1\",\"creatorName\":\"바뀌면 안 됨\",\"version\":\"9\"}"))
                .andExpect(status().isBadRequest());
        assertThat(getData()).isEqualTo(saved);
    }
}
