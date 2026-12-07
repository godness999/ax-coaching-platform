package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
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
 * W1-2-5: EP-WR-06/07/08/10 full stack (servlet filter → controller → service → MySQL) against the isolated
 * {@code ax_coaching_isolated_test} schema only, mock AI provider, no AI call. Work drafts are made ready through
 * the real D-WK-02/04 routes and documents through EP-WR-12; every write is checked by later GETs and the tables.
 * Large concurrent HTTP runs and real lock wait timeouts over HTTP are W1-2-6 (service level: W1-2-4 tests).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionRevisionApiMysqlTest {
    private static final String STAMP = "2026-11-27 00:00:00.000000";
    private static final String UTC = "\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{6}Z";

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
    @Autowired ResultRecorder recorder;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        loginAsProfileOne();
    }

    @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ---- 11.1 / 11.2 write → confirm → edit → confirm again ------------------------------------------------

    @Test void firstWriteConfirmRepeatEditAndConfirmAgain() throws Exception {
        String work = readyWork(product("rev-api-p-0001"), "rev-api-w-000000001");
        String doc = prepare(work);

        authed(get(revisions(doc))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value("0"))
                .andExpect(jsonPath("$.data.size").value(20));

        MvcResult created = save(doc, "0", " 유기 그릇 ", "\n첫 문단\n\n  둘째 문단 ").andExpect(status().isCreated())
                .andExpect(jsonPath("$.meta.replayed").value(false)).andReturn();
        JsonNode first = data(created);
        String v1 = first.get("revision").get("contentRevisionId").asString();
        assertThat(created.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo(revisions(doc) + "/" + v1);
        assertThat(first.get("revision").get("revisionNo").asInt()).isEqualTo(1);
        assertThat(first.get("revision").get("title").asString()).isEqualTo(" 유기 그릇 ");
        assertThat(first.get("revision").get("body").asString()).isEqualTo("\n첫 문단\n\n  둘째 문단 ");
        assertThat(first.get("revision").get("sourceType").asString()).isEqualTo("MANUAL_EDIT");
        assertThat(first.get("revision").get("aiJobId").isNull()).isTrue();
        assertThat(first.get("revision").get("sourceChanged").isNull()).isTrue();
        assertThat(first.get("revision").get("confirmedAt").isNull()).isTrue();
        assertThat(first.get("revision").get("createdAt").asString()).matches(UTC);
        assertThat(first.get("document").get("state").asString()).isEqualTo("DRAFT");
        assertThat(first.get("document").get("version").asString()).isEqualTo("1");

        JsonNode atLocation = data(authed(get(created.getResponse().getHeader(HttpHeaders.LOCATION)))
                .andExpect(status().isOk()).andReturn());
        assertThat(atLocation).as("EP-WR-07 at the Location").isEqualTo(first.get("revision"));
        JsonNode draft = data(authed(get("/api/documents/" + doc)).andExpect(status().isOk()).andReturn());
        assertThat(draft.get("document")).as("EP-WR-03").isEqualTo(first.get("document"));
        assertThat(draft.get("currentRevision")).isEqualTo(first.get("revision"));
        assertThat(draft.get("confirmedRevision").isNull()).isTrue();

        JsonNode confirmed = data(confirm(doc, "1", v1).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.meta.replayed").value(false)).andReturn());
        assertThat(confirmed.get("document").get("state").asString()).isEqualTo("CONFIRMED");
        assertThat(confirmed.get("document").get("version").asString()).isEqualTo("2");
        String confirmedAt = confirmed.get("confirmedRevision").get("confirmedAt").asString();
        assertThat(confirmedAt).matches(UTC);
        assertThat(confirmed.get("currentRevision")).isEqualTo(confirmed.get("confirmedRevision"));
        Map<String, Object> afterConfirm = documentRow(doc);

        for (String expected : new String[] {"2", "1"}) {
            JsonNode repeat = data(confirm(doc, expected, v1).andExpect(status().isOk()).andReturn());
            assertThat(repeat).as("repeat with expectedVersion " + expected).isEqualTo(confirmed);
        }
        assertThat(documentRow(doc)).as("version and updated_at kept").isEqualTo(afterConfirm);

        JsonNode edited = data(save(doc, "2", " 유기 그릇 ", "확정 뒤 고친 본문").andExpect(status().isCreated()).andReturn());
        String v2 = edited.get("revision").get("contentRevisionId").asString();
        assertThat(v2).isNotEqualTo(v1);
        assertThat(edited.get("revision").get("revisionNo").asInt()).isEqualTo(2);
        assertThat(edited.get("document").get("state").asString()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(edited.get("document").get("currentRevisionId").asString()).isEqualTo(v2);
        assertThat(edited.get("document").get("confirmedRevisionId").asString()).isEqualTo(v1);
        JsonNode detail = data(authed(get("/api/documents/" + doc)).andReturn());
        assertThat(detail.get("confirmedRevision").get("body").asString()).isEqualTo("\n첫 문단\n\n  둘째 문단 ");
        assertThat(detail.get("confirmedRevision").get("confirmedAt").asString()).isEqualTo(confirmedAt);

        JsonNode reconfirmed = data(confirm(doc, "3", v2).andExpect(status().isOk()).andReturn());
        assertThat(reconfirmed.get("document").get("confirmedRevisionId").asString()).isEqualTo(v2);
        assertThat(reconfirmed.get("document").get("state").asString()).isEqualTo("CONFIRMED");
        JsonNode past = data(authed(get(revisions(doc) + "/" + v1)).andExpect(status().isOk()).andReturn());
        assertThat(past.get("confirmedAt").asString()).as("past confirmed time kept").isEqualTo(confirmedAt);
        assertThat(past.get("isLatestConfirmed").asBoolean()).isFalse();
        assertThat(past.get("title").asString()).isEqualTo(" 유기 그릇 ");

        JsonNode workDocument = data(authed(get("/api/work-projects/" + work + "/document")).andReturn());
        assertThat(workDocument.get("document")).as("EP-WR-13 shows the same state")
                .isEqualTo(data(authed(get("/api/documents/" + doc)).andReturn()));
    }

    // ---- 11.3 lists ---------------------------------------------------------------------------------------

    @Test void listsPageTheHistoryAndAgreeWithTheDetails() throws Exception {
        long product = product("rev-api-p-0002");
        String doc = prepare(readyWork(product, "rev-api-w-000000002"));
        String other = prepare(readyWork(product, "rev-api-w-000000003"));
        List<String> ids = new ArrayList<>();
        long version = 0;
        for (int i = 1; i <= 5; i++) {
            ids.add(data(save(doc, Long.toString(version++), "제목", "본문 " + i).andExpect(status().isCreated())
                    .andReturn()).get("revision").get("contentRevisionId").asString());
            if (i == 1 || i == 3) confirm(doc, Long.toString(version++), ids.getLast()).andExpect(status().isOk());
        }
        save(other, "0", "제목", "다른 작업의 본문").andExpect(status().isCreated());

        List<String> walked = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            JsonNode slice = data(authed(get(revisions(doc)).param("page", Integer.toString(page)).param("size", "2"))
                    .andExpect(status().isOk()).andReturn());
            assertThat(slice.get("totalElements").asString()).isEqualTo("5");
            assertThat(slice.get("totalPages").asInt()).isEqualTo(3);
            assertThat(slice.get("hasNext").asBoolean()).isEqualTo(page < 2);
            for (JsonNode item : slice.get("items")) {
                walked.add(item.get("contentRevisionId").asString());
                assertThat(item).as("list item = EP-WR-07").isEqualTo(data(authed(
                        get(revisions(doc) + "/" + item.get("contentRevisionId").asString())).andReturn()));
            }
        }
        assertThat(walked).as("revisionNo DESC, no gap or duplicate").isEqualTo(ids.reversed());
        JsonNode beyond = data(authed(get(revisions(doc)).param("page", "9").param("size", "2")).andReturn());
        assertThat(beyond.get("items")).isEmpty();
        assertThat(beyond.get("totalElements").asString()).isEqualTo("5");
        for (String confirmedOnly : new String[] {"false", "true"}) {
            JsonNode boundary = data(authed(get(revisions(doc)).param("page", "21474836").param("size", "100")
                    .param("confirmedOnly", confirmedOnly)).andExpect(status().isOk()).andReturn());
            assertThat(boundary.get("items")).as("largest supported offset, confirmedOnly=" + confirmedOnly).isEmpty();
            assertThat(boundary.get("totalElements").asString()).isEqualTo("true".equals(confirmedOnly) ? "2" : "5");
            assertThat(boundary.get("hasNext").asBoolean()).isFalse();
            error(authed(get(revisions(doc)).param("page", "21474837").param("size", "100")
                    .param("confirmedOnly", confirmedOnly)), 422, "VALIDATION_FAILED")
                    .andExpect(jsonPath("$.error.fieldErrors.length()").value(1))
                    .andExpect(jsonPath("$.error.fieldErrors[0].field").value("page"))
                    .andExpect(jsonPath("$.error.details").isEmpty());
        }
        error(authed(get(revisions(doc)).param("page", "107374183")), 422, "VALIDATION_FAILED")   // default size 20
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("page"));

        JsonNode history = data(authed(get(revisions(doc)).param("confirmedOnly", "true")).andExpect(status().isOk())
                .andReturn());
        assertThat(history.get("totalElements").asString()).isEqualTo("2");
        assertThat(history.get("items")).extracting(n -> n.get("contentRevisionId").asString())
                .as("latest and past confirmed, never-confirmed drafts excluded").containsExactly(ids.get(2), ids.get(0));
        assertThat(history.get("items")).extracting(n -> n.get("isLatestConfirmed").asBoolean()).containsExactly(true, false);
        assertThat(history.get("items")).allSatisfy(n -> assertThat(n.get("confirmedAt").asString()).matches(UTC));
        JsonNode current = data(authed(get(revisions(doc)).param("size", "1")).andReturn()).get("items").get(0);
        assertThat(current.get("isCurrent").asBoolean()).isTrue();
        assertThat(current.get("isLatestConfirmed").asBoolean()).isFalse();

        JsonNode otherList = data(authed(get(revisions(other))).andReturn());
        assertThat(otherList.get("totalElements").asString()).as("same product, other work draft").isEqualTo("1");
        error(authed(get(revisions(other) + "/" + ids.getFirst())), 404, "RESOURCE_NOT_FOUND");
        error(authed(get(revisions(doc)).param("confirmedOnly", "True")), 400, "INVALID_REQUEST");
        error(authed(get(revisions(doc)).param("size", "101")), 422, "VALIDATION_FAILED");
    }

    // ---- 11.4 failures and no-op ------------------------------------------------------------------------------

    @Test void conflictsNoOpAndRejectedConfirmationsLeaveNoPartialChange() throws Exception {
        long product = product("rev-api-p-0003");
        String doc = prepare(readyWork(product, "rev-api-w-000000004"));
        String otherDoc = prepare(readyWork(product, "rev-api-w-000000005"));
        String v1 = revisionId(save(doc, "0", "제목", "본문\n").andExpect(status().isCreated()));
        String foreign = revisionId(save(otherDoc, "0", "제목", "다른 문서").andExpect(status().isCreated()));
        Map<String, Object> before = documentRow(doc);
        List<Map<String, Object>> versions = revisionRows(doc);

        save(doc, "1", "제목", "본문\n").andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.data.revision.contentRevisionId").value(v1))
                .andExpect(jsonPath("$.data.document.version").value("1"))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        error(save(doc, "0", "제목", "새 본문"), 409, "VERSION_CONFLICT")
                .andExpect(jsonPath("$.error.details.resourceType").value("CONTENT_DOCUMENT"))
                .andExpect(jsonPath("$.error.details.resourceId").value(doc))
                .andExpect(jsonPath("$.error.details.currentVersion").value("1"));
        error(save(doc, "0", "제목", "본문\n"), 409, "VERSION_CONFLICT");        // same text, stale version
        error(confirm(doc, "1", foreign), 404, "RESOURCE_NOT_FOUND");
        error(authed(get(revisions(doc) + "/" + foreign)), 404, "RESOURCE_NOT_FOUND");
        error(confirm(doc, "0", v1), 409, "VERSION_CONFLICT");
        assertThat(documentRow(doc)).as("nothing changed by the rejections").isEqualTo(before);
        assertThat(revisionRows(doc)).isEqualTo(versions);

        String v2 = revisionId(save(doc, "1", "제목", "본문").andExpect(status().isCreated()));  // only the line break differs
        error(confirm(doc, "2", v1), 409, "CURRENT_REVISION_CHANGED");
        assertThat(jdbc.queryForObject("SELECT confirmed_at FROM content_revision WHERE content_revision_id = ?",
                Object.class, Long.parseLong(v1))).isNull();

        long other = product("rev-api-p-0004");
        String work = workOf(doc);
        patchWork(work, "{\"expectedVersion\":\"1\",\"productId\":\"" + other + "\"}").andExpect(status().isOk());
        Map<String, Object> moved = documentRow(doc);
        error(save(doc, "2", "제목", "상품 변경 뒤"), 409, "WORK_PRODUCT_CHANGED")
                .andExpect(jsonPath("$.error.details.documentProductId").value(Long.toString(product)))
                .andExpect(jsonPath("$.error.details.workProductId").value(Long.toString(other)));
        error(confirm(doc, "2", v2), 409, "WORK_PRODUCT_CHANGED");
        patchWork(work, "{\"expectedVersion\":\"2\",\"productId\":null}").andExpect(status().isOk());
        String cleared = error(confirm(doc, "2", v2), 409, "WORK_PRODUCT_CHANGED")
                .andExpect(jsonPath("$.error.details.workProductId").value((Object) null))
                .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(cleared).get("error").get("details").has("workProductId")).as("key kept").isTrue();
        error(save(doc, "2", "제목", "해제 뒤"), 409, "WORK_PRODUCT_CHANGED");
        assertThat(documentRow(doc)).isEqualTo(moved);
        assertThat(jdbc.queryForObject("SELECT confirmed_at FROM content_revision WHERE content_revision_id = ?",
                Object.class, Long.parseLong(v2))).isNull();

        authed(get(revisions(doc))).andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value("2"));
        authed(get(revisions(doc) + "/" + v2)).andExpect(status().isOk());
        authed(get("/api/documents/" + doc)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.document.productMatchesWork").value(false));

        patchWork(work, "{\"expectedVersion\":\"3\",\"productId\":\"" + product + "\"}").andExpect(status().isOk());
        confirm(doc, "2", v2).andExpect(status().isOk()).andExpect(jsonPath("$.data.document.state").value("CONFIRMED"));
    }

    @Test void requestShapeErrorsOverHttp() throws Exception {
        String doc = prepare(readyWork(product("rev-api-p-0005"), "rev-api-w-000000006"));
        error(authed(post(revisions(doc)).contentType(MediaType.TEXT_PLAIN).content("x")), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(authed(post(revisions(doc)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"0\",\"title\":\"t\",\"body\":\"b\",\"expectedCurrentRevisionId\":\"1\"}")),
                400, "INVALID_REQUEST");
        error(authed(post(revisions(doc)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"0\",\"title\":\"\\u3000\",\"body\":\"b\"}")), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("title"));
        String big = "{\"expectedVersion\":\"0\",\"title\":\"t\",\"body\":\"" + "a".repeat(1_048_577) + "\"}";
        error(authed(post(revisions(doc)).contentType(MediaType.APPLICATION_JSON).content(big)), 413, "REQUEST_TOO_LARGE");
        error(authed(put("/api/documents/" + doc + "/confirmation").contentType(MediaType.APPLICATION_JSON)
                .content("{}")), 422, "VALIDATION_FAILED");
        assertThat(rows("content_revision")).as("nothing stored").isZero();
    }

    // ---- 11.5 A part and W1-1 ---------------------------------------------------------------------------------

    @Test void onboardingResultsAreNotW1DocumentsAndW1ConfirmationsAreNotResults() throws Exception {
        var result = tx.execute(s -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "브랜드 본문",
                "result-v1", Instant.parse("2026-11-27T01:00:00Z")));
        assertThat(result).isNotNull();
        String resultDoc = jdbc.queryForObject("SELECT content_document_id FROM content_document WHERE result_source = "
                + "'BRAND_DOCUMENT'", Long.class).toString();
        String resultRev = Long.toString(result.revisionId());
        List<Map<String, Object>> resultRows = revisionRows(Long.parseLong(resultDoc));
        Map<String, Object> resultDocument = documentRow(resultDoc);
        JsonNode resultsBefore = data(authed(get("/api/results")).andExpect(status().isOk()).andReturn());
        JsonNode headsBefore = data(authed(get("/api/onboarding")).andExpect(status().isOk()).andReturn())
                .get("resultHeads");

        error(authed(get(revisions(resultDoc))), 404, "RESOURCE_NOT_FOUND");
        error(authed(get(revisions(resultDoc) + "/" + resultRev)), 404, "RESOURCE_NOT_FOUND");
        error(save(resultDoc, "1", "제목", "본문"), 404, "RESOURCE_NOT_FOUND");
        error(confirm(resultDoc, "1", resultRev), 404, "RESOURCE_NOT_FOUND");
        assertThat(revisionRows(Long.parseLong(resultDoc))).isEqualTo(resultRows);
        assertThat(documentRow(resultDoc)).isEqualTo(resultDocument);

        String doc = prepare(readyWork(product("rev-api-p-0006"), "rev-api-w-000000007"));
        String v1 = revisionId(save(doc, "0", "제목", "상품 소개").andExpect(status().isCreated()));
        assertThat(data(authed(get("/api/results")).andReturn())).as("an unconfirmed version is not a result").isEqualTo(resultsBefore);
        confirm(doc, "1", v1).andExpect(status().isOk());
        error(authed(get(revisions(doc) + "/" + resultRev)), 404, "RESOURCE_NOT_FOUND");
        JsonNode resultsAfter = data(authed(get("/api/results")).andReturn()).get("items");
        assertThat(resultsAfter).as("D-RS-01 gains the confirmed description (W2-7, WU-03 변경)")
                .hasSize(resultsBefore.get("items").size() + 1);
        assertThat(resultsAfter.get(0)).as("onboarding result untouched").isEqualTo(resultsBefore.get("items").get(0));
        assertThat(resultsAfter.get(1).get("resultId").asString()).isEqualTo(v1);
        assertThat(resultsAfter.get(1).get("documentType").asString()).isEqualTo("PRODUCT_DESCRIPTION");
        assertThat(resultsAfter.get(1).get("resultSource").isNull()).isTrue();
        assertThat(data(authed(get("/api/onboarding")).andReturn()).get("resultHeads")).isEqualTo(headsBefore);
        authed(post("/api/work-projects/" + workOf(doc) + "/document")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.document.state").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.currentRevision.contentRevisionId").value(v1))
                .andExpect(jsonPath("$.data.confirmedRevision.contentRevisionId").value(v1));
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private static String revisions(String doc) {
        return "/api/documents/" + doc + "/revisions";
    }

    private ResultActions save(String doc, String version, String title, String body) throws Exception {
        String json = mapper.writeValueAsString(Map.of("expectedVersion", version, "title", title, "body", body));
        return authed(post(revisions(doc)).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions confirm(String doc, String version, String revisionId) throws Exception {
        return authed(put("/api/documents/" + doc + "/confirmation").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\"" + revisionId + "\"}"));
    }

    private String revisionId(ResultActions actions) throws Exception {
        return data(actions.andReturn()).get("revision").get("contentRevisionId").asString();
    }

    private String prepare(String work) throws Exception {
        return data(authed(post("/api/work-projects/" + work + "/document")).andExpect(status().isCreated())
                .andReturn()).get("document").get("contentDocumentId").asString();
    }

    /** A DETAIL_PAGE draft created and advanced to step 3 through D-WK-02/04 (version 1). */
    private String readyWork(long product, String key) throws Exception {
        MvcResult created = authed(post("/api/work-projects").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\",\"title\":\"유기 그릇 상세페이지\"}"))
                .andExpect(status().isCreated()).andReturn();
        String id = data(created).get("workProjectId").asString();
        patchWork(id, "{\"expectedVersion\":\"0\",\"context\":\"손으로 두드린 결\",\"concept\":\"사용 장면 중심\",\"step\":3}")
                .andExpect(status().isOk());
        return id;
    }

    private ResultActions patchWork(String id, String body) throws Exception {
        return authed(patch("/api/work-projects/" + id).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String workOf(String doc) {
        return jdbc.queryForObject("SELECT work_project_id FROM content_document WHERE content_document_id = ?",
                Long.class, Long.parseLong(doc)).toString();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private static ResultActions error(ResultActions actions, int status, String code) throws Exception {
        return actions.andExpect(status().is(status)).andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }

    private long product(String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 120000, ?, REPEAT('a', 64), ?, ?)",
                key, STAMP, STAMP);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private Map<String, Object> documentRow(String id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, updated_at "
                + "FROM content_document WHERE content_document_id = ?", Long.parseLong(id));
    }

    private List<Map<String, Object>> revisionRows(long doc) {
        return jdbc.queryForList("SELECT * FROM content_revision WHERE content_document_id = ? ORDER BY content_revision_id",
                doc);
    }

    private List<Map<String, Object>> revisionRows(String doc) {
        return revisionRows(Long.parseLong(doc));
    }

    private int rows(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }
}
