package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionInputReader;
import com.axcoaching.backend.writing.service.ProductDescriptionSnapshot;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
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
 * W2-2-1(API B14.9·B14.11): W1 상품 소개글 API가 AI 검토 반영 버전({@code REVIEW_APPLIED})을 현재 글·확정본·목록 항목으로
 * 정상 처리하는지 서블릿 → 컨트롤러 → 서비스 → 격리 MySQL({@code ax_coaching_isolated_test})까지 확인한다.
 *
 * <p>반영 버전을 만드는 API(EP-RV-05)는 W2-4 범위이므로, 반영 버전은 운영 코드와 같은 Entity 팩터리
 * {@link ContentRevision#reviewApplied}와 {@link ContentDocument#moveCurrent}를 문서 쓰기 잠금 아래에서 호출해 만든다.
 * 추적 관계(검토·제안)는 W2-1의 {@link ReviewMysqlFixtures}로 저장한다. AI 초안 작업은 EP-WR-05와 같은 방식으로 현재
 * 입력 스냅샷을 만든 mock 작업 행일 뿐이며 제공자를 실행하지 않는다(실제 외부 AI 호출 0회). 행 정리는 {@link IsolatedRows}다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ReviewAppliedCompatibilityApiMysqlTest {
    private static final Instant T0 = Instant.parse("2026-12-01T01:00:00.123456Z");
    private static final String UTC = "\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{6}Z";
    private static final String TITLE = "유기 그릇";
    private static final String ORIGINAL = "첫 문장. 두 번째 문장.";
    private static final String APPLIED = "고친 첫 문장. 두 번째 문장.";
    private static final String MANUAL = "직접 고친 본문.";
    private static final String REAPPLIED = "다시 반영한 본문.";
    /** W1 ContentRevision 응답 필드 목록(순서 포함). 반영 버전도 필드를 더하거나 빼지 않는다. */
    private static final List<String> REVISION_FIELDS = List.of("contentRevisionId", "contentDocumentId", "revisionNo",
            "title", "body", "sourceType", "aiJobId", "confirmedAt", "createdAt", "isCurrent", "isLatestConfirmed",
            "sourceChanged");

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
    @Autowired OnboardingInitializer initializer;
    @Autowired ProductDescriptionInputReader reader;
    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired AiJobRepository jobs;

    /** 각 테스트 전후로 격리 DB를 시작 초기화 상태로 되돌린다(검토·제안 → 버전 → 작업 순서는 IsolatedRows가 지킨다). */
    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        loginAsProfileOne();
    }

    @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    /**
     * 한 문서에서 AI 초안 확정 → 검토 반영 버전이 현재 글 → 조회(EP-WR-03·13·07·06) → 선택 제한(EP-WR-09) → no-op 저장
     * (EP-WR-08) → 반영 버전 확정(EP-WR-10) → 직접 수정(EP-WR-08 201) → 다시 반영 → 재확정까지 이어 가며, 각 단계의 응답을
     * 다른 조회와 DB 행으로 다시 확인한다. 과거 확정본의 확정 시각과 이전 버전 행은 끝까지 그대로여야 한다.
     */
    @Test void reviewAppliedVersionsAreReadSavedAndConfirmedThroughTheW1Endpoints() throws Exception {
        var fixtures = new ReviewMysqlFixtures(jdbc);
        var d = draft(fixtures);
        String doc = id(d.documentId());
        long generation = accept(d);
        long v1 = insertAi(d.documentId(), generation);
        JsonNode firstConfirmation = data(confirm(doc, "1", v1).andExpect(status().isOk()).andReturn());
        String v1ConfirmedAt = firstConfirmation.get("confirmedRevision").get("confirmedAt").asString();
        Map<String, Object> v1Row = revisionRow(v1);

        long reviewJob = fixtures.job(d.productId(), "CONTENT_REVIEW");
        long v2 = insertApplied(d.documentId(), APPLIED, T0.plusSeconds(10));
        long review = fixtures.review(v1, reviewJob, ReviewMysqlFixtures.STAMP);
        fixtures.suggestion(review, 1, "APPLIED", v2);

        // ---- EP-WR-03: 반영 버전이 현재 글, AI 초안이 확정본 ----
        JsonNode detail = document(doc);
        JsonNode documentJson = detail.get("document");
        assertThat(documentJson.get("state").asString()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(documentJson.get("version").asString()).isEqualTo("3");
        assertThat(documentJson.get("currentRevisionId").asString()).isEqualTo(id(v2));
        assertThat(documentJson.get("confirmedRevisionId").asString()).isEqualTo(id(v1));
        JsonNode current = detail.get("currentRevision");
        assertReviewApplied(current, d.documentId(), v2, 2, APPLIED, true, false);
        assertThat(current.get("confirmedAt").isNull()).isTrue();
        JsonNode confirmed = detail.get("confirmedRevision");
        assertThat(confirmed.get("sourceType").asString()).isEqualTo("AI_GENERATED");
        assertThat(confirmed.get("aiJobId").asString()).as("AI 초안은 자기 생성 작업").isEqualTo(id(generation));
        assertThat(confirmed.get("sourceChanged").isBoolean()).isTrue();
        assertThat(confirmed.get("sourceChanged").asBoolean()).isFalse();
        assertThat(confirmed.get("confirmedAt").asString()).isEqualTo(v1ConfirmedAt);
        assertThat(current.get("aiJobId").isNull()).as("검토 작업 ID를 반영 버전에 넣지 않는다").isTrue();

        // ---- EP-WR-13·07·06: 같은 값 ----
        JsonNode byWork = workDocument(d.workId());
        assertThat(byWork.get("workProjectId").asString()).isEqualTo(id(d.workId()));
        assertThat(byWork.get("document")).as("EP-WR-13 = EP-WR-03").isEqualTo(detail);
        assertThat(revision(doc, v2)).as("EP-WR-07").isEqualTo(current);
        JsonNode all = list(doc, "");
        assertThat(ids(all)).containsExactly(id(v2), id(v1));
        assertThat(all.get("totalElements").asString()).isEqualTo("2");
        assertThat(all.get("items").get(0)).isEqualTo(current);
        assertThat(all.get("items").get(1)).isEqualTo(confirmed);
        assertThat(ids(list(doc, "?confirmedOnly=true"))).as("아직 확정하지 않은 반영 버전은 확정 이력에 없다")
                .containsExactly(id(v1));

        // ---- sourceChanged 혼재: AI 초안만 근거 변경을 따르고 반영 버전은 계속 null ----
        jdbc.update("UPDATE product SET material = '청동' WHERE product_id = ?", d.productId());
        JsonNode changedList = list(doc, "");
        assertThat(changedList.get("items").get(0).get("sourceChanged").isNull()).isTrue();
        assertThat(changedList.get("items").get(1).get("sourceChanged").asBoolean()).isTrue();
        JsonNode changedDetail = document(doc);
        assertThat(changedDetail.get("currentRevision").get("sourceChanged").isNull()).isTrue();
        assertThat(changedDetail.get("confirmedRevision").get("sourceChanged").asBoolean()).isTrue();
        jdbc.update("UPDATE product SET material = '놋쇠' WHERE product_id = ?", d.productId());
        assertThat(list(doc, "")).as("되돌리면 같은 응답").isEqualTo(all);

        // ---- EP-WR-09: 반영 버전은 고를 수 없다(판정 순서 그대로: version 409가 유형 422보다 먼저) ----
        Map<String, Object> documentBefore = documentRow(d.documentId());
        List<Map<String, Object>> rowsBefore = revisionRows(d.documentId());
        error(select(doc, "2", v2), 409, "VERSION_CONFLICT");
        error(select(doc, "3", v2), 422, "REVISION_NOT_AI_GENERATED");
        assertThat(documentRow(d.documentId())).isEqualTo(documentBefore);
        assertThat(revisionRows(d.documentId())).isEqualTo(rowsBefore);

        // ---- EP-WR-08 no-op: 같은 제목·본문이면 200, 응답 revision은 그 반영 버전 ----
        JsonNode noOp = data(save(doc, "3", TITLE, APPLIED).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.meta.replayed").value(false)).andReturn());
        assertThat(noOp.get("revision")).isEqualTo(current);
        assertThat(noOp.get("document")).isEqualTo(documentJson);
        assertThat(documentRow(d.documentId())).as("version·updated_at 그대로").isEqualTo(documentBefore);
        assertThat(revisionRows(d.documentId())).as("새 버전 없음").isEqualTo(rowsBefore);

        // ---- EP-WR-10: 현재 반영 버전을 확정, 반복 확정은 그대로 200 ----
        JsonNode confirmedNow = data(confirm(doc, "3", v2).andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.replayed").value(false)).andReturn());
        assertThat(confirmedNow.get("document").get("state").asString()).isEqualTo("CONFIRMED");
        assertThat(confirmedNow.get("document").get("version").asString()).isEqualTo("4");
        assertThat(confirmedNow.get("document").get("confirmedRevisionId").asString()).isEqualTo(id(v2));
        assertReviewApplied(confirmedNow.get("currentRevision"), d.documentId(), v2, 2, APPLIED, true, true);
        assertThat(confirmedNow.get("confirmedRevision")).isEqualTo(confirmedNow.get("currentRevision"));
        String v2ConfirmedAt = confirmedNow.get("confirmedRevision").get("confirmedAt").asString();
        assertThat(v2ConfirmedAt).matches(UTC);
        Map<String, Object> afterConfirm = documentRow(d.documentId());
        for (String expected : new String[] {"4", "3"}) {
            assertThat(data(confirm(doc, expected, v2).andExpect(status().isOk()).andReturn()))
                    .as("반복 확정 expectedVersion " + expected).isEqualTo(confirmedNow);
        }
        assertThat(documentRow(d.documentId())).isEqualTo(afterConfirm);
        JsonNode pastAi = revision(doc, v1);
        assertThat(pastAi.get("confirmedAt").asString()).as("과거 확정본의 확정 시각").isEqualTo(v1ConfirmedAt);
        assertThat(pastAi.get("isLatestConfirmed").asBoolean()).isFalse();
        assertThat(pastAi.get("isCurrent").asBoolean()).isFalse();
        JsonNode confirmedHistory = list(doc, "?confirmedOnly=true");
        assertThat(ids(confirmedHistory)).as("확정된 반영 버전도 확정 이력에 포함").containsExactly(id(v2), id(v1));
        assertThat(confirmedHistory.get("items").get(0).get("isLatestConfirmed").asBoolean()).isTrue();
        assertThat(confirmedHistory.get("items").get(1).get("isLatestConfirmed").asBoolean()).isFalse();

        // ---- EP-WR-08 직접 수정: 새 MANUAL_EDIT 201, 반영 확정본은 그대로 ----
        MvcResult edited = save(doc, "4", TITLE, MANUAL).andExpect(status().isCreated()).andReturn();
        JsonNode editedJson = data(edited);
        long v3 = Long.parseLong(editedJson.get("revision").get("contentRevisionId").asString());
        assertThat(edited.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo(revisions(doc) + "/" + v3);
        assertThat(editedJson.get("revision").get("sourceType").asString()).isEqualTo("MANUAL_EDIT");
        assertThat(editedJson.get("revision").get("revisionNo").asInt()).isEqualTo(3);
        assertThat(editedJson.get("revision").get("aiJobId").isNull()).isTrue();
        assertThat(editedJson.get("revision").get("sourceChanged").isNull()).isTrue();
        assertThat(editedJson.get("document").get("state").asString()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(editedJson.get("document").get("version").asString()).isEqualTo("5");
        JsonNode afterEdit = document(doc);
        assertReviewApplied(afterEdit.get("confirmedRevision"), d.documentId(), v2, 2, APPLIED, false, true);
        assertThat(afterEdit.get("confirmedRevision").get("confirmedAt").asString()).isEqualTo(v2ConfirmedAt);

        // ---- 다시 반영 → 네 유형이 섞인 목록 → 재확정 ----
        long v4 = insertApplied(d.documentId(), REAPPLIED, T0.plusSeconds(20));
        JsonNode mixed = list(doc, "");
        assertThat(ids(mixed)).as("revisionNo DESC").containsExactly(id(v4), id(v3), id(v2), id(v1));
        assertThat(field(mixed, "sourceType")).containsExactly("REVIEW_APPLIED", "MANUAL_EDIT", "REVIEW_APPLIED", "AI_GENERATED");
        assertThat(field(mixed, "sourceChanged")).containsExactly("null", "null", "null", "false");
        assertThat(field(mixed, "aiJobId")).containsExactly("null", "null", "null", id(generation));
        assertThat(field(mixed, "isCurrent")).containsExactly("true", "false", "false", "false");
        assertThat(field(mixed, "isLatestConfirmed")).containsExactly("false", "false", "true", "false");
        JsonNode firstPage = list(doc, "?page=0&size=2");
        assertThat(ids(firstPage)).containsExactly(id(v4), id(v3));
        assertThat(firstPage.get("totalElements").asString()).isEqualTo("4");

        JsonNode reconfirmed = data(confirm(doc, "6", v4).andExpect(status().isOk()).andReturn());
        assertReviewApplied(reconfirmed.get("confirmedRevision"), d.documentId(), v4, 4, REAPPLIED, true, true);
        assertThat(reconfirmed.get("document").get("version").asString()).isEqualTo("7");
        JsonNode pastApplied = revision(doc, v2);
        assertReviewApplied(pastApplied, d.documentId(), v2, 2, APPLIED, false, false);
        assertThat(pastApplied.get("confirmedAt").asString()).as("과거 반영 확정본의 최초 확정 시각").isEqualTo(v2ConfirmedAt);
        assertThat(ids(list(doc, "?confirmedOnly=true"))).containsExactly(id(v4), id(v2), id(v1));
        JsonNode confirmedPage = list(doc, "?confirmedOnly=true&page=0&size=2");
        assertThat(ids(confirmedPage)).containsExactly(id(v4), id(v2));
        assertThat(confirmedPage.get("totalElements").asString()).isEqualTo("3");

        // ---- 이전 버전 행·추적 행 보존, W1 호출이 AI 작업·검토 행을 만들지 않음 ----
        assertThat(revisionRow(v1)).as("과거 AI 확정본 행 전체").isEqualTo(v1Row);
        assertThat(jdbc.queryForMap("SELECT title, body, source_type, ai_job_id FROM content_revision "
                + "WHERE content_revision_id = ?", v2)).containsEntry("title", TITLE).containsEntry("body", APPLIED)
                .containsEntry("source_type", "REVIEW_APPLIED").containsEntry("ai_job_id", null);
        assertThat(rows("ai_job")).isEqualTo(2);
        assertThat(rows("content_review")).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT decision, applied_revision_id FROM content_review_suggestion "
                + "WHERE content_review_id = ?", review)).containsEntry("decision", "APPLIED")
                .containsEntry("applied_revision_id", v2);
    }

    /**
     * 데이터 불일치는 숨기지 않는다: 작업 ID가 저장된 반영 버전(서비스 불변조건 위반, DB CHECK는 허용)과 상품 소개글에 끼어든
     * {@code COMPOSED} 버전은 W1 조회·no-op 응답에서 500 INTERNAL_ERROR이며, 응답에 내부 메시지를 싣지 않고 아무것도 쓰지 않는다.
     */
    @Test void reviewAppliedWithAJobOrComposedTextInADescriptionIsAServerErrorNotHidden() throws Exception {
        var fixtures = new ReviewMysqlFixtures(jdbc);
        var d = draft(fixtures);
        String doc = id(d.documentId());
        long reviewJob = fixtures.job(d.productId(), "CONTENT_REVIEW");
        long stray = fixtures.insert("""
                INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, ai_job_id, created_at)
                VALUES (?, 1, ?, ?, 'REVIEW_APPLIED', ?, ?)
                """, d.documentId(), TITLE, APPLIED, reviewJob, ReviewMysqlFixtures.STAMP);
        internalError(authed(get(revisions(doc) + "/" + stray)));
        internalError(authed(get(revisions(doc))));
        jdbc.update("UPDATE content_document SET current_revision_id = ? WHERE content_document_id = ?", stray, d.documentId());
        Map<String, Object> documentBefore = documentRow(d.documentId());
        internalError(authed(get("/api/documents/" + doc)));
        internalError(authed(get("/api/work-projects/" + d.workId() + "/document")));
        internalError(save(doc, "0", TITLE, APPLIED));
        assertThat(documentRow(d.documentId())).isEqualTo(documentBefore);
        assertThat(rows("content_revision WHERE content_document_id = " + d.documentId())).isEqualTo(1);

        var other = draft(fixtures);
        long composed = fixtures.insert("""
                INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type,
                    composition_version, confirmed_at, created_at)
                VALUES (?, 1, ?, ?, 'COMPOSED', 'result-v1', ?, ?)
                """, other.documentId(), TITLE, ORIGINAL, ReviewMysqlFixtures.STAMP, ReviewMysqlFixtures.STAMP);
        internalError(authed(get(revisions(id(other.documentId())) + "/" + composed)));
        internalError(authed(get(revisions(id(other.documentId())))));
    }

    // ---- 자료 준비 -------------------------------------------------------------------------------------

    /** W2-1 fixture로 상품·제작 작업·빈 소개글을 만들고, AI 입력 스냅샷이 읽는 프로필·작업 값을 채운다. */
    private ReviewMysqlFixtures.Document draft(ReviewMysqlFixtures fixtures) {
        jdbc.update("UPDATE creator_profile SET workshop_name = '놋 공방', creator_name = '김유기', work_field = '유기', "
                + "activity_years = 30 WHERE creator_profile_id = 1");
        var document = fixtures.document();
        jdbc.update("UPDATE work_project SET context = '선물용', concept = '단정함', step = 3 WHERE work_project_id = ?",
                document.workId());
        return document;
    }

    /** EP-WR-05처럼 한 트랜잭션에서 현재 입력 스냅샷을 만들어 mock 상품 소개글 작업 행만 저장한다(제공자 실행 없음). */
    private long accept(ReviewMysqlFixtures.Document d) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionById(1L, d.documentId()).orElseThrow();
            ProductDescriptionSnapshot snapshot = ProductDescriptionSnapshot.of(document, reader.read(document));
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, d.productId(),
                    UUID.randomUUID().toString(), "c".repeat(64), snapshot.write(), ProductDescriptionSnapshot.SCHEMA_VERSION,
                    "product-description-template-v1", AiJob.MOCK_PROVIDER, "depth-template-v1", T0));
            jobs.flush();
            return job.getAiJobId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    /** 문서 쓰기 잠금 아래 W1 팩터리로 AI 초안을 다음 번호로 저장하고 현재 글로 옮긴다. */
    private long insertAi(long documentId, long jobId) {
        return insertCurrent(documentId, (document, next) ->
                ContentRevision.aiGenerated(document, next, TITLE, ORIGINAL, jobId, T0));
    }

    /** 문서 쓰기 잠금 아래 W2-1 팩터리로 반영 버전(작업 ID 없음)을 다음 번호로 저장하고 현재 글로 옮긴다. */
    private long insertApplied(long documentId, String body, Instant at) {
        return insertCurrent(documentId, (document, next) -> ContentRevision.reviewApplied(document, next, TITLE, body, at));
    }

    /** 버전 생성 방식만 다른 두 준비 경로가 공유하는 잠금·번호·포인터 이동 순서다(EP-WR-08과 같은 MAX+1). */
    private long insertCurrent(long documentId, BiFunction<ContentDocument, Integer, ContentRevision> factory) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(1L, documentId).orElseThrow();
            int next = revisions.findMaxRevisionNo(documentId) + 1;
            ContentRevision revision = revisions.saveAndFlush(factory.apply(document, next));
            assertThat(document.moveCurrent(revision, revision.getCreatedAt())).isTrue();
            documents.flush();
            return revision.getContentRevisionId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    // ---- HTTP -------------------------------------------------------------------------------------------

    private static String revisions(String doc) {
        return "/api/documents/" + doc + "/revisions";
    }

    private JsonNode document(String doc) throws Exception {
        return data(authed(get("/api/documents/" + doc)).andExpect(status().isOk()).andReturn());
    }

    private JsonNode workDocument(long workId) throws Exception {
        return data(authed(get("/api/work-projects/" + workId + "/document")).andExpect(status().isOk()).andReturn());
    }

    private JsonNode revision(String doc, long revisionId) throws Exception {
        return data(authed(get(revisions(doc) + "/" + revisionId)).andExpect(status().isOk()).andReturn());
    }

    private JsonNode list(String doc, String query) throws Exception {
        return data(authed(get(revisions(doc) + query)).andExpect(status().isOk()).andReturn());
    }

    private ResultActions save(String doc, String version, String title, String body) throws Exception {
        String json = mapper.writeValueAsString(Map.of("expectedVersion", version, "title", title, "body", body));
        return authed(post(revisions(doc)).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions confirm(String doc, String version, long revisionId) throws Exception {
        return authed(put("/api/documents/" + doc + "/confirmation").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\"" + revisionId + "\"}"));
    }

    private ResultActions select(String doc, String version, long revisionId) throws Exception {
        return authed(put("/api/documents/" + doc + "/current-revision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\"" + revisionId + "\"}"));
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private static void error(ResultActions actions, int status, String code) throws Exception {
        actions.andExpect(status().is(status)).andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    /** 500은 일반 메시지만 싣는다: 유형·작업 ID 불일치 같은 내부 진단 문구가 응답으로 새지 않는다. */
    private static void internalError(ResultActions actions) throws Exception {
        String body = actions.andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.error.message").value("처리 중 오류가 발생했어요."))
                .andExpect(jsonPath("$.data").doesNotExist()).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("source type").doesNotContain("AI job").doesNotContain("REVIEW_APPLIED")
                .doesNotContain("COMPOSED");
    }

    // ---- 판정 -------------------------------------------------------------------------------------------

    /**
     * 반영 버전 응답의 W1 형식: 필드 목록·순서, 문자열 ID, JSON 정수 번호, UTC 6자리 시각, 명시적 null인 {@code aiJobId}·
     * {@code sourceChanged}, 문서 포인터와 같은 {@code isCurrent}·{@code isLatestConfirmed}.
     */
    private static void assertReviewApplied(JsonNode revision, long documentId, long revisionId, int number, String body,
                                            boolean isCurrent, boolean isLatestConfirmed) {
        assertThat(new ArrayList<>(revision.propertyNames())).isEqualTo(REVISION_FIELDS);
        assertThat(revision.get("contentRevisionId").isString()).isTrue();
        assertThat(revision.get("contentRevisionId").asString()).isEqualTo(id(revisionId));
        assertThat(revision.get("contentDocumentId").asString()).isEqualTo(id(documentId));
        assertThat(revision.get("revisionNo").isInt()).isTrue();
        assertThat(revision.get("revisionNo").asInt()).isEqualTo(number);
        assertThat(revision.get("title").asString()).isEqualTo(TITLE);
        assertThat(revision.get("body").asString()).isEqualTo(body);
        assertThat(revision.get("sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(revision.has("aiJobId") && revision.get("aiJobId").isNull()).as("aiJobId 명시적 null").isTrue();
        assertThat(revision.has("sourceChanged") && revision.get("sourceChanged").isNull())
                .as("sourceChanged 명시적 null").isTrue();
        assertThat(revision.get("createdAt").asString()).matches(UTC);
        assertThat(revision.get("isCurrent").asBoolean()).isEqualTo(isCurrent);
        assertThat(revision.get("isLatestConfirmed").asBoolean()).isEqualTo(isLatestConfirmed);
    }

    private static List<String> ids(JsonNode page) {
        return field(page, "contentRevisionId");
    }

    /** 목록 항목의 한 필드를 문자열로 모은다(null은 "null"). */
    private static List<String> field(JsonNode page, String name) {
        List<String> values = new ArrayList<>();
        page.get("items").forEach(item -> values.add(item.get(name).isNull() ? "null" : item.get(name).asString()));
        return values;
    }

    private static String id(long value) {
        return String.valueOf(value);
    }

    private Map<String, Object> documentRow(long id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, updated_at "
                + "FROM content_document WHERE content_document_id = ?", id);
    }

    private Map<String, Object> revisionRow(long id) {
        return jdbc.queryForMap("SELECT * FROM content_revision WHERE content_revision_id = ?", id);
    }

    private List<Map<String, Object>> revisionRows(long documentId) {
        return jdbc.queryForList("SELECT * FROM content_revision WHERE content_document_id = ? ORDER BY content_revision_id",
                documentId);
    }

    private int rows(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }
}
