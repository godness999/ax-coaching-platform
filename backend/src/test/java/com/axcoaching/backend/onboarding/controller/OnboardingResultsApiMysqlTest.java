package com.axcoaching.backend.onboarding.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.util.List;
import java.util.Map;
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
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.RequestBuilder;

/**
 * HTTP → service → isolated MySQL for D-CH-05, D-CP-01/02 and D-RS-01 (run with {@code integrationTest}). Real
 * context, strict converter, error handler and transactions. Candidate bundles are inserted with SQL; selection,
 * approval, profile edits, summaries and the result list go through the API, and saved state is re-read through
 * D-RS-01 and SQL. Every test starts from freshly initialized rows and leaves the schema re-initialized.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class OnboardingResultsApiMysqlTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String TS = "2026-11-24 13:00:00.000000";
    private static final String ITEMS = "/api/onboarding/choice-items/";
    private static final String CHECKPOINTS = "/api/onboarding/checkpoints/";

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
    @Autowired OnboardingInitializer initializer;

    @BeforeEach void freshRows() throws Exception {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        jdbc.update("UPDATE creator_profile SET creator_name = '예시 작가', work_field = '도자', workshop_name = '새벽공방' "
                + "WHERE creator_profile_id = 1");
        loginAsProfileOne();
    }

    @AfterEach void restore() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // --- fixtures ----------------------------------------------------------------------------------------

    /** A current DIRECTION bundle with the given texts (generation 1); returns the candidate IDs. */
    private List<String> directionBundle(String... texts) {
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider, "
                + "model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, 'ONBOARDING_DIRECTION', "
                + "'results-api-job-0001', REPEAT('a', 64), '{}', 'depth-template-v1', 'mock', 'depth-template-v1', "
                + "'SUCCEEDED', ?, ?, ?, ?)", TS, TS, TS, TS);
        long job = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        long item = jdbc.queryForObject("SELECT choice_item_id FROM choice_item WHERE item_key = 'DIRECTION'", Long.class);
        for (int no = 0; no < 3; no++) {
            jdbc.update("INSERT INTO choice_candidate (choice_item_id, generation_no, candidate_no, title, original_text, "
                    + "ai_job_id, created_at) VALUES (?, 1, ?, ?, ?, ?, ?)", item, no, "방향 " + no, texts[no], job, TS);
        }
        jdbc.update("UPDATE choice_item SET current_generation_no = 1, basis_hash = REPEAT('e', 64) WHERE choice_item_id = ?", item);
        return jdbc.queryForList("SELECT CAST(choice_candidate_id AS CHAR) FROM choice_candidate WHERE choice_item_id = ? "
                + "ORDER BY candidate_no", String.class, item);
    }

    private String itemVersion() {
        return jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = 'DIRECTION'", String.class);
    }

    private String checkpointVersion(String stage) {
        return jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM onboarding_checkpoint WHERE stage_key = ?",
                String.class, stage);
    }

    private ResultActions select(String candidateId) throws Exception {
        return authed(put(ITEMS + "DIRECTION/selection").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + itemVersion() + "\",\"candidateId\":\"" + candidateId + "\"}"))
                .andExpect(status().isOk());
    }

    private ResultActions approve(String expectedVersion) throws Exception {
        return authed(post(ITEMS + "DIRECTION/approval").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + expectedVersion + "\"}"));
    }

    private ResultActions build(String stage) throws Exception {
        return authed(post(CHECKPOINTS + stage + "/build"));
    }

    private ResultActions accept(String stage, String expectedVersion, String inputHash) throws Exception {
        return authed(post(CHECKPOINTS + stage + "/acceptance").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + expectedVersion + "\",\"inputHash\":\"" + inputHash + "\"}"));
    }

    private ResultActions results(String query) throws Exception {
        return authed(get("/api/results" + query)).andExpect(status().isOk());
    }

    private static JsonNode data(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }

    private static String body(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString()).get("data").toString();
    }

    private List<Map<String, Object>> versionRows(String source) {
        return jdbc.queryForList("SELECT r.* FROM content_revision r JOIN content_document d "
                + "ON d.content_document_id = r.content_document_id WHERE d.result_source = ? ORDER BY r.revision_no", source);
    }

    // --- D-CH-05 + D-RS-01 -------------------------------------------------------------------------------

    /** Repeat/resend never adds a version; A → B → A is v3; an equal body adds nothing; re-read via D-RS-01. */
    @Test void directionApprovalsRecordFirstDocumentVersionsOverHttp() throws Exception {
        List<String> c = directionBundle("작은 기쁨을 전하는 공방", "오래 쓰는 그릇의 공방", "작은 기쁨을 전하는 공방");
        approve(itemVersion()).andExpect(status().is(422)).andExpect(jsonPath("$.error.code").value("CHOICE_NOT_SELECTED"));
        select(c.get(0));
        String shown = itemVersion();
        approve(shown).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.choiceItem.approved").value(true))
                .andExpect(jsonPath("$.data.results.length()").value(1))
                .andExpect(jsonPath("$.data.results[0].resultSource").value("BRAND_FIRST_DOCUMENT"))
                .andExpect(jsonPath("$.data.results[0].documentType").value("BRAND_DOCUMENT"))
                .andExpect(jsonPath("$.data.results[0].title").value("새벽공방 첫 브랜드 문서"))
                .andExpect(jsonPath("$.data.results[0].version").value(1))
                .andExpect(jsonPath("$.data.results[0].body").value("작은 기쁨을 전하는 공방"))
                .andExpect(jsonPath("$.data.status").doesNotExist());
        Map<String, Object> v1 = versionRows("BRAND_FIRST_DOCUMENT").getFirst();

        approve(shown).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"))
                .andExpect(jsonPath("$.error.details.currentVersion").value(itemVersion()));
        approve(itemVersion()).andExpect(status().isOk()).andExpect(jsonPath("$.data.results").isEmpty());
        assertThat(versionRows("BRAND_FIRST_DOCUMENT")).as("resend and repeat add nothing").hasSize(1);

        select(c.get(1));
        approve(itemVersion()).andExpect(status().isOk()).andExpect(jsonPath("$.data.results[0].version").value(2));
        select(c.get(0));
        approve(itemVersion()).andExpect(status().isOk()).andExpect(jsonPath("$.data.results[0].version").value(3));
        select(c.get(1));
        select(c.get(2));                                                     // another candidate, same text as v3
        approve(itemVersion()).andExpect(status().isOk()).andExpect(jsonPath("$.data.results").isEmpty());

        JsonNode list = data(results("?resultSource=BRAND_FIRST_DOCUMENT"));
        assertThat(list.get("totalElements").asString()).isEqualTo("3");
        assertThat(list.get("items").valueStream().map(n -> n.get("version").asInt()).toList()).containsExactly(1, 2, 3);
        assertThat(list.get("items").valueStream().map(n -> n.get("body").asString()).toList())
                .containsExactly("작은 기쁨을 전하는 공방", "오래 쓰는 그릇의 공방", "작은 기쁨을 전하는 공방");
        assertThat(versionRows("BRAND_FIRST_DOCUMENT").getFirst()).as("v1 unchanged").isEqualTo(v1);
        assertThat(body(results("?resultSource=BRAND_FIRST_DOCUMENT"))).as("re-read").isEqualTo(list.toString());
    }

    @Test void aFailedRecordIsAnErrorAndRollsTheApprovalBack() throws Exception {
        List<String> c = directionBundle("작은 기쁨을 전하는 공방", "b", "c");
        select(c.get(0));
        String shown = itemVersion();
        jdbc.update("INSERT INTO content_document (creator_profile_id, document_type, result_source, created_at, updated_at) "
                + "VALUES (1, 'BRAND_DOCUMENT', 'BRAND_FIRST_DOCUMENT', ?, ?)", TS, TS);
        approve(shown).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.data").doesNotExist());
        assertThat(itemVersion()).isEqualTo(shown);
        assertThat(jdbc.queryForObject("SELECT approved_at IS NULL FROM choice_item WHERE item_key = 'DIRECTION'", Boolean.class))
                .isTrue();
        assertThat(data(results("")).get("items")).isEmpty();
    }

    // --- D-CP-01 / D-CP-02 + D-RS-01 ---------------------------------------------------------------------

    @Test void summaryBuildAcceptRecheckAndIndependenceOverHttp() throws Exception {
        accept("PRODUCTS", "0", "a".repeat(64)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CHECKPOINT_NOT_BUILT"));
        build("START").andExpect(status().is(422)).andExpect(jsonPath("$.error.code").value("STAGE_NOT_READY"))
                .andExpect(jsonPath("$.error.details.stageKey").value("START"));

        JsonNode built = data(build("ABOUT").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.checkpoint.status").value("READY")));
        String hash = built.get("checkpoint").get("inputHash").asString();
        build("ABOUT").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checkpoint.version").value(built.get("checkpoint").get("version").asString()));

        String shown = checkpointVersion("ABOUT");
        JsonNode accepted = data(accept("ABOUT", shown, hash).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checkpoint.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.result.resultSource").value("CHECKPOINT_ABOUT"))
                .andExpect(jsonPath("$.data.result.title").value("작가님 소개 정리 문서"))
                .andExpect(jsonPath("$.data.result.version").value(1)));
        String v1 = accepted.get("result").get("resultId").asString();
        accept("ABOUT", shown, hash).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result.resultId").value(v1));      // resend with the old version: 200
        assertThat(versionRows("CHECKPOINT_ABOUT")).hasSize(1);

        String profileVersion = jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM creator_profile", String.class);
        authed(patch("/api/creator-profile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + profileVersion + "\",\"workshopName\":\"노을공방\"}"))
                .andExpect(status().isOk());
        JsonNode changed = JSON.readTree(accept("ABOUT", checkpointVersion("ABOUT"), hash)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CHECKPOINT_INPUT_CHANGED"))
                .andReturn().getResponse().getContentAsString());
        String current = changed.get("error").get("details").get("currentInputHash").asString();
        assertThat(current).isNotEqualTo(hash);

        build("ABOUT").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checkpoint.status").value("READY"))
                .andExpect(jsonPath("$.data.checkpoint.inputHash").value(current))
                .andExpect(jsonPath("$.data.checkpoint.acceptedResultId").value(org.hamcrest.Matchers.nullValue()));
        accept("ABOUT", checkpointVersion("ABOUT"), current).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result.version").value(2));

        JsonNode stage = data(results("?documentType=STAGE_SUMMARY"));
        assertThat(stage.get("totalElements").asString()).isEqualTo("2");
        assertThat(stage.get("items").valueStream().map(n -> n.get("body").asString()).toList())
                .satisfiesExactly(b -> assertThat(b).contains("공방·브랜드: 새벽공방"),
                        b -> assertThat(b).contains("공방·브랜드: 노을공방"));
        assertThat(data(results("?resultSource=CHECKPOINT_START")).get("items")).as("other stages untouched").isEmpty();
        JsonNode boundary = data(results("?documentType=STAGE_SUMMARY&page=21474836&size=100"));
        assertThat(boundary.get("items")).as("largest supported offset").isEmpty();
        assertThat(boundary.get("totalElements").asString()).isEqualTo("2");
        assertThat(boundary.get("hasNext").asBoolean()).isFalse();
        authed(get("/api/results?documentType=STAGE_SUMMARY&page=21474837&size=100"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.error.details").isEmpty())
                .andExpect(jsonPath("$.data").doesNotExist());
        assertThat(data(results("?documentType=STAGE_SUMMARY")).get("totalElements").asString()).isEqualTo("2");
        assertThat(versionRows("CHECKPOINT_ABOUT").getFirst().get("body")).asString().contains("새벽공방");
    }

    @Test void requestErrorsOverTheRealStack() throws Exception {
        build("about").andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        authed(post(CHECKPOINTS + "ABOUT/build").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        accept("ABOUT", "0", "NOT-A-HASH").andExpect(status().is(422))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("inputHash"));
        authed(get("/api/results?size=0")).andExpect(status().is(422));
        authed(get("/api/results?documentType=PRODUCT_DESCRIPTION")).andExpect(status().isBadRequest());
        // AUTH-FINAL: 등록되지 않은 메서드는 로그인한 요청도 인증 체인에서 403 OWNERSHIP_CHECK_REQUIRED다(전에는 404).
        authed(get(CHECKPOINTS + "ABOUT/build")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("OWNERSHIP_CHECK_REQUIRED"));
        authed(post("/api/results").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("OWNERSHIP_CHECK_REQUIRED"));
        results("").andExpect(jsonPath("$.data.items").isEmpty()).andExpect(jsonPath("$.data.totalElements").value("0"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM onboarding_checkpoint WHERE built_at IS NOT NULL", Integer.class))
                .as("rejected requests wrote nothing").isZero();
    }
}
