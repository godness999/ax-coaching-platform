package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.TestAccounts;
import com.axcoaching.backend.writing.dto.ResultListQuery;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ResultQueryService;
import com.axcoaching.backend.writing.service.ResultRecorder;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-7: D-RS-01 lists the confirmed product descriptions next to the onboarding results (WU-03 변경). Full
 * stack over MockMvc with real login sessions against the isolated MySQL schema, mock AI provider (no AI call).
 * Covers: unconfirmed versions of every origin stay out, a confirmed REVIEW_APPLIED version is in, every past
 * confirmation stays listed per document, filters, one ordered and paged list across both kinds, account
 * isolation and the unauthenticated 401. The versions are made through the real W1 routes; REVIEW_APPLIED
 * versions through the entity factory the EP-RV-05 service uses (its own HTTP flow is tested in W2-4).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ResultProductDescriptionApiMysqlTest {
    private static final String STAMP = "2026-12-07 00:00:00.000000";

    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired TransactionTemplate tx;
    @Autowired ResultRecorder recorder;
    @Autowired OnboardingInitializer initializer;
    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired ResultQueryService service;
    @Autowired EntityManagerFactory entityManagerFactory;

    private AuthMockMvc a;
    private AuthMockMvc b;
    private int keys;

    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        TestAccounts.resetLoginLimits(limits);
        a = AuthMockMvc.login(mvc, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("rsa")), TestAccounts.PASSWORD);
        jdbc.update("INSERT INTO creator_profile (creator_profile_id, version, created_at, updated_at) "
                + "VALUES (2, 0, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))");
        b = AuthMockMvc.login(mvc, TestAccounts.bind(jdbc, encoder, 2L, TestAccounts.loginId("rsb")), TestAccounts.PASSWORD);
    }

    @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ---- confirmed versions only, every origin, past confirmations kept --------------------------------------

    @Test void onlyConfirmedVersionsAreListedAndEveryPastConfirmationStays() throws Exception {
        long brand = onboardingResult("브랜드 기준", "브랜드 본문");
        JsonNode before = items(a, "");
        assertThat(before).hasSize(1);

        String doc = description(a, 1L);
        String v1 = revisionId(save(a, doc, "소개글 제목", "\n첫 문단\n\n  둘째 문단 "));
        assertThat(items(a, "")).as("an unconfirmed MANUAL_EDIT version is not a result").hasSize(1);
        confirm(a, doc, v1).andExpect(status().isOk());

        String v2 = revisionId(save(a, doc, "소개글 제목", "확정 뒤 고친 본문"));
        assertThat(items(a, "")).as("a later unconfirmed edit does not appear and does not replace v1").hasSize(2);
        String review = insertVersion(Long.parseLong(doc), "REVIEW_APPLIED", "소개글 제목 (검토)", "검토 반영 본문");
        assertThat(items(a, "")).as("an unconfirmed REVIEW_APPLIED version is not a result").hasSize(2);

        JsonNode listed = items(a, "");
        JsonNode first = listed.get(1);
        assertThat(first.get("resultId").asString()).isEqualTo(v1);
        assertThat(first.get("documentId").asString()).isEqualTo(doc);
        assertThat(first.get("documentType").asString()).isEqualTo("PRODUCT_DESCRIPTION");
        assertThat(first.get("resultSource").isNull()).as("no fake result source").isTrue();
        assertThat(first.get("title").asString()).isEqualTo("소개글 제목");
        assertThat(first.get("body").asString()).as("exact stored body").isEqualTo("\n첫 문단\n\n  둘째 문단 ");
        assertThat(first.get("version").asInt()).isEqualTo(1);
        assertThat(first.get("sourceType").asString()).isEqualTo("MANUAL_EDIT");
        assertThat(first.get("latestConfirmed").asBoolean()).isTrue();
        assertThat(first.get("productId").asString()).isEqualTo(jdbc.queryForObject(
                "SELECT product_id FROM content_document WHERE content_document_id = ?", String.class, Long.parseLong(doc)));
        assertThat(first.get("workProjectId").asString()).isEqualTo(workOf(doc));
        assertThat(listed.get(0).get("resultId").asString()).isEqualTo(Long.toString(brand));
        assertThat(listed.get(0).get("workProjectId").isNull()).isTrue();

        // Confirm the review-applied version: the new confirmation joins, v1 stays with its own text.
        confirm(a, doc, review).andExpect(status().isOk());
        JsonNode after = items(a, "");
        assertThat(after).hasSize(3);
        assertThat(after.get(1).get("resultId").asString()).isEqualTo(v1);
        assertThat(after.get(1).get("body").asString()).as("past confirmation keeps its own text")
                .isEqualTo("\n첫 문단\n\n  둘째 문단 ");
        assertThat(after.get(1).get("latestConfirmed").asBoolean()).isFalse();
        assertThat(after.get(2).get("resultId").asString()).isEqualTo(review);
        assertThat(after.get(2).get("sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(after.get(2).get("version").asInt()).isEqualTo(3);
        assertThat(after.get(2).get("body").asString()).isEqualTo("검토 반영 본문");
        assertThat(after.get(2).get("latestConfirmed").asBoolean()).isTrue();
        assertThat(texts(after)).doesNotContain("확정 뒤 고친 본문");
        assertThat(v2).isNotEqualTo(review);

        // resultHeads (D-ON-01) stays onboarding-only.
        JsonNode heads = mapper.readTree(authed(a, get("/api/onboarding")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString()).get("data").get("resultHeads");
        assertThat(heads).hasSize(1);
        assertThat(heads.get(0).get("resultSource").asString()).isEqualTo("BRAND_DOCUMENT");
    }

    // ---- filters ------------------------------------------------------------------------------------------

    @Test void documentTypeAndSourceFiltersSeparateTheKinds() throws Exception {
        onboardingResult("브랜드 기준", "브랜드 본문");
        String doc = description(a, 1L);
        confirm(a, doc, revisionId(save(a, doc, "제목", "본문"))).andExpect(status().isOk());

        assertThat(items(a, "")).hasSize(2);
        assertThat(types(items(a, "?documentType=PRODUCT_DESCRIPTION"))).containsExactly("PRODUCT_DESCRIPTION");
        assertThat(types(items(a, "?documentType=BRAND_DOCUMENT"))).containsExactly("BRAND_DOCUMENT");
        assertThat(items(a, "?documentType=DESIGN_ASSET")).isEmpty();
        assertThat(items(a, "?documentType=STAGE_SUMMARY")).isEmpty();
        assertThat(types(items(a, "?resultSource=BRAND_DOCUMENT"))).as("a source filter never matches descriptions")
                .containsExactly("BRAND_DOCUMENT");
        assertThat(items(a, "?documentType=PRODUCT_DESCRIPTION&resultSource=BRAND_DOCUMENT"))
                .as("category and source that do not match are an empty list, not an error").isEmpty();
        authed(a, get("/api/results?documentType=FUNDING_STORY")).andExpect(status().isBadRequest());
        authed(a, get("/api/results?documentType=product_description")).andExpect(status().isBadRequest());
    }

    // ---- documents stay apart, one ordered paged list, no per-row queries ----------------------------------

    @Test void documentsStayApartAndMixedListsPageInOneOrder() throws Exception {
        onboardingResult("브랜드 기준", "브랜드 본문");
        String d1 = description(a, 1L);
        String d2 = description(a, 1L);
        String d1v1 = revisionId(save(a, d1, "같은 제목", "같은 본문"));
        confirm(a, d1, d1v1).andExpect(status().isOk());
        String d2v1 = revisionId(save(a, d2, "같은 제목", "같은 본문"));
        confirm(a, d2, d2v1).andExpect(status().isOk());
        String d1v2 = revisionId(save(a, d1, "같은 제목", "첫 문서 둘째 본문"));
        confirm(a, d1, d1v2).andExpect(status().isOk());

        JsonNode all = items(a, "");
        assertThat(all).hasSize(4);
        List<String> order = new ArrayList<>();
        all.forEach(r -> order.add(r.get("resultId").asString()));
        assertThat(order.subList(1, 4)).containsExactly(d1v1, d2v1, d1v2);
        assertThat(all.get(1).get("documentId").asString()).isEqualTo(d1);
        assertThat(all.get(2).get("documentId").asString()).as("same title and version number, other document").isEqualTo(d2);
        assertThat(all.get(1).get("version").asInt()).isEqualTo(all.get(2).get("version").asInt());
        assertThat(all.get(3).get("documentId").asString()).isEqualTo(d1);
        assertThat(all.get(3).get("version").asInt()).isEqualTo(2);

        List<String> paged = new ArrayList<>();
        for (int page = 0; page < 2; page++) {
            JsonNode data = page(a, "?page=" + page + "&size=3");
            assertThat(data.get("totalElements").asString()).isEqualTo("4");
            assertThat(data.get("totalPages").asInt()).isEqualTo(2);
            assertThat(data.get("hasNext").asBoolean()).isEqualTo(page == 0);
            data.get("items").forEach(r -> paged.add(r.get("resultId").asString()));
        }
        assertThat(paged).as("pages are slices of one ordered list").containsExactlyElementsOf(order);
        assertThat(page(a, "?page=2&size=3").get("items")).isEmpty();
        assertThat(items(a, "?documentType=PRODUCT_DESCRIPTION&size=2")).hasSize(2);

        // One page query plus one count query, no per-row loads of document, product or work draft.
        SessionFactory sessionFactory = entityManagerFactory.unwrap(SessionFactory.class);
        sessionFactory.getStatistics().setStatisticsEnabled(true);
        try {
            sessionFactory.getStatistics().clear();
            var result = service.list(1L, new ResultListQuery(0, 100, null, null));
            assertThat(result.items()).hasSize(4);
            assertThat(result.items().get(1).productId()).isNotNull();
            assertThat(sessionFactory.getStatistics().getPrepareStatementCount())
                    .as("statements for 4 rows across 3 documents").isLessThanOrEqualTo(2);
        } finally {
            sessionFactory.getStatistics().setStatisticsEnabled(false);
        }
    }

    // ---- accounts --------------------------------------------------------------------------------------

    @Test void accountsNeverSeeEachOthersResultsAndAnonymousIsRejected() throws Exception {
        onboardingResult("브랜드 기준", "브랜드 본문");
        String docA = description(a, 1L);
        String vA = revisionId(save(a, docA, "A의 소개글", "A만 아는 본문"));
        confirm(a, docA, vA).andExpect(status().isOk());
        String docB = description(b, 2L);
        String vB = revisionId(save(b, docB, "B의 소개글", "B만 아는 본문"));
        confirm(b, docB, vB).andExpect(status().isOk());

        JsonNode listedA = items(a, "");
        JsonNode listedB = items(b, "");
        assertThat(listedA).hasSize(2);
        assertThat(texts(listedA)).contains("A만 아는 본문").doesNotContain("B만 아는 본문");
        assertThat(listedB).as("B has no onboarding result of its own").hasSize(1);
        assertThat(listedB.get(0).get("resultId").asString()).isEqualTo(vB);
        assertThat(texts(listedB)).containsExactly("B만 아는 본문");
        assertThat(items(b, "?documentType=BRAND_DOCUMENT")).isEmpty();
        assertThat(page(b, "").get("totalElements").asString()).isEqualTo("1");

        mvc.perform(get("/api/results")).andExpect(status().isUnauthorized());
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private ResultActions authed(AuthMockMvc session, RequestBuilder request) throws Exception {
        return mvc.perform(session.on(request));
    }

    private JsonNode page(AuthMockMvc session, String query) throws Exception {
        return data(authed(session, get("/api/results" + query)).andExpect(status().isOk()).andReturn());
    }

    private JsonNode items(AuthMockMvc session, String query) throws Exception {
        return page(session, query).get("items");
    }

    private static List<String> types(JsonNode items) {
        List<String> out = new ArrayList<>();
        items.forEach(r -> out.add(r.get("documentType").asString()));
        return out;
    }

    private static List<String> texts(JsonNode items) {
        List<String> out = new ArrayList<>();
        items.forEach(r -> out.add(r.get("body").asString()));
        return out;
    }

    private long onboardingResult(String title, String body) {
        var result = tx.execute(s -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, title, body, "result-v1",
                Instant.parse("2026-12-07T01:00:00Z")));
        assertThat(result).isNotNull();
        return result.revisionId();
    }

    /** A ready DETAIL_PAGE work draft of the profile and its document (EP-WR-12), made through the W1 routes. */
    private String description(AuthMockMvc session, long profile) throws Exception {
        long product = product(profile);
        String key = "rs-w-" + System.nanoTime() + "-" + (++keys);
        MvcResult created = authed(session, post("/api/work-projects").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\",\"title\":\"유기 그릇 상세페이지\"}"))
                .andExpect(status().isCreated()).andReturn();
        String work = data(created).get("workProjectId").asString();
        authed(session, patch("/api/work-projects/" + work).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"0\",\"context\":\"손으로 두드린 결\",\"concept\":\"사용 장면 중심\",\"step\":3}"))
                .andExpect(status().isOk());
        return data(authed(session, post("/api/work-projects/" + work + "/document")).andExpect(status().isCreated())
                .andReturn()).get("document").get("contentDocumentId").asString();
    }

    private long product(long profile) {
        String key = "rs-p-" + System.nanoTime() + "-" + (++keys);
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (?, '유기 그릇', '놋쇠', 120000, ?, REPEAT('a', 64), ?, ?)",
                profile, key, STAMP, STAMP);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private String documentVersion(AuthMockMvc session, String doc) throws Exception {
        return data(authed(session, get("/api/documents/" + doc)).andExpect(status().isOk()).andReturn())
                .get("document").get("version").asString();
    }

    private ResultActions save(AuthMockMvc session, String doc, String title, String body) throws Exception {
        String json = mapper.writeValueAsString(Map.of("expectedVersion", documentVersion(session, doc), "title", title,
                "body", body));
        return authed(session, post("/api/documents/" + doc + "/revisions").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private String revisionId(ResultActions actions) throws Exception {
        return data(actions.andExpect(status().isCreated()).andReturn()).get("revision").get("contentRevisionId").asString();
    }

    private ResultActions confirm(AuthMockMvc session, String doc, String revisionId) throws Exception {
        return authed(session, put("/api/documents/" + doc + "/confirmation").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + documentVersion(session, doc) + "\",\"contentRevisionId\":\"" + revisionId + "\"}"));
    }

    /**
     * An unconfirmed REVIEW_APPLIED version made current, the way the EP-WR-09 / EP-RV-05 services
     * do it (document lock, MAX+1, insert, move the current pointer; the confirmed pointer stays).
     */
    private String insertVersion(long doc, String sourceType, String title, String body) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(1L, doc).orElseThrow();
            int next = revisions.findMaxRevisionNo(doc) + 1;
            ContentRevision revision = "REVIEW_APPLIED".equals(sourceType)
                    ? ContentRevision.reviewApplied(document, next, title, body, Instant.now())
                    : ContentRevision.manualEdit(document, next, title, body, Instant.now());
            revision = revisions.saveAndFlush(revision);
            document.moveCurrent(revision, Instant.now());
            documents.flush();
            return revision.getContentRevisionId();
        });
        assertThat(id).isNotNull();
        return Long.toString(id);
    }

    private String workOf(String doc) {
        return jdbc.queryForObject("SELECT work_project_id FROM content_document WHERE content_document_id = ?",
                Long.class, Long.parseLong(doc)).toString();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).get("data");
    }
}
