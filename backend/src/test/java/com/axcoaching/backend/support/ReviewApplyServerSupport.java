package com.axcoaching.backend.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.service.ContentReviewSnapshot;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionInputReader;
import com.axcoaching.backend.writing.service.ProductDescriptionSnapshot;
import jakarta.persistence.EntityManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-4-6: EP-RV-05 실제 HTTP 동시성·잠금 시간 초과 시험이 함께 쓰는 자료 준비·요청·관측 도구다(Spring 문맥이 아니므로 새 연결
 * 풀을 만들지 않는다). 각 시험 클래스의 기존 캐시 문맥이 주는 빈과 포트로 만든다.
 *
 * <p><b>자료의 출처</b>: 상품·작업·빈 소개글 행은 {@link ReviewMysqlFixtures}의 직접 INSERT, 원문·확정은 실제 HTTP(EP-WR-08·10)다.
 * 검토 작업·검토·제안은 {@code ContentReviewDecisionApiMysqlTest}와 같은 엔티티 팩터리 자료다(지금 입력의 실제
 * {@link ContentReviewSnapshot}을 담은 mock 작업을 {@code accept → start → succeed}로 성공시킨 행, 제공자 실행 없음). EP-RV-01을
 * 쓰지 않는 이유: 한 시험이 여러 라운드의 새 검토를 만들면 공통 접수 한도(60초 5개)에 걸린다. 작업 시각은 과거 고정값
 * {@link #T0}이라 접수 한도 집계에 들어가지 않는다. 실제 외부 AI 호출은 0회다.
 *
 * <p><b>관측</b>: 다른 요청이 잠금을 기다리는지는 {@code information_schema.PROCESSLIST}(이 계정의 연결만 보임; 잠금 감시 뷰는
 * 권한 없음)로, 어떤 행을 지금 누가 쥐고 있는지는 다른 연결의 {@code FOR UPDATE NOWAIT}(즉시 3572 = 다른 트랜잭션이 잠금을 쥠)로
 * 본다. NOWAIT 탐침은 잠금을 얻으면 바로 커밋해 놓아 준다.
 */
public final class ReviewApplyServerSupport {
    /** 검토 작업·제안의 생성 시각(접수 한도 창 밖의 과거 값). */
    public static final Instant T0 = Instant.parse("2026-12-01T01:00:00.123456Z");
    public static final String TITLE = "유기 그릇";
    /** 제안 세 개가 하나씩 겨누는 원문 본문(세 문장, 각 문장은 본문에서 한 번만 나온다). */
    public static final String BODY = "첫 문장. 두 번째 문장. 세 번째 문장.";
    public static final List<String> ORIGINALS = List.of("첫 문장.", "두 번째 문장.", "세 번째 문장.");
    /** 모든 대기·응답의 상한(초). */
    public static final long WAIT = 20;
    /** MySQL ER_LOCK_NOWAIT. */
    private static final int LOCK_NOWAIT = 3572;

    /** 검토 하나와 그 원문·제안 세 개(순번 순, 모두 PENDING·version 0)다. */
    public record Prepared(ReviewMysqlFixtures.Document draft, long sourceId, long reviewId, List<Long> ids) {
        public long doc() { return draft.documentId(); }
        public long work() { return draft.workId(); }
        public long product() { return draft.productId(); }
        public long s(int sequence) { return ids.get(sequence - 1); }
    }

    private final int port;
    private final JsonMapper mapper;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final EntityManager em;
    private final ProductDescriptionInputReader reader;
    private final ContentDocumentRepository documents;
    private final ContentRevisionRepository revisions;
    private final AiJobRepository jobs;
    private final ReviewMysqlFixtures fixtures;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    /** AUTH-1-2B: 설정되면 모든 요청을 이 인증 세션(쿠키·세션 문맥·CSRF)으로 보낸다. */
    private volatile AuthHttpSession session;
    /** 이 시험이 받은 모든 HTTP 상태(5xx 관측용). */
    private final List<Integer> statuses = Collections.synchronizedList(new ArrayList<>());

    public ReviewApplyServerSupport(int port, JsonMapper mapper, JdbcTemplate jdbc, TransactionTemplate tx, EntityManager em,
                                    ProductDescriptionInputReader reader, ContentDocumentRepository documents,
                                    ContentRevisionRepository revisions, AiJobRepository jobs) {
        this.port = port;
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.tx = tx;
        this.em = em;
        this.reader = reader;
        this.documents = documents;
        this.revisions = revisions;
        this.jobs = jobs;
        this.fixtures = new ReviewMysqlFixtures(jdbc);
    }

    /** 이후 {@link #send}·{@link #async}가 쓸 인증 세션(실제 로그인으로 얻은 것). */
    public void authenticate(AuthHttpSession session) {
        this.session = session;
    }

    // ---- 자료 준비 -------------------------------------------------------------------------------------------

    /** 프로필·작업 값을 채운 상품·작업·빈 소개글(직접 INSERT·UPDATE). */
    public ReviewMysqlFixtures.Document draft() {
        return draft(1L);
    }

    /** AUTH-1-2B: {@code profileId}의 프로필·작업 값을 채운 상품·작업·빈 소개글. */
    public ReviewMysqlFixtures.Document draft(long profileId) {
        jdbc.update("UPDATE creator_profile SET workshop_name = '놋 공방', creator_name = '김유기', work_field = '유기', "
                + "activity_years = 30 WHERE creator_profile_id = ?", profileId);
        var document = fixtures.documentOf(profileId);
        jdbc.update("UPDATE work_project SET context = '선물용', concept = '단정함', step = 3 WHERE work_project_id = ?",
                document.workId());
        return document;
    }

    /** 다른 상품 하나(작업 상품 변경 대상). */
    public long otherProduct() {
        return fixtures.document().productId();
    }

    /** 새 소개글에 EP-WR-08로 원문을 저장하고({@code confirm}이면 EP-WR-10으로 확정) 그 원문의 검토·제안 세 개를 만든다. */
    public Prepared prepare(boolean confirm) throws Exception {
        var draft = draft();
        long source = saved(draft.documentId(), BODY);
        if (confirm) {
            var confirmed = send(confirm(draft.documentId(), version(draft.documentId()), source));
            assertThat(confirmed.statusCode()).as(confirmed.body()).isEqualTo(200);
        }
        return review(draft, source);
    }

    /** EP-WR-08 저장이 201로 만든 버전 ID. */
    public long saved(long doc, String body) throws Exception {
        var response = send(save(doc, version(doc), body));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return revisionId(response);
    }

    /**
     * 원문 {@code sourceId}를 지금 입력으로 검토한 성공 mock 작업, 검토, 원문 위치 순 PENDING 제안 세 개를 한 트랜잭션에 저장한다
     * (대체 = "고친 " + 원문). 위치는 원문 본문에서 유일하게 찾은 UTF-16 위치다.
     */
    public Prepared review(ReviewMysqlFixtures.Document d, long sourceId) {
        return review(d, sourceId, 1L);
    }

    /** AUTH-1-2B: 같은 자료를 {@code profileId} 소유 문서·작업으로 만든다(작업 소유자 = 문서 소유자). */
    public Prepared review(ReviewMysqlFixtures.Document d, long sourceId, long profileId) {
        long[] ids = new long[4];
        tx.executeWithoutResult(status -> {
            ContentDocument document = documents.findProductDescriptionById(profileId, d.documentId()).orElseThrow();
            ContentRevision source = revisions.findByIdAndDocumentId(sourceId, d.documentId()).orElseThrow();
            String snapshot = ContentReviewSnapshot.of(document, source, reader.read(document)).canonicalJson();
            AiJob job = jobs.save(AiJob.accept(profileId, AiJobPurpose.CONTENT_REVIEW, document.getProductId(),
                    UUID.randomUUID().toString(), "d".repeat(64), snapshot, ContentReviewSnapshot.SCHEMA_VERSION,
                    "content-review-template-v1", AiJob.MOCK_PROVIDER, "depth-template-v1", T0));
            jobs.flush();
            job.start(T0);
            job.succeed(T0, null, null);
            ContentReview review = ContentReview.create(sourceId, job.getAiJobId(), "검토 요약", null, "확인할 사실", T0);
            em.persist(review);
            em.flush();
            ids[0] = review.getContentReviewId();
            for (int i = 0; i < ORIGINALS.size(); i++) {
                String original = ORIGINALS.get(i);
                int start = source.getBody().indexOf(original);
                assertThat(start).isNotNegative();
                assertThat(source.getBody().indexOf(original, start + 1)).isNegative();
                ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(review, i + 1, original, "이유",
                        "고친 " + original, start, start + original.length(), T0);
                em.persist(suggestion);
                em.flush();
                ids[1 + i] = suggestion.getContentReviewSuggestionId();
            }
        });
        assertThat(ids[1]).isLessThan(ids[2]);
        assertThat(ids[2]).isLessThan(ids[3]);
        return new Prepared(d, sourceId, ids[0], List.of(ids[1], ids[2], ids[3]));
    }

    /**
     * 빈 소개글에 AI 초안(revision 1, {@code AI_GENERATED}, 지금 입력 스냅샷의 성공한 생성 작업)을 현재 글로 직접 넣는다(version 1).
     * EP-WR-05 결과와 같은 형태의 직접 DB 자료이며 제공자를 실행하지 않는다.
     */
    public long aiDraft(ReviewMysqlFixtures.Document d) {
        Long jobId = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionById(1L, d.documentId()).orElseThrow();
            String snapshot = ProductDescriptionSnapshot.of(document, reader.read(document)).write();
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, d.productId(), UUID.randomUUID().toString(),
                    "c".repeat(64), snapshot, ProductDescriptionSnapshot.SCHEMA_VERSION, "product-description-template-v1",
                    AiJob.MOCK_PROVIDER, "depth-template-v1", T0));
            jobs.flush();
            job.start(T0);
            job.succeed(T0, null, null);
            return job.getAiJobId();
        });
        long revision = fixtures.insert("""
                INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, ai_job_id, created_at)
                VALUES (?, 1, ?, ?, 'AI_GENERATED', ?, ?)
                """, d.documentId(), TITLE, "AI가 쓴 초안입니다.", jobId, ReviewMysqlFixtures.STAMP);
        jdbc.update("UPDATE content_document SET current_revision_id = ?, version = 1 WHERE content_document_id = ?",
                revision, d.documentId());
        return revision;
    }

    // ---- 요청 -----------------------------------------------------------------------------------------------

    public static String item(long id, long version) {
        return "{\"contentReviewSuggestionId\":\"" + id + "\",\"expectedVersion\":\"" + version + "\"}";
    }

    public HttpRequest apply(long reviewId, long documentVersion, String... items) {
        return json("POST", "/api/reviews/" + reviewId + "/apply", "{\"expectedDocumentVersion\":\"" + documentVersion
                + "\",\"suggestions\":[" + String.join(",", items) + "]}");
    }

    public HttpRequest save(long doc, long version, String body) {
        return json("POST", "/api/documents/" + doc + "/revisions",
                "{\"expectedVersion\":\"" + version + "\",\"title\":\"" + TITLE + "\",\"body\":\"" + body + "\"}");
    }

    public HttpRequest confirm(long doc, long version, long revision) {
        return json("PUT", "/api/documents/" + doc + "/confirmation",
                "{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\"" + revision + "\"}");
    }

    public HttpRequest select(long doc, long version, long revision) {
        return json("PUT", "/api/documents/" + doc + "/current-revision",
                "{\"expectedVersion\":\"" + version + "\",\"contentRevisionId\":\"" + revision + "\"}");
    }

    public HttpRequest decide(long reviewId, long suggestionId, long version, String decision) {
        return json("PATCH", "/api/reviews/" + reviewId + "/suggestions/" + suggestionId,
                "{\"expectedVersion\":\"" + version + "\",\"decision\":\"" + decision + "\"}");
    }

    /** D-WK-04: 작업의 지금 version으로 상품을 바꾸는 요청(만드는 순간의 version을 쓴다). */
    public HttpRequest patchProduct(long work, long product) {
        long version = jdbc.queryForObject("SELECT version FROM work_project WHERE work_project_id = ?", Long.class, work);
        return json("PATCH", "/api/work-projects/" + work,
                "{\"expectedVersion\":\"" + version + "\",\"productId\":\"" + product + "\"}");
    }

    public HttpRequest get(String path) {
        return HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(WAIT)).GET().build();
    }

    public HttpRequest json(String method, String path, String body) {
        return HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(WAIT)).header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
    }

    /** 응답을 기다리는 시간을 {@code seconds}로 줄인 같은 요청(응답 유실 모사용). */
    public HttpRequest withTimeout(HttpRequest request, long seconds) {
        return HttpRequest.newBuilder(request, (name, value) -> true).timeout(Duration.ofSeconds(seconds)).build();
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    public HttpResponse<String> send(HttpRequest request) throws Exception {
        AuthHttpSession current = session;
        var response = current != null ? current.send(request) : http.send(request, HttpResponse.BodyHandlers.ofString());
        statuses.add(response.statusCode());
        return response;
    }

    public CompletableFuture<HttpResponse<String>> async(HttpRequest request) {
        AuthHttpSession current = session;
        var sent = current != null ? current.sendAsync(request) : http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        return sent.thenApply(response -> {
            statuses.add(response.statusCode());
            return response;
        });
    }

    /** 지금까지 받은 HTTP 상태(복사본). */
    public List<Integer> statuses() {
        synchronized (statuses) {
            return List.copyOf(statuses);
        }
    }

    // ---- 응답 검사 -------------------------------------------------------------------------------------------

    public JsonNode body(HttpResponse<String> response) {
        return mapper.readTree(response.body());
    }

    public JsonNode data(HttpResponse<String> response) {
        return body(response).path("data");
    }

    public long revisionId(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isIn(200, 201);
        return Long.parseLong(data(response).at("/revision/contentRevisionId").asString());
    }

    /** 최초 반영 201: 정확한 Location, {@code meta.replayed=false}. 반영 버전 ID를 돌려준다. */
    public long assertFirstApply(HttpResponse<String> response, long doc) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        long revision = revisionId(response);
        assertThat(response.headers().firstValue("Location")).hasValue("/api/documents/" + doc + "/revisions/" + revision);
        assertThat(body(response).at("/meta/replayed").asBoolean()).isFalse();
        assertThat(data(response).at("/revision/sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        return revision;
    }

    /** 반복 200: Location 없음, {@code meta.replayed=false}. 반영 버전 ID를 돌려준다. */
    public long assertRepeatApply(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.headers().firstValue("Location")).isEmpty();
        assertThat(body(response).at("/meta/replayed").asBoolean()).isFalse();
        return revisionId(response);
    }

    /** 공통 오류 envelope와 상태·코드. Location이 없고 data가 없다. */
    public JsonNode assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).get().asString().startsWith("application/json");
        assertThat(response.headers().firstValue("Location")).isEmpty();
        JsonNode body = body(response);
        assertThat(body.at("/error/code").asString()).isEqualTo(code);
        assertThat(body.at("/error/message").isString()).isTrue();
        assertThat(body.at("/error/fieldErrors").isArray()).isTrue();
        assertThat(body.at("/meta/requestId").asString()).startsWith("req_");
        assertThat(body.at("/meta/replayed").asBoolean()).isFalse();
        assertThat(body.has("data")).isFalse();
        return body.at("/error/details");
    }

    /** VERSION_CONFLICT 409와 문자열 details 세 값. */
    public void assertVersionConflict(HttpResponse<String> response, String resourceType, long resourceId, long currentVersion) {
        JsonNode details = assertError(response, 409, "VERSION_CONFLICT");
        assertThat(details.path("resourceType").asString()).isEqualTo(resourceType);
        assertThat(details.path("resourceId").isString()).isTrue();
        assertThat(details.path("resourceId").asString()).isEqualTo(String.valueOf(resourceId));
        assertThat(details.path("currentVersion").isString()).isTrue();
        assertThat(details.path("currentVersion").asString()).isEqualTo(String.valueOf(currentVersion));
    }

    /** SUGGESTION_ALREADY_APPLIED 409와 실제 JSON 배열 details(숫자 오름차순 문자열, 중복 없음). */
    public void assertAlreadyApplied(HttpResponse<String> response, List<Long> suggestionIds, List<Long> revisionIds) {
        JsonNode details = assertError(response, 409, "SUGGESTION_ALREADY_APPLIED");
        assertThat(strings(details.path("suggestionIds"))).isEqualTo(sortedStrings(suggestionIds));
        assertThat(strings(details.path("appliedRevisionIds"))).isEqualTo(sortedStrings(revisionIds));
    }

    private static List<String> strings(JsonNode array) {
        assertThat(array.isArray()).as("JSON 배열이어야 한다: " + array).isTrue();
        List<String> values = new ArrayList<>();
        for (JsonNode element : array) {
            assertThat(element.isString()).isTrue();
            values.add(element.asString());
        }
        return values;
    }

    private static List<String> sortedStrings(List<Long> ids) {
        return ids.stream().sorted().distinct().map(String::valueOf).toList();
    }

    // ---- DB 관측 ---------------------------------------------------------------------------------------------

    public long version(long doc) {
        return jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ?", Long.class, doc);
    }

    public Map<String, Object> documentRow(long doc) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, updated_at FROM content_document "
                + "WHERE content_document_id = ?", doc);
    }

    public Map<String, Object> suggestionRow(long id) {
        return jdbc.queryForMap("SELECT decision, applied_revision_id, decided_at, version, updated_at "
                + "FROM content_review_suggestion WHERE content_review_suggestion_id = ?", id);
    }

    public Map<String, Object> revisionRow(long id) {
        return jdbc.queryForMap("SELECT * FROM content_revision WHERE content_revision_id = ?", id);
    }

    public int revisionCount(long doc) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM content_revision WHERE content_document_id = ?", Integer.class, doc);
    }

    /** 문서의 {@code revision_no}가 모두 다르다(중복 번호 없음). */
    public void assertDistinctRevisionNumbers(long doc) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) - COUNT(DISTINCT revision_no) FROM content_revision "
                + "WHERE content_document_id = ?", Integer.class, doc)).isZero();
    }

    /** 비교 대상 모든 행(시각·version 포함, 정렬 고정). 직접 바꾼 값도 그대로 비교된다. */
    public List<List<Map<String, Object>>> rows() {
        List<List<Map<String, Object>>> rows = new ArrayList<>();
        for (String table : new String[] {"content_document", "content_revision", "content_review", "content_review_suggestion",
                "work_project", "product", "creator_profile"}) {
            rows.add(jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1"));
        }
        rows.add(jdbc.queryForList("SELECT ai_job_id, purpose, status, product_id, version, created_at, updated_at, "
                + "finished_at, input_tokens, output_tokens, CAST(input_snapshot AS CHAR) AS snapshot FROM ai_job ORDER BY 1"));
        return rows;
    }

    /** 이 계정의 다른 연결 {@code count}개 이상이 두 조각을 모두 담은 문장을 실행 중일 때까지(최대 {@link #WAIT}초) 기다린다. */
    public void awaitWaiting(String table, String lockClause, int count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID <> "
                    + "CONNECTION_ID() AND DB = DATABASE() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ? AND LOWER(INFO) LIKE ?",
                    Integer.class, "%" + table + "%", "%" + lockClause + "%");
            if (waiting != null && waiting >= count) return;
            Thread.onSpinWait();
        }
        throw new AssertionError("no " + count + " statement(s) waiting on " + table + " " + lockClause);
    }

    /**
     * 다른 연결이 {@code table}의 한 행을 지금 {@code FOR UPDATE NOWAIT}로 잠글 수 있는지(true = 아무도 쥐지 않음, false = 다른
     * 트랜잭션이 공유·배타 잠금을 쥠). 얻은 잠금은 곧바로 커밋해 놓아 준다. 그 밖의 오류는 다시 던진다.
     */
    public boolean lockable(String table, String idColumn, long id) {
        try {
            tx.executeWithoutResult(status -> jdbc.queryForList(
                    "SELECT " + idColumn + " FROM " + table + " WHERE " + idColumn + " = ? FOR UPDATE NOWAIT", id));
            return true;
        } catch (DataAccessException e) {
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t instanceof SQLException sql && sql.getErrorCode() == LOCK_NOWAIT) return false;
            }
            throw e;
        }
    }

    public boolean documentLockable(long doc) { return lockable("content_document", "content_document_id", doc); }
    public boolean workLockable(long work) { return lockable("work_project", "work_project_id", work); }
    public boolean suggestionLockable(long id) { return lockable("content_review_suggestion", "content_review_suggestion_id", id); }

    /** 지정한 임시 CHECK 제약이 남아 있으면 지운다(시험이 중간에 끊겨도 다음 실행이 정리). */
    public void dropCheck(String table, String name) {
        Integer present = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.table_constraints WHERE "
                + "table_schema = DATABASE() AND table_name = ? AND constraint_name = ?", Integer.class, table, name);
        if (present != null && present > 0) {
            jdbc.execute("ALTER TABLE " + table + " DROP CHECK " + name);
        }
    }
}
