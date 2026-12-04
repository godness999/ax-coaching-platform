package com.axcoaching.backend.onboarding.controller;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.util.Map;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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

/**
 * Full stack (filter → controller → service → MySQL) for D-ON-02, D-ST-02, D-ST-03 against the isolated
 * {@code ax_coaching_isolated_test} schema (run with {@code integrationTest}). D-ST-01 with its DIRECTION
 * release is covered in StoryAnswerApiMysqlTest; here only its route registration is checked.
 *
 * <p>No GET exists for these resources before D-ON-01 (unit 6), so stored values are re-read with JDBC
 * and with repeated (no-op) requests. Story answers needed by D-ST-02 are set up with JDBC so these tests
 * stay independent of D-ST-01. Each test resets rows of the dedicated schema with {@link IsolatedRows} and
 * the real startup initializer.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class OnboardingApiMysqlTest {
    private static final String PROGRESS = "/api/onboarding/progress";
    private static final String STORY = "/api/onboarding/story-answers/";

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
    @Autowired OnboardingInitializer initializer;

    @BeforeEach void reset() throws Exception {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        loginAsProfileOne();
    }

    private ResultActions json(MockHttpServletRequestBuilder request, String body) throws Exception {
        return authed(request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode ok(MockHttpServletRequestBuilder request, String body) throws Exception {
        var response = json(request, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(response).get("data");
    }

    private Map<String, Object> progressRow() {
        return jdbc.queryForMap("SELECT * FROM onboarding_progress");
    }

    private Map<String, Object> answerRow(String key) {
        return jdbc.queryForMap("SELECT * FROM story_answer WHERE question_key = ?", key);
    }

    private void storedAnswer(String key, String answer, String detail, boolean skipped) {
        jdbc.update("UPDATE story_answer SET answer_text = ?, detail_text = ?, skipped = ? WHERE question_key = ?",
                answer, detail, skipped, key);
    }

    // ---- D-ON-02 ----

    @Test void progressSaveIsCommittedAndReadBackAndNoOpRepeatsIt() throws Exception {
        var saved = ok(put(PROGRESS), """
                {"lastQuestionPath":"/questions/brand?item=2&view=choose",
                 "positions":{"BRAND":"?item=2&view=choose","ABOUT":"?step=6"},"brandIntroSeen":true}""");
        assertThat(saved.get("positions").get("START").isNull()).isTrue();
        assertThat(saved.get("version")).isNull();
        var row = progressRow();
        assertThat(row).containsEntry("last_question_path", "/questions/brand?item=2&view=choose")
                .containsEntry("brand_position", "?item=2&view=choose").containsEntry("about_position", "?step=6")
                .containsEntry("brand_intro_seen", true);
        assertThat(row.get("start_position")).isNull();
        assertThat(row.get("position_updated_at")).isNotNull();
        assertThat(saved.get("positionUpdatedAt").asString()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{6}Z");

        assertThat(ok(put(PROGRESS), "{\"positions\":{\"ABOUT\":\"?step=6\"},\"brandIntroSeen\":true}"))
                .as("no-op returns the stored state").isEqualTo(saved);
        assertThat(progressRow()).as("no-op writes nothing").isEqualTo(row);
    }

    @Test void progressLastWriteWinsKeepsOmittedValuesAndRejectedRequestsChangeNothing() throws Exception {
        ok(put(PROGRESS), "{\"lastQuestionPath\":\"/questions/start?q=1\",\"positions\":{\"START\":\"?q=1\"},"
                + "\"brandIntroSeen\":true}");
        var later = ok(put(PROGRESS), "{\"lastQuestionPath\":\"/questions/design?item=0\"}");
        assertThat(later.get("lastQuestionPath").asString()).isEqualTo("/questions/design?item=0");
        assertThat(later.get("positions").get("START").asString()).isEqualTo("?q=1");
        assertThat(later.get("brandIntroSeen").asBoolean()).isTrue();
        var stored = progressRow();

        for (String body : new String[]{"{\"lastQuestionPath\":\"/work\"}", "{\"lastQuestionPath\":\"/questions/welcome\"}",
                "{\"brandIntroSeen\":false}", "{\"positions\":{\"START\":\"q=1\"}}", "{}"}) {
            json(put(PROGRESS), body).andExpect(status().isUnprocessableContent());
        }
        for (String body : new String[]{"{\"managementPath\":\"/work\"}", "{\"positions\":{\"PRODUCTS\":\"?x=1\"}}",
                "{\"lastQuestionPath\":\"/questions/a\",\"version\":\"1\"}"}) {
            json(put(PROGRESS), body).andExpect(status().isBadRequest());
        }
        assertThat(progressRow()).isEqualTo(stored);
    }

    // ---- D-ST-02 ----

    @Test void summaryValidatesChecksVersionStoresAndRepeatsAsNoOp() throws Exception {
        storedAnswer("ORIGIN", "짧음", null, false);
        json(post(STORY + "ORIGIN/summary"), "{\"expectedVersion\":\"0\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("answerText"));
        assertThat(answerRow("ORIGIN").get("summary_text")).isNull();

        storedAnswer("ORIGIN", " 처음 배운 날이에요 ", "할머니 공방", true);
        var saved = ok(post(STORY + "ORIGIN/summary"), "{\"expectedVersion\":\"0\"}");
        assertThat(saved.get("summaryText").asString()).isEqualTo("처음 배운 날이에요 \n할머니 공방");
        assertThat(saved.get("summaryCurrent").asBoolean()).isTrue();
        assertThat(saved.get("version").asString()).isEqualTo("1");
        assertThat(saved.get("skipped").asBoolean()).as("skipped answer kept as is").isTrue();
        assertThat(saved.get("answerText").asString()).isEqualTo(" 처음 배운 날이에요 ");
        var row = answerRow("ORIGIN");
        assertThat(row).containsEntry("summary_text", "처음 배운 날이에요 \n할머니 공방").containsEntry("version", 1L)
                .containsEntry("answer_text", " 처음 배운 날이에요 ").containsEntry("skipped", true);

        assertThat(ok(post(STORY + "ORIGIN/summary"), "{\"expectedVersion\":\"1\"}")).isEqualTo(saved);
        assertThat(answerRow("ORIGIN")).as("same summary is a no-op").isEqualTo(row);

        json(post(STORY + "ORIGIN/summary"), "{\"expectedVersion\":\"0\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"))
                .andExpect(jsonPath("$.error.details.resourceType").value("STORY_ANSWER"))
                .andExpect(jsonPath("$.error.details.resourceId").value(saved.get("storyAnswerId").asString()))
                .andExpect(jsonPath("$.error.details.currentVersion").value("1"));
        assertThat(answerRow("ORIGIN")).isEqualTo(row);
    }

    @Test void monthlyGoalSummaryAndAnswerChangeMakesSummaryStale() throws Exception {
        storedAnswer("MONTHLY_GOAL", "30", null, false);
        var saved = ok(post(STORY + "MONTHLY_GOAL/summary"), "{\"expectedVersion\":\"0\"}");
        assertThat(saved.get("summaryText").asString()).isEqualTo("30");
        assertThat(saved.get("sortOrder").asInt()).isEqualTo(4);

        storedAnswer("MONTHLY_GOAL", "40", null, false);
        var again = ok(post(STORY + "MONTHLY_GOAL/summary"), "{\"expectedVersion\":\"1\"}");
        assertThat(again.get("summaryText").asString()).isEqualTo("40");
        assertThat(again.get("version").asString()).isEqualTo("2");
    }

    // ---- D-ST-03 ----

    @Test void followupStoresFixedTextOnceAndLeavesAnswerUntouched() throws Exception {
        storedAnswer("CUSTOMER", "선물하는 분들", "초안", true);
        var saved = ok(post(STORY + "CUSTOMER/followup"), "{\"expectedVersion\":\"0\"}");
        assertThat(saved.get("followupText").asString())
                .isEqualTo("아직 고객을 만나기 전이라면, 누구에게 선물하고 싶은 작품인지 떠올려보셔도 좋아요.");
        assertThat(saved.get("version").asString()).isEqualTo("1");
        var row = answerRow("CUSTOMER");
        assertThat(row).containsEntry("answer_text", "선물하는 분들").containsEntry("detail_text", "초안")
                .containsEntry("skipped", true);

        assertThat(ok(post(STORY + "CUSTOMER/followup"), "{\"expectedVersion\":\"1\"}")).isEqualTo(saved);
        assertThat(answerRow("CUSTOMER")).isEqualTo(row);

        var impression = answerRow("IMPRESSION");
        json(post(STORY + "IMPRESSION/followup"), "{\"expectedVersion\":\"0\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("questionKey"));
        json(post(STORY + "impression/followup"), "{\"expectedVersion\":\"0\"}").andExpect(status().isBadRequest());
        assertThat(answerRow("IMPRESSION")).isEqualTo(impression);
    }

    // ---- unavailable, unregistered and initialization ----

    /**
     * AUTH-FINAL: 인증 체인은 {@code OwnedApiRoutes}에 메서드·경로로 등록된 업무 API만 통과시킨다(API 머리말). 로그인한 요청이라도
     * 등록되지 않은 메서드는 디스패처에 닿기 전에 403 {@code OWNERSHIP_CHECK_REQUIRED}이며(전에는 핸들러 없음 404) 아무것도 바꾸지 않는다.
     */
    @Test void storyAnswerPatchD_ST_01IsRegisteredButOtherMethodsOnTheAnswerAre403AndChangeNothing() throws Exception {
        storedAnswer("ORIGIN", "처음 배운 날이에요", "보충", false);
        var before = jdbc.queryForList("SELECT * FROM story_answer ORDER BY sort_order");
        for (var request : new MockHttpServletRequestBuilder[]{get(STORY + "ORIGIN"), put(STORY + "ORIGIN"),
                post(STORY + "ORIGIN"), delete(STORY + "ORIGIN")}) {
            json(request, "{\"expectedVersion\":\"0\",\"skipped\":true}")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OWNERSHIP_CHECK_REQUIRED"));
        }
        assertThat(jdbc.queryForList("SELECT * FROM story_answer ORDER BY sort_order")).isEqualTo(before);

        var saved = ok(patch(STORY + "ORIGIN"), "{\"expectedVersion\":\"0\",\"skipped\":true}");
        assertThat(saved.get("storyAnswer").get("skipped").asBoolean()).isTrue();
        assertThat(saved.get("directionItem").isNull()).as("DIRECTION was not approved").isTrue();
        assertThat(answerRow("ORIGIN")).containsEntry("skipped", true).containsEntry("version", 1L)
                .containsEntry("answer_text", "처음 배운 날이에요").containsEntry("detail_text", "보충");
    }

    @Test void missingRowsAre503ForEveryRouteAndNothingIsCreated() throws Exception {
        IsolatedRows.deleteOnboarding(jdbc);
        json(put(PROGRESS), "{\"brandIntroSeen\":true}").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"));
        for (String path : new String[]{STORY + "ORIGIN/summary", STORY + "ORIGIN/followup"}) {
            json(post(path), "{\"expectedVersion\":\"0\"}").andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"));
        }
        json(patch(STORY + "ORIGIN"), "{\"expectedVersion\":\"0\",\"skipped\":true}")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM onboarding_progress", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM story_answer", Integer.class)).isZero();
    }

    @Test void initializerRerunPreservesInputSavedThroughTheApi() throws Exception {
        storedAnswer("PRINCIPLE", "끝까지 손으로 다듬어요", null, false);
        ok(put(PROGRESS), "{\"lastQuestionPath\":\"/questions/start?q=1\",\"brandIntroSeen\":true}");
        ok(post(STORY + "PRINCIPLE/summary"), "{\"expectedVersion\":\"0\"}");
        ok(post(STORY + "PRINCIPLE/followup"), "{\"expectedVersion\":\"1\"}");
        var answers = jdbc.queryForList("SELECT * FROM story_answer ORDER BY sort_order");
        var progress = progressRow();
        initializer.afterSingletonsInstantiated();
        initializer.afterSingletonsInstantiated();
        assertThat(jdbc.queryForList("SELECT * FROM story_answer ORDER BY sort_order")).isEqualTo(answers);
        assertThat(progressRow()).isEqualTo(progress);
    }
}
