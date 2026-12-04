package com.axcoaching.backend.onboarding.controller;

import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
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
 * HTTP → service → isolated MySQL for D-CH-02~04 and D-AI-01·02 (run with {@code integrationTest}; requires
 * Flyway V4, which requires the product migration). Real context, converter, handler and transactions; the
 * background worker is off, so the test runs accepted jobs with {@link AiJobExecution#run} between requests.
 * Saved state is re-read through the API (D-AI-01, the ChoiceItem in D-CH-03/04 responses) and SQL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ChoiceApiMysqlTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String DIRECTION = "/api/onboarding/choice-items/DIRECTION";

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
    @Autowired AiJobExecution execution;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach void freshRows() throws Exception {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        jdbc.update("UPDATE creator_profile SET creator_name = '작가', work_field = '도자', workshop_name = '새벽공방' "
                + "WHERE creator_profile_id = 1");
        jdbc.update("UPDATE story_answer SET answer_text = '처음 배운 날의 기억이에요', version = version + 1 "
                + "WHERE question_key = 'ORIGIN'");
        loginAsProfileOne();
    }

    @AfterEach void restore() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    private String version() {
        return jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'", String.class);
    }

    private ResultActions generate(String key, String expectedVersion) throws Exception {
        return authed(post(DIRECTION + "/generations").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":\"" + expectedVersion + "\"}"));
    }

    private static JsonNode data(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }

    private long acceptAndRun(String key) throws Exception {
        long id = Long.parseLong(data(generate(key, version()).andExpect(status().isAccepted())).get("aiJobId").asString());
        assertThat(execution.run(id)).isTrue();
        return id;
    }

    private ResultActions select(String candidateId) throws Exception {
        return authed(put(DIRECTION + "/selection").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + version() + "\",\"candidateId\":\"" + candidateId + "\"}"));
    }

    private ResultActions edit(String candidateId, String expectedVersion, String text) throws Exception {
        return authed(put(DIRECTION + "/candidates/" + candidateId + "/edit").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(java.util.Map.of("expectedVersion", expectedVersion, "editedText", text))));
    }

    @Test void acceptRunPollAndReplayOverHttp() throws Exception {
        String before = version();
        var accepted = generate("api-flow-key-000001", before)
                .andExpect(status().isAccepted())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        String id = data(accepted).get("aiJobId").asString();
        accepted.andExpect(header().string("Location", "/api/ai-jobs/" + id));
        authed(get("/api/ai-jobs/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.pollAfterMs").value(2000))
                .andExpect(jsonPath("$.data.simulated").value(true));

        execution.run(Long.parseLong(id));
        authed(get("/api/ai-jobs/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.result.resourceIds.generationNo").value(1))
                .andExpect(jsonPath("$.data.sourceChanged").value(false));

        generate("api-flow-key-000001", before)                                       // response lost → resend
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/ai-jobs/" + id))
                .andExpect(jsonPath("$.data.aiJobId").value(id))
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.meta.replayed").value(true));
        generate("api-flow-key-000001", version())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_job", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM choice_candidate", Integer.class)).isEqualTo(3);
    }

    @Test void conflictsCancelAndRetryOverHttp() throws Exception {
        String id = data(generate("api-cancel-key-0001", version())).get("aiJobId").asString();
        generate("api-cancel-key-0002", version()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("AI_JOB_IN_PROGRESS"))
                .andExpect(jsonPath("$.error.details.aiJobId").value(id));
        generate("api-cancel-key-0003", "0").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"));

        authed(post("/api/ai-jobs/" + id + "/cancellation")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.errorCode").value(org.hamcrest.Matchers.nullValue()));
        authed(post("/api/ai-jobs/" + id + "/cancellation")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
        authed(get("/api/ai-jobs/999999999")).andExpect(status().isNotFound());

        long retry = acceptAndRun("api-cancel-key-0004");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM choice_candidate WHERE ai_job_id = ? AND generation_no = 1",
                Integer.class, retry)).isEqualTo(3);
    }

    @Test void selectEditAndRegenerateOverHttpKeepEdits() throws Exception {
        acceptAndRun("api-edit-key-000001");
        List<String> ids = jdbc.queryForList("SELECT CAST(choice_candidate_id AS CHAR) FROM choice_candidate "
                + "ORDER BY candidate_no", String.class);

        select(ids.get(0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.choiceItem.selectedCandidateId").value(ids.get(0)))
                .andExpect(jsonPath("$.data.results").isEmpty());
        edit(ids.get(1), version(), "x").andExpect(status().is(422))
                .andExpect(jsonPath("$.error.code").value("CANDIDATE_NOT_SELECTED"));
        String beforeEdit = version();
        edit(ids.get(0), beforeEdit, "").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.choiceItem.text").value(""))
                .andExpect(jsonPath("$.data.choiceItem.candidates[0].editedText").value(""))
                .andExpect(jsonPath("$.data.choiceItem.version").value(Long.toString(Long.parseLong(beforeEdit) + 1)));
        edit(ids.get(0), beforeEdit, "늦은 편집").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"));
        select(ids.get(1)).andExpect(status().isOk());
        select(ids.get(0)).andExpect(status().isOk()).andExpect(jsonPath("$.data.choiceItem.text").value(""));

        authed(put("/api/onboarding/choice-items/BRAND_STORY/selection").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":\"0\",\"candidateId\":\"" + ids.get(0) + "\"}"))
                .andExpect(status().isNotFound());

        acceptAndRun("api-edit-key-000002");
        select(ids.get(0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CANDIDATE_NOT_CURRENT"));
        assertThat(jdbc.queryForObject("SELECT edited_text FROM choice_candidate WHERE choice_candidate_id = ?",
                String.class, Long.parseLong(ids.get(0)))).isEmpty();
    }

    @Test void staleResultIsReportedAndNotApplied() throws Exception {
        String id = data(generate("api-stale-key-00001", version())).get("aiJobId").asString();
        jdbc.update("UPDATE story_answer SET answer_text = '다른 계기를 새로 적었어요', version = version + 1 "
                + "WHERE question_key = 'ORIGIN'");
        authed(get("/api/ai-jobs/" + id)).andExpect(jsonPath("$.data.sourceChanged").value(true));
        execution.run(Long.parseLong(id));
        authed(get("/api/ai-jobs/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errorCode").value("SOURCE_CHANGED"))
                .andExpect(jsonPath("$.data.result").value(org.hamcrest.Matchers.nullValue()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM choice_candidate", Integer.class)).isZero();
    }

    @Test void prerequisiteAndInitializationErrorsOverHttp() throws Exception {
        authed(post("/api/onboarding/choice-items/BRAND_MISSION/generations").header("Idempotency-Key", "api-prereq-key-0001")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":\"0\"}"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.error.code").value("PREREQUISITE_NOT_READY"))
                .andExpect(jsonPath("$.error.details.stage").value("START"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_job", Integer.class)).isZero();
    }
}
