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

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiJobTargets;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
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
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
    @BeforeEach void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(webContext).build();
        fixtures = new ReviewMysqlFixtures(jdbc);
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
        assertThat(sql.get(3)).startsWith("select").contains("from creator_profile ", "for update");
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
        var response = mvc.perform(post(path).header("Idempotency-Key", UUID.randomUUID().toString())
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
            assertThat(locks).hasSize(2).allSatisfy(sql -> assertThat(sql).contains("from ai_job ", "for update"));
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
                        workProjects.update(draft.data().workId(), new WorkPatchCommand(0, PatchValue.absent(),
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
        descriptions.saveRevision(document, new RevisionCreateCommand(documentVersion(document), TITLE, body));
        return jdbc.queryForObject("SELECT current_revision_id FROM content_document WHERE content_document_id = ?",
                Long.class, document);
    }

    /** 현재 글을 기존 W1 확정 서비스로 확정한다. */
    private void confirm(Draft draft) {
        assertThat(descriptions.confirm(draft.documentId(),
                new ConfirmRevisionCommand(documentVersion(draft.documentId()), draft.source())).confirmedNow()).isTrue();
    }

    /** W1 충돌 검증에 넘길 현재 문서 version이다. */
    private long documentVersion(long document) {
        return jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ?", Long.class, document);
    }

    /** EP-RV-01 계약의 요청 해시·스냅샷·메타데이터로 PENDING 작업만 직접 준비한다. */
    private long pending(Draft draft, Instant at, ContentReviewProvider provider) {
        return tx.execute(status -> {
            var document = writing.requireDocument(draft.documentId());
            var source = writing.requireRevision(document, draft.source());
            var snapshot = ContentReviewSnapshot.of(document, source, writing.currentInputs(document));
            String hash = CanonicalJson.sha256Hex(Map.of("method", "POST", "path",
                    "/api/documents/" + draft.documentId() + "/reviews", "body",
                    Map.of("expectedVersion", "" + document.getVersion(), "contentRevisionId", "" + draft.source())));
            String model = AiJob.BAZE_PROVIDER.equals(provider.provider()) ? STORED_MODEL : provider.currentModelName();
            return jobs.save(AiJob.accept(AiJobPurpose.CONTENT_REVIEW, document.getProductId(), UUID.randomUUID().toString(),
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
        return json.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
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
        private final HttpServer server;
        private final AiProperties.Baze baze = properties.getBaze();
        private final String oldUrl = baze.getBaseUrl();
        private final String oldKey = baze.getApiKey();
        private final String oldModel = baze.getModel();
        private final boolean oldStructured = baze.isStructuredOutput();
        private final Duration oldTimeout = baze.getRequestTimeout();
        private final CountDownLatch received = new CountDownLatch(1);
        private final CountDownLatch respond;
        private final AtomicInteger calls = new AtomicInteger();
        private final AtomicReference<JsonNode> request = new AtomicReference<>();

        /** 서버 전체 설정은 그대로 두고 해당 문맥의 BAZE 전송 주소와 테스트 메타데이터만 일시적으로 바꾼다. */
        Gateway(int code, String body, boolean block) throws IOException {
            respond = new CountDownLatch(block ? 1 : 0);
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/gateway/chat/completions/", exchange -> {
                try (exchange) {
                    calls.incrementAndGet();
                    request.set(json.readTree(exchange.getRequestBody()));
                    received.countDown();
                    if (!respond.await(20, TimeUnit.SECONDS)) return;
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
            baze.setApiKey("loopback-review-test-key");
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
