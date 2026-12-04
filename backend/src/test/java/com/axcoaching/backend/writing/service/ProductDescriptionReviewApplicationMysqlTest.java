package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.service.ContentReviewSnapshot;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import com.axcoaching.backend.writing.dto.DocumentRevisionMutationResponse;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.dto.SelectGeneratedRevisionCommand;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport.LockedTarget;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;

/**
 * W2-4-3(API B14.3 EP-RV-05 12번, B14.7·B14.8·B14.9): writing의 반영 버전 기록 계약
 * ({@link ProductDescriptionReviewSupport#lockForApplication}·{@link ProductDescriptionReviewSupport#recordReviewApplied})을
 * 실제 Spring Bean과 격리 MySQL({@code ax_coaching_isolated_test})에서 호출자의 쓰기 트랜잭션으로 확인한다.
 *
 * <p>확인하는 것: 확정본 유무에 따른 상태, 현재 글보다 높은 번호가 있을 때의 {@code MAX+1}, 제목·본문(유니코드·줄바꿈·앞뒤
 * 공백)의 DB 값, 문서 version +1, 확정 포인터·{@code confirmed_at} 보존, nullable 컬럼, 커밋 뒤 새 영속성 컨텍스트의 조회와
 * 응답 일치, 트랜잭션 없음·읽기 전용·이전 트랜잭션의 잠금 값 거절, 호출자 실패의 전체 롤백, 다른 업무 행 불변, 그리고 만들어진 버전에 대한 기존 W1·W2 HTTP 경로(EP-WR-03·06·07·09·10, EP-RV-02·03·04).
 *
 * <p>컨텍스트 구성은 {@code ReviewAppliedCompatibilityApiMysqlTest}와 같아 캐시된 Spring 컨텍스트(연결 풀)를 재사용한다
 * (새 컨텍스트를 더하면 격리 MySQL의 연결 상한 151을 넘을 수 있음). INSERT 뒤·포인터 flush 뒤 실패 주입은
 * {@code ProductDescriptionRevisionFailureMysqlTest}의 기존 W1 실패 주입 컨텍스트에서 확인한다. 검토·제안·작업 행은 {@link ReviewMysqlFixtures}로 저장하며 제공자를 실행하지 않는다(실제 외부 AI 호출 0회).
 * EP-RV-05 공개 API는 아직 없으므로 반영 버전은 이 writing 계약을 직접 호출해 만든다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionReviewApplicationMysqlTest {
    private static final String TITLE = "  유기 그릇 ✨ 반상기\t";
    private static final String ORIGINAL = "첫 문장. 두 번째 문장. 세 번째 문장.";
    private static final String APPLIED = " 고친 첫 문장.\r\n\n두 번째 문장 👍🏽 é(é) 한글　끝\t ";

    @Autowired ProductDescriptionReviewSupport support;
    @Autowired ProductDescriptionService service;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;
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
    @Autowired JsonMapper mapper;
    @Autowired OnboardingInitializer initializer;
    @Autowired ProductDescriptionInputReader reader;
    @Autowired AiJobRepository jobs;

    private TransactionTemplate write;
    private TransactionTemplate readOnly;
    private ReviewMysqlFixtures fixtures;

    @BeforeEach void freshRowsAndLogin() throws Exception {
        reset();
        loginAsProfileOne();
    }

    @AfterEach void reset() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        write = new TransactionTemplate(transactionManager);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        readOnly = new TransactionTemplate(transactionManager);
        readOnly.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        readOnly.setReadOnly(true);
        fixtures = new ReviewMysqlFixtures(jdbc);
    }

    // ---- 1·4·5·7·8: 확정본 없는 문서 -------------------------------------------------------------------

    @Test void appliesOnADocumentWithoutAConfirmedVersion() {
        var d = fixtures.document();
        long doc = d.documentId();
        long v1 = save(doc, 0, ORIGINAL);
        Map<String, Object> before = documentRow(doc);

        DocumentRevisionMutationResponse result = apply(doc, v1, APPLIED);

        long v2 = Long.parseLong(result.revision().contentRevisionId());
        Map<String, Object> row = revisionRow(v2);
        assertThat(row.get("revision_no")).isEqualTo(2);
        assertThat(row.get("title")).as("원문 제목 그대로").isEqualTo(TITLE);
        assertThat(row.get("body")).as("본문 그대로(trim·정규화 없음)").isEqualTo(APPLIED);
        assertThat(row.get("source_type")).isEqualTo("REVIEW_APPLIED");
        assertThat(row.get("ai_job_id")).isNull();
        assertThat(row.get("composition_version")).isNull();
        assertThat(row.get("confirmed_at")).isNull();
        assertThat(row.get("created_at")).isNotNull();

        Map<String, Object> after = documentRow(doc);
        assertThat(after.get("current_revision_id")).isEqualTo(v2);
        assertThat(after.get("confirmed_revision_id")).isNull();
        assertThat(after.get("version")).isEqualTo((Long) before.get("version") + 1);
        assertThat(result.document().version()).isEqualTo(String.valueOf(after.get("version")));
        assertThat(result.document().state()).isEqualTo("DRAFT");
        assertThat(result.revision().isCurrent()).isTrue();
        assertThat(result.revision().isLatestConfirmed()).isFalse();
        assertThat(result.revision().aiJobId()).isNull();
        assertThat(result.revision().sourceChanged()).isNull();
        assertThat(result.revision().confirmedAt()).isNull();

        // 8: 커밋 뒤 새 트랜잭션·새 영속성 컨텍스트의 조회가 응답과 같다
        DocumentDetailResponse reread = service.document(1L, doc);
        assertThat(reread.document()).isEqualTo(result.document());
        assertThat(reread.currentRevision()).isEqualTo(result.revision());
        assertThat(reread.confirmedRevision()).isNull();
        assertThat(revisionRow(v1).get("body")).isEqualTo(ORIGINAL);
    }

    // ---- 2·6·14: 확정본 있는 문서, 다른 업무 행 불변 -------------------------------------------------------

    @Test void appliesOnAConfirmedDocumentAndKeepsEveryOtherRow() {
        var d = fixtures.document();
        long doc = d.documentId();
        long v1 = save(doc, 0, ORIGINAL);
        service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1));
        long job = reviewJob(doc, v1);
        long review = fixtures.review(v1, job, ReviewMysqlFixtures.STAMP);
        fixtures.suggestion(review, 1, "PENDING", null);
        fixtures.suggestion(review, 2, "DEFERRED", null);
        Map<String, List<Map<String, Object>>> others = otherRows();
        Map<String, Object> v1Before = revisionRow(v1);
        Map<String, Object> before = documentRow(doc);

        DocumentRevisionMutationResponse result = apply(doc, v1, "고친 첫 문장. 두 번째 문장. 세 번째 문장.");

        long v2 = Long.parseLong(result.revision().contentRevisionId());
        Map<String, Object> after = documentRow(doc);
        assertThat(after.get("current_revision_id")).isEqualTo(v2);
        assertThat(after.get("confirmed_revision_id")).as("확정 포인터 불변").isEqualTo(v1);
        assertThat(after.get("version")).isEqualTo((Long) before.get("version") + 1);
        assertThat(revisionRow(v1)).as("기존 확정본의 제목·본문·confirmed_at 불변").isEqualTo(v1Before);
        assertThat(otherRows()).as("상품·작업·ai_job·검토·제안 행 불변").isEqualTo(others);
        assertThat(result.document().state()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(result.document().confirmedRevisionId()).isEqualTo(String.valueOf(v1));
        assertThat(result.revision().isLatestConfirmed()).isFalse();
        assertThat(result.revision().confirmedAt()).isNull();
        DocumentDetailResponse reread = service.document(1L, doc);
        assertThat(reread.document()).isEqualTo(result.document());
        assertThat(reread.currentRevision()).isEqualTo(result.revision());
        assertThat(reread.confirmedRevision().confirmedAt()).isNotNull();
    }

    // ---- 3: 현재 글보다 높은 번호가 있는 문서 -------------------------------------------------------------

    @Test void numbersTheNewVersionAfterTheHighestNumberEvenWhenTheCurrentIsOlder() {
        var d = fixtures.document();
        long doc = d.documentId();
        long job = generationJob(d);
        long v1 = fixtures.insert("""
                INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, ai_job_id,
                    created_at)
                VALUES (?, 1, ?, ?, 'AI_GENERATED', ?, ?)
                """, doc, TITLE, ORIGINAL, job, ReviewMysqlFixtures.STAMP);
        save(doc, 0, "직접 쓴 두 번째 글");                                     // v2, current
        service.selectGenerated(1L, doc, new SelectGeneratedRevisionCommand(1, v1)); // current = v1(번호 1), 최대 2
        assertThat(documentRow(doc).get("current_revision_id")).isEqualTo(v1);

        DocumentRevisionMutationResponse result = apply(doc, v1, APPLIED);

        assertThat(result.revision().revisionNo()).as("현재 번호 1 + 1이 아니라 MAX(2) + 1").isEqualTo(3);
        assertThat(result.document().version()).isEqualTo("3");
        assertThat(revisionRow(Long.parseLong(result.revision().contentRevisionId())).get("revision_no")).isEqualTo(3);
    }

    // ---- 9·10: 트랜잭션 없음·읽기 전용·이전 트랜잭션의 잠금 --------------------------------------------------

    @Test void refusesToWriteWithoutTheCallersWriteTransactionOrWithAStaleLock() {
        var d = fixtures.document();
        long doc = d.documentId();
        long v1 = save(doc, 0, ORIGINAL);
        long work = support.writeTarget(1L, doc);
        Map<String, Object> before = documentRow(doc);
        int revisions = revisionCount(doc);

        assertThatThrownBy(() -> support.lockForApplication(1L, doc, work))
                .isInstanceOf(IllegalTransactionStateException.class);
        LockedTarget stale = write.execute(status -> support.lockForApplication(1L, doc, work));
        assertThatThrownBy(() -> support.recordReviewApplied(stale, v1, APPLIED))
                .as("트랜잭션 밖 호출").isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> write.execute(status -> support.recordReviewApplied(stale, v1, APPLIED)))
                .as("이전 트랜잭션에서 얻은 잠금 값").isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not locked in the current transaction");
        assertThatThrownBy(() -> readOnly.execute(status -> support.lockForApplication(1L, doc, work)))
                .as("읽기 전용 트랜잭션에서는 잠그지 않는다").isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("read-only");
        // 읽기 전용 트랜잭션에서는 MySQL이 잠금 조회 자체를 거절(1792)하므로 잠금 값을 얻을 수 없다. 기록 메서드의
        // 읽기 전용 거절은 DB 없는 시험(ProductDescriptionReviewApplicationTest)이 확인한다.
        assertThatThrownBy(() -> readOnly.execute(status ->
                support.recordReviewApplied(support.lockForAcceptance(1L, doc, work), v1, APPLIED)))
                .as("읽기 전용 트랜잭션에서는 쓰지 않는다").isInstanceOf(DataAccessException.class)
                .hasMessageContaining("READ ONLY");

        assertThat(documentRow(doc)).isEqualTo(before);
        assertThat(revisionCount(doc)).isEqualTo(revisions);
        assertThat(apply(doc, v1, APPLIED).revision().revisionNo()).as("이후 정상 호출은 성공").isEqualTo(2);
    }

    /** 저장 전제조건 위반(현재 글이 아닌 원문)과 본문 규칙 위반은 아무것도 남기지 않는다. */
    @Test void preconditionAndBodyFailuresLeaveNothing() {
        var d = fixtures.document();
        long doc = d.documentId();
        long v1 = save(doc, 0, ORIGINAL);
        long v2 = save(doc, 1, "두 번째 글");
        long work = support.writeTarget(1L, doc);
        Map<String, Object> before = documentRow(doc);

        assertThatThrownBy(() -> apply(doc, v1, APPLIED)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not the current version");
        Throwable blank = org.assertj.core.api.Assertions.catchThrowable(() -> apply(doc, v2, " \n\t"));
        assertThat(blank).isInstanceOf(ApiException.class);
        assertThat(((ApiException) blank).code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(((ApiException) blank).fieldErrors()).extracting(e -> e.field()).containsExactly("body");
        assertThatThrownBy(() -> apply(doc, v2, "가".repeat(50_001))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> write.execute(status ->
                support.recordReviewApplied(support.lockForApplication(1L, doc, work), Long.MAX_VALUE, APPLIED)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(documentRow(doc)).isEqualTo(before);
        assertThat(revisionCount(doc)).isEqualTo(2);
    }

    // ---- 11: 호출자 실패 롤백(12·13은 ProductDescriptionRevisionFailureMysqlTest) ----------------------------------------------------------------------------------

    /**
     * 기록이 끝난 뒤 호출자가 실패하면 INSERT·포인터·version이 모두 롤백된다. 기록 직후 같은 연결은 flush된 새 행을 보지만
     * 다른 연결은 보지 못한다(flush는 커밋이 아님).
     */
    @Test void aCallerFailureAfterTheRecordRollsBackEverything() {
        var d = fixtures.document();
        long doc = d.documentId();
        long v1 = save(doc, 0, ORIGINAL);
        long work = support.writeTarget(1L, doc);
        Map<String, Object> before = documentRow(doc);

        assertThatThrownBy(() -> write.execute(status -> {
            var result = support.recordReviewApplied(support.lockForApplication(1L, doc, work), v1, APPLIED);
            long v2 = Long.parseLong(result.revision().contentRevisionId());
            assertThat(revisionCountOnThisConnection(doc)).as("같은 연결: flush된 INSERT").isEqualTo(2);
            assertThat(versionOnThisConnection(doc)).isEqualTo((Long) before.get("version") + 1);
            assertThat(otherConnection(() -> documentRow(doc))).as("다른 연결: 커밋 전").isEqualTo(before);
            assertThat(otherConnection(() -> jdbc.queryForObject(
                    "SELECT COUNT(*) FROM content_revision WHERE content_revision_id = ?", Integer.class, v2))).isZero();
            throw new IllegalStateException("caller failed after the writing step");
        })).hasMessageContaining("caller failed");

        assertThat(documentRow(doc)).isEqualTo(before);
        assertThat(revisionCount(doc)).isOne();
        assertThat(apply(doc, v1, APPLIED).revision().revisionNo()).as("롤백된 번호를 다시 쓴다").isEqualTo(2);
    }

    // ---- 반복 응답용 조회 ----------------------------------------------------------------------------------

    @Test void aPastAppliedVersionIsReportedWithTheCurrentPointersWithoutMovingThem() {
        var d = fixtures.document();
        long doc = d.documentId();
        long v1 = save(doc, 0, ORIGINAL);
        long v2 = Long.parseLong(apply(doc, v1, APPLIED).revision().contentRevisionId());
        long v3 = save(doc, 2, "그 뒤 직접 고친 글");
        long work = support.writeTarget(1L, doc);
        Map<String, Object> before = documentRow(doc);

        var view = write.execute(status -> {
            LockedTarget locked = support.lockForApplication(1L, doc, work);
            return Map.entry(locked.documentResponse(), support.appliedRevisionResponse(locked, v2));
        });

        assertThat(view.getKey().currentRevisionId()).isEqualTo(String.valueOf(v3));
        assertThat(view.getValue().contentRevisionId()).isEqualTo(String.valueOf(v2));
        assertThat(view.getValue().isCurrent()).isFalse();
        assertThat(view.getValue().sourceType()).isEqualTo("REVIEW_APPLIED");
        assertThat(documentRow(doc)).as("아무것도 쓰지 않음").isEqualTo(before);
        assertThatThrownBy(() -> write.execute(status ->
                support.appliedRevisionResponse(support.lockForApplication(1L, doc, work), v3)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not REVIEW_APPLIED");
    }

    // ---- C: 기존 W1·W2 HTTP 경로 ---------------------------------------------------------------------------

    @Test void theW1AndW2EndpointsHandleTheRecordedVersion() throws Exception {
        var d = fixtures.document();
        long doc = d.documentId();
        long v1 = save(doc, 0, ORIGINAL);
        var firstConfirmation = service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1));
        String v1ConfirmedAt = firstConfirmation.document().confirmedRevision().confirmedAt();
        long job = reviewJob(doc, v1);
        long review = fixtures.review(v1, job, ReviewMysqlFixtures.STAMP);
        long pending = fixtures.suggestion(review, 1, "PENDING", null);
        DocumentRevisionMutationResponse result = apply(doc, v1, APPLIED);
        long v2 = Long.parseLong(result.revision().contentRevisionId());
        JsonNode revisionJson = mapper.valueToTree(result.revision());

        // EP-WR-03
        JsonNode detail = data(authed(get("/api/documents/" + doc)).andExpect(status().isOk()));
        assertThat(detail.get("document")).isEqualTo(mapper.valueToTree(result.document()));
        assertThat(detail.get("currentRevision")).isEqualTo(revisionJson);
        assertThat(detail.get("confirmedRevision").get("contentRevisionId").asString()).isEqualTo(String.valueOf(v1));
        // EP-WR-06·07
        JsonNode list = data(authed(get("/api/documents/" + doc + "/revisions")).andExpect(status().isOk()));
        assertThat(list.get("items").get(0)).isEqualTo(revisionJson);
        assertThat(list.get("totalElements").asString()).isEqualTo("2");
        JsonNode one = data(authed(get("/api/documents/" + doc + "/revisions/" + v2)).andExpect(status().isOk()));
        assertThat(one).isEqualTo(revisionJson);
        // EP-RV-02·03: 반영에 쓴 검토는 이제 오래된 검토
        JsonNode reviewDetail = data(authed(get("/api/reviews/" + review)).andExpect(status().isOk()));
        assertThat(reviewDetail.get("review").get("isCurrentRevision").asBoolean()).isFalse();
        assertThat(reviewDetail.get("sourceRevision").get("isCurrent").asBoolean()).isFalse();
        authed(get("/api/documents/" + doc + "/reviews")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value("1"));
        // EP-RV-04: 보류 기록은 여전히 바꿀 수 있다
        authed(patch("/api/reviews/" + review + "/suggestions/" + pending).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":\"0\",\"decision\":\"DEFERRED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.decision").value("DEFERRED"));
        // EP-WR-09: 반영 버전은 AI 초안으로 고를 수 없다
        authed(put("/api/documents/" + doc + "/current-revision").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":\"3\",\"contentRevisionId\":\"" + v2 + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("REVISION_NOT_AI_GENERATED"));
        assertThat(documentRow(doc).get("version")).isEqualTo(3L);
        // EP-WR-10: 사용자가 명시적으로 확정
        JsonNode confirmed = data(authed(put("/api/documents/" + doc + "/confirmation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":\"3\",\"contentRevisionId\":\"" + v2 + "\"}"))
                .andExpect(status().isOk()));
        assertThat(confirmed.get("document").get("state").asString()).isEqualTo("CONFIRMED");
        assertThat(confirmed.get("confirmedRevision").get("sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(revisionRow(v2).get("confirmed_at")).isNotNull();
        JsonNode history = data(authed(get("/api/documents/" + doc + "/revisions/" + v1)).andExpect(status().isOk()));
        assertThat(history.get("confirmedAt").asString()).as("과거 확정본의 최초 확정 시각 보존").isEqualTo(v1ConfirmedAt);
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    /** 사전 조회(별도 읽기 전용) → 호출자 쓰기 트랜잭션: 잠금 → 기록 → 커밋. W2-4-4가 따를 호출 순서와 같다. */
    private DocumentRevisionMutationResponse apply(long doc, long source, String body) {
        long work = support.writeTarget(1L, doc);
        return write.execute(status ->
                support.recordReviewApplied(support.lockForApplication(1L, doc, work), source, body));
    }

    /** EP-WR-05와 같은 방식으로 지금 입력의 상품 소개글 스냅샷을 담은 mock 작업 행(실행하지 않음). */
    private long generationJob(ReviewMysqlFixtures.Document d) {
        Long id = write.execute(status -> {
            ContentDocument document = support.requireDocument(1L, d.documentId());
            String snapshot = ProductDescriptionSnapshot.of(document, reader.read(document)).write();
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, d.productId(),
                    UUID.randomUUID().toString(), "c".repeat(64), snapshot, ProductDescriptionSnapshot.SCHEMA_VERSION,
                    "product-description-template-v1", AiJob.MOCK_PROVIDER, "depth-template-v1", ReviewMysqlFixtures.AT));
            jobs.flush();
            return job.getAiJobId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    /** EP-RV-01과 같은 스냅샷을 담고 성공 상태로 끝난 mock 검토 작업 행(제공자 실행 없음, 외부 호출 0). */
    private long reviewJob(long doc, long source) {
        Long id = write.execute(status -> {
            ContentDocument document = support.requireDocument(1L, doc);
            ContentRevision revision = support.requireRevision(document, source);
            String snapshot = ContentReviewSnapshot.of(document, revision, support.currentInputs(document)).canonicalJson();
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.CONTENT_REVIEW, document.getProductId(),
                    UUID.randomUUID().toString(), "d".repeat(64), snapshot, ContentReviewSnapshot.SCHEMA_VERSION,
                    "content-review-template-v1", AiJob.MOCK_PROVIDER, "depth-template-v1", ReviewMysqlFixtures.AT));
            jobs.flush();
            job.start(ReviewMysqlFixtures.AT);
            job.succeed(ReviewMysqlFixtures.AT, null, null);
            jobs.flush();
            return job.getAiJobId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private long save(long doc, long version, String body) {
        return Long.parseLong(service.saveRevision(1L, doc, new RevisionCreateCommand(version, TITLE, body))
                .result().revision().contentRevisionId());
    }

    private Map<String, Object> documentRow(long id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, updated_at "
                + "FROM content_document WHERE content_document_id = ?", id);
    }

    private Map<String, Object> revisionRow(long id) {
        return jdbc.queryForMap("SELECT * FROM content_revision WHERE content_revision_id = ?", id);
    }

    private int revisionCount(long doc) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM content_revision WHERE content_document_id = ?",
                Integer.class, doc);
    }

    /** 트랜잭션 안에서는 JdbcTemplate이 같은 JPA 연결을 쓴다. */
    private int revisionCountOnThisConnection(long doc) {
        return revisionCount(doc);
    }

    private long versionOnThisConnection(long doc) {
        return jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ?", Long.class, doc);
    }

    /** 다른 스레드(다른 연결)의 일반 읽기는 커밋된 값만 본다(잠금을 기다리지 않음). */
    private static <T> T otherConnection(java.util.function.Supplier<T> read) {
        try {
            return CompletableFuture.supplyAsync(read).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, List<Map<String, Object>>> otherRows() {
        return Map.of(
                "product", jdbc.queryForList("SELECT * FROM product ORDER BY product_id"),
                "work_project", jdbc.queryForList("SELECT * FROM work_project ORDER BY work_project_id"),
                "ai_job", jdbc.queryForList("SELECT * FROM ai_job ORDER BY ai_job_id"),
                "content_review", jdbc.queryForList("SELECT * FROM content_review ORDER BY content_review_id"),
                "content_review_suggestion", jdbc.queryForList(
                        "SELECT * FROM content_review_suggestion ORDER BY content_review_suggestion_id"));
    }

    private JsonNode data(org.springframework.test.web.servlet.ResultActions actions) throws Exception {
        return mapper.readTree(actions.andReturn().getResponse().getContentAsString()).get("data");
    }
}
