package com.axcoaching.backend.onboarding.controller;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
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
 * D-ST-01 end to end: HTTP (filter → strict converter → controller → error handler) → service → DIRECTION
 * release → isolated MySQL ({@code ax_coaching_isolated_test}, run with {@code integrationTest}). Candidate
 * bundles are inserted with SQL; selection, per-candidate edit and approval of DIRECTION go through the real
 * D-CH-03/04/05 API, so the approval also has its real result version (BRAND_FIRST_DOCUMENT). Every saved
 * state is re-read with SQL and compared with the response.
 *
 * <p>Each test starts from freshly initialized rows (ABOUT filled so DIRECTION can be approved) and leaves the
 * schema re-initialized.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class StoryAnswerApiMysqlTest {
    private static final String TS = "2026-11-24 13:00:00.000000";
    private static final String STORY = "/api/onboarding/story-answers/";
    private static final String ITEMS = "/api/onboarding/choice-items/";
    private static final String UTC = "'%Y-%m-%dT%H:%i:%s.%fZ'";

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

    private int jobs;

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

    /** A current bundle (generation 1) of {@code itemKey} inserted with SQL; returns the candidate IDs. */
    private List<String> bundle(String itemKey, String purpose) {
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider, "
                + "model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, ?, ?, REPEAT('a', 64), "
                + "'{}', 'depth-template-v1', 'mock', 'depth-template-v1', 'SUCCEEDED', ?, ?, ?, ?)",
                purpose, "story-api-job-" + String.format("%04d", ++jobs), TS, TS, TS, TS);
        long job = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        long item = jdbc.queryForObject("SELECT choice_item_id FROM choice_item WHERE item_key = ?", Long.class, itemKey);
        for (int no = 0; no < 3; no++) {
            jdbc.update("INSERT INTO choice_candidate (choice_item_id, generation_no, candidate_no, title, original_text, "
                    + "ai_job_id, created_at) VALUES (?, 1, ?, ?, ?, ?, ?)", item, no, "후보 " + no,
                    itemKey + " 문장 " + no, job, TS);
        }
        jdbc.update("UPDATE choice_item SET current_generation_no = 1, basis_hash = REPEAT('e', 64) WHERE choice_item_id = ?", item);
        return jdbc.queryForList("SELECT CAST(choice_candidate_id AS CHAR) FROM choice_candidate WHERE choice_item_id = ? "
                + "ORDER BY candidate_no", String.class, item);
    }

    private String itemVersion(String itemKey) {
        return jdbc.queryForObject("SELECT CAST(version AS CHAR) FROM choice_item WHERE item_key = ?", String.class, itemKey);
    }

    private ResultActions select(String candidateId) throws Exception {
        return json(put(ITEMS + "DIRECTION/selection"),
                "{\"expectedVersion\":\"" + itemVersion("DIRECTION") + "\",\"candidateId\":\"" + candidateId + "\"}");
    }

    private ResultActions approve() throws Exception {
        return json(post(ITEMS + "DIRECTION/approval"), "{\"expectedVersion\":\"" + itemVersion("DIRECTION") + "\"}");
    }

    /** DIRECTION approved through the API: candidate 1 selected, its text edited, then approved (v1 result). */
    private List<String> approvedDirection() throws Exception {
        List<String> c = bundle("DIRECTION", "ONBOARDING_DIRECTION");
        select(c.get(0)).andExpect(status().isOk());
        json(put(ITEMS + "DIRECTION/candidates/" + c.get(0) + "/edit"),
                "{\"expectedVersion\":\"" + itemVersion("DIRECTION") + "\",\"editedText\":\"버려지지 않는 편집\"}")
                .andExpect(status().isOk());
        select(c.get(1)).andExpect(status().isOk());
        json(put(ITEMS + "DIRECTION/candidates/" + c.get(1) + "/edit"),
                "{\"expectedVersion\":\"" + itemVersion("DIRECTION") + "\",\"editedText\":\"고쳐 쓴 첫 방향\"}")
                .andExpect(status().isOk());
        approve().andExpect(status().isOk()).andExpect(jsonPath("$.data.results[0].resultSource").value("BRAND_FIRST_DOCUMENT"));
        assertThat(direction().get("approved_at")).isNotNull();
        return c;
    }

    private ResultActions json(MockHttpServletRequestBuilder request, String body) throws Exception {
        return authed(request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions patchAnswer(String key, String body) throws Exception {
        return json(patch(STORY + key), body);
    }

    private JsonNode data(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }

    private Map<String, Object> direction() {
        return jdbc.queryForMap("SELECT * FROM choice_item WHERE item_key = 'DIRECTION'");
    }

    private Map<String, Object> answer(String key) {
        return jdbc.queryForMap("SELECT * FROM story_answer WHERE question_key = ?", key);
    }

    /** Every row the D-ST-01 release must leave alone (all but the DIRECTION item and the answers). */
    private Map<String, List<Map<String, Object>>> untouched() {
        return Map.of(
                "otherItems", jdbc.queryForList("SELECT * FROM choice_item WHERE item_key <> 'DIRECTION' ORDER BY choice_item_id"),
                "candidates", jdbc.queryForList("SELECT * FROM choice_candidate ORDER BY choice_candidate_id"),
                "documents", jdbc.queryForList("SELECT * FROM content_document ORDER BY content_document_id"),
                "revisions", jdbc.queryForList("SELECT * FROM content_revision ORDER BY content_revision_id"),
                "checkpoints", jdbc.queryForList("SELECT * FROM onboarding_checkpoint ORDER BY onboarding_checkpoint_id"),
                "jobs", jdbc.queryForList("SELECT * FROM ai_job ORDER BY ai_job_id"),
                "root", jdbc.queryForList("SELECT * FROM onboarding_progress"),
                "profile", jdbc.queryForList("SELECT * FROM creator_profile"));
    }

    private List<Map<String, Object>> answers() {
        return jdbc.queryForList("SELECT * FROM story_answer ORDER BY sort_order");
    }

    // --- 1, 6, 7: release, preservation, response = database --------------------------------------------

    @Test void answerChangeReleasesDirectionKeepsEverythingElseAndTheResponseMatchesTheDatabase() throws Exception {
        List<String> c = approvedDirection();
        // Another item in an approved state, and the first DIRECTION result version, must survive untouched.
        List<String> brand = bundle("BRAND_MISSION", "BRAND_LAYER");
        jdbc.update("UPDATE choice_item SET selected_candidate_id = ?, approved_at = ? WHERE item_key = 'BRAND_MISSION'",
                Long.parseLong(brand.get(2)), TS);
        var before = direction();
        var keep = untouched();

        var result = patchAnswer("ORIGIN", "{\"expectedVersion\":\"0\",\"answerText\":\"처음 배운 날이에요\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andExpect(jsonPath("$.data.status").doesNotExist());
        JsonNode data = data(result);

        var after = direction();
        assertThat(after.get("approved_at")).isNull();
        assertThat(after.get("version")).isEqualTo((Long) before.get("version") + 1);
        for (String column : new String[]{"selected_candidate_id", "current_generation_no", "basis_hash",
                "pending_ai_job_id", "created_at"}) {
            assertThat(after.get(column)).as(column).isEqualTo(before.get(column));
        }
        assertThat(untouched()).as("other items, candidates/edits, result versions, summaries, jobs").isEqualTo(keep);

        JsonNode item = data.get("directionItem");
        assertThat(item.get("choiceItemId").asString()).isEqualTo(String.valueOf(after.get("choice_item_id")));
        assertThat(item.get("itemKey").asString()).isEqualTo("DIRECTION");
        assertThat(item.get("version").asString()).isEqualTo(String.valueOf(after.get("version")));
        assertThat(item.get("approved").asBoolean()).isFalse();
        assertThat(item.get("approvedAt").isNull()).isTrue();
        assertThat(item.get("selectedCandidateId").asString()).isEqualTo(c.get(1));
        assertThat(item.get("generationNo").asInt()).isEqualTo(1);
        assertThat(item.get("text").asString()).as("the kept edit of the selected candidate").isEqualTo("고쳐 쓴 첫 방향");
        assertThat(item.get("candidates")).hasSize(3);
        assertThat(item.get("candidates").get(0).get("editedText").asString()).isEqualTo("버려지지 않는 편집");
        assertThat(item.get("candidatesStale").asBoolean()).as("basis changed with the answer").isTrue();
        assertThat(item.get("pendingAiJobId").isNull()).isTrue();
        assertThat(item.get("updatedAt").asString()).isEqualTo(jdbc.queryForObject(
                "SELECT DATE_FORMAT(updated_at, " + UTC + ") FROM choice_item WHERE item_key = 'DIRECTION'", String.class));

        JsonNode story = data.get("storyAnswer");
        var saved = answer("ORIGIN");
        assertThat(saved).containsEntry("answer_text", "처음 배운 날이에요").containsEntry("version", 1L);
        assertThat(story.get("storyAnswerId").asString()).isEqualTo(String.valueOf(saved.get("story_answer_id")));
        assertThat(story.get("version").asString()).isEqualTo("1");
        assertThat(story.get("valid").asBoolean()).isTrue();
        assertThat(story.get("updatedAt").asString()).isEqualTo(jdbc.queryForObject(
                "SELECT DATE_FORMAT(updated_at, " + UTC + ") FROM story_answer WHERE question_key = 'ORIGIN'", String.class));

        // The released approval can be given again; the earlier result version is still v1.
        approve().andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_revision", Integer.class)).isEqualTo(1);
    }

    @Test void detailTextAndSkipChangesAlsoRelease() throws Exception {
        approvedDirection();
        data(patchAnswer("IMPRESSION", "{\"expectedVersion\":\"0\",\"detailText\":\"보충 설명\"}").andExpect(status().isOk()));
        assertThat(direction().get("approved_at")).isNull();

        approve().andExpect(status().isOk());
        JsonNode skipped = data(patchAnswer("MONTHLY_GOAL", "{\"expectedVersion\":\"0\",\"skipped\":true}")
                .andExpect(status().isOk()));
        assertThat(skipped.get("directionItem").isNull()).isFalse();
        assertThat(direction().get("approved_at")).isNull();
    }

    // --- 2: same values ----------------------------------------------------------------------------------

    @Test void sameValuesAreANoOpThatKeepsTheApprovalAndWritesNothing() throws Exception {
        patchAnswer("PRINCIPLE", "{\"expectedVersion\":\"0\",\"answerText\":\"끝까지 손으로 다듬어요\",\"detailText\":\"마감\"}")
                .andExpect(status().isOk());
        approvedDirection();
        var directionBefore = direction();
        var answersBefore = answers();
        var keep = untouched();

        for (String body : new String[]{
                "{\"expectedVersion\":\"1\",\"answerText\":\"끝까지 손으로 다듬어요\"}",
                "{\"expectedVersion\":\"1\",\"answerText\":\"끝까지 손으로 다듬어요\",\"detailText\":\"마감\",\"skipped\":false}",
                "{\"expectedVersion\":\"1\",\"skipped\":false}"}) {
            JsonNode data = data(patchAnswer("PRINCIPLE", body).andExpect(status().isOk()));
            assertThat(data.get("directionItem").isNull()).as(body).isTrue();
            assertThat(data.get("storyAnswer").get("version").asString()).isEqualTo("1");
        }
        assertThat(answers()).as("no-op: version and updated_at unchanged").isEqualTo(answersBefore);
        assertThat(direction()).as("approval and item version unchanged").isEqualTo(directionBefore);
        assertThat(untouched()).isEqualTo(keep);
    }

    // --- 3: nothing approved -----------------------------------------------------------------------------

    @Test void unapprovedDirectionIsNeverWritten() throws Exception {
        var neverGenerated = direction();
        JsonNode first = data(patchAnswer("ORIGIN", "{\"expectedVersion\":\"0\",\"answerText\":\"처음 배운 날이에요\"}")
                .andExpect(status().isOk()));
        assertThat(first.get("directionItem").isNull()).isTrue();
        assertThat(direction()).as("no bundle, no approval: untouched").isEqualTo(neverGenerated);

        List<String> c = bundle("DIRECTION", "ONBOARDING_DIRECTION");
        select(c.get(2)).andExpect(status().isOk());
        var selectedOnly = direction();
        JsonNode second = data(patchAnswer("ORIGIN", "{\"expectedVersion\":\"1\",\"skipped\":true}")
                .andExpect(status().isOk()));
        assertThat(second.get("directionItem").isNull()).isTrue();
        assertThat(direction()).as("selected but not approved: untouched").isEqualTo(selectedOnly);
        assertThat(answer("ORIGIN")).containsEntry("version", 2L).containsEntry("skipped", true);
    }

    // --- 4, 5: conflict and failure roll everything back --------------------------------------------------

    @Test void versionConflictIs409AndChangesNothing() throws Exception {
        approvedDirection();
        var answersBefore = answers();
        var directionBefore = direction();
        patchAnswer("CUSTOMER", "{\"expectedVersion\":\"5\",\"answerText\":\"선물하는 분들이에요\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"))
                .andExpect(jsonPath("$.error.details.resourceType").value("STORY_ANSWER"))
                .andExpect(jsonPath("$.error.details.currentVersion").value("0"));
        assertThat(answers()).isEqualTo(answersBefore);
        assertThat(direction()).isEqualTo(directionBefore);

        // A resend of an applied request carries the old version: 409, released only once.
        String request = "{\"expectedVersion\":\"0\",\"answerText\":\"선물하는 분들이에요\"}";
        patchAnswer("CUSTOMER", request).andExpect(status().isOk());
        var released = direction();
        patchAnswer("CUSTOMER", request).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.details.currentVersion").value("1"));
        assertThat(direction()).isEqualTo(released);
        assertThat(answer("CUSTOMER").get("version")).isEqualTo(1L);
    }

    @Test void failingReleaseRollsBackTheAnswerChange() throws Exception {
        patchAnswer("ORIGIN", "{\"expectedVersion\":\"0\",\"answerText\":\"처음 배운 날이에요\"}").andExpect(status().isOk());
        var answersBefore = answers();
        jdbc.update("DELETE FROM choice_item WHERE item_key = 'DIRECTION'");

        patchAnswer("ORIGIN", "{\"expectedVersion\":\"1\",\"answerText\":\"저장되면 안 되는 답\",\"skipped\":true}")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"));
        assertThat(answers()).as("the flushed answer change was rolled back with the failed release").isEqualTo(answersBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM choice_item", Integer.class)).isEqualTo(12);

        // A no-op never reaches the release, so it still answers 200 without the DIRECTION row.
        patchAnswer("ORIGIN", "{\"expectedVersion\":\"1\",\"answerText\":\"처음 배운 날이에요\"}").andExpect(status().isOk());
    }

    // --- 8: invalid HTTP requests --------------------------------------------------------------------------

    @Test void invalidRequestsAre400Or422AndChangeNothing() throws Exception {
        approvedDirection();
        var answersBefore = answers();
        var directionBefore = direction();
        for (String body : new String[]{"{", "[]", "{\"expectedVersion\":0,\"skipped\":true}",
                "{\"expectedVersion\":\"0\",\"skipped\":\"true\"}", "{\"expectedVersion\":\"0\",\"version\":\"0\",\"skipped\":true}",
                "{\"expectedVersion\":\"0\",\"answerText\":\"a\",\"answerText\":\"b\"}"}) {
            patchAnswer("ORIGIN", body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        }
        patchAnswer("origin", "{\"expectedVersion\":\"0\",\"skipped\":true}").andExpect(status().isBadRequest());
        patchAnswer("ORIGIN", "{\"expectedVersion\":\"0\"}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("EMPTY_PATCH"));
        patchAnswer("ORIGIN", "{\"skipped\":true}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("expectedVersion"));
        patchAnswer("MONTHLY_GOAL", "{\"expectedVersion\":\"0\",\"answerText\":\"서른\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("answerText"));
        patchAnswer("ORIGIN", "{\"expectedVersion\":\"0\",\"answerText\":\"" + "가".repeat(5_001) + "\"}")
                .andExpect(status().isUnprocessableContent());
        authed(patch(STORY + "ORIGIN").contentType(MediaType.TEXT_PLAIN).content("{}"))
                .andExpect(status().isUnsupportedMediaType());
        assertThat(answers()).isEqualTo(answersBefore);
        assertThat(direction()).isEqualTo(directionBefore);
    }

    // --- 9: D-ST-02/03 regression -----------------------------------------------------------------------

    @Test void summaryAndFollowupNeverReleaseAndSummaryBecomesStaleAfterAPatch() throws Exception {
        patchAnswer("ORIGIN", "{\"expectedVersion\":\"0\",\"answerText\":\"처음 배운 날이에요\",\"detailText\":\"할머니 공방\"}")
                .andExpect(status().isOk());
        approvedDirection();
        var directionBefore = direction();
        JsonNode summary = data(json(post(STORY + "ORIGIN/summary"), "{\"expectedVersion\":\"1\"}").andExpect(status().isOk()));
        assertThat(summary.get("summaryText").asString()).isEqualTo("처음 배운 날이에요\n할머니 공방");
        assertThat(summary.get("summaryCurrent").asBoolean()).isTrue();
        data(json(post(STORY + "ORIGIN/followup"), "{\"expectedVersion\":\"2\"}").andExpect(status().isOk()));
        assertThat(direction()).isEqualTo(directionBefore);

        JsonNode changed = data(patchAnswer("ORIGIN", "{\"expectedVersion\":\"3\",\"detailText\":\"첫 작품\"}")
                .andExpect(status().isOk()));
        assertThat(changed.get("storyAnswer").get("summaryText").asString()).isEqualTo("처음 배운 날이에요\n할머니 공방");
        assertThat(changed.get("storyAnswer").get("summaryCurrent").asBoolean()).isFalse();
        assertThat(changed.get("storyAnswer").get("followupText").isNull()).isFalse();
        assertThat(changed.get("directionItem").get("approved").asBoolean()).isFalse();
    }

    // --- 10: concurrency ---------------------------------------------------------------------------------

    private List<MockHttpServletResponse> concurrently(List<Callable<ResultActions>> requests) throws Exception {
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(requests.size());
        try {
            List<Future<ResultActions>> futures = new ArrayList<>();
            for (var request : requests) {
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return request.call();
                }));
            }
            start.countDown();
            List<MockHttpServletResponse> responses = new ArrayList<>();
            for (var future : futures) responses.add(future.get(60, TimeUnit.SECONDS).andReturn().getResponse());
            return responses;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void concurrentChangesOfDifferentAnswersBothSaveAndReleaseExactlyOnce() throws Exception {
        approvedDirection();
        long version = (Long) direction().get("version");
        var responses = concurrently(List.of(
                () -> patchAnswer("ORIGIN", "{\"expectedVersion\":\"0\",\"answerText\":\"첫째 탭의 답변\"}"),
                () -> patchAnswer("PRINCIPLE", "{\"expectedVersion\":\"0\",\"answerText\":\"둘째 탭의 답변\"}")));
        int released = 0;
        for (var response : responses) {
            assertThat(response.getStatus()).isEqualTo(200);
            if (!mapper.readTree(response.getContentAsString()).get("data").get("directionItem").isNull()) released++;
        }
        assertThat(released).as("serialized by the root lock: only the first sees an approval").isEqualTo(1);
        assertThat(direction()).containsEntry("approved_at", null).containsEntry("version", version + 1);
        assertThat(answer("ORIGIN")).containsEntry("version", 1L);
        assertThat(answer("PRINCIPLE")).containsEntry("version", 1L);
    }

    @Test void concurrentAnswerChangeAndDirectionApprovalSerializeWithoutDeadlock() throws Exception {
        for (int round = 0; round < 6; round++) {
            freshRows();
            List<String> c = bundle("DIRECTION", "ONBOARDING_DIRECTION");
            select(c.get(0)).andExpect(status().isOk());
            String itemVersion = itemVersion("DIRECTION");
            var responses = concurrently(List.of(
                    () -> patchAnswer("ORIGIN", "{\"expectedVersion\":\"0\",\"answerText\":\"동시에 바꾼 답변이에요\"}"),
                    () -> json(post(ITEMS + "DIRECTION/approval"), "{\"expectedVersion\":\"" + itemVersion + "\"}")));
            var patchResponse = responses.get(0);
            var approval = responses.get(1);
            assertThat(patchResponse.getStatus()).as("round " + round).isEqualTo(200);
            assertThat(approval.getStatus()).as("round " + round + ": never a lock timeout or deadlock").isEqualTo(200);
            boolean released = !mapper.readTree(patchResponse.getContentAsString()).get("data").get("directionItem").isNull();
            // Either order is a valid serial order: approve → change (released) or change → approve (approved).
            assertThat(direction().get("approved_at") == null).as("round " + round).isEqualTo(released);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_revision", Integer.class))
                    .as("the approval's result version is kept either way").isEqualTo(1);
            assertThat(answer("ORIGIN")).containsEntry("version", 1L);
        }
    }

    @Test void concurrentAnswerChangeAndSelectionNeverLeaveAnApprovalBehind() throws Exception {
        for (int round = 0; round < 6; round++) {
            freshRows();
            approvedDirection();
            List<String> c = jdbc.queryForList("SELECT CAST(choice_candidate_id AS CHAR) FROM choice_candidate "
                    + "ORDER BY candidate_no", String.class);
            String itemVersion = itemVersion("DIRECTION");
            var responses = concurrently(List.of(
                    () -> patchAnswer("CUSTOMER", "{\"expectedVersion\":\"0\",\"answerText\":\"선물하는 분들이에요\"}"),
                    () -> json(put(ITEMS + "DIRECTION/selection"),
                            "{\"expectedVersion\":\"" + itemVersion + "\",\"candidateId\":\"" + c.get(2) + "\"}")));
            assertThat(responses.get(0).getStatus()).as("round " + round).isEqualTo(200);
            assertThat(responses.get(1).getStatus()).as("round " + round + ": 200, or 409 if the release came first")
                    .isIn(200, 409);
            assertThat(direction().get("approved_at")).as("round " + round).isNull();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_revision", Integer.class)).isEqualTo(1);
        }
    }
}
