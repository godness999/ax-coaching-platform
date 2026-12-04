package com.axcoaching.backend.coaching.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.auth.dto.AccountResponse;
import com.axcoaching.backend.auth.dto.SignupRequest;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.auth.service.SignupService;
import com.axcoaching.backend.coaching.service.ContentReviewSnapshot;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.ReviewApplyServerSupport;
import com.axcoaching.backend.support.ReviewApplyServerSupport.Prepared;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.support.TestAccounts;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionInputReader;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTH-1-2B: W2 검토 API(EP-RV-01~05)와 AI 작업 조회·취소의 계정별 소유권을 실제 서버(127.0.0.1, 실제 세션·CSRF)와 V12 격리
 * MySQL에서 확인한다. 계정 A는 기존 W2 자료가 쓰는 프로필 1에 붙인 계정, 계정 B는 실제 가입({@link SignupService})으로 만든 새
 * 프로필의 계정이며 각자 실제 로그인 API로 받은 독립 세션을 쓴다. 제공자는 mock, 작업 실행은 시험 스레드의 운영
 * {@link AiJobExecution}이다(외부 호출 없음).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewOwnershipServerMysqlTest extends ReviewMysqlTestSupport {
    private static final String BODY = "첫  문장입니다.\n둘째  문장입니다.";
    /** 지원 클래스는 본문을 JSON 문자열에 그대로 넣으므로 줄바꿈을 이스케이프한 형태로 넘긴다. */
    private static final String BODY_JSON = BODY.replace("\n", "\\n");
    /** 남의 자원 요청이 잠금을 기다리지 않았다고 볼 상한(잠금 대기 시간 초과 50초보다 훨씬 짧다). */
    private static final long NO_WAIT_SECONDS = 5;

    @LocalServerPort int port;
    @Autowired JsonMapper mapper;
    @Autowired PasswordEncoder encoder;
    @Autowired SignupService signup;
    @Autowired AuthRequestLimits limits;
    @Autowired AiJobExecution execution;
    @Autowired AiJobRepository jobs;
    @Autowired ProductDescriptionInputReader reader;
    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired PlatformTransactionManager transactionManager;

    private AuthHttpSession a;
    private AuthHttpSession b;
    private long bProfile;
    private ReviewApplyServerSupport ownA;
    private ReviewApplyServerSupport ownB;
    private ExecutorService pool;

    @BeforeEach void accounts() throws Exception {
        pool = Executors.newFixedThreadPool(4);
        TestAccounts.resetLoginLimits(limits);
        String aLogin = TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("own"));
        a = AuthHttpSession.login(port, aLogin, TestAccounts.PASSWORD);
        String bLogin = TestAccounts.loginId("oth");
        AccountResponse created = signup.signup(new SignupRequest(bLogin, TestAccounts.PASSWORD, TestAccounts.PASSWORD));
        bProfile = Long.parseLong(created.creatorProfileId());
        b = AuthHttpSession.login(port, bLogin, TestAccounts.PASSWORD);
        assertThat(a.profileId()).isEqualTo(1L);
        assertThat(b.profileId()).isEqualTo(bProfile).isNotEqualTo(1L);
        ownA = support(a);
        ownB = support(b);
    }

    @AfterEach void stop() throws InterruptedException {
        pool.shutdownNow();
        assertThat(pool.awaitTermination(20, TimeUnit.SECONDS)).isTrue();
    }

    // ---- 정상 경로 ----------------------------------------------------------------------------------------------

    /** A: 저장 → EP-RV-01 202 → 실행 → D-AI-01 결과 링크 → EP-RV-02·03 → EP-RV-04 보류·복원 → EP-RV-05 → 반영 버전 → 확정. */
    @Test void ownerRunsTheWholeReviewFlowThroughTheSession() throws Exception {
        var d = ownA.draft();
        long source = ownA.saved(d.documentId(), BODY_JSON);
        long version = ownA.version(d.documentId());
        HttpResponse<String> accepted = ownA.send(reviewRequest(d.documentId(), version, source, UUID.randomUUID().toString()));
        assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(202);
        long job = Long.parseLong(ownA.data(accepted).path("aiJobId").asString());
        assertThat(ownerOfJob(job)).as("작업에는 세션의 프로필이 저장된다").isEqualTo(1L);
        assertThat(execution.run(job)).isTrue();

        JsonNode status = ok(ownA.send(ownA.get("/api/ai-jobs/" + job)));
        assertThat(status.path("status").asString()).isEqualTo("SUCCEEDED");
        long review = Long.parseLong(status.at("/result/resourceIds/contentReviewId").asString());
        assertThat(status.at("/result/url").asString()).isEqualTo("/api/reviews/" + review);

        JsonNode page = ok(ownA.send(ownA.get("/api/documents/" + d.documentId() + "/reviews")));
        assertThat(page.path("items")).hasSize(1);
        assertThat(page.at("/items/0/contentReviewId").asString()).isEqualTo(Long.toString(review));
        JsonNode detail = ok(ownA.send(ownA.get(status.at("/result/url").asString())));
        assertThat(detail.path("suggestions")).hasSize(2);
        long s1 = Long.parseLong(detail.at("/suggestions/0/contentReviewSuggestionId").asString());
        long s2 = Long.parseLong(detail.at("/suggestions/1/contentReviewSuggestionId").asString());

        assertThat(ok(ownA.send(ownA.decide(review, s1, 0, "DEFERRED"))).path("decision").asString()).isEqualTo("DEFERRED");
        JsonNode restored = ok(ownA.send(ownA.decide(review, s1, 1, "PENDING")));
        assertThat(restored.path("decision").asString()).isEqualTo("PENDING");
        assertThat(restored.path("version").asString()).isEqualTo("2");

        long applied = ownA.assertFirstApply(ownA.send(ownA.apply(review, version,
                ReviewApplyServerSupport.item(s1, 2), ReviewApplyServerSupport.item(s2, 0))), d.documentId());
        JsonNode revision = ok(ownA.send(ownA.get("/api/documents/" + d.documentId() + "/revisions/" + applied)));
        assertThat(revision.path("sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(revision.path("body").asString()).isEqualTo("첫 문장입니다.\n둘째 문장입니다.");
        assertThat(jdbc.queryForObject("SELECT confirmed_revision_id FROM content_document WHERE content_document_id = ?",
                Long.class, d.documentId())).as("반영은 확정을 대신하지 않는다").isNull();

        ok(ownA.send(ownA.confirm(d.documentId(), version + 1, applied)));
        assertThat(jdbc.queryForObject("SELECT confirmed_revision_id FROM content_document WHERE content_document_id = ?",
                Long.class, d.documentId())).isEqualTo(applied);
        assertThat(ownA.statuses()).noneMatch(code -> code >= 500);
    }

    // ---- 타인 자원 ----------------------------------------------------------------------------------------------

    /**
     * B가 A의 문서·검토·제안·작업에 보내는 요청은 모두 404이고, 오류 본문은 없는 ID의 것과 같다. 어떤 행도 바뀌지 않는다
     * (작업 추가, 검토·제안, 문서 version, 반영 버전, 현재·확정 포인터).
     */
    @Test void otherAccountGetsTheSame404AsAMissingResourceAndChangesNothing() throws Exception {
        Prepared r = ownA.prepare(true);
        long version = ownA.version(r.doc());
        HttpResponse<String> accepted = ownA.send(reviewRequest(r.doc(), version, r.sourceId(), UUID.randomUUID().toString()));
        assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(202);
        long pendingJob = Long.parseLong(ownA.data(accepted).path("aiJobId").asString());
        String before = businessRows();
        long absent = ReviewMysqlFixtures.ABSENT_ID;

        List<HttpRequest[]> pairs = List.of(
                new HttpRequest[] {reviewRequest(r.doc(), version, r.sourceId(), UUID.randomUUID().toString()),
                        reviewRequest(absent, version, r.sourceId(), UUID.randomUUID().toString())},
                new HttpRequest[] {ownB.get("/api/documents/" + r.doc() + "/reviews"), ownB.get("/api/documents/" + absent + "/reviews")},
                new HttpRequest[] {ownB.get("/api/documents/" + r.doc() + "/reviews?contentRevisionId=" + r.sourceId()),
                        ownB.get("/api/documents/" + absent + "/reviews?contentRevisionId=" + r.sourceId())},
                new HttpRequest[] {ownB.get("/api/reviews/" + r.reviewId()), ownB.get("/api/reviews/" + absent)},
                new HttpRequest[] {ownB.decide(r.reviewId(), r.s(1), 0, "DEFERRED"), ownB.decide(absent, absent, 0, "DEFERRED")},
                new HttpRequest[] {ownB.apply(r.reviewId(), version, ReviewApplyServerSupport.item(r.s(1), 0)),
                        ownB.apply(absent, version, ReviewApplyServerSupport.item(absent, 0))},
                new HttpRequest[] {ownB.get("/api/ai-jobs/" + pendingJob), ownB.get("/api/ai-jobs/" + absent)},
                new HttpRequest[] {ownB.json("POST", "/api/ai-jobs/" + pendingJob + "/cancellation", ""),
                        ownB.json("POST", "/api/ai-jobs/" + absent + "/cancellation", "")});
        for (HttpRequest[] pair : pairs) {
            HttpResponse<String> foreign = b.send(pair[0]);
            HttpResponse<String> missing = b.send(pair[1]);
            assertThat(foreign.statusCode()).as(pair[0].method() + " " + pair[0].uri() + " " + foreign.body()).isEqualTo(404);
            assertThat(missing.statusCode()).isEqualTo(404);
            assertThat(error(foreign)).as("남의 자원과 없는 자원은 같은 오류 본문").isEqualTo(error(missing));
        }
        assertThat(businessRows()).as("타인 요청 뒤 업무 행").isEqualTo(before);

        // A의 작업을 끝낸 뒤 결과 링크(검토 상세)도 B에게는 404다.
        assertThat(execution.run(pendingJob)).isTrue();
        String link = ok(ownA.send(ownA.get("/api/ai-jobs/" + pendingJob))).at("/result/url").asString();
        HttpResponse<String> foreignLink = b.send(ownB.get(link));
        assertThat(foreignLink.statusCode()).isEqualTo(404);
        assertThat(foreignLink.body()).doesNotContain("첫 문장").doesNotContain("검토 요약");
        assertThat(b.send(ownB.get("/api/ai-jobs/" + pendingJob)).statusCode()).isEqualTo(404);
    }

    /** 다른 계정의 제안 ID를 섞은 반영은 어느 쪽에서 보내도 404이고 일부만 반영되거나 새 버전이 생기지 않는다. */
    @Test void applyWithAnotherAccountsSuggestionIsRefusedAsAWhole() throws Exception {
        Prepared own = ownA.prepare(false);
        var bDraft = ownB.draft(bProfile);
        long bSource = ownB.saved(bDraft.documentId(), ReviewApplyServerSupport.BODY);
        Prepared other = ownB.review(bDraft, bSource, bProfile);
        String before = businessRows();

        HttpResponse<String> fromB = b.send(ownB.apply(other.reviewId(), ownB.version(other.doc()),
                ReviewApplyServerSupport.item(other.s(1), 0), ReviewApplyServerSupport.item(own.s(1), 0)));
        HttpResponse<String> fromA = a.send(ownA.apply(own.reviewId(), ownA.version(own.doc()),
                ReviewApplyServerSupport.item(own.s(1), 0), ReviewApplyServerSupport.item(other.s(2), 0)));
        for (HttpResponse<String> response : List.of(fromB, fromA)) {
            assertThat(response.statusCode()).as(response.body()).isEqualTo(404);
            assertThat(error(response).path("code").asString()).isEqualTo("RESOURCE_NOT_FOUND");
        }
        assertThat(businessRows()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_revision WHERE source_type = 'REVIEW_APPLIED'",
                Integer.class)).isZero();
        // 자기 제안만 고르면 각자 정상 반영된다.
        ownB.assertFirstApply(b.send(ownB.apply(other.reviewId(), ownB.version(other.doc()),
                ReviewApplyServerSupport.item(other.s(1), 0))), other.doc());
    }

    /**
     * A의 문서·제안·작업 행을 시험 트랜잭션이 {@code FOR UPDATE}로 쥔 동안에도 B의 쓰기 요청(EP-RV-01·04·05, D-AI-02)은
     * 그 잠금을 기다리지 않고 404로 끝난다(소유 확인이 잠금 조회 앞에 있다).
     */
    @Test void foreignWritesAreRefusedWithoutWaitingForTheOwnersLockedRows() throws Exception {
        Prepared r = ownA.prepare(true);
        long version = ownA.version(r.doc());
        HttpResponse<String> accepted = ownA.send(reviewRequest(r.doc(), version, r.sourceId(), UUID.randomUUID().toString()));
        long job = Long.parseLong(ownA.data(accepted).path("aiJobId").asString());
        String before = businessRows();
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Future<?> holder = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.queryForList("SELECT content_document_id FROM content_document WHERE content_document_id = ? FOR UPDATE", r.doc());
            jdbc.queryForList("SELECT content_review_suggestion_id FROM content_review_suggestion "
                    + "WHERE content_review_suggestion_id = ? FOR UPDATE", r.s(1));
            jdbc.queryForList("SELECT ai_job_id FROM ai_job WHERE ai_job_id = ? FOR UPDATE", job);
            held.countDown();
            await(release);
        }));
        List<String> outcomes = new ArrayList<>();
        try {
            assertThat(held.await(20, TimeUnit.SECONDS)).isTrue();
            List<HttpRequest> writes = List.of(
                    reviewRequest(r.doc(), version, r.sourceId(), UUID.randomUUID().toString()),
                    ownB.decide(r.reviewId(), r.s(1), 0, "DEFERRED"),
                    ownB.apply(r.reviewId(), version, ReviewApplyServerSupport.item(r.s(1), 0)),
                    ownB.json("POST", "/api/ai-jobs/" + job + "/cancellation", ""));
            for (HttpRequest write : writes) {
                long began = System.nanoTime();
                CompletableFuture<HttpResponse<String>> sent = b.sendAsync(write);
                HttpResponse<String> response;
                try {
                    response = sent.get(NO_WAIT_SECONDS, TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException waiting) {
                    throw new AssertionError(write.method() + " " + write.uri().getPath() + " waited for the owner's lock "
                            + "(no answer in " + NO_WAIT_SECONDS + " s); done so far " + outcomes, waiting);
                }
                outcomes.add(write.method() + " " + write.uri().getPath() + " " + response.statusCode() + " "
                        + (System.nanoTime() - began) / 1_000_000 + "ms");
                assertThat(response.statusCode()).as(response.body()).isEqualTo(404);
            }
            assertThat(holder.isDone()).as("A의 행은 요청 내내 잠겨 있었다").isFalse();
        } finally {
            release.countDown();
            holder.get(20, TimeUnit.SECONDS);
        }
        assertThat(businessRows()).isEqualTo(before);
        System.out.println("AUTH-1-2B foreign writes while owner rows locked: " + outcomes);
    }

    // ---- 인증·CSRF -----------------------------------------------------------------------------------------------

    /** 비인증 401, CSRF 없음·틀림 403, 경로 ID 형식 400(등록 경로)·미등록 하위 경로 403, 로그아웃 뒤 401. */
    @Test void w2RoutesRequireASessionAndCsrfAndKeepTheirPathIdContract() throws Exception {
        Prepared r = ownA.prepare(false);
        long version = ownA.version(r.doc());
        String before = businessRows();
        var anonymous = AuthHttpSession.anonymous(port);
        assertError(anonymous.send(ownA.get("/api/documents/" + r.doc() + "/reviews")), 401, "AUTHENTICATION_REQUIRED");
        assertError(anonymous.send(ownA.apply(r.reviewId(), version, ReviewApplyServerSupport.item(r.s(1), 0))), 401,
                "AUTHENTICATION_REQUIRED");

        HttpRequest apply = ownA.apply(r.reviewId(), version, ReviewApplyServerSupport.item(r.s(1), 0));
        HttpRequest contextOnly = HttpRequest.newBuilder(apply, (n, v) -> true)
                .header(AuthHttpSession.CONTEXT_HEADER, a.sessionContext()).build();
        assertError(a.sendUnsigned(contextOnly), 403, "CSRF_INVALID");
        HttpRequest wrongToken = HttpRequest.newBuilder(contextOnly, (n, v) -> true)
                .header(AuthHttpSession.CSRF_HEADER, b.csrfToken()).build();
        assertError(a.sendUnsigned(wrongToken), 403, "CSRF_INVALID");
        HttpRequest patchWithBadToken = HttpRequest.newBuilder(ownA.decide(r.reviewId(), r.s(1), 0, "DEFERRED"), (n, v) -> true)
                .header(AuthHttpSession.CONTEXT_HEADER, a.sessionContext()).header(AuthHttpSession.CSRF_HEADER, "x").build();
        assertError(a.sendUnsigned(patchWithBadToken), 403, "CSRF_INVALID");

        assertError(a.send(ownA.get("/api/reviews/abc")), 400, "INVALID_REQUEST");
        assertError(a.send(ownA.get("/api/reviews/-1")), 400, "INVALID_REQUEST");
        assertError(a.send(ownA.get("/api/reviews/" + r.reviewId() + "/suggestions")), 403, "OWNERSHIP_CHECK_REQUIRED");
        assertThat(businessRows()).isEqualTo(before);

        assertThat(a.logout().statusCode()).isEqualTo(200);
        assertError(a.send(ownA.get("/api/reviews/" + r.reviewId())), 401, "AUTHENTICATION_REQUIRED");
        assertThat(b.send(ownB.get("/api/documents/" + r.doc() + "/reviews")).statusCode())
                .as("다른 계정 세션은 그대로").isEqualTo(404);
    }

    // ---- 워커·데이터 불일치 -----------------------------------------------------------------------------------------

    /**
     * 작업 소유자(B)와 대상 문서 소유자(A)가 어긋난 비정상 작업은 실행돼도 결과가 저장되지 않는다: 워커는 HTTP Principal이
     * 아니라 저장된 작업 소유 프로필로 문서를 다시 찾는다. 이미 저장된 검토의 작업 소유자가 문서와 어긋나면 상세·반영은
     * 데이터 불일치(500)로 멈추고 내용을 보이거나 반영하지 않는다.
     */
    @Test void mismatchedJobOwnerNeverStoresOrExposesAResult() throws Exception {
        var d = ownA.draft();
        long source = ownA.saved(d.documentId(), ReviewApplyServerSupport.BODY);
        long forged = foreignOwnedReviewJob(d.documentId(), source);
        String documentBefore = documentRow(d.documentId());
        assertThat(execution.run(forged)).isTrue();
        assertThat(jdbc.queryForMap("SELECT status, error_code FROM ai_job WHERE ai_job_id = ?", forged))
                .containsEntry("status", "FAILED").containsEntry("error_code", "RESULT_SAVE_FAILED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_review WHERE ai_job_id = ?", Integer.class, forged)).isZero();
        assertThat(documentRow(d.documentId())).isEqualTo(documentBefore);

        Prepared r = ownA.review(d, source);
        jdbc.update("UPDATE ai_job SET creator_profile_id = ? WHERE ai_job_id = "
                + "(SELECT ai_job_id FROM content_review WHERE content_review_id = ?)", bProfile, r.reviewId());
        String rows = businessRows();
        HttpResponse<String> detail = a.send(ownA.get("/api/reviews/" + r.reviewId()));
        assertThat(detail.statusCode()).isEqualTo(500);
        assertThat(detail.body()).doesNotContain("고친 ").doesNotContain("첫 문장");
        assertThat(a.send(ownA.apply(r.reviewId(), ownA.version(d.documentId()), ReviewApplyServerSupport.item(r.s(1), 0)))
                .statusCode()).isEqualTo(500);
        assertThat(b.send(ownB.get("/api/reviews/" + r.reviewId())).statusCode()).isEqualTo(404);
        assertThat(businessRows()).isEqualTo(rows);
    }

    // ---- helpers ------------------------------------------------------------------------------------------------

    private ReviewApplyServerSupport support(AuthHttpSession session) {
        var support = new ReviewApplyServerSupport(port, mapper, jdbc, tx, em, reader, documents, revisions, jobs);
        support.authenticate(session);
        return support;
    }

    private HttpRequest reviewRequest(long doc, long version, long revision, String key) {
        return HttpRequest.newBuilder(a.uri("/api/documents/" + doc + "/reviews")).timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString("{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\""
                        + revision + "\"}")).build();
    }

    /** 소유자 B로 기록했지만 스냅샷 대상은 A의 문서인 PENDING 검토 작업(비정상 자료를 직접 만든다). */
    private long foreignOwnedReviewJob(long doc, long source) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionById(1L, doc).orElseThrow();
            ContentRevision revision = revisions.findByIdAndDocumentId(source, doc).orElseThrow();
            String snapshot = ContentReviewSnapshot.of(document, revision, reader.read(document)).canonicalJson();
            AiJob job = jobs.save(AiJob.accept(bProfile, AiJobPurpose.CONTENT_REVIEW, document.getProductId(),
                    UUID.randomUUID().toString(), "e".repeat(64), snapshot, ContentReviewSnapshot.SCHEMA_VERSION,
                    "content-review-template-v1", AiJob.MOCK_PROVIDER, "depth-template-v1", Instant.now()));
            jobs.flush();
            return job.getAiJobId();
        });
        return id;
    }

    private long ownerOfJob(long job) {
        return jdbc.queryForObject("SELECT creator_profile_id FROM ai_job WHERE ai_job_id = ?", Long.class, job);
    }

    private JsonNode ok(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isIn(200, 201, 202);
        return mapper.readTree(response.body()).path("data");
    }

    private JsonNode error(HttpResponse<String> response) {
        return mapper.readTree(response.body()).path("error");
    }

    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(error(response).path("code").asString()).isEqualTo(code);
    }

    /** 업무 행 전체(작업·검토·제안·문서 포인터와 version·버전)를 비교 가능한 문자열로. */
    private String businessRows() {
        return String.join("\n",
                jdbc.queryForList("SELECT ai_job_id, creator_profile_id, purpose, status, version, cancel_requested_at "
                        + "FROM ai_job ORDER BY ai_job_id").toString(),
                jdbc.queryForList("SELECT * FROM content_review ORDER BY content_review_id").toString(),
                jdbc.queryForList("SELECT * FROM content_review_suggestion ORDER BY content_review_suggestion_id").toString(),
                jdbc.queryForList("SELECT content_document_id, version, current_revision_id, confirmed_revision_id "
                        + "FROM content_document ORDER BY content_document_id").toString(),
                jdbc.queryForList("SELECT content_revision_id, content_document_id, revision_no, source_type, confirmed_at "
                        + "FROM content_revision ORDER BY content_revision_id").toString());
    }

    private String documentRow(long doc) {
        return jdbc.queryForList("SELECT content_document_id, version, current_revision_id, confirmed_revision_id "
                + "FROM content_document WHERE content_document_id = ?", doc).toString();
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) throw new IllegalStateException("timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
