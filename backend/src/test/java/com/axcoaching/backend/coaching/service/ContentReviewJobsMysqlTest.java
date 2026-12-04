package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.beans.factory.annotation.Qualifier;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobAcceptance;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiJobService;
import com.axcoaching.backend.ai.service.AiJobTargets;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.coaching.dto.ReviewRequest;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.support.RecordingStatementInspector;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.work.dto.WorkPatchCommand;
import com.axcoaching.backend.work.service.WorkProjectService;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 격리 MySQL에서 검토 접수 SQL과 공통 실행기의 작업 잠금, 검토 INSERT, 최종 상태와 HTTP 조회를 검증한다.
 * 조회 테스트와 SQL 기록기 문맥을 공유하며 테스트 자료는 IsolatedRows로 전후 정리한다.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.axcoaching.backend.support.RecordingStatementInspector")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewJobsMysqlTest extends ReviewMysqlTestSupport {
    /** 이모지 뒤의 UTF-16 범위를 검증할 모의 원문이다. */
    private static final List<String> LINES = List.of("첫  문장입니다.", "둘째  문장입니다.", "셋째  문장입니다.");
    /** 원문과 제안이 유효한 BAZE 응답 본문이다. 보고된 입력 토큰만 포함한다. */
    private static final String BAZE_OUTPUT = """
            {"summary":"검토 요약","missingInformation":"보완 정보","factsToVerify":"확인할 사실",
             "suggestions":[{"originalText":"첫  문장입니다.","replacementText":"첫 문장입니다.","reason":"공백을 줄여요."}]}
            """;
    /** 격리 DB에 기록할 접수 모델이다. 루프백 설정 모델과 다르게 둔다. */
    private static final String STORED_MODEL = "accepted-review-model";
    /** W1 저장과 검토에 쓸 고정 제목이다. */
    private static final String TITLE = "유기 그릇";

    @Autowired AiJobExecution execution;
    @Autowired AiJobService jobService;
    @Autowired AiJobAcceptance acceptance;
    @Autowired ContentReviewAcceptanceService reviewAcceptance;
    @Autowired AiJobRepository jobs;
    @Autowired AiJobTargets targets;
    @Autowired AiProperties properties;
    @Autowired Clock clock;
    @Autowired ContentReviewJobs reviewTarget;
    @Autowired ContentReviewProviders providers;
    @Autowired ProductDescriptionReviewSupport writing;
    @Autowired ProductDescriptionService descriptions;
    @Autowired WorkProjectService workProjects;
    @Autowired WebApplicationContext webContext;
    @Autowired JsonMapper json;

    private MockMvc mvc;
    private ReviewMysqlFixtures fixtures;

    /** 기존 Spring 문맥에서 실제 MVC 경로를 열고 격리 자료 생성기를 준비한다. */
    /** AUTH-1-2B: 운영 보안 필터 체인과 프로필 1에 붙인 시험 계정의 실제 로그인 세션. */
    @Autowired @Qualifier("springSecurityFilterChain") jakarta.servlet.Filter securityFilter;
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private AuthMockMvc auth;

    @BeforeEach void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(webContext).addFilters(securityFilter).build();
        fixtures = new ReviewMysqlFixtures(jdbc);
        TestAccounts.resetLoginLimits(limits);
        auth = AuthMockMvc.login(mvc, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("j1")), TestAccounts.PASSWORD);
    }

    private ResultActions authed(RequestBuilder request) throws Exception {
        return mvc.perform(auth.on(request));
    }

    /** SQL 실패 주입과 기록을 이 테스트 스레드 밖으로 넘기지 않는다. */
    @AfterEach void clearRecording() {
        RecordingStatementInspector.clearHook();
        RecordingStatementInspector.stop();
    }

    /** 기존 구현 목적별 단일 등록을 확인하고 미구현 목적의 기존 동작도 확인한다. */
    @Test void discoversExactlyOneTargetPerImplementedPurpose() {
        for (var purpose : List.of(AiJobPurpose.ONBOARDING_DIRECTION, AiJobPurpose.BRAND_LAYER,
                AiJobPurpose.DESIGN_ITEM, AiJobPurpose.PRODUCT_DESCRIPTION)) {
            assertThat(targets.forPurpose(purpose)).isNotNull();
        }
        assertThat((Object) targets.forPurpose(AiJobPurpose.CONTENT_REVIEW)).isSameAs(reviewTarget);
        assertThatThrownBy(() -> targets.forPurpose(AiJobPurpose.DIAGNOSIS)).isInstanceOf(IllegalStateException.class);
    }

    /** 실제 SQL과 Spring 트랜잭션 경계를 함께 보고 게이트 뒤에 첫 일반 SELECT가 생기는지 검증한다. */
    @Test void acceptsAfterAnIndependentReadAndLocksBeforeReadingTheIdempotencyKey() throws Exception {
        Draft draft = draft(1);
        String before = allBusinessRows();
        var readCommitted = new AtomicBoolean();
        var writeObserved = new AtomicBoolean();
        RecordingStatementInspector.beforeFirst(sql -> sql.contains("from content_document ") && !isLockingRead(sql), () -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                /** 사전 조회 종료를 다음 쓰기 트랜잭션의 첫 SQL에서 확인할 수 있게 기록한다. */
                @Override public void afterCompletion(int status) {
                    readCommitted.set(status == STATUS_COMMITTED);
                }
            });
            RecordingStatementInspector.beforeFirst(sql -> sql.contains("from work_project ") && sql.contains("for share"), () -> {
                assertThat(readCommitted.get()).isTrue();
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isFalse();
                writeObserved.set(true);
            });
        });

        RecordingStatementInspector.start();
        long job = acceptOverHttp(draft);
        List<String> sql = RecordingStatementInspector.stop();
        assertThat(writeObserved.get()).isTrue();
        assertThat(sql).hasSizeGreaterThan(7);
        assertThat(sql.get(0)).startsWith("select").contains("from content_document ").doesNotContain("for update", "for share");
        assertThat(sql.get(1)).startsWith("select").contains("from work_project ", "for share");
        assertThat(sql.get(2)).startsWith("select").contains("from content_document ", "for update");
        assertThat(sql.get(3)).startsWith("select").contains("from ai_job_acceptance_gate ", "for update");
        assertThat(sql.get(4)).startsWith("select").contains("from ai_job ", ".idempotency_key=?")
                .doesNotContain("for update", "for share");
        assertThat(sql.get(5)).startsWith("select").contains("from content_revision ");
        assertThat(sql.subList(6, sql.size() - 1)).anySatisfy(statement ->
                assertThat(statement).startsWith("select").contains("from product "));
        assertThat(sql).filteredOn(ContentReviewJobsMysqlTest::isLockingRead).containsExactlyElementsOf(sql.subList(1, 4));
        assertThat(sql).filteredOn(statement -> !statement.startsWith("select"))
                .singleElement().asString().startsWith("insert into ai_job ");
        assertThat(sql.getLast()).startsWith("insert into ai_job ");
        assertJob(job, "PENDING", null, false);
        assertThat(allBusinessRows()).isEqualTo(before);
    }

    /** BAZE를 실제 POST로 접수한 뒤 기존 실행기로 한 번 호출하고 결과와 보고 토큰을 확인한다. */
    @Test void acceptsAndExecutesBazeUsingTheFrozenModelThroughLoopback() throws Exception {
        Draft draft = draft(1);
        keepExistingReview(draft);
        String before = allBusinessRows();
        String writingBefore = writingRows();
        var existingReviews = jdbc.queryForList("SELECT * FROM content_review ORDER BY 1");
        var existingSuggestions = jdbc.queryForList("SELECT * FROM content_review_suggestion ORDER BY 1");
        long previousReview = ((Number) existingReviews.getFirst().get("content_review_id")).longValue();
        try (var gateway = new Gateway(200, successEnvelope(BAZE_OUTPUT), false)) {
            properties.setProvider(AiJob.BAZE_PROVIDER);
            properties.getBaze().setModel(STORED_MODEL);
            long job = acceptOverHttp(draft);
            assertThat(gateway.calls.get()).isZero();
            assertThat(allBusinessRows()).isEqualTo(before);
            AiJob stored = jobs.findById(job).orElseThrow();
            assertThat(stored.getProvider()).isEqualTo(AiJob.BAZE_PROVIDER);
            assertThat(stored.getModelName()).isEqualTo(STORED_MODEL);
            assertThat(stored.getPromptVersion()).isEqualTo(BazeContentReviewPrompts.PROMPT_VERSION);
            assertThat(stored.getSnapshotSchemaVersion()).isEqualTo(ContentReviewSnapshot.SCHEMA_VERSION);
            assertThat(stored.getProductId()).isEqualTo(draft.data().productId());
            assertJob(job, "PENDING", null, false);

            properties.setProvider(AiJob.MOCK_PROVIDER);
            properties.getBaze().setModel("changed-after-acceptance");
            assertThat(execution.run(job)).isTrue();
            gateway.assertOneStoredModelCall();
            assertThat(gateway.request.get().at("/response_format/json_schema/strict").asBoolean()).isTrue();
            JsonNode result = assertJob(job, "SUCCEEDED", null, false);
            assertThat(result.path("simulated").asBoolean()).isFalse();
            assertThat(result.path("inputTokens").asLong()).isEqualTo(29L);
            assertThat(result.path("outputTokens").isNull()).isTrue();
            assertThat(jobRow(job)).containsEntry("input_tokens", 29L).containsEntry("output_tokens", null);
            long review = reviewId(job);
            assertThat(result.at("/result/url").asString()).isEqualTo("/api/reviews/" + review);
            assertThat(assertReview(draft, review, 1, true, false).at("/review/summary").asString()).isEqualTo("검토 요약");
            assertThat(jdbc.queryForList("SELECT * FROM content_review WHERE content_review_id = ?", previousReview))
                    .isEqualTo(existingReviews);
            assertThat(jdbc.queryForList("SELECT * FROM content_review_suggestion WHERE content_review_id = ? ORDER BY 1", previousReview))
                    .isEqualTo(existingSuggestions);
            assertThat(writingRows()).isEqualTo(writingBefore);
        } finally {
            properties.setProvider(AiJob.MOCK_PROVIDER);
        }
    }

    /** 등록된 EP-RV-01 라우트로 작업을 접수하고 커밋 뒤의 202 응답에서 작업 ID를 읽는다. */
    private long acceptOverHttp(Draft draft) throws Exception {
        String path = "/api/documents/" + draft.documentId() + "/reviews";
        var body = Map.of("expectedVersion", "" + documentVersion(draft.documentId()), "contentRevisionId", "" + draft.source());
        var response = authed(post(path).header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isAccepted()).andExpect(header().exists("Location")).andReturn().getResponse();
        JsonNode envelope = json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
        assertThat(envelope.at("/data/status").asString()).isEqualTo("PENDING");
        assertThat(envelope.at("/data/replayed").asBoolean()).isFalse();
        assertThat(envelope.at("/meta/replayed").asBoolean()).isFalse();
        return Long.parseLong(envelope.at("/data/aiJobId").asString());
    }

    /** Mock 검토 0·1·3개를 실행하고 D-AI·EP-RV 경로 및 변경 금지 행을 재조회한다. */
    @ParameterizedTest @ValueSource(ints = {0, 1, 3})
    void savesMockReviewAndServesItsResult(int count) throws Exception {
        Draft draft = draft(count);
        confirm(draft);
        long job = pending(draft, clock.instant(), providers.current().orElseThrow());
        String before = writingRows();
        assertJob(job, "PENDING", null, false);

        assertThat(execution.run(job)).isTrue();
        assertThat(execution.run(job)).as("완료한 동일 작업은 다시 실행하지 않음").isFalse();
        JsonNode result = assertJob(job, "SUCCEEDED", null, false);
        assertThat(result.path("simulated").asBoolean()).isTrue();
        assertThat(result.path("inputTokens").isNull()).isTrue();
        assertThat(result.path("outputTokens").isNull()).isTrue();
        long review = reviewId(job);
        assertThat(result.path("result")).isEqualTo(json.readTree(json.writeValueAsString(Map.of(
                "type", "CONTENT_REVIEW", "resourceIds", Map.of("contentReviewId", "" + review,
                        "contentDocumentId", "" + draft.documentId(), "contentRevisionId", "" + draft.source()),
                "url", "/api/reviews/" + review))));
        JsonNode detail = assertReview(draft, review, count, true, false);
        for (int i = 0; i < count; i++) {
            JsonNode suggestion = detail.path("suggestions").get(i);
            String line = LINES.get(i);
            int start = draft.body().indexOf(line);
            assertThat(suggestion.path("sequenceNo").asInt()).isEqualTo(i + 1);
            assertThat(suggestion.path("startOffset").asInt()).isEqualTo(start);
            assertThat(suggestion.path("endOffset").asInt()).isEqualTo(start + line.length());
            assertThat(suggestion.path("originalText").asString()).isEqualTo(line);
            assertThat(suggestion.path("replacementText").asString()).isEqualTo(line.replace("  ", " "));
            assertThat(suggestion.path("decision").asString()).isEqualTo("PENDING");
            assertThat(suggestion.path("version").asString()).isEqualTo("0");
            assertThat(suggestion.path("appliedRevisionId").isNull()).isTrue();
            assertThat(suggestion.path("decidedAt").isNull()).isTrue();
            assertThat(suggestion.path("createdAt")).isEqualTo(suggestion.path("updatedAt"));
        }
        assertThat(writingRows()).isEqualTo(before);
        String finished = allBusinessRows();
        assertThat(cancel(job)).isEqualTo(result);
        assertThat(allBusinessRows()).isEqualTo(finished);
    }

    /** 제공자의 트랜잭션 경계와 실제 Hibernate 잠금 순서, BAZE 보고 토큰의 영속화를 확인한다. */
    @Test void usesSingleResultTransactionAndPersistsReportedTokens() throws Exception {
        Draft draft = draft(1);
        try (var gateway = new Gateway(200, successEnvelope(BAZE_OUTPUT), false)) {
            long job = pendingBaze(draft);
            AiJob detached = jobs.findById(job).orElseThrow();
            assertThatThrownBy(() -> reviewTarget.apply(detached, null, clock.instant()))
                    .isInstanceOf(IllegalTransactionStateException.class);
            // 실행기와 위임 대상은 운영 클래스 그대로이며 호출 스레드의 트랜잭션만 관찰한다.
            ContentReviewJobs observed = mock(ContentReviewJobs.class, delegatesTo(reviewTarget));
            doAnswer(call -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                return reviewTarget.execute(call.getArgument(0));
            }).when(observed).execute(any());
            var worker = new AiJobExecution(jobs, new AiJobTargets(List.of(observed)), tx, properties, clock);
            RecordingStatementInspector.start();
            assertThat(worker.run(job)).isTrue();
            List<String> statements = RecordingStatementInspector.stop();
            List<String> locks = statements.stream().filter(ContentReviewJobsMysqlTest::isLockingRead).toList();
            // 실행 예약: 작업 행 → 공통 게이트(전역 RUNNING 한도), 결과 저장: 작업 행
            assertThat(locks).satisfiesExactly(
                    sql -> assertThat(sql).contains("from ai_job ", "for update"),
                    sql -> assertThat(sql).contains("from ai_job_acceptance_gate ", "for update"),
                    sql -> assertThat(sql).contains("from ai_job ", "for update"));
            assertThat(statements).filteredOn(sql -> sql.startsWith("insert") || sql.startsWith("update"))
                    .satisfiesExactly(sql -> assertThat(sql).startsWith("update ai_job"),
                            sql -> assertThat(sql).startsWith("insert into content_review "),
                            sql -> assertThat(sql).startsWith("insert into content_review_suggestion "),
                            sql -> assertThat(sql).startsWith("update ai_job"));
            JsonNode result = assertJob(job, "SUCCEEDED", null, false);
            assertThat(result.path("simulated").asBoolean()).isFalse();
            assertThat(result.path("inputTokens").asLong()).isEqualTo(29L);
            assertThat(result.path("outputTokens").isNull()).isTrue();
            assertThat(jobRow(job)).containsEntry("input_tokens", 29L).containsEntry("output_tokens", null);
            gateway.assertOneStoredModelCall();
            JsonNode review = assertReview(draft, reviewId(job), 1, true, false).path("review");
            assertThat(review.path("summary").asString()).isEqualTo("검토 요약");
            assertThat(review.path("missingInformation").asString()).isEqualTo("보완 정보");
            assertThat(review.path("factsToVerify").asString()).isEqualTo("확인할 사실");
            System.out.println("W2-3-5 D-AI-01 result: " + result.path("result"));
        }
    }

    /** 응답이 도착하기 전에 커밋하는 W1 변경 종류다. */
    private enum Change { CURRENT_TEXT, SOURCES, WORK_PRODUCT, CONFIRMATION }

    /** V4의 UNIQUE 충돌은 실제 INSERT를 대기시킨 뒤 읽기 전용 새 트랜잭션으로 해결한다. */
    @ParameterizedTest @ValueSource(booleans = {true, false})
    @ExtendWith(OutputCaptureExtension.class)
    void restoresActualMysql1062InSeparateTransaction(boolean sameHash, CapturedOutput output) throws Exception {
        Draft draft = draft(1);
        confirm(draft);
        String before = allBusinessRows();
        String snapshot = tx.execute(status -> {
            var document = writing.requireDocument(1L, draft.documentId());
            return ContentReviewSnapshot.of(document, writing.requireRevision(document, draft.source()),
                    writing.currentInputs(document)).canonicalJson();
        });
        var command = new ReviewRequest("" + documentVersion(draft.documentId()), "" + draft.source())
                .toCommand(draft.documentId(), UUID.randomUUID().toString());
        String hash = sameHash ? command.requestHash() : "0".repeat(64);
        var rollback = new AtomicInteger(-1);
        var separateRead = new AtomicBoolean();
        var result = new AtomicReference<JsonNode>();
        var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var inserted = new CountDownLatch(1);
            var competing = pool.submit(() -> tx.execute(status -> {
                long id = fixtures.insert("""
                        INSERT INTO ai_job (creator_profile_id, product_id, purpose, idempotency_key, request_hash,
                            input_snapshot, prompt_version, provider, model_name, status, created_at, updated_at)
                        VALUES (1, ?, 'CONTENT_REVIEW', ?, ?, ?, 'content-review-template-v1', 'mock',
                            'depth-template-v1', 'PENDING', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                        """, draft.data().productId(), command.idempotencyKey(), hash, snapshot);
                inserted.countDown();
                await(release);
                return id;
            }));
            try {
                await(inserted);
                var request = pool.submit(() -> {
                    RecordingStatementInspector.beforeFirst(sql -> sql.startsWith("insert into ai_job"), () -> {
                        var writeSession = em.getDelegate();
                        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                            @Override public void afterCompletion(int status) {
                                rollback.set(status);
                            }
                        });
                        RecordingStatementInspector.beforeFirst(sql -> sql.contains("from ai_job ")
                                && sql.contains(".idempotency_key=?"), () -> {
                            assertThat(rollback.get()).isEqualTo(TransactionSynchronization.STATUS_ROLLED_BACK);
                            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
                            assertThat(em.getDelegate()).isNotSameAs(writeSession);
                            separateRead.set(true);
                        });
                    });
                    try {
                        var response = authed(post("/api/documents/" + draft.documentId() + "/reviews")
                                        .header("Idempotency-Key", command.idempotencyKey()).contentType(MediaType.APPLICATION_JSON)
                                        .content(json.writeValueAsString(Map.of("expectedVersion", "" + command.expectedVersion(),
                                                "contentRevisionId", "" + draft.source()))))
                                .andExpect(status().is(sameHash ? 202 : 409)).andReturn().getResponse();
                        result.set(json.readTree(response.getContentAsString(StandardCharsets.UTF_8)));
                        return response.getHeader("Location");
                    } finally {
                        RecordingStatementInspector.clearHook();
                    }
                });
                awaitQueries("%insert into ai_job%", 1);
                release.countDown();
                long winner = competing.get(10, TimeUnit.SECONDS);
                String location = request.get(10, TimeUnit.SECONDS);
                if (sameHash) {
                    assertThat(result.get().at("/data/replayed").asBoolean()).isTrue();
                    assertThat(result.get().at("/meta/replayed").asBoolean()).isTrue();
                    assertThat(result.get().at("/data/status").asString()).isEqualTo("PENDING");
                    assertThat(result.get().at("/data/aiJobId").asString()).isEqualTo("" + winner);
                    assertThat(location).isEqualTo("/api/ai-jobs/" + winner);
                } else {
                    assertThat(result.get().at("/error/code").asString()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
                    assertThat(location).isNull();
                }
                assertThat(separateRead).isTrue();
                assertThat(jdbc.queryForList("SELECT ai_job_id FROM ai_job", Long.class)).containsExactly(winner);
            } finally {
                release.countDown();
            }
        }
        assertThat(output.getAll()).contains("ErrorCode: 1062", "uq_ai_job_idempotency_key");
        assertThat(allBusinessRows()).isEqualTo(before);
    }

    /** 실제 PK 중복과 FK 오류는 공통 접수기의 멱등 복구 분류를 통과하지 않는다. */
    @Test void realOtherConstraintsDoNotReplay() {
        Draft draft = draft(1);
        long existing = pending(draft, clock.instant(), providers.current().orElseThrow());
        String key = jobs.findById(existing).orElseThrow().getIdempotencyKey();
        String before = allBusinessRows();
        for (boolean duplicate : List.of(true, false)) {
            assertThatThrownBy(() -> acceptance.accept(1L, key, "0".repeat(64), () -> {
                em.createNativeQuery("""
                        INSERT INTO ai_job (ai_job_id, creator_profile_id, product_id, purpose, idempotency_key,
                            request_hash, input_snapshot, prompt_version, provider, model_name, status, created_at, updated_at)
                        VALUES (?, 1, ?, 'CONTENT_REVIEW', ?, REPEAT('b', 64), '{}', 'v1', 'mock', 'test',
                            'PENDING', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                        """).setParameter(1, duplicate ? existing : existing + 1)
                        .setParameter(2, duplicate ? draft.data().productId() : Long.MAX_VALUE)
                        .setParameter(3, UUID.randomUUID().toString()).executeUpdate();
                throw new AssertionError("expected MySQL constraint violation");
            })).satisfies(error -> {
                assertThat(AiJobAcceptance.isKeyDuplicate(error)).isFalse();
                Throwable root = NestedExceptionUtils.getMostSpecificCause(error);
                assertThat(root).isInstanceOfSatisfying(SQLException.class, sql -> {
                    assertThat(sql.getErrorCode()).isEqualTo(duplicate ? 1062 : 1452);
                    assertThat(sql.getMessage()).contains(duplicate ? "PRIMARY" : "fk_ai_job_product");
                });
            });
        }
        assertThat(jdbc.queryForList("SELECT ai_job_id FROM ai_job", Long.class)).containsExactly(existing);
        assertThat(allBusinessRows()).isEqualTo(before);
    }

    /** 작업 상품, 글 저장, 확정이 각각 검토 접수를 기다리거나 앞서 커밋하는 경로를 실행한다. */
    @ParameterizedTest @ValueSource(strings = {"product-first", "product-second", "edit-first", "edit-second",
            "confirm-first", "confirm-second"})
    void reviewAndBusinessWritesFollowActualCommitOrder(String scenario) throws Exception {
        Draft draft = draft(1);
        boolean product = scenario.startsWith("product");
        if (scenario.startsWith("edit")) confirm(draft);
        long expected = documentVersion(draft.documentId());
        var command = new ReviewRequest("" + expected, "" + draft.source())
                .toCommand(draft.documentId(), UUID.randomUUID().toString());
        var existingRevision = jdbc.queryForMap("SELECT body, confirmed_at FROM content_revision WHERE content_revision_id = ?",
                draft.source());
        long newProduct = product ? fixtures.document().productId() : draft.data().productId();
        boolean reviewFirst = scenario.endsWith("second");
        var accepted = new AtomicReference<AiJobAcceptedResponse>();
        Runnable review = () -> {
            if (reviewFirst) {
                accepted.set(reviewAcceptance.accept(1L, command));
            } else {
                assertThatThrownBy(() -> reviewAcceptance.accept(1L, command)).isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.code()).isEqualTo(product ? ErrorCode.WORK_PRODUCT_CHANGED : ErrorCode.VERSION_CONFLICT));
            }
        };
        Runnable change = () -> {
            if (product) {
                workProjects.update(1L, draft.data().workId(), new WorkPatchCommand(0, PatchValue.absent(),
                        PatchValue.supplied(newProduct), PatchValue.absent(), PatchValue.absent(), PatchValue.absent()));
            } else if (scenario.startsWith("edit")) {
                save(draft.documentId(), "작가가 새로 저장한 본문입니다.");
            } else {
                confirm(draft);
            }
        };
        String table = product ? "work_project" : "content_document";
        if (reviewFirst) {
            commitWhileWaiting(review, sql -> sql.startsWith("insert into ai_job"), change, table);
        } else {
            commitWhileWaiting(change, sql -> isLockingRead(sql) && sql.contains("from " + table + " "), review, table);
        }
        assertThat(jdbc.queryForMap("SELECT product_id, version FROM work_project WHERE work_project_id = ?", draft.data().workId()))
                .containsEntry("product_id", newProduct).containsEntry("version", product ? 1L : 0L);
        assertThat(documentVersion(draft.documentId())).isEqualTo(product ? expected : expected + 1);
        var pointers = jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id FROM content_document "
                + "WHERE content_document_id = ?", draft.documentId());
        if (scenario.startsWith("edit")) {
            assertThat(pointers).containsEntry("confirmed_revision_id", draft.source());
            assertThat(pointers.get("current_revision_id")).isNotEqualTo(draft.source());
        } else {
            assertThat(pointers).containsEntry("current_revision_id", draft.source());
        }
        var revision = jdbc.queryForMap("SELECT body, confirmed_at FROM content_revision WHERE content_revision_id = ?", draft.source());
        if (scenario.startsWith("confirm")) {
            assertThat(revision).containsEntry("body", existingRevision.get("body"));
            assertThat(revision.get("confirmed_at")).isNotNull();
            assertThat(jdbc.queryForObject("SELECT confirmed_revision_id FROM content_document WHERE content_document_id = ?",
                    Long.class, draft.documentId())).isEqualTo(draft.source());
        } else {
            assertThat(revision).isEqualTo(existingRevision);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_review", Long.class)).isZero();
        if (!reviewFirst) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_job", Long.class)).isZero();
            if (scenario.startsWith("edit")) {
                var refreshed = new ReviewRequest("" + documentVersion(draft.documentId()), "" + draft.source())
                        .toCommand(draft.documentId(), UUID.randomUUID().toString());
                assertThatThrownBy(() -> reviewAcceptance.accept(1L, refreshed)).isInstanceOfSatisfying(
                        ApiException.class, error -> assertThat(error.code()).isEqualTo(ErrorCode.CURRENT_REVISION_CHANGED));
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_job", Long.class)).isZero();
            }
            if (scenario.startsWith("confirm")) {
                assertThat(descriptions.confirm(1L, draft.documentId(),
                        new ConfirmRevisionCommand(documentVersion(draft.documentId()), draft.source())).confirmedNow()).isFalse();
                String confirmedRows = writingRows();
                long job = Long.parseLong(reviewAcceptance.accept(1L, new ReviewRequest("" + documentVersion(draft.documentId()),
                        "" + draft.source()).toCommand(draft.documentId(), UUID.randomUUID().toString())).aiJobId());
                assertThat(execution.run(job)).isTrue();
                assertReview(draft, reviewId(job), 1, true, false);
                assertThat(writingRows()).isEqualTo(confirmedRows);
            }
            return;
        }
        long job = Long.parseLong(accepted.get().aiJobId());
        String input = jobs.findById(job).orElseThrow().getInputSnapshot();
        var snapshot = ContentReviewSnapshot.parse(input);
        assertThat(snapshot.target()).isEqualTo(new ContentReviewSnapshot.Target(draft.documentId(), draft.data().workId(),
                draft.data().productId(), expected, draft.source()));
        assertThat(snapshot.text().body()).isEqualTo(draft.body());
        String changedRows = writingRows();
        assertThat(execution.run(job)).isTrue();
        assertReview(draft, reviewId(job), 1, !scenario.startsWith("edit"), false);
        assertThat(jobs.findById(job).orElseThrow().getInputSnapshot()).isEqualTo(input);
        assertThat(writingRows()).isEqualTo(changedRows);
    }

    /** 첫 서비스의 커밋 직전 상태를 고정하고 다른 연결의 실제 잠금 쿼리를 확인한 뒤 해제한다. */
    private void commitWhileWaiting(Runnable first, Predicate<String> sql, Runnable second,
            String table) throws Exception {
        var committing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var holder = pool.submit(() -> {
                RecordingStatementInspector.beforeFirst(sql, () ->
                        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                            @Override public void beforeCommit(boolean readOnly) {
                                committing.countDown();
                                await(release);
                            }
                        }));
                try {
                    first.run();
                } finally {
                    RecordingStatementInspector.clearHook();
                }
            });
            try {
                await(committing);
                var waiter = pool.submit(second);
                awaitQueries("%from " + table + "%", 1);
                release.countDown();
                holder.get(10, TimeUnit.SECONDS);
                waiter.get(10, TimeUnit.SECONDS);
            } finally {
                release.countDown();
            }
        }
    }

    /** 격리 계정이 볼 수 있는 실제 동시 SQL 수를 제한 시간 안에서 관찰한다. */
    private void awaitQueries(String query, int expected) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < end) {
            var waiting = jdbc.queryForList("""
                    SELECT ID FROM information_schema.PROCESSLIST
                    WHERE DB = DATABASE() AND ID <> CONNECTION_ID() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ?
                      AND (LOWER(INFO) LIKE '% for %' OR LOWER(INFO) LIKE '% lock in share mode%'
                           OR LOWER(INFO) LIKE 'insert into ai_job%')
                    """, Long.class, query);
            if (waiting.size() == expected) return;
            TimeUnit.MILLISECONDS.sleep(20);
        }
        throw new AssertionError("did not observe " + expected + " waiting connections: " + query);
    }

    /** 트랜잭션 또는 제공자 대기가 끝나지 않으면 즉시 테스트 실패로 전파한다. */
    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(12, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new AssertionError(error);
        }
    }

    /** 실제 호출을 대기시키고 그 사이 글·출처·작업 상품·확정을 바꿔도 기존 원문 검토를 저장한다. */
    @ParameterizedTest @EnumSource(Change.class)
    void keepsReviewForOriginalVersionAfterBusinessChange(Change change) throws Exception {
        Draft draft = draft(1);
        try (var gateway = new Gateway(200, successEnvelope(BAZE_OUTPUT), true);
             var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            long job = pendingBaze(draft);
            var run = executor.submit(() -> execution.run(job));
            try {
                gateway.awaitRequest();
                assertJob(job, "RUNNING", null, false);
                switch (change) {
                    case CURRENT_TEXT -> save(draft.documentId(), "작가가 고쳐 저장한 현재 글.");
                    case SOURCES -> {
                        jdbc.update("UPDATE product SET material = '구리', version = version + 1 WHERE product_id = ?",
                                draft.data().productId());
                        jdbc.update("UPDATE creator_profile SET workshop_name = '변경된 공방', version = version + 1 "
                                + "WHERE creator_profile_id = 1");
                    }
                    case WORK_PRODUCT -> {
                        var other = fixtures.document();
                        workProjects.update(1L, draft.data().workId(), new WorkPatchCommand(0, PatchValue.absent(),
                                PatchValue.supplied(other.productId()), PatchValue.absent(), PatchValue.absent(),
                                PatchValue.absent()));
                    }
                    case CONFIRMATION -> confirm(draft);
                }
                boolean changed = change == Change.SOURCES;
                assertJob(job, "RUNNING", null, changed);
                String edited = writingRows();
                gateway.release();
                assertThat(run.get(15, TimeUnit.SECONDS)).isTrue();
                assertJob(job, "SUCCEEDED", null, changed);
                assertReview(draft, reviewId(job), 1, change != Change.CURRENT_TEXT, changed);
                assertThat(writingRows()).isEqualTo(edited);
                gateway.assertOneStoredModelCall();
            } finally {
                gateway.release();
            }
        }
    }

    /** PENDING 취소는 접수 작업을 즉시 닫고, RUNNING 취소는 도착한 결과를 버린다. */
    @Test void cancelsPendingAndRunningJobsWithoutStoringResults() throws Exception {
        Draft draft = draft(1);
        try (var gateway = new Gateway(200, successEnvelope(BAZE_OUTPUT), true);
             var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            long pending = pendingBaze(draft);
            String before = allBusinessRows();
            assertThat(cancel(pending).path("status").asString()).isEqualTo("CANCELLED");
            assertThat(execution.run(pending)).isFalse();
            assertThat(gateway.calls.get()).isZero();

            long running = pendingBaze(draft);
            var run = executor.submit(() -> execution.run(running));
            try {
                gateway.awaitRequest();
                jdbc.update("UPDATE product SET material = '구리' WHERE product_id = ?", draft.data().productId());
                String edited = allBusinessRows();
                assertThat(edited).isNotEqualTo(before);
                RecordingStatementInspector.start();
                assertJob(running, "RUNNING", null, true);
                assertThat(RecordingStatementInspector.stop()).isNotEmpty().allSatisfy(sql -> {
                    assertThat(sql).startsWith("select");
                    assertThat(isLockingRead(sql)).isFalse();
                });
                RecordingStatementInspector.start();
                JsonNode cancellation = cancel(running);
                List<String> statements = RecordingStatementInspector.stop();
                assertThat(statements).filteredOn(ContentReviewJobsMysqlTest::isLockingRead)
                        .singleElement().asString().contains("from ai_job ", "for update");
                assertThat(statements).filteredOn(sql -> !sql.startsWith("select"))
                        .singleElement().asString().startsWith("update ai_job");
                assertThat(cancellation.path("status").asString()).isEqualTo("RUNNING");
                assertThat(cancellation.path("cancelRequestedAt").isString()).isTrue();
                assertThat(cancellation.path("sourceChanged").asBoolean()).isTrue();
                assertThat(cancellation.path("result").isNull()).isTrue();
                assertThat(cancel(running)).isEqualTo(cancellation);
                assertThat(allBusinessRows()).isEqualTo(edited);
                gateway.release();
                assertThat(run.get(15, TimeUnit.SECONDS)).isTrue();
                assertJob(pending, "CANCELLED", null, true);
                assertJob(running, "CANCELLED", null, true);
                assertThat(allBusinessRows()).isEqualTo(edited);
                gateway.assertOneStoredModelCall();
            } finally {
                gateway.release();
            }
        }
    }

    /** 두 실행기가 같은 PENDING 행에서 실제로 대기해도 제공자와 결과 저장은 각각 한 번만 실행된다. */
    @Test void competingClaimsCallTheProviderAndPersistOnlyOnce() throws Exception {
        Draft draft = draft(1);
        confirm(draft);
        String before = writingRows();
        try (var gateway = new Gateway(200, successEnvelope(BAZE_OUTPUT), true);
             var pool = Executors.newFixedThreadPool(2)) {
            long job = pendingBaze(draft);
            var statements = new ConcurrentLinkedQueue<String>();
            Callable<Boolean> candidate = () -> {
                RecordingStatementInspector.start();
                try {
                    return execution.run(job);
                } finally {
                    statements.addAll(RecordingStatementInspector.stop());
                }
            };
            var competing = new ArrayList<Future<Boolean>>();
            try {
                LockAssertions.whileHeld(tx,
                        () -> jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE ai_job_id = ? FOR UPDATE", job), () -> {
                            competing.add(pool.submit(candidate));
                            competing.add(pool.submit(candidate));
                            try {
                                awaitQueries("%from ai_job%", 2);
                            } catch (InterruptedException error) {
                                Thread.currentThread().interrupt();
                                throw new AssertionError(error);
                            }
                        });
                gateway.awaitRequest();
                assertJob(job, "RUNNING", null, false);
                gateway.release();
                assertThat(List.of(competing.getFirst().get(10, TimeUnit.SECONDS), competing.getLast().get(10, TimeUnit.SECONDS)))
                        .containsExactlyInAnyOrder(true, false);
                gateway.assertOneStoredModelCall();
                assertThat(statements).filteredOn(sql -> sql.startsWith("insert into content_review (")).hasSize(1);
                assertThat(statements).filteredOn(sql -> sql.startsWith("insert into content_review_suggestion")).hasSize(1);
                assertThat(statements).filteredOn(sql -> sql.startsWith("update ai_job")).hasSize(2);
                JsonNode completed = assertJob(job, "SUCCEEDED", null, false);
                assertThat(completed.at("/result/resourceIds/contentReviewId").asString()).isEqualTo("" + reviewId(job));
                assertThat(jobRow(job)).containsEntry("input_tokens", 29L).containsEntry("output_tokens", null);
                var stored = allBusinessRows();
                var jobBefore = jdbc.queryForMap("SELECT * FROM ai_job WHERE ai_job_id = ?", job);
                assertThat(candidate.call()).isFalse();
                assertThat(assertJob(job, "SUCCEEDED", null, false)).isEqualTo(completed);
                assertThat(jdbc.queryForMap("SELECT * FROM ai_job WHERE ai_job_id = ?", job)).isEqualTo(jobBefore);
                assertThat(allBusinessRows()).isEqualTo(stored);
                assertThat(writingRows()).isEqualTo(before);
            } finally {
                gateway.release();
            }
        }
    }

    /** PENDING 취소 커밋을 기다리던 실행기는 제공자 호출 없이 작업을 건너뛴다. */
    @Test void pendingCancellationWinsAgainstAWaitingClaim() throws Exception {
        Draft draft = draft(1);
        String before = allBusinessRows();
        try (var gateway = new Gateway(200, successEnvelope(BAZE_OUTPUT), false)) {
            long job = pendingBaze(draft);
            commitWhileWaiting(() -> jobService.cancel(1L, job), sql -> isLockingRead(sql) && sql.contains("from ai_job "),
                    () -> assertThat(execution.run(job)).isFalse(), "ai_job");
            assertThat(assertJob(job, "CANCELLED", null, false).path("result").isNull()).isTrue();
            assertThat(gateway.calls.get()).isZero();
            assertThat(allBusinessRows()).isEqualTo(before);
        }
    }

    /** 취소와 결과 저장이 같은 작업 행에서 경쟁하는 두 커밋 순서를 확인한다. */
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void cancellationAndCompletionRespectTheFirstCommit(boolean successFirst) throws Exception {
        Draft draft = draft(1);
        confirm(draft);
        String before = allBusinessRows();
        try (var gateway = new Gateway(200, successEnvelope(BAZE_OUTPUT), !successFirst)) {
            long job = pendingBaze(draft);
            if (successFirst) {
                commitWhileWaiting(() -> assertThat(execution.run(job)).isTrue(),
                        sql -> sql.startsWith("insert into content_review ("), () -> jobService.cancel(1L, job), "ai_job");
                JsonNode result = assertJob(job, "SUCCEEDED", null, false);
                assertThat(result.at("/result/resourceIds/contentReviewId").asString()).isEqualTo("" + reviewId(job));
                assertThat(suggestionCount(reviewId(job))).isOne();
                assertThat(jobRow(job)).containsEntry("input_tokens", 29L);
                var results = allBusinessRows();
                assertThat(cancel(job)).isEqualTo(result);
                assertThat(allBusinessRows()).isEqualTo(results);
            } else {
                try (var pool = Executors.newSingleThreadExecutor()) {
                    var running = pool.submit(() -> execution.run(job));
                    try {
                        gateway.awaitRequest();
                        commitWhileWaiting(() -> jobService.cancel(1L, job),
                                sql -> isLockingRead(sql) && sql.contains("from ai_job "), gateway::release, "ai_job");
                        assertThat(running.get(10, TimeUnit.SECONDS)).isTrue();
                    } finally {
                        gateway.release();
                    }
                }
                JsonNode result = assertJob(job, "CANCELLED", null, false);
                assertThat(result.path("result").isNull()).isTrue();
                assertThat(jobRow(job)).containsEntry("input_tokens", null).containsEntry("output_tokens", null);
                assertThat(allBusinessRows()).isEqualTo(before);
            }
            gateway.assertOneStoredModelCall();
        }
    }

    /** 루프백 HTTP 오류가 그대로 FAILED와 D-AI-01 코드로 전파되는지 확인한다. */
    @ParameterizedTest @CsvSource({"401,PROVIDER_UNAVAILABLE", "402,PROVIDER_UNAVAILABLE", "403,PROVIDER_UNAVAILABLE",
            "429,PROVIDER_RATE_LIMITED", "408,PROVIDER_TIMEOUT", "504,PROVIDER_TIMEOUT", "500,PROVIDER_UNAVAILABLE"})
    @ExtendWith(OutputCaptureExtension.class)
    void gatewayStatusesCloseTheStoredJob(int status, String code, CapturedOutput output) throws Exception {
        Draft draft = failureDraft();
        String payload = json.writeValueAsString(Map.of("detail", Map.of(
                "code", status, "message", BazeContentReviewProviderTest.GATEWAY_TEXT + draft.body() + Gateway.KEY)));
        try (var gateway = new Gateway(status, payload, false)) {
            runGatewayFailure(draft, acceptFailureJob(draft), code, gateway, 1, output);
        }
        assertThat(output.getAll()).contains("status=" + status);
    }

    /** W2-3-4와 동일한 출력 및 원문 자료를 실제 작업과 D-AI-01까지 실행한다. */
    @ParameterizedTest(name = "{0}") @MethodSource("invalidGatewayResults")
    @ExtendWith(OutputCaptureExtension.class)
    void invalidOutputsCloseTheStoredJob(String scenario, String payload, CapturedOutput output) throws Exception {
        Draft draft = failureDraft();
        try (var gateway = new Gateway(200, payload, false)) {
            runGatewayFailure(draft, acceptFailureJob(draft), "INVALID_AI_OUTPUT", gateway, 1, output);
        }
    }

    /** 외부 envelope와 내부 검토 JSON의 기존 합성 실패 자료를 재사용한다. */
    private static Stream<Arguments> invalidGatewayResults() {
        return Stream.concat(BazeContentReviewProviderTest.invalidEnvelopes(),
                BazeContentReviewProviderTest.invalidReviewContents().map(arguments -> {
                    Object[] pair = arguments.get();
                    return Arguments.of(pair[0], BazeContentReviewProviderTest.envelope((String) pair[1]));
                }));
    }

    /** 헤더 전과 본문 수신 중의 요청 시간 초과를 각각 한 번의 호출에서 확인한다. */
    @ParameterizedTest @ValueSource(booleans = {false, true})
    @ExtendWith(OutputCaptureExtension.class)
    void gatewayTimeoutClosesTheStoredJob(boolean duringBody, CapturedOutput output) throws Exception {
        Draft draft = failureDraft();
        try (var gateway = new Gateway(200, "{}", true, duringBody)) {
            long job = acceptFailureJob(draft);
            properties.getBaze().setRequestTimeout(Duration.ofSeconds(2));
            runGatewayFailure(draft, job, "PROVIDER_TIMEOUT", gateway, 1, output);
            assertThat(gateway.bodyStarted.getCount()).isEqualTo(duringBody ? 0L : 1L);
        }
    }

    /** 연결 거부와 실행 시점 설정·저장 제공자 오류는 HTTP 수신 없이 끝난다. */
    @ParameterizedTest @ValueSource(strings = {"refused", "removed-key", "removed-url", "unstructured", "provider", "prompt"})
    @ExtendWith(OutputCaptureExtension.class)
    void rejectsUnavailableGatewayBeforeAnyHttpReception(String scenario, CapturedOutput output) throws Exception {
        Draft draft = failureDraft();
        try (var gateway = new Gateway(200, "{}", false)) {
            long job = acceptFailureJob(draft);
            var settings = properties.getBaze();
            switch (scenario) {
                case "refused" -> {
                    int port;
                    try (var listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                        port = listener.getLocalPort();
                    }
                    settings.setBaseUrl("http://127.0.0.1:" + port + "/v1/gateway");
                }
                case "removed-key" -> settings.setApiKey(null);
                case "removed-url" -> settings.setBaseUrl(null);
                case "unstructured" -> settings.setStructuredOutput(false);
                case "provider" -> jdbc.update("UPDATE ai_job SET provider = 'unsupported' WHERE ai_job_id = ?", job);
                case "prompt" -> jdbc.update("UPDATE ai_job SET prompt_version = 'content-review-baze-v0' WHERE ai_job_id = ?", job);
                default -> throw new AssertionError(scenario);
            }
            runGatewayFailure(draft, job, "PROVIDER_UNAVAILABLE", gateway, 0, output);
            if ("refused".equals(scenario)) assertThat(output.getAll()).contains("ConnectException");
        }
    }

    /** 작업 스레드를 실제로 중단하고 실패 커밋과 스레드 종료를 확인한다. */
    @Test @ExtendWith(OutputCaptureExtension.class)
    void interruptClosesTheStoredJobWithoutCancellation(CapturedOutput output) throws Exception {
        Draft draft = failureDraft();
        String before = allBusinessRows();
        try (var gateway = new Gateway(200, "{}", true)) {
            long job = acceptFailureJob(draft);
            var task = new FutureTask<>(() -> execution.run(job));
            Thread worker = Thread.ofPlatform().daemon().start(task);
            try {
                gateway.awaitRequest();
                worker.interrupt();
                assertThat(task.get(10, TimeUnit.SECONDS)).isTrue();
                assertGatewayFailure(draft, job, "WORKER_INTERRUPTED", gateway, 1, output, before);
            } finally {
                gateway.release();
                worker.join(Duration.ofSeconds(10));
                assertThat(worker.isAlive()).isFalse();
            }
        }
    }

    /** 확인할 원문을 확정하고 기존 성공 검토와 제안을 비교 대상으로 준비한다. */
    private Draft failureDraft() {
        Draft existing = draft(1);
        confirm(existing);
        keepExistingReview(existing);
        var document = fixtures.document();
        String body = BazeContentReviewProviderTest.BODY.strip();
        var draft = new Draft(document, save(document.documentId(), body), body);
        confirm(draft);
        return draft;
    }

    /** EP-RV-01로 실제 BAZE 작업을 접수한다. 전송 주소는 현재 Gateway의 루프백 주소다. */
    private long acceptFailureJob(Draft draft) throws Exception {
        String oldProvider = properties.getProvider();
        properties.setProvider(AiJob.BAZE_PROVIDER);
        properties.getBaze().setModel(STORED_MODEL);
        try {
            return acceptOverHttp(draft);
        } finally {
            properties.setProvider(oldProvider);
        }
    }

    /** 접수 때 저장된 제공자를 공통 실행기로 실행하고 정상 실패 응답을 검사한다. */
    private void runGatewayFailure(Draft draft, long job, String code, Gateway gateway, int calls, CapturedOutput output)
            throws Exception {
        String before = allBusinessRows();
        assertThat(execution.run(job)).isTrue();
        assertGatewayFailure(draft, job, code, gateway, calls, output, before);
    }

    /** 실제 수신 수와 결과·토큰·업무 행 보존 및 로그와 응답의 비노출을 확인한다. */
    private void assertGatewayFailure(Draft draft, long job, String code, Gateway gateway, int calls,
            CapturedOutput output, String before) throws Exception {
        assertFailed(job, code);
        assertThat(jobRow(job)).containsEntry("status", "FAILED");
        assertThat(execution.run(job)).isFalse();
        assertThat(gateway.calls.get()).isEqualTo(calls);
        if (calls == 1) {
            gateway.assertOneStoredModelCall();
            assertThat(gateway.authorization.get()).isEqualTo("Bearer " + Gateway.KEY);
        }
        assertThat(allBusinessRows()).isEqualTo(before);
        String response = data(get("/api/ai-jobs/" + job)).toString();
        for (String material : List.of(Gateway.KEY, BazeContentReviewProviderTest.GATEWAY_TEXT, draft.body(),
                BazeContentReviewPrompts.SYSTEM, "Bearer ")) {
            assertThat(response).doesNotContain(material);
            assertThat(output.getAll()).doesNotContain(material);
        }
    }

    /** 제공자 오류와 출력 검증 오류는 1회 호출 뒤 기존 작업 코드로 닫힌다. */
    @ParameterizedTest @ValueSource(ints = {429, 200})
    void rejectsProviderFailureAndInvalidAiOutput(int httpStatus) throws Exception {
        Draft draft = draft(1);
        keepExistingReview(draft);
        String before = allBusinessRows();
        try (var gateway = new Gateway(httpStatus, successEnvelope("{}"), false)) {
            long job = pendingBaze(draft);
            assertThat(execution.run(job)).isTrue();
            String code = httpStatus == 429 ? "PROVIDER_RATE_LIMITED" : "INVALID_AI_OUTPUT";
            assertFailed(job, code);
            assertThat(allBusinessRows()).isEqualTo(before);
            jdbc.update("UPDATE product SET material = '구리' WHERE product_id = ?", draft.data().productId());
            assertThat(cancel(job)).isEqualTo(assertJob(job, "FAILED", code, true));
            gateway.assertOneStoredModelCall();
        }
    }

    /** 오래 대기한 두 상태를 공통 복구기가 종료하며 업무 행은 보존한다. */
    @Test void recoversExpiredJobsWithoutResults() throws Exception {
        Draft draft = draft(1);
        keepExistingReview(draft);
        String before = allBusinessRows();
        Instant old = clock.instant().minus(properties.getPendingTimeout()).minus(properties.getRunningTimeout())
                .minusSeconds(60);
        var provider = providers.current().orElseThrow();
        long expired = pending(draft, old, provider);
        long interrupted = pending(draft, old, provider);
        tx.executeWithoutResult(status -> jobs.findByIdForUpdate(interrupted).orElseThrow().start(old));
        execution.recover();
        assertFailed(expired, "QUEUE_EXPIRED");
        assertFailed(interrupted, "WORKER_INTERRUPTED");
        assertThat(allBusinessRows()).isEqualTo(before);
    }

    /** 검토 INSERT 또는 제안 첫 INSERT 직후 같은 연결에서 행을 읽고 실패시킨다. */
    @ParameterizedTest @ValueSource(ints = {0, 1})
    void rollsBackAfterPhysicalInserts(int insertedSuggestions) throws Exception {
        Draft draft = draft(3);
        keepExistingReview(draft);
        String before = allBusinessRows();
        long job = pending(draft, clock.instant(), providers.current().orElseThrow());
        var preparedSuggestions = new AtomicInteger();
        var observed = new AtomicInteger();
        RecordingStatementInspector.beforeFirst(sql -> sql.startsWith("insert into content_review_suggestion ")
                && preparedSuggestions.getAndIncrement() == insertedSuggestions, () -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(jobRow(job)).containsEntry("status", "RUNNING");
            assertThat(suggestionCount(reviewId(job))).isEqualTo(insertedSuggestions);
            observed.incrementAndGet();
            throw new IllegalStateException("검토 INSERT 이후의 테스트 실패");
        });
        assertThat(execution.run(job)).isTrue();
        assertThat(observed.get()).isOne();
        assertFailed(job, "RESULT_SAVE_FAILED");
        assertThat(allBusinessRows()).isEqualTo(before);
    }

    /** 실행기의 마지막 flush 뒤 커밋 직전에 실패시켜 상태와 토큰도 함께 롤백되는지 확인한다. */
    @Test void rollsBackFlushedSuccessStatusAndTokensWhenCommitFails() throws Exception {
        Draft draft = draft(1);
        keepExistingReview(draft);
        String before = allBusinessRows();
        try (var gateway = new Gateway(200, successEnvelope(BAZE_OUTPUT), false)) {
            long job = pendingBaze(draft);
            var observed = new AtomicInteger();
            RecordingStatementInspector.beforeFirst(sql -> sql.startsWith("insert into content_review "), () ->
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        /** 같은 연결에서 SQL 반영을 직접 확인한 뒤 커밋을 중단한다. */
                        @Override public void beforeCommit(boolean readOnly) {
                            assertThat(jobRow(job)).containsEntry("status", "SUCCEEDED").containsEntry("input_tokens", 29L);
                            assertThat(suggestionCount(reviewId(job))).isOne();
                            observed.incrementAndGet();
                            throw new IllegalStateException("커밋 직전의 테스트 실패");
                        }
                    }));
            assertThat(execution.run(job)).isTrue();
            assertThat(observed.get()).isOne();
            assertFailed(job, "RESULT_SAVE_FAILED");
            assertThat(allBusinessRows()).isEqualTo(before);
            gateway.assertOneStoredModelCall();
        }
    }

    /** 원문과 W1 문서 관계를 함께 보관한다. */
    private record Draft(ReviewMysqlFixtures.Document data, long source, String body) {
        /** 해당 검토에 링크될 W1 문서 ID다. */
        long documentId() { return data.documentId(); }
    }

    /** W1 저장 서비스로 검토할 원문을 현재 글에 둔다. */
    private Draft draft(int count) {
        var data = fixtures.document();
        String body = "유기로 만들었어요 🥣\n" + String.join("\n", LINES.subList(0, count));
        long source = save(data.documentId(), body);
        return new Draft(data, source, body);
    }

    /** 현재 version으로 W1 사용자 본문을 저장해 새 버전 ID를 구한다. */
    private long save(long document, String body) {
        descriptions.saveRevision(1L, document, new RevisionCreateCommand(documentVersion(document), TITLE, body));
        return jdbc.queryForObject("SELECT current_revision_id FROM content_document WHERE content_document_id = ?",
                Long.class, document);
    }

    /** 현재 글을 기존 W1 확정 서비스로 확정한다. */
    private void confirm(Draft draft) {
        assertThat(descriptions.confirm(1L, draft.documentId(),
                new ConfirmRevisionCommand(documentVersion(draft.documentId()), draft.source())).confirmedNow()).isTrue();
    }

    /** W1 충돌 검증에 넘길 현재 문서 version이다. */
    private long documentVersion(long document) {
        return jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ?", Long.class, document);
    }

    /** EP-RV-01 계약의 요청 해시·스냅샷·메타데이터로 PENDING 작업만 직접 준비한다. */
    private long pending(Draft draft, Instant at, ContentReviewProvider provider) {
        return tx.execute(status -> {
            var document = writing.requireDocument(1L, draft.documentId());
            var source = writing.requireRevision(document, draft.source());
            var snapshot = ContentReviewSnapshot.of(document, source, writing.currentInputs(document));
            String hash = CanonicalJson.sha256Hex(Map.of("method", "POST", "path",
                    "/api/documents/" + draft.documentId() + "/reviews", "body",
                    Map.of("expectedVersion", "" + document.getVersion(), "contentRevisionId", "" + draft.source())));
            String model = AiJob.BAZE_PROVIDER.equals(provider.provider()) ? STORED_MODEL : provider.currentModelName();
            return jobs.save(AiJob.accept(1L, AiJobPurpose.CONTENT_REVIEW, document.getProductId(), UUID.randomUUID().toString(),
                    hash, snapshot.canonicalJson(), ContentReviewSnapshot.SCHEMA_VERSION, provider.promptVersion(),
                    provider.provider(), model, at)).getAiJobId();
        });
    }

    /** 전역 제공자는 mock인 상태에서 접수 때 고정된 BAZE 메타데이터만 준비한다. */
    private long pendingBaze(Draft draft) {
        return pending(draft, clock.instant(), providers.forJob(AiJob.BAZE_PROVIDER, BazeContentReviewPrompts.PROMPT_VERSION));
    }

    /** 실패·복구가 이전 성공 결과와 제안도 보존하는지 확인할 행을 실제 실행기로 만든다. */
    private void keepExistingReview(Draft draft) {
        long existing = pending(draft, clock.instant(), providers.current().orElseThrow());
        assertThat(execution.run(existing)).isTrue();
        assertThat(suggestionCount(reviewId(existing))).isPositive();
    }

    /** D-AI-01의 상태·출처와 오류 결과를 읽는다. */
    private JsonNode assertJob(long job, String state, String code, boolean changed) throws Exception {
        JsonNode response = data(get("/api/ai-jobs/" + job));
        assertThat(response.path("status").asString()).isEqualTo(state);
        assertThat(response.path("sourceChanged").asBoolean()).isEqualTo(changed);
        assertThat(response.path("errorCode")).isEqualTo(code == null ? json.readTree("null") : json.valueToTree(code));
        return response;
    }

    /** 실패한 작업은 상태만 남기고 결과나 토큰을 저장하지 않는다. */
    private void assertFailed(long job, String code) throws Exception {
        JsonNode response = assertJob(job, "FAILED", code, false);
        assertThat(response.path("result").isNull()).isTrue();
        assertThat(jobRow(job)).containsEntry("input_tokens", null).containsEntry("output_tokens", null);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_review WHERE ai_job_id = ?", Long.class, job)).isZero();
    }

    /** D-AI-02의 취소 응답을 받는다. */
    private JsonNode cancel(long job) throws Exception {
        return data(post("/api/ai-jobs/" + job + "/cancellation"));
    }

    /** EP-RV-02·03의 파생값과 원문이 실제 저장된 검토를 가리키는지 확인한다. */
    private JsonNode assertReview(Draft draft, long review, int count, boolean current, boolean changed) throws Exception {
        JsonNode detail = data(get("/api/reviews/" + review));
        JsonNode item = detail.path("review");
        assertThat(item.path("contentRevisionId").asString()).isEqualTo("" + draft.source());
        assertThat(item.path("isCurrentRevision").asBoolean()).isEqualTo(current);
        assertThat(item.path("sourceChanged").asBoolean()).isEqualTo(changed);
        assertThat(item.path("suggestionCount").asInt()).isEqualTo(count);
        assertThat(detail.path("sourceRevision").path("body").asString()).isEqualTo(draft.body());
        assertThat(detail.path("suggestions").size()).isEqualTo(count);
        JsonNode history = data(get("/api/documents/" + draft.documentId() + "/reviews"));
        assertThat(history.path("items").get(0)).isEqualTo(item);
        return detail;
    }

    /** 운영 Controller와 JSON 매핑을 거친 200 응답에서 본문 데이터를 꺼낸다. */
    private JsonNode data(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(authed(request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    /** SQL에서 읽은 한 작업의 유일한 검토 ID다. */
    private long reviewId(long job) {
        return jdbc.queryForObject("SELECT content_review_id FROM content_review WHERE ai_job_id = ?", Long.class, job);
    }

    /** SQL에서 읽은 검토 제안 수이며 INSERT의 실제 실행도 같은 트랜잭션에서 확인할 수 있다. */
    private long suggestionCount(long review) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM content_review_suggestion WHERE content_review_id = ?",
                Long.class, review);
    }

    /** DB에서 확인할 작업의 상태와 사용량이다. */
    private Map<String, Object> jobRow(long id) {
        return jdbc.queryForMap("SELECT status, input_tokens, output_tokens FROM ai_job WHERE ai_job_id = ?", id);
    }

    /** 검토의 입력에 속하는 업무 행 전체를 비교한다. */
    private String writingRows() {
        return rows("content_document", "content_revision", "work_project", "product", "creator_profile");
    }

    /** 검토·제안을 포함한 업무 행 전체를 비교한다. */
    private String allBusinessRows() {
        return writingRows() + rows("content_review", "content_review_suggestion");
    }

    /** 고정 테스트 테이블의 행을 PK 순서로 읽는다. */
    private String rows(String... tables) {
        StringBuilder result = new StringBuilder();
        for (String table : tables) {
            result.append(jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1"));
        }
        return result.toString();
    }

    /** 생성 SQL에 포함된 명시적 잠금 읽기만 구분한다. */
    private static boolean isLockingRead(String sql) {
        return sql.contains(" for update") || sql.contains(" for share") || sql.contains(" lock in share mode");
    }

    /** 공통 BAZE 클라이언트가 읽는 루프백 성공 응답을 만들고 미보고 토큰을 생략한다. */
    private String successEnvelope(String content) {
        return json.writeValueAsString(Map.of("choices", List.of(Map.of("finish_reason", "stop",
                "message", Map.of("content", content))), "usage", Map.of("prompt_tokens", 29)));
    }

    /** 가짜 키와 127.0.0.1 주소만 사용하는 게이트웨이다. 응답을 막아 실제 작업과 업무 변경을 교차 실행할 수 있다. */
    private final class Gateway implements AutoCloseable {
        /** 루프백 전용의 합성 키다. */
        private static final String KEY = "loopback-review-test-key";
        private final HttpServer server;
        private final AiProperties.Baze baze = properties.getBaze();
        private final String oldUrl = baze.getBaseUrl();
        private final String oldKey = baze.getApiKey();
        private final String oldModel = baze.getModel();
        private final boolean oldStructured = baze.isStructuredOutput();
        private final Duration oldTimeout = baze.getRequestTimeout();
        private final CountDownLatch received = new CountDownLatch(1);
        private final CountDownLatch bodyStarted = new CountDownLatch(1);
        private final CountDownLatch respond;
        private final AtomicInteger calls = new AtomicInteger();
        private final AtomicReference<JsonNode> request = new AtomicReference<>();
        private final AtomicReference<String> authorization = new AtomicReference<>();

        /** 서버 전체 설정은 그대로 두고 해당 문맥의 BAZE 전송 주소와 테스트 메타데이터만 일시적으로 바꾼다. */
        Gateway(int code, String body, boolean block) throws IOException {
            this(code, body, block, false);
        }

        /** 헤더와 첫 바이트가 도착한 뒤 응답 본문을 끝까지 받지 못하는 경우도 제어한다. */
        Gateway(int code, String body, boolean block, boolean startBody) throws IOException {
            respond = new CountDownLatch(block ? 1 : 0);
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/gateway/chat/completions/", exchange -> {
                try (exchange) {
                    calls.incrementAndGet();
                    request.set(json.readTree(exchange.getRequestBody()));
                    authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                    received.countDown();
                    if (startBody) {
                        exchange.sendResponseHeaders(code, 100);
                        exchange.getResponseBody().write('{');
                        exchange.getResponseBody().flush();
                        bodyStarted.countDown();
                    }
                    if (!respond.await(20, TimeUnit.SECONDS)) return;
                    if (startBody) return;
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(code, bytes.length);
                    exchange.getResponseBody().write(bytes);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
            server.start();
            baze.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/gateway");
            baze.setApiKey(KEY);
            baze.setModel("different-current-model");
            baze.setStructuredOutput(true);
            baze.setRequestTimeout(Duration.ofSeconds(25));
        }

        /** 호출이 RUNNING에서 게이트웨이까지 왔음을 확인한다. */
        void awaitRequest() throws InterruptedException {
            assertThat(received.await(10, TimeUnit.SECONDS)).isTrue();
        }

        /** 대기 중인 가짜 응답을 전송하게 한다. */
        void release() {
            respond.countDown();
        }

        /** 접수 모델과 구조화 검토 프롬프트로 단 한 번 HTTP 요청했는지 확인한다. */
        void assertOneStoredModelCall() {
            assertThat(calls.get()).isOne();
            assertThat(request.get().path("model").asString()).isEqualTo(STORED_MODEL);
            assertThat(request.get().at("/response_format/json_schema/name").asString()).isEqualTo("content_review");
        }

        /** 캐시 문맥을 공유하는 후속 테스트를 위해 전송 설정을 원복하고 로컬 서버를 닫는다. */
        @Override public void close() {
            release();
            server.stop(0);
            baze.setBaseUrl(oldUrl);
            baze.setApiKey(oldKey);
            baze.setModel(oldModel);
            baze.setStructuredOutput(oldStructured);
            baze.setRequestTimeout(oldTimeout);
        }
    }
}
