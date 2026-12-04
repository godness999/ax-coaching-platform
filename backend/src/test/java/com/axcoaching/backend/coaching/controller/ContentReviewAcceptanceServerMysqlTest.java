package com.axcoaching.backend.coaching.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.coaching.dto.ReviewRequest;
import com.axcoaching.backend.coaching.service.ContentReviewSnapshot;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ContextConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 기존 로컬 서버 문맥에서 실제 Tomcat, 접수 서비스, 격리 MySQL 및 Mock 실행을 확인한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewAcceptanceServerMysqlTest extends ReviewMysqlTestSupport {
    /** 스냅샷에 고정할 한국어·이모지 제목이다. */
    private static final String TITLE = "유기 그릇 🥣";
    /** 상세 응답에서 이모지·개행 보존과 공백 제안을 확인할 본문이다. */
    private static final String BODY = "작가가  직접 만들었어요.\n유기로 만든 그릇입니다 🥣.";
    /** 격리 자료에 존재하지 않는 문서나 버전을 가리키는 ID다. */
    private static final long ABSENT = Long.MAX_VALUE;

    @LocalServerPort int port;
    @Autowired AiJobExecution execution;
    @Autowired AiJobRepository jobs;
    @Autowired AiProperties properties;
    @Autowired ProductDescriptionService descriptions;
    @Autowired ProductDescriptionReviewSupport writing;
    @Autowired ResultRecorder results;
    @Autowired JsonMapper json;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    /** AUTH-1-2B: 프로필 1에 붙인 시험 계정의 실제 로그인 세션(쿠키·세션 문맥·CSRF). */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private AuthHttpSession session;
    private ReviewMysqlFixtures fixtures;

    /** 기존 격리 정리 절차가 준비한 자료에 테스트 행을 추가한다. */
    @BeforeEach void prepareFixtures() {
        fixtures = new ReviewMysqlFixtures(jdbc);
        TestAccounts.resetLoginLimits(limits);
        session = loginAsProfileOne();
        assertThat(properties.getProvider()).isEqualTo(AiJob.MOCK_PROVIDER);
        assertThat(properties.isWorkerEnabled()).isFalse();
    }

    /** 확정 글을 접수해서 PENDING을 확인한 뒤 공통 실행기로 돌리고 각 결과 API와 업무 행을 비교한다. */
    @Test void acceptsConfirmedTextAndServesTheCompletedMockReview() throws Exception {
        var draft = fixtures.document();
        long doc = draft.documentId();
        long revision = save(doc, BODY);
        assertThat(descriptions.confirm(1L, doc, new ConfirmRevisionCommand(version(doc), revision)).confirmedNow()).isTrue();
        long expectedVersion = version(doc);
        jdbc.update("UPDATE product SET name = NULL, material = NULL WHERE product_id = ?", draft.productId());
        String brandText = "브랜드 문서의 최신 확정 본문입니다.";
        long oldBrandId = recordBrand("이전 브랜드 본문입니다.");
        long brandId = recordBrand(brandText);
        assertThat(brandId).isNotEqualTo(oldBrandId);
        String key = key();
        var before = businessRows();
        var existingResults = reviewRows();

        HttpResult accepted = review(doc, expectedVersion, revision, key);
        long jobId = accepted.jobId(false, "PENDING");
        assertThat(businessRows()).isEqualTo(before);
        assertThat(reviewRows()).isEqualTo(existingResults);
        AiJob row = jobs.findById(jobId).orElseThrow();
        assertThat(row.getIdempotencyKey()).isEqualTo(key);
        assertThat(row.getRequestHash()).isEqualTo(new ReviewRequest("" + expectedVersion, "" + revision).toCommand(doc, key).requestHash());
        assertThat(row.getProvider()).isEqualTo(AiJob.MOCK_PROVIDER);
        assertThat(row.getModelName()).isEqualTo("depth-template-v1");
        assertThat(row.getPromptVersion()).isEqualTo("content-review-template-v1");
        assertThat(row.getSnapshotSchemaVersion()).isEqualTo(1);
        assertThat(row.getCreatedAt()).isNotNull();
        var snapshot = ContentReviewSnapshot.parse(row.getInputSnapshot());
        assertThat(snapshot.target()).isEqualTo(new ContentReviewSnapshot.Target(
                doc, draft.workId(), draft.productId(), expectedVersion, revision));
        assertThat(snapshot.text().title()).isEqualTo(TITLE);
        assertThat(snapshot.text().body()).isEqualTo(BODY);
        assertThat(snapshot.inputs().brandDocument().resultId()).isEqualTo(brandId);
        assertThat(snapshot.inputs().brandDocument().body()).isEqualTo(brandText);
        assertThat(snapshot.inputHash()).isEqualTo(tx.execute(status -> writing.currentInputHash(writing.requireDocument(1L, doc))));
        assertThat(accepted.location()).isEqualTo("/api/ai-jobs/" + jobId);
        System.out.printf("W2-3-6 POST %s %s -> %s %s %s%n", reviews(doc), body(expectedVersion, revision),
                accepted.status(), accepted.location(), accepted.json());

        assertThat(get(accepted.location()).data().path("status").asString()).isEqualTo("PENDING");
        assertThat(execution.run(jobId)).isTrue();
        JsonNode result = get(accepted.location()).data();
        assertThat(result.path("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(result.path("simulated").asBoolean()).isTrue();
        assertThat(result.path("inputTokens").isNull()).isTrue();
        assertThat(result.path("outputTokens").isNull()).isTrue();
        assertThat(result.at("/result/type").asString()).isEqualTo("CONTENT_REVIEW");
        String resultUrl = result.at("/result/url").asString();
        long reviewId = jdbc.queryForObject("SELECT content_review_id FROM content_review WHERE ai_job_id = ?", Long.class, jobId);
        assertThat(resultUrl).isEqualTo("/api/reviews/" + reviewId);
        assertThat(result.at("/result/resourceIds")).isEqualTo(json.valueToTree(Map.of(
                "contentDocumentId", "" + doc, "contentRevisionId", "" + revision, "contentReviewId", "" + reviewId)));
        JsonNode item = get(resultUrl).data();
        assertThat(item.at("/sourceRevision/body").asString()).isEqualTo(BODY);
        assertThat(item.at("/sourceRevision/sourceType").asString()).isEqualTo("MANUAL_EDIT");
        assertThat(item.at("/sourceRevision/isLatestConfirmed").asBoolean()).isTrue();
        assertThat(item.at("/review/missingInformation").asString()).contains("상품명");
        assertThat(item.path("suggestions").size()).isOne();
        assertThat(get(reviews(doc)).data().at("/items/0")).isEqualTo(item.path("review"));
        assertThat(businessRows()).isEqualTo(before);
        assertThat(review(doc, expectedVersion, revision, key).jobId(true, "SUCCEEDED")).isEqualTo(jobId);
        assertThat(jobCount()).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_review_suggestion", Long.class)).isOne();
    }

    /** 실제 서버에서도 공통 오류 처리가 요청 검증에 적용되며 업무 행을 쓰지 않는다. */
    @Test void rejectsMalformedHttpWithoutWritingRows() throws Exception {
        var draft = fixtures.document();
        long doc = draft.documentId();
        long source = save(doc, BODY);
        var before = businessRows();
        var existingResults = reviewRows();
        send(request(reviews(doc)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body(version(doc), source))).build())
                .assertError(400, "INVALID_REQUEST");
        post(reviews(0), key(), body(version(doc), source)).assertError(400, "INVALID_REQUEST");
        post(reviews(doc), key(), "{}").assertError(422, "VALIDATION_FAILED");
        post(reviews(doc), key(), "{\"expectedVersion\":3,\"contentRevisionId\":\"" + source + "\"}")
                .assertError(400, "INVALID_REQUEST");
        post(reviews(doc), key(), body(version(doc), source) + " {}").assertError(400, "INVALID_REQUEST");
        send(request(reviews(doc)).header("Content-Type", "text/plain").header("Idempotency-Key", key())
                .POST(HttpRequest.BodyPublishers.ofString(body(version(doc), source))).build())
                .assertError(415, "UNSUPPORTED_MEDIA_TYPE");
        assertThat(jobCount()).isZero();
        assertThat(businessRows()).isEqualTo(before);
        assertThat(reviewRows()).isEqualTo(existingResults);
    }

    /** 기존 AI 초안과 제안 반영 버전도 현재 글이면 검토할 수 있다. */
    @ParameterizedTest @ValueSource(strings = {"AI_GENERATED", "REVIEW_APPLIED"})
    void acceptsOtherCurrentTextTypes(String sourceType) throws Exception {
        var draft = fixtures.document();
        long source = fixtures.revision(draft.documentId(), 1, sourceType);
        if (sourceType.equals("AI_GENERATED")) {
            jdbc.update("UPDATE content_revision SET ai_job_id = ? WHERE content_revision_id = ?",
                    fixtures.job(draft.productId(), "PRODUCT_DESCRIPTION"), source);
        }
        jdbc.update("UPDATE content_document SET current_revision_id = ?, version = 1 WHERE content_document_id = ?",
                source, draft.documentId());
        long jobId = review(draft.documentId(), 1, source, key()).jobId(false, "PENDING");
        var frozen = ContentReviewSnapshot.parse(jobs.findById(jobId).orElseThrow().getInputSnapshot());
        assertThat(frozen.text().sourceType().name()).isEqualTo(sourceType);
        assertThat(execution.run(jobId)).isTrue();
        assertThat(get("/api/ai-jobs/" + jobId).data().path("status").asString()).isEqualTo("SUCCEEDED");
    }

    /** 문서 자격과 원문 소속부터 작업 상품까지 앞선 오류가 뒤 조건보다 우선한다. */
    @Test void rejectsIneligibleDocumentsAndChecksBusinessErrorsInOrder() throws Exception {
        var draft = fixtures.document();
        var other = fixtures.document();
        long doc = draft.documentId();
        long source = fixtures.revision(doc, 1, "AI_GENERATED");
        jdbc.update("UPDATE content_revision SET ai_job_id = ? WHERE content_revision_id = ?",
                fixtures.job(draft.productId(), "PRODUCT_DESCRIPTION"), source);
        long foreign = save(other.documentId(), BODY);
        long result = fixtures.insert("""
                INSERT INTO content_document (creator_profile_id, document_type, result_source, created_at, updated_at)
                VALUES (1, 'BRAND_DOCUMENT', 'BRAND_DOCUMENT', ?, ?)
                """, ReviewMysqlFixtures.STAMP, ReviewMysqlFixtures.STAMP);
        long unlinked = fixtures.insert("""
                INSERT INTO content_document (creator_profile_id, product_id, document_type, created_at, updated_at)
                VALUES (1, ?, 'PRODUCT_DESCRIPTION', ?, ?)
                """, draft.productId(), ReviewMysqlFixtures.STAMP, ReviewMysqlFixtures.STAMP);
        for (long id : new long[] {ABSENT, result, unlinked}) {
            rejected(id, 90, source, key(), 404, "RESOURCE_NOT_FOUND");
        }
        for (long id : new long[] {ABSENT, foreign}) {
            rejected(doc, 90, id, key(), 404, "RESOURCE_NOT_FOUND");
        }
        var conflict = rejected(doc, 90, source, key(), 409, "VERSION_CONFLICT");
        assertThat(conflict.at("/error/details")).isEqualTo(json.valueToTree(Map.of(
                "resourceType", "CONTENT_DOCUMENT", "resourceId", "" + doc, "currentVersion", "0")));
        rejected(doc, 0, source, key(), 409, "DOCUMENT_EMPTY");
        long current = save(doc, BODY);
        jdbc.update("UPDATE work_project SET product_id = ?, version = version + 1 WHERE work_project_id = ?",
                other.productId(), draft.workId());
        rejected(doc, version(doc), source, key(), 409, "CURRENT_REVISION_CHANGED");
        var mismatch = rejected(doc, version(doc), current, key(), 409, "WORK_PRODUCT_CHANGED");
        assertThat(mismatch.at("/error/details")).isEqualTo(json.valueToTree(Map.of(
                "documentProductId", "" + draft.productId(), "workProductId", "" + other.productId())));
    }

    /** W2의 키 범위가 문서·원문·version 및 W1·문답 생성과 공유되는지 확인한다. */
    @Test void sharesIdempotencyAcrossDocumentsAndAiPurposesAndReplaysAfterEdits() throws Exception {
        var draft = fixtures.document();
        var other = fixtures.document();
        long doc = draft.documentId();
        long current = save(doc, BODY);
        long expectedVersion = version(doc);
        String key = key();
        long first = review(doc, expectedVersion, current, key).jobId(false, "PENDING");
        assertThat(post(reviews(doc), key, """
                { "contentRevisionId": "%s", "expectedVersion": "%s" }
                """.formatted(current, expectedVersion)).jobId(true, "PENDING")).isEqualTo(first);
        rejected(doc, expectedVersion + 1, current, key, 409, "IDEMPOTENCY_KEY_REUSED");
        rejected(doc, expectedVersion, ABSENT, key, 409, "IDEMPOTENCY_KEY_REUSED");
        rejected(other.documentId(), expectedVersion, current, key, 409, "IDEMPOTENCY_KEY_REUSED");
        long second = review(doc, expectedVersion, current, key()).jobId(false, "PENDING");
        assertThat(second).isNotEqualTo(first);
        String sourceHash = ContentReviewSnapshot.parse(jobs.findById(first).orElseThrow().getInputSnapshot()).inputHash();

        String changedBody = "한 번 더 고친 글입니다.";
        long changed = save(doc, changedBody);
        assertThat(review(doc, expectedVersion, current, key).jobId(true, "PENDING")).isEqualTo(first);
        long changedJob = review(doc, version(doc), changed, key()).jobId(false, "PENDING");
        var changedSnapshot = ContentReviewSnapshot.parse(jobs.findById(changedJob).orElseThrow().getInputSnapshot());
        assertThat(changedSnapshot.text().body()).isEqualTo(changedBody);
        assertThat(changedSnapshot.inputHash()).isEqualTo(sourceHash);

        String w1 = key();
        assertThat(post("/api/documents/" + doc + "/generations", w1,
                "{\"expectedVersion\":\"" + version(doc) + "\"}").status()).isEqualTo(202);
        rejected(doc, version(doc), changed, w1, 409, "IDEMPOTENCY_KEY_REUSED");
        jdbc.update("UPDATE creator_profile SET creator_name = '작가', work_field = '유기', workshop_name = '공방' "
                + "WHERE creator_profile_id = 1");
        jdbc.update("UPDATE story_answer SET answer_text = '처음 배운 날의 기억이에요', version = version + 1 "
                + "WHERE question_key = 'ORIGIN'");
        long directionVersion = jdbc.queryForObject("SELECT version FROM choice_item WHERE item_key = 'DIRECTION'", Long.class);
        String onboarding = key();
        assertThat(post("/api/onboarding/choice-items/DIRECTION/generations", onboarding,
                "{\"expectedVersion\":\"" + directionVersion + "\"}").status()).isEqualTo(202);
        rejected(doc, version(doc), changed, onboarding, 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(jobCount()).isEqualTo(5);
    }

    /** 제공자·전역 대기열·속도·스냅샷 우선순위 및 같은 키 재생의 우회를 확인한다. */
    @Test void appliesProviderAndSharedLimitsBeforeSnapshotAndStillReplays() throws Exception {
        var draft = fixtures.document();
        long doc = draft.documentId();
        long current = save(doc, BODY);
        String key = key();
        long acceptedVersion = version(doc);
        long first = review(doc, acceptedVersion, current, key).jobId(false, "PENDING");
        long large = save(doc, "가".repeat(49_999));
        expandSources(draft.productId());
        long v = version(doc);
        for (int i = 1; i < properties.getMaxUnfinished(); i++) {
            boolean writingJob = i % 2 == 0;
            seedJob(draft.productId(), writingJob ? "PRODUCT_DESCRIPTION" : "ONBOARDING_DIRECTION", i <= 2);
        }

        var baze = properties.getBaze();
        String oldUrl = baze.getBaseUrl();
        String oldKey = baze.getApiKey();
        String oldModel = baze.getModel();
        boolean oldStructured = baze.isStructuredOutput();
        try {
            properties.setProvider("unconfigured");
            rejected(doc, v, large, key(), 503, "AI_NOT_CONFIGURED");
            assertThat(review(doc, acceptedVersion, current, key).jobId(true, "PENDING")).isEqualTo(first);
            properties.setProvider("baze");
            baze.setBaseUrl("http://127.0.0.1:1/v1/gateway");
            baze.setApiKey("fake-local-only-key");
            baze.setModel("local-review-model");
            baze.setStructuredOutput(false);
            assertThat(properties.providerConfigured()).isTrue();
            rejected(doc, v, large, key(), 503, "AI_NOT_CONFIGURED");
            baze.setStructuredOutput(true);
            baze.setModel("");
            rejected(doc, v, large, key(), 503, "AI_NOT_CONFIGURED");
        } finally {
            properties.setProvider("mock");
            baze.setBaseUrl(oldUrl);
            baze.setApiKey(oldKey);
            baze.setModel(oldModel);
            baze.setStructuredOutput(oldStructured);
        }
        rejected(doc, v, large, key(), 503, "AI_QUEUE_FULL");
        assertThat(review(doc, acceptedVersion, current, key).jobId(true, "PENDING")).isEqualTo(first);

        jdbc.update("UPDATE ai_job SET status = 'CANCELLED', finished_at = UTC_TIMESTAMP(6), cancel_requested_at = UTC_TIMESTAMP(6)");
        HttpResult rate = review(doc, v, large, key());
        rate.assertError(429, "AI_RATE_LIMITED");
        String retry = rate.json().at("/error/details/retryAfterSeconds").asString();
        assertThat(Long.parseLong(retry)).isBetween(1L, properties.getRateWindow().toSeconds());
        assertThat(rate.response().headers().firstValue("Retry-After")).contains(retry);
        assertThat(review(doc, acceptedVersion, current, key).jobId(true, "CANCELLED")).isEqualTo(first);
        assertThat(jobCount()).isEqualTo(properties.getMaxUnfinished());
        jdbc.update("UPDATE ai_job SET created_at = ?", ReviewMysqlFixtures.STAMP);
        rejected(doc, v, large, key(), 422, "INPUT_TOO_LARGE");
    }

    /** DB에서 읽은 정규 스냅샷이 정확히 262,144바이트일 때 저장하고 1바이트 초과면 거절한다. */
    @Test void enforcesTheCanonicalUtf8Boundary() throws Exception {
        var draft = fixtures.document();
        long doc = draft.documentId();
        long source = save(doc, "x");
        expandSources(draft.productId());
        ContentReviewSnapshot base = tx.execute(status -> {
            var document = writing.requireDocument(1L, doc);
            return ContentReviewSnapshot.of(document, writing.requireRevision(document, source), writing.currentInputs(document));
        });
        int bodyBytes = ContentReviewSnapshot.MAX_BYTES - base.canonicalJson().getBytes(StandardCharsets.UTF_8).length + 1;
        String boundary = "가".repeat(bodyBytes / 3) + "x".repeat(bodyBytes % 3);
        assertThat(boundary.length()).isLessThan(50_000);
        // 용량 테스트의 고정 ID와 version을 공유하는 원문 fixture 두 개를 차례로 준비한다.
        jdbc.update("UPDATE content_revision SET body = ? WHERE content_revision_id = ?", boundary + "x", source);
        rejected(doc, version(doc), source, key(), 422, "INPUT_TOO_LARGE");
        jdbc.update("UPDATE content_revision SET body = ? WHERE content_revision_id = ?", boundary, source);
        long jobId = review(doc, version(doc), source, key()).jobId(false, "PENDING");
        var stored = ContentReviewSnapshot.parse(jobs.findById(jobId).orElseThrow().getInputSnapshot());
        assertThat(stored.canonicalJson().getBytes(StandardCharsets.UTF_8)).hasSize(262_144);
        assertThat(stored.text().body()).isEqualTo(boundary);
        assertThat(jobCount()).isOne();
    }

    /** 정규 JSON에 포함되는 큰 W1 상품 및 확정 브랜드 출처를 격리 fixture에 저장한다. */
    private void expandSources(long product) {
        jdbc.update("UPDATE product SET description = ?, production_method = ? WHERE product_id = ?",
                "d".repeat(48_000), "m".repeat(48_000), product);
        recordBrand("b".repeat(30_000));
    }

    /** W1이 읽는 최신 확정 브랜드 결과의 fixture를 저장한다. */
    private long recordBrand(String text) {
        return tx.execute(status -> results.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서", text,
                "result-v1", ReviewMysqlFixtures.AT).revisionId());
    }

    /** 다른 목적의 신규 미완료 작업을 최근 접수 창에 넣어 공통 집계를 채운다. */
    private void seedJob(long product, String purpose, boolean running) {
        jdbc.update("""
                INSERT INTO ai_job (creator_profile_id, product_id, purpose, idempotency_key, request_hash, input_snapshot,
                    prompt_version, provider, model_name, status, started_at, created_at, updated_at)
                VALUES (1, ?, ?, ?, REPEAT('c', 64), '{}', 'v1', 'mock', 'test', ?,
                    IF(?, UTC_TIMESTAMP(6), NULL), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                """, "ONBOARDING_DIRECTION".equals(purpose) ? null : product, purpose, key(),
                running ? "RUNNING" : "PENDING", running);
    }

    /** 오류 응답을 받은 경우 새 작업과 검토·제안이 없고 업무 행이 보존되는지 확인한다. */
    private JsonNode rejected(long doc, long version, long source, String key, int status, String code) throws Exception {
        long count = jobCount();
        var results = reviewRows();
        var before = businessRows();
        HttpResult result = review(doc, version, source, key);
        result.assertError(status, code);
        assertThat(jobCount()).isEqualTo(count);
        assertThat(reviewRows()).isEqualTo(results);
        assertThat(businessRows()).isEqualTo(before);
        return result.json();
    }

    /** 모든 목적의 작업을 합산해 실패와 재생의 INSERT 부재를 확인한다. */
    private long jobCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ai_job", Long.class);
    }

    /** 문서·원문·확정·작업·상품·공방 행을 시각과 version을 포함해 비교한다. */
    private List<List<Map<String, Object>>> businessRows() {
        return rows("content_document", "content_revision", "work_project", "product", "creator_profile");
    }

    /** 접수 전후 검토와 제안 행을 비교하는 데 쓴다. */
    private List<List<Map<String, Object>>> reviewRows() {
        return rows("content_review", "content_review_suggestion");
    }

    /** 고정된 테스트 테이블의 행을 PK 순서로 읽는다. */
    private List<List<Map<String, Object>>> rows(String... tables) {
        return Arrays.stream(tables)
                .map(table -> jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1")).toList();
    }

    /** W1 저장 경로를 이용해 현재 원문을 새 버전으로 저장한다. */
    private long save(long doc, String text) {
        descriptions.saveRevision(1L, doc, new RevisionCreateCommand(version(doc), TITLE, text));
        return jdbc.queryForObject("SELECT current_revision_id FROM content_document WHERE content_document_id = ?",
                Long.class, doc);
    }

    /** 요청에 사용할 저장 문서 version이다. */
    private long version(long doc) {
        return jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ?", Long.class, doc);
    }

    /** 접수와 목록이 공존하는 공개 경로다. */
    private static String reviews(long doc) {
        return "/api/documents/" + doc + "/reviews";
    }

    /** 검토에 필요한 두 10진 문자열만 보낸다. */
    private static String body(long version, long source) {
        return "{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\"" + source + "\"}";
    }

    /** 각 독립 접수마다 새 키를 사용한다. */
    private static String key() {
        return UUID.randomUUID().toString();
    }

    /** 공개 접수 라우트를 실제 TCP로 요청한다. */
    private HttpResult review(long doc, long version, long source, String key) throws Exception {
        return post(reviews(doc), key, body(version, source));
    }

    /** 접수 목적별 공통 헤더를 사용한다. */
    private HttpResult post(String path, String key, String body) throws Exception {
        return send(request(path).header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    /** 작업 상태·검토 이력·검토 상세를 같은 로컬 서버에서 읽는다. */
    private HttpResult get(String path) throws Exception {
        HttpResult result = send(request(path).GET().build());
        assertThat(result.status()).isEqualTo(200);
        return result;
    }

    /** 테스트 서버는 임의 포트의 IPv4 루프백으로 한정한다. */
    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(20));
    }

    /** 실제 HTTP 응답의 헤더와 envelope를 함께 보관한다. */
    private HttpResult send(HttpRequest request) throws Exception {
        var response = session.send(request);
        return new HttpResult(response, json.readTree(response.body()));
    }

    /** 공통 접수 및 오류 응답을 HTTP 상태·헤더와 함께 확인한다. */
    private record HttpResult(HttpResponse<String> response, JsonNode json) {
        /** 응답에 담긴 HTTP 상태 코드다. */
        int status() { return response.statusCode(); }

        /** 응답에 담긴 작업 상태 URL이다. */
        String location() { return response.headers().firstValue("Location").orElseThrow(); }

        /** 성공 envelope의 데이터다. */
        JsonNode data() { return json.path("data"); }

        /** 202의 공통 필드와 신규·재생 여부를 확인하고 작업 ID를 반환한다. */
        long jobId(boolean replayed, String jobStatus) {
            assertThat(status()).as(json.toString()).isEqualTo(202);
            assertThat(data().path("purpose").asString()).isEqualTo("CONTENT_REVIEW");
            assertThat(data().path("status").asString()).isEqualTo(jobStatus);
            assertThat(data().path("aiJobId").isString()).isTrue();
            assertThat(location()).isEqualTo(data().path("statusUrl").asString());
            assertThat(data().path("replayed").asBoolean()).isEqualTo(replayed);
            assertThat(json.at("/meta/replayed").asBoolean()).isEqualTo(replayed);
            return Long.parseLong(data().path("aiJobId").asString());
        }

        /** 공통 오류의 상태·코드와 추적 ID를 확인한다. */
        void assertError(int expected, String code) {
            assertThat(status()).as(json.toString()).isEqualTo(expected);
            assertThat(json.at("/error/code").asString()).isEqualTo(code);
            assertThat(json.at("/meta/requestId").asString()).startsWith("req_");
        }
    }

    /** 시작 초기화의 프로필 1에 계정을 붙이고 실제 인증 API로 로그인한다(AUTH-1-2B). */
    private AuthHttpSession loginAsProfileOne() {
        try {
            return AuthHttpSession.login(port, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("p1")),
                    TestAccounts.PASSWORD);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
