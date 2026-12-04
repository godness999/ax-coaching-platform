package com.axcoaching.backend.onboarding.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.service.ChoiceInputReader;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.RequestBuilder;

/**
 * Full stack (servlet filter → controller → service → MySQL) for D-ON-01 against the isolated
 * {@code ax_coaching_isolated_test} schema; run with {@code integrationTest}. Every write goes through its HTTP API
 * with the versions D-ON-01 returned (as the frontend will), and each write response is compared with what D-ON-01
 * reads back afterwards. Candidate bundles are inserted with SQL (as in the service tests: the mock AI rate limit
 * would not allow 13 generations) with the real current basis hash. Rows are reset by DELETE + the real startup
 * initializers.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class OnboardingStateApiMysqlTest {
    private static final String PATH = "/api/onboarding";
    private static final String TS = "2026-11-24 11:00:00.000000";
    private static final AtomicInteger KEYS = new AtomicInteger();
    private static final List<String> TABLES = List.of("creator_profile", "onboarding_progress", "story_answer",
            "ai_job", "choice_item", "choice_candidate", "onboarding_checkpoint", "product", "product_image",
            "product_image_original", "work_project", "content_document", "content_revision");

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
    @Autowired TransactionTemplate tx;
    @Autowired ChoiceInputReader inputs;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        loginAsProfileOne();
    }

    @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ---- HTTP helpers ----

    private JsonNode data(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }

    private JsonNode state() throws Exception {
        return data(authed(get(PATH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.replayed").value(false)));
    }

    private ResultActions json(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               String body) throws Exception {
        return authed(request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode ok(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                        String body) throws Exception {
        return data(json(request, body).andExpect(status().isOk()));
    }

    private static JsonNode item(JsonNode state, ChoiceItemKey key) {
        return state.get("choiceItems").get(key.ordinal());
    }

    private static JsonNode summary(JsonNode state, CheckpointStage stage) {
        return state.get("checkpoints").get(stage.ordinal());
    }

    private static void assertBlocked(JsonNode state, CheckpointStage stage, String reason) {
        assertThat(state.get("status").get("complete").asBoolean()).isFalse();
        assertThat(state.get("status").get("firstBlocked").get("stageKey").asString()).isEqualTo(stage.name());
        assertThat(state.get("status").get("firstBlocked").get("reason").asString()).isEqualTo(reason);
    }

    private Map<String, List<Map<String, Object>>> snapshot() {
        var all = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (String table : TABLES) all.put(table, jdbc.queryForList("SELECT * FROM " + table));
        return all;
    }

    // ---- flow helpers ----

    /** A current bundle (generation 1) with the real current basis hash; returns the first candidate's ID. */
    private long bundle(ChoiceItemKey key, String text) {
        String purpose = switch (key.getGroup()) {
            case DIRECTION -> "ONBOARDING_DIRECTION";
            case BRAND -> "BRAND_LAYER";
            case DESIGN -> "DESIGN_ITEM";
        };
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider, "
                + "model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, ?, ?, REPEAT('a', 64), '{}', "
                + "'depth-template-v1', 'mock', 'depth-template-v1', 'SUCCEEDED', ?, ?, ?, ?)",
                purpose, "state-api-job-" + KEYS.incrementAndGet(), TS, TS, TS, TS);
        long job = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        long itemId = jdbc.queryForObject("SELECT choice_item_id FROM choice_item WHERE item_key = ?", Long.class, key.name());
        long first = 0;
        for (int no = 0; no < 3; no++) {
            String attributes = key == ChoiceItemKey.DESIGN_PALETTE ? "{\"swatches\": [\"#111111\", \"#EEEEEE\"]}" : null;
            jdbc.update("INSERT INTO choice_candidate (choice_item_id, generation_no, candidate_no, title, original_text, "
                    + "attributes, ai_job_id, created_at) VALUES (?, 1, ?, ?, ?, ?, ?, ?)",
                    itemId, no, "후보 " + no, no == 0 ? text : text + " 다른 안 " + no, attributes, job, TS);
            if (no == 0) first = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        }
        String basis = tx.execute(status -> inputs.read(1L).inputs().basisHash(key));
        jdbc.update("UPDATE choice_item SET current_generation_no = 1, basis_hash = ? WHERE choice_item_id = ?", basis, itemId);
        return first;
    }

    /** PUT selection then POST approval, each with the item version D-ON-01 shows at that moment. */
    private void selectAndApprove(ChoiceItemKey key, long candidateId) throws Exception {
        String base = PATH + "/choice-items/" + key.name();
        ok(put(base + "/selection"), "{\"expectedVersion\":\"" + item(state(), key).get("version").asString()
                + "\",\"candidateId\":\"" + candidateId + "\"}");
        ok(post(base + "/approval"), "{\"expectedVersion\":\"" + item(state(), key).get("version").asString() + "\"}");
    }

    /** POST build (no body) then POST acceptance with the built hash and the summary version. */
    private void buildAndAccept(CheckpointStage stage) throws Exception {
        String base = PATH + "/checkpoints/" + stage.name();
        JsonNode built = data(authed(post(base + "/build")).andExpect(status().isOk())).get("checkpoint");
        ok(post(base + "/acceptance"), "{\"expectedVersion\":\"" + built.get("version").asString()
                + "\",\"inputHash\":\"" + built.get("inputHash").asString() + "\"}");
    }

    private JsonNode createProduct(String key, String body) throws Exception {
        return data(json(post("/api/products").header("Idempotency-Key", key), body).andExpect(status().isCreated()));
    }

    /** Profile, an answer, DIRECTION, 7 brand items, a ready product, 5 design items and 5 summaries over HTTP. */
    private void completeOverHttp() throws Exception {
        ok(patch("/api/creator-profile"), "{\"expectedVersion\":\"0\",\"creatorName\":\"예시 작가\",\"workField\":\"도자\","
                + "\"workshopName\":\"새벽공방\"}");
        ok(patch(PATH + "/story-answers/ORIGIN"), "{\"expectedVersion\":\"0\",\"answerText\":\"처음 흙을 만진 날이에요\"}");
        selectAndApprove(ChoiceItemKey.DIRECTION, bundle(ChoiceItemKey.DIRECTION, "작은 기쁨을 전하는 공방"));
        for (ChoiceItemKey key : keys(ChoiceItemGroup.BRAND)) {
            selectAndApprove(key, bundle(key, "브랜드 영역 " + key.getSortOrder() + " 문장"));
        }
        createProduct("state-api-product-0001", "{\"name\":\"유기 그릇\",\"material\":\"놋쇠\",\"price\":\"120000\"}");
        for (ChoiceItemKey key : keys(ChoiceItemGroup.DESIGN)) {
            selectAndApprove(key, bundle(key, "디자인 " + key.getSortOrder() + " 문장"));
        }
        for (CheckpointStage stage : CheckpointStage.values()) buildAndAccept(stage);
    }

    private static List<ChoiceItemKey> keys(ChoiceItemGroup group) {
        return Arrays.stream(ChoiceItemKey.values()).filter(k -> k.getGroup() == group).toList();
    }

    /** Latest version per source from D-RS-01. */
    private Map<String, JsonNode> latestResults() throws Exception {
        JsonNode page = data(authed(get("/api/results?size=100")).andExpect(status().isOk()));
        Map<String, JsonNode> latest = new HashMap<>();
        for (JsonNode version : page.get("items")) {
            latest.merge(version.get("resultSource").asString(), version,
                    (a, b) -> a.get("version").asInt() >= b.get("version").asInt() ? a : b);
        }
        return latest;
    }

    // ---- tests ----

    /** New user: 200 empty state (not an error), ABOUT NOT_READY; repeated GETs are identical and change no row. */
    @Test void newUserGetsTheEmptyStateAndGetChangesNothing() throws Exception {
        var before = snapshot();
        authed(get(PATH)).andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.data.progress.lastQuestionPath").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.storyAnswers.length()").value(5))
                .andExpect(jsonPath("$.data.choiceItems.length()").value(13))
                .andExpect(jsonPath("$.data.checkpoints.length()").value(5))
                .andExpect(jsonPath("$.data.products.length()").value(0))
                .andExpect(jsonPath("$.data.resultHeads.length()").value(0))
                .andExpect(jsonPath("$.data.status.complete").value(false))
                .andExpect(jsonPath("$.data.status.firstBlocked.stageKey").value("ABOUT"))
                .andExpect(jsonPath("$.data.status.firstBlocked.reason").value("NOT_READY"));
        assertThat(state()).isEqualTo(state());
        assertThat(snapshot()).as("GET changes no row").isEqualTo(before);
    }

    /** Missing or partial startup rows: 503 INITIALIZATION_REQUIRED (not a new user), and GET creates nothing. */
    @Test void missingStartupRowsAre503AndGetCreatesNothing() throws Exception {
        IsolatedRows.deleteOnboarding(jdbc);
        authed(get(PATH)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"))
                .andExpect(jsonPath("$.data").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM onboarding_progress", Integer.class)).isZero();

        resetToStartupRows();
        jdbc.update("DELETE FROM onboarding_checkpoint WHERE stage_key = 'PRODUCTS'");
        var before = snapshot();
        authed(get(PATH)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"));
        assertThat(snapshot()).isEqualTo(before);
    }

    /** Each write API's committed response is exactly what D-ON-01 reads back; a replayed creation adds nothing. */
    @Test void writeResponsesAreReadBackUnchanged() throws Exception {
        JsonNode profile = ok(patch("/api/creator-profile"),
                "{\"expectedVersion\":\"0\",\"creatorName\":\"예시 작가\",\"workField\":\"도자\"}");
        JsonNode progress = ok(put(PATH + "/progress"), "{\"lastQuestionPath\":\"/questions/brand?item=2&view=choose\","
                + "\"positions\":{\"BRAND\":\"?item=2&view=choose\"},\"brandIntroSeen\":true}");
        JsonNode answer = ok(patch(PATH + "/story-answers/PRINCIPLE"),
                "{\"expectedVersion\":\"0\",\"answerText\":\"좋은 재료만 고릅니다\",\"detailText\":\"   \"}").get("storyAnswer");
        String body = "{\"name\":\"유기 그릇\",\"material\":\"놋쇠\",\"price\":\"120000\"}";
        JsonNode product = createProduct("state-api-product-0002", body);
        json(post("/api/products").header("Idempotency-Key", "state-api-product-0002"), body)
                .andExpect(status().isOk()).andExpect(jsonPath("$.meta.replayed").value(true));

        JsonNode state = state();
        assertThat(state.get("profile")).isEqualTo(profile);
        assertThat(state.get("progress")).isEqualTo(progress);
        assertThat(state.get("storyAnswers").get(1)).isEqualTo(answer);
        assertThat(answer.get("detailText").isNull()).as("blank-only text stored as null").isTrue();
        assertThat(state.get("products")).hasSize(1);
        assertThat(state.get("products").get(0)).isEqualTo(product);
        assertThat(state.get("primaryProductId")).isEqualTo(product.get("productId"));
        assertBlocked(state, CheckpointStage.ABOUT, "NOT_ACCEPTED");
        assertThat(state.get("status").get("stages").get(3).get("ready").asBoolean()).as("PRODUCTS ready").isTrue();
    }

    /**
     * Not complete → complete over HTTP; an answer change reopens START (DIRECTION released, summary NEEDS_RECHECK,
     * candidates stale, results kept); approving and rechecking again completes it with a new START summary version.
     */
    @Test void completeThenReopenThenRecheckOverHttp() throws Exception {
        completeOverHttp();
        var before = snapshot();
        JsonNode complete = state();
        assertThat(snapshot()).isEqualTo(before);

        assertThat(complete.get("status").get("complete").asBoolean()).isTrue();
        assertThat(complete.get("status").get("firstBlocked").isNull()).isTrue();
        for (JsonNode item : complete.get("choiceItems")) {
            assertThat(item.get("approved").asBoolean()).isTrue();
            assertThat(item.get("candidatesStale").asBoolean()).as(item.get("itemKey").asString()).isFalse();
        }
        Map<String, JsonNode> latest = latestResults();
        assertThat(complete.get("resultHeads")).hasSize(8);
        for (JsonNode head : complete.get("resultHeads")) {
            JsonNode version = latest.get(head.get("resultSource").asString());
            assertThat(head.get("latestResultId")).isEqualTo(version.get("resultId"));
            assertThat(head.get("latestVersion")).isEqualTo(version.get("version"));
            assertThat(head.get("confirmedAt")).isEqualTo(version.get("confirmedAt"));
        }

        // Answer changed after completion.
        String answerVersion = complete.get("storyAnswers").get(0).get("version").asString();
        ok(patch(PATH + "/story-answers/ORIGIN"), "{\"expectedVersion\":\"" + answerVersion
                + "\",\"answerText\":\"처음 흙을 만진 날을 잊지 못해요\"}");
        JsonNode reopened = state();
        assertBlocked(reopened, CheckpointStage.START, "NOT_READY");
        assertThat(item(reopened, ChoiceItemKey.DIRECTION).get("approved").asBoolean()).isFalse();
        assertThat(item(reopened, ChoiceItemKey.DIRECTION).get("candidatesStale").asBoolean()).isTrue();
        assertThat(item(reopened, ChoiceItemKey.DIRECTION).get("text"))
                .isEqualTo(item(complete, ChoiceItemKey.DIRECTION).get("text"));
        assertThat(summary(reopened, CheckpointStage.START).get("status").asString()).isEqualTo("NEEDS_RECHECK");
        assertThat(summary(reopened, CheckpointStage.BRAND).get("status").asString()).isEqualTo("ACCEPTED");
        assertThat(reopened.get("resultHeads")).as("result versions kept").isEqualTo(complete.get("resultHeads"));

        // Approve DIRECTION again (same sentence → no new first-document version) and recheck START.
        ok(post(PATH + "/choice-items/DIRECTION/approval"),
                "{\"expectedVersion\":\"" + item(reopened, ChoiceItemKey.DIRECTION).get("version").asString() + "\"}");
        assertBlocked(state(), CheckpointStage.START, "NOT_ACCEPTED");
        buildAndAccept(CheckpointStage.START);
        JsonNode rechecked = state();
        assertThat(rechecked.get("status").get("complete").asBoolean()).isTrue();
        Map<String, Integer> versions = new HashMap<>();
        for (JsonNode head : rechecked.get("resultHeads")) {
            versions.put(head.get("resultSource").asString(), head.get("latestVersion").asInt());
        }
        assertThat(versions).containsEntry("BRAND_FIRST_DOCUMENT", 1).containsEntry("CHECKPOINT_START", 2)
                .containsEntry("CHECKPOINT_ABOUT", 1);
    }
}
