package com.axcoaching.backend.coaching.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ContextConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-4-5(API B14.3 EP-RV-05, B14.4, B14.9): 선택한 제안 반영을 <b>실제 Tomcat 소켓 HTTP</b> → {@link ContentReviewController} →
 * {@code ContentReviewApplicationService} → 격리 MySQL({@code ax_coaching_isolated_test})로 확인한다. 최초 201과 정확한
 * {@code Location}, 반복 200(Location 없음, 쓰기 없음), {@code meta.replayed=false}, 실제 JSON 배열 details, 버전·근거·범위 오류와
 * 반영 뒤의 기존 W1·W2 API(EP-WR-03·06·07·09·10, EP-RV-03·04) 호환을 본다. 다중 HTTP 요청의 경합·장애 주입은 W2-4-6 범위다.
 *
 * <p><b>자료는 공개 API로 만든다</b>: 상품·제작 작업·빈 소개글 행만 격리 fixture(직접 INSERT)이고, 원문 저장(EP-WR-08)·확정(EP-WR-10)·
 * 검토 접수(EP-RV-01)와 결과 조회(D-AI-01·EP-RV-03)는 HTTP로 호출한다. 검토 실행만 공통 실행기
 * {@link AiJobExecution#run}으로 mock 제공자를 직접 돌린다(워커 비활성 문맥). 실제 외부 AI 호출은 0회다. 오류 검증은 DB의 시험용
 * 직접 변경(UPDATE)으로 조건을 만든다(근거 값 변경, 작업 상품 교체, 저장 발췌 변경 — 공개 API로는 만들 수 없는 상태).
 *
 * <p>Spring 문맥은 {@code ContentReviewAcceptanceServerMysqlTest}와 똑같이 둔다(같은 캐시 문맥과 연결 풀 공유; 새 문맥을 만들면
 * 격리 MySQL {@code max_connections} 151을 넘을 수 있음).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewApplyServerMysqlTest extends ReviewMysqlTestSupport {
    private static final String TITLE = "유기 그릇 🥣";
    /** 모의 제공자가 줄 전체를 제안하는 세 개의 서로 다른 문장형 줄(각각 연속 공백 두 칸 하나). */
    private static final List<String> LINES = List.of("작가가  직접 만들었어요.", "유기를  두드려 빚었어요.", "그릇을  정성껏 닦았어요.");
    private static final String BODY = String.join("\n", LINES);
    private static final long ABSENT = Long.MAX_VALUE;

    @LocalServerPort int port;
    @Autowired AiJobExecution execution;
    @Autowired AiProperties properties;
    @Autowired JsonMapper json;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    /** AUTH-1-2B: 프로필 1에 붙인 시험 계정의 실제 로그인 세션(쿠키·세션 문맥·CSRF). */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private AuthHttpSession session;
    private ReviewMysqlFixtures fixtures;

    /** 검토를 만든 시점의 문서·원문·검토·제안(순번 순, 제안 version은 모두 0)이다. */
    private record Prepared(ReviewMysqlFixtures.Document draft, long sourceId, long reviewId, List<Long> suggestionIds) {
        long doc() { return draft.documentId(); }
        long s(int sequence) { return suggestionIds.get(sequence - 1); }
    }

    @BeforeEach void prepareFixtures() {
        fixtures = new ReviewMysqlFixtures(jdbc);
        TestAccounts.resetLoginLimits(limits);
        session = loginAsProfileOne();
        assertThat(properties.getProvider()).isEqualTo(AiJob.MOCK_PROVIDER);
        assertThat(properties.isWorkerEnabled()).isFalse();
    }

    // ---- 최초 반영·반복·반영 뒤 W1 호환 ---------------------------------------------------------------------

    /**
     * 확정된 원문을 검토해 제안 1·3을 반영한다(2는 남김). 201과 정확한 Location, 응답의 모든 필드, Location·EP-WR-03·EP-RV-03·
     * EP-WR-06의 재조회가 응답·DB와 같고 기존 확정본이 보존되며 새 AI 작업이 없다. 같은 요청(순서만 바꿔도) 반복은 200이고 Location이
     * 없으며 {@code meta.replayed=false}이고 DB가 한 바이트도 달라지지 않는다. 부분집합·확장 집합은 409 배열 details다. 반영 버전은
     * EP-WR-09로 고를 수 없고, EP-WR-10으로 명시 확정하면 반복 200이 지금 저장된 확정 값을 그대로 보인다.
     */
    @Test void appliesRepeatsAndStaysCompatibleWithTheWritingApis() throws Exception {
        Prepared r = prepare(true);
        long doc = r.doc();
        long jobsBefore = count("ai_job");
        String sourceConfirmedAt = confirmedAt(r.sourceId());
        long versionBefore = version(doc);
        String body = applyBody(versionBefore, item(r.s(3), 0), item(r.s(1), 0));

        HttpResult applied = post(apply(r), body);
        assertThat(applied.status()).as(applied.raw()).isEqualTo(201);
        JsonNode data = applied.data();
        long revision = Long.parseLong(data.at("/revision/contentRevisionId").asString());
        assertThat(applied.header("Location")).isEqualTo("/api/documents/" + doc + "/revisions/" + revision);
        assertThat(applied.json().at("/meta/replayed").asBoolean()).isFalse();
        assertThat(applied.json().at("/meta/requestId").asString()).startsWith("req_");
        assertThat(names(data)).containsExactly("document", "revision", "suggestions");
        String expectedBody = LINES.get(0).replace("  ", " ") + "\n" + LINES.get(1) + "\n" + LINES.get(2).replace("  ", " ");
        assertThat(data.at("/revision/body").asString()).isEqualTo(expectedBody);
        assertThat(data.at("/revision/title").asString()).isEqualTo(TITLE);
        assertThat(data.at("/revision/sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(data.at("/revision/aiJobId").isNull()).isTrue();
        assertThat(data.at("/revision/sourceChanged").isNull()).isTrue();
        assertThat(data.at("/revision/confirmedAt").isNull()).isTrue();
        assertThat(data.at("/revision/isCurrent").asBoolean()).isTrue();
        assertThat(data.at("/revision/isLatestConfirmed").asBoolean()).isFalse();
        assertThat(data.at("/revision/revisionNo").isInt()).isTrue();
        assertThat(data.at("/revision/revisionNo").asInt()).isEqualTo(2);
        assertThat(data.at("/revision/contentRevisionId").isString()).isTrue();
        assertThat(data.at("/document/currentRevisionId").asString()).isEqualTo("" + revision);
        assertThat(data.at("/document/confirmedRevisionId").asString()).as("확정 포인터 보존").isEqualTo("" + r.sourceId());
        assertThat(data.at("/document/state").asString()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(data.at("/document/version").asString()).isEqualTo("" + (versionBefore + 1));
        assertThat(data.at("/suggestions").size()).isEqualTo(2);
        assertThat(data.at("/suggestions/0/contentReviewSuggestionId").asString()).isEqualTo("" + r.s(1));
        assertThat(data.at("/suggestions/1/contentReviewSuggestionId").asString()).isEqualTo("" + r.s(3));
        for (int i = 0; i < 2; i++) {
            assertThat(data.at("/suggestions/" + i + "/sequenceNo").asInt()).isEqualTo(i == 0 ? 1 : 3);
            assertThat(data.at("/suggestions/" + i + "/decision").asString()).isEqualTo("APPLIED");
            assertThat(data.at("/suggestions/" + i + "/appliedRevisionId").asString()).isEqualTo("" + revision);
            assertThat(data.at("/suggestions/" + i + "/version").asString()).isEqualTo("1");
            assertThat(data.at("/suggestions/" + i + "/decidedAt").asString()).isNotBlank();
        }
        System.out.printf("W2-4-5 POST %s -> %s Location=%s%n", apply(r), applied.status(), applied.header("Location"));

        // DB: 새 버전 하나·current 이동·문서 version +1·확정 포인터와 이전 확정 시각 불변·제안 두 행만 변경·AI 작업 없음
        assertThat(count("content_revision")).isEqualTo(2);
        assertThat(jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version FROM content_document "
                + "WHERE content_document_id = ?", doc)).containsEntry("current_revision_id", revision)
                .containsEntry("confirmed_revision_id", r.sourceId()).containsEntry("version", versionBefore + 1);
        assertThat(confirmedAt(r.sourceId())).isEqualTo(sourceConfirmedAt);
        assertThat(confirmedAt(revision)).isNull();
        assertThat(jdbc.queryForMap("SELECT decision, version FROM content_review_suggestion WHERE content_review_suggestion_id = ?",
                r.s(2))).containsEntry("decision", "PENDING").containsEntry("version", 0L);
        assertThat(count("ai_job")).as("반영은 AI 작업을 만들지 않는다").isEqualTo(jobsBefore);

        // 재조회: Location(EP-WR-07), EP-WR-03, EP-RV-03, EP-WR-06
        assertThat(get(applied.header("Location")).data()).isEqualTo(data.get("revision"));
        JsonNode detail = get("/api/documents/" + doc).data();
        assertThat(detail.get("document")).isEqualTo(data.get("document"));
        assertThat(detail.get("currentRevision")).isEqualTo(data.get("revision"));
        assertThat(detail.at("/confirmedRevision/contentRevisionId").asString()).isEqualTo("" + r.sourceId());
        JsonNode review = get("/api/reviews/" + r.reviewId()).data();
        assertThat(review.at("/review/isCurrentRevision").asBoolean()).isFalse();
        assertThat(review.at("/suggestions/0")).isEqualTo(data.at("/suggestions/0"));
        assertThat(review.at("/suggestions/1/decision").asString()).isEqualTo("PENDING");
        assertThat(review.at("/suggestions/2")).isEqualTo(data.at("/suggestions/1"));
        JsonNode history = get("/api/documents/" + doc + "/revisions").data();
        assertThat(types(history)).containsExactly("REVIEW_APPLIED", "MANUAL_EDIT");

        // 정확한 반복: 순서를 바꿔 보내도 200, Location 없음, replayed=false, 응답 동일, DB 무변경
        var snapshot = allRows();
        HttpResult repeat = post(apply(r), applyBody(versionBefore, item(r.s(1), 0), item(r.s(3), 0)));
        assertThat(repeat.status()).as(repeat.raw()).isEqualTo(200);
        assertThat(repeat.headerOrNull("Location")).isNull();
        assertThat(repeat.json().at("/meta/replayed").asBoolean()).isFalse();
        assertThat(repeat.data()).isEqualTo(data);
        // 오래된 version으로 다시 보내도(문서 version은 이미 +1) 반복 판정이 먼저라 200이다.
        HttpResult stale = post(apply(r), applyBody(versionBefore - 1, item(r.s(3), 7), item(r.s(1), 7)));
        assertThat(stale.status()).as(stale.raw()).isEqualTo(200);
        assertThat(stale.data()).isEqualTo(data);
        assertThat(allRows()).as("반복은 아무것도 쓰지 않는다").isEqualTo(snapshot);

        // 부분집합·확장 집합·서로 다른 반영 버전의 혼합은 409, 배열 details(숫자 오름차순 문자열)
        HttpResult subset = post(apply(r), applyBody(versionBefore, item(r.s(1), 0)));
        subset.assertError(409, "SUGGESTION_ALREADY_APPLIED");
        subset.assertIds("suggestionIds", r.s(1)).assertIds("appliedRevisionIds", revision);
        HttpResult superset = post(apply(r), applyBody(versionBefore, item(r.s(3), 0), item(r.s(2), 0), item(r.s(1), 0)));
        superset.assertError(409, "SUGGESTION_ALREADY_APPLIED");
        superset.assertIds("suggestionIds", r.s(1), r.s(3)).assertIds("appliedRevisionIds", revision);
        assertThat(superset.raw()).contains("\"suggestionIds\":[\"" + r.s(1) + "\",\"" + r.s(3) + "\"]")
                .contains("\"appliedRevisionIds\":[\"" + revision + "\"]");
        assertThat(allRows()).isEqualTo(snapshot);
        // 남은 제안 2는 원문이 더 이상 현재 글이 아니므로 반영할 수 없다(B14.3 8번).
        post(apply(r), applyBody(versionBefore + 1, item(r.s(2), 0))).assertError(409, "CURRENT_REVISION_CHANGED");

        // EP-WR-09는 REVIEW_APPLIED를 AI 초안으로 고르지 못한다.
        HttpResult select = put("/api/documents/" + doc + "/current-revision", "{\"expectedVersion\":\"" + (versionBefore + 1)
                + "\",\"contentRevisionId\":\"" + revision + "\"}");
        select.assertError(422, "REVISION_NOT_AI_GENERATED");
        assertThat(allRows()).isEqualTo(snapshot);

        // EP-WR-10: 사용자가 반영 버전을 명시적으로 확정한다(반영이 확정을 대신하지 않는다).
        HttpResult confirmed = put("/api/documents/" + doc + "/confirmation", "{\"expectedVersion\":\"" + (versionBefore + 1)
                + "\",\"contentRevisionId\":\"" + revision + "\"}");
        assertThat(confirmed.status()).as(confirmed.raw()).isEqualTo(200);
        assertThat(confirmed.data().at("/document/confirmedRevisionId").asString()).isEqualTo("" + revision);
        assertThat(confirmed.data().at("/confirmedRevision/sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(confirmedAt(revision)).isNotNull();
        assertThat(confirmedAt(r.sourceId())).as("이전 확정본의 확정 시각은 그대로").isEqualTo(sourceConfirmedAt);
        JsonNode confirmedHistory = get("/api/documents/" + doc + "/revisions?confirmedOnly=true").data();
        assertThat(types(confirmedHistory)).containsExactly("REVIEW_APPLIED", "MANUAL_EDIT");

        // 확정 뒤의 반복: 서버는 지금 저장된 값(확정 시각·확정본 표시·문서 version)을 그대로 보인다. 쓰기는 없다.
        var afterConfirm = allRows();
        HttpResult laterRepeat = post(apply(r), body);
        assertThat(laterRepeat.status()).as(laterRepeat.raw()).isEqualTo(200);
        assertThat(laterRepeat.headerOrNull("Location")).isNull();
        assertThat(laterRepeat.json().at("/meta/replayed").asBoolean()).isFalse();
        assertThat(laterRepeat.data().at("/revision/isLatestConfirmed").asBoolean()).isTrue();
        assertThat(laterRepeat.data().at("/revision/confirmedAt").isString()).isTrue();
        assertThat(laterRepeat.data().at("/revision/isCurrent").asBoolean()).isTrue();
        assertThat(laterRepeat.data().at("/document/version").asString()).isEqualTo("" + (versionBefore + 2));
        assertThat(laterRepeat.data().at("/suggestions")).isEqualTo(data.at("/suggestions"));
        assertThat(allRows()).isEqualTo(afterConfirm);
        assertThat(count("ai_job")).isEqualTo(jobsBefore);
    }

    /**
     * 반영 뒤 사용자가 다른 글을 저장해 반영 버전이 현재 글이 아니게 된 다음의 반복 200은 포인터를 되돌리지 않는다:
     * {@code revision.isCurrent=false}이고 {@code document.currentRevisionId}는 새로 저장한 글이다. 반복으로 현재 글이 바뀌거나 새
     * 버전이 생기지 않는다.
     */
    @Test void repeatAfterANewerSaveDoesNotMoveTheCurrentPointerBack() throws Exception {
        Prepared r = prepare(false);
        long doc = r.doc();
        HttpResult applied = post(apply(r), applyBody(version(doc), item(r.s(2), 0)));
        assertThat(applied.status()).as(applied.raw()).isEqualTo(201);
        long revision = Long.parseLong(applied.data().at("/revision/contentRevisionId").asString());

        HttpResult saved = post("/api/documents/" + doc + "/revisions", "{\"expectedVersion\":\"" + version(doc)
                + "\",\"title\":\"다시 쓴 제목\",\"body\":\"사용자가 다시 쓴 글.\"}");
        assertThat(saved.status()).as(saved.raw()).isEqualTo(201);
        long newer = Long.parseLong(saved.data().at("/revision/contentRevisionId").asString());
        var snapshot = allRows();

        HttpResult repeat = post(apply(r), applyBody(1, item(r.s(2), 0)));
        assertThat(repeat.status()).as(repeat.raw()).isEqualTo(200);
        assertThat(repeat.headerOrNull("Location")).isNull();
        assertThat(repeat.json().at("/meta/replayed").asBoolean()).isFalse();
        assertThat(repeat.data().at("/revision/contentRevisionId").asString()).isEqualTo("" + revision);
        assertThat(repeat.data().at("/revision/isCurrent").asBoolean()).isFalse();
        assertThat(repeat.data().at("/document/currentRevisionId").asString()).isEqualTo("" + newer);
        assertThat(repeat.data().at("/revision/sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(repeat.data().at("/revision/body").asString()).contains("유기를 두드려 빚었어요.");
        assertThat(allRows()).isEqualTo(snapshot);
    }

    // ---- 버전·근거·상품·현재 글 오류 ----------------------------------------------------------------------

    /**
     * 문서 version 불일치와 제안 version 불일치는 409 VERSION_CONFLICT이고 details는 JSON 문자열 세 값이다(여러 제안이 어긋나면
     * 요청에 적힌 순서의 첫 제안). 문서 version 검사가 제안보다 먼저다. 어느 경우에도 DB는 그대로다.
     */
    @Test void documentAndSuggestionVersionConflictsCarryStringDetails() throws Exception {
        Prepared r = prepare(false);
        long doc = r.doc();
        long version = version(doc);
        var before = allRows();

        HttpResult documentConflict = post(apply(r), applyBody(version + 5, item(r.s(1), 0)));
        documentConflict.assertError(409, "VERSION_CONFLICT");
        documentConflict.assertDetails("CONTENT_DOCUMENT", "" + doc, "" + version);
        // 문서와 제안이 모두 어긋나면 문서가 먼저다.
        post(apply(r), applyBody(version + 5, item(r.s(1), 9))).assertDetailsOf(409, "CONTENT_DOCUMENT", "" + doc, "" + version);
        HttpResult suggestionConflict = post(apply(r), applyBody(version, item(r.s(3), 9), item(r.s(1), 9)));
        suggestionConflict.assertError(409, "VERSION_CONFLICT");
        suggestionConflict.assertDetails("CONTENT_REVIEW_SUGGESTION", "" + r.s(3), "0");
        assertThat(allRows()).isEqualTo(before);
        assertThat(count("content_revision")).isOne();
    }

    /**
     * 검토 뒤 근거(상품 값)가 바뀌면 409 REVIEW_SOURCE_CHANGED, 작업의 상품이 바뀌면 409 WORK_PRODUCT_CHANGED, 사용자가 새 글을
     * 저장해 원문이 현재 글이 아니면 409 CURRENT_REVISION_CHANGED다(이 경우 이전 문서 version은 VERSION_CONFLICT가 먼저).
     * 모두 DB는 그대로다.
     */
    @Test void changedSourcesProductAndCurrentTextAreRefusedWithoutChange() throws Exception {
        Prepared changedSource = prepare(false);
        jdbc.update("UPDATE product SET material = '방짜 놋쇠' WHERE product_id = ?", changedSource.draft().productId());
        var sourceRows = allRows();
        post(apply(changedSource), applyBody(version(changedSource.doc()), item(changedSource.s(1), 0)))
                .assertError(409, "REVIEW_SOURCE_CHANGED");
        assertThat(allRows()).isEqualTo(sourceRows);

        Prepared changedProduct = prepare(false);
        var other = fixtures.document();
        jdbc.update("UPDATE work_project SET product_id = ? WHERE work_project_id = ?", other.productId(),
                changedProduct.draft().workId());
        var productRows = allRows();
        post(apply(changedProduct), applyBody(version(changedProduct.doc()), item(changedProduct.s(1), 0)))
                .assertError(409, "WORK_PRODUCT_CHANGED");
        assertThat(allRows()).isEqualTo(productRows);

        Prepared changedCurrent = prepare(false);
        long staleVersion = version(changedCurrent.doc());
        HttpResult saved = post("/api/documents/" + changedCurrent.doc() + "/revisions", "{\"expectedVersion\":\""
                + staleVersion + "\",\"title\":\"새 제목\",\"body\":\"새로 저장한 글.\"}");
        assertThat(saved.status()).as(saved.raw()).isEqualTo(201);
        var currentRows = allRows();
        post(apply(changedCurrent), applyBody(staleVersion, item(changedCurrent.s(1), 0)))
                .assertError(409, "VERSION_CONFLICT");
        post(apply(changedCurrent), applyBody(version(changedCurrent.doc()), item(changedCurrent.s(1), 0)))
                .assertError(409, "CURRENT_REVISION_CHANGED");
        assertThat(allRows()).isEqualTo(currentRows);
    }

    /** 저장된 제안 발췌가 원문과 맞지 않으면 422 SUGGESTION_RANGE_INVALID이고 DB는 그대로다(직접 넣은 행으로 만든 상태). */
    @Test void aStoredRangeThatNoLongerMatchesIs422() throws Exception {
        Prepared r = prepare(false);
        jdbc.update("UPDATE content_review_suggestion SET original_text = '다른 발췌' WHERE content_review_suggestion_id = ?",
                r.s(2));
        var before = allRows();
        post(apply(r), applyBody(version(r.doc()), item(r.s(1), 0), item(r.s(2), 0))).assertError(422, "SUGGESTION_RANGE_INVALID");
        assertThat(allRows()).isEqualTo(before);
        assertThat(count("content_revision")).isOne();
    }

    // ---- EP-RV-04와의 호환·소속·형식 오류 -------------------------------------------------------------------

    /**
     * 보류한 제안도 명시적으로 고르면 반영된다(EP-RV-04의 version 증가분을 expectedVersion으로 보냄). 반영 뒤 같은 제안의 보류는
     * 409 SUGGESTION_ALREADY_APPLIED(details 없음)이고, 남은 제안의 보류·복원은 계속 200이다. 반영하지 않은 제안은 그대로 남는다.
     */
    @Test void aDeferredSuggestionCanBeAppliedAndTheDecisionApiKeepsWorking() throws Exception {
        Prepared r = prepare(false);
        long doc = r.doc();
        HttpResult deferred = patch("/api/reviews/" + r.reviewId() + "/suggestions/" + r.s(2),
                "{\"expectedVersion\":\"0\",\"decision\":\"DEFERRED\"}");
        assertThat(deferred.status()).as(deferred.raw()).isEqualTo(200);
        assertThat(deferred.data().at("/version").asString()).isEqualTo("1");

        post(apply(r), applyBody(version(doc), item(r.s(2), 0))).assertError(409, "VERSION_CONFLICT");
        HttpResult applied = post(apply(r), applyBody(version(doc), item(r.s(2), 1)));
        assertThat(applied.status()).as(applied.raw()).isEqualTo(201);
        assertThat(applied.data().at("/suggestions/0/decision").asString()).isEqualTo("APPLIED");
        assertThat(applied.data().at("/suggestions/0/version").asString()).isEqualTo("2");

        HttpResult again = patch("/api/reviews/" + r.reviewId() + "/suggestions/" + r.s(2),
                "{\"expectedVersion\":\"2\",\"decision\":\"PENDING\"}");
        again.assertError(409, "SUGGESTION_ALREADY_APPLIED");
        assertThat(again.json().at("/error/details").size()).isZero();
        HttpResult remaining = patch("/api/reviews/" + r.reviewId() + "/suggestions/" + r.s(1),
                "{\"expectedVersion\":\"0\",\"decision\":\"DEFERRED\"}");
        assertThat(remaining.status()).as(remaining.raw()).isEqualTo(200);
        assertThat(get("/api/reviews/" + r.reviewId()).data().at("/suggestions/0/decision").asString()).isEqualTo("DEFERRED");
    }

    /**
     * 없는 검토·다른 검토의 제안·없는 제안은 404, 경로 ID 형식과 본문 형식 오류는 400, 계약 위반은 422, Content-Type 오류는 415이며
     * 모두 DB를 바꾸지 않고 AI 작업을 만들지 않는다. 경로(400)와 본문(400·422)은 소속(404)보다 먼저다.
     */
    @Test void notFoundAndMalformedRequestsFailWithoutChange() throws Exception {
        Prepared r = prepare(false);
        Prepared other = prepare(false);
        long version = version(r.doc());
        var before = allRows();
        String valid = applyBody(version, item(r.s(1), 0));

        post("/api/reviews/" + ABSENT + "/apply", valid).assertError(404, "RESOURCE_NOT_FOUND");
        post(apply(r), applyBody(version, item(ABSENT, 0))).assertError(404, "RESOURCE_NOT_FOUND");
        post(apply(r), applyBody(version, item(r.s(1), 0), item(other.s(1), 0))).assertError(404, "RESOURCE_NOT_FOUND");
        post(apply(other), valid).assertError(404, "RESOURCE_NOT_FOUND");

        post("/api/reviews/0/apply", valid).assertError(400, "INVALID_REQUEST");
        post("/api/reviews/01/apply", valid).assertError(400, "INVALID_REQUEST");
        post("/api/reviews/abc/apply", valid).assertError(400, "INVALID_REQUEST");
        post(apply(r), "{").assertError(400, "INVALID_REQUEST");
        post(apply(r), valid.replace("\"expectedDocumentVersion\"", "\"unknown\":1,\"expectedDocumentVersion\""))
                .assertError(400, "INVALID_REQUEST");
        post(apply(r), valid.replace("\"expectedDocumentVersion\":\"" + version + "\"",
                "\"expectedDocumentVersion\":\"" + version + "\",\"expectedDocumentVersion\":\"" + version + "\""))
                .assertError(400, "INVALID_REQUEST");
        post(apply(r), valid.replace("\"expectedVersion\":\"0\"", "\"expectedVersion\":0")).assertError(400, "INVALID_REQUEST");
        post(apply(r), applyBody(version)).assertError(422, "VALIDATION_FAILED");
        post(apply(r), applyBody(version, item(r.s(1), 0), item(r.s(2), 0), item(r.s(3), 0), item(r.s(1), 0)))
                .assertError(422, "VALIDATION_FAILED");
        post(apply(r), applyBody(version, item(r.s(1), 0), item(r.s(1), 0))).assertError(422, "VALIDATION_FAILED");
        post(apply(r), "{}").assertError(422, "VALIDATION_FAILED");
        post("/api/reviews/" + ABSENT + "/apply", "{}").assertError(422, "VALIDATION_FAILED");

        HttpResult wrongType = send(request(apply(r)).header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(valid)).build());
        wrongType.assertError(415, "UNSUPPORTED_MEDIA_TYPE");
        assertThat(allRows()).isEqualTo(before);
        assertThat(count("content_revision")).isEqualTo(2);
    }

    // ---- 자료 준비 --------------------------------------------------------------------------------------------

    /**
     * 상품·작업·빈 소개글을 만들고 공개 API로 원문을 저장({@code confirm}이면 확정)한 뒤 EP-RV-01로 검토를 접수하고 mock 제공자로
     * 실행해 EP-RV-03에서 제안 세 개의 ID를 읽는다. 모든 제안은 PENDING·version 0이다.
     */
    private Prepared prepare(boolean confirm) throws Exception {
        jdbc.update("UPDATE creator_profile SET workshop_name = '놋 공방', creator_name = '김유기', work_field = '유기', "
                + "activity_years = 30 WHERE creator_profile_id = 1");
        var draft = fixtures.document();
        jdbc.update("UPDATE work_project SET context = '선물용', concept = '단정함', step = 3 WHERE work_project_id = ?",
                draft.workId());
        long doc = draft.documentId();
        HttpResult saved = post("/api/documents/" + doc + "/revisions",
                "{\"expectedVersion\":\"0\",\"title\":\"" + TITLE + "\",\"body\":\"" + BODY.replace("\n", "\\n") + "\"}");
        assertThat(saved.status()).as(saved.raw()).isEqualTo(201);
        long source = Long.parseLong(saved.data().at("/revision/contentRevisionId").asString());
        if (confirm) {
            HttpResult confirmed = put("/api/documents/" + doc + "/confirmation", "{\"expectedVersion\":\"" + version(doc)
                    + "\",\"contentRevisionId\":\"" + source + "\"}");
            assertThat(confirmed.status()).as(confirmed.raw()).isEqualTo(200);
        }
        HttpResult accepted = send(request("/api/documents/" + doc + "/reviews").header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString()).POST(HttpRequest.BodyPublishers.ofString(
                        "{\"expectedVersion\":\"" + version(doc) + "\",\"contentRevisionId\":\"" + source + "\"}")).build());
        assertThat(accepted.status()).as(accepted.raw()).isEqualTo(202);
        long job = Long.parseLong(accepted.data().path("aiJobId").asString());
        assertThat(execution.run(job)).isTrue();
        JsonNode status = get("/api/ai-jobs/" + job).data();
        assertThat(status.path("status").asString()).isEqualTo("SUCCEEDED");
        long review = Long.parseLong(status.at("/result/resourceIds/contentReviewId").asString());
        JsonNode detail = get("/api/reviews/" + review).data();
        assertThat(detail.path("suggestions").size()).as("모의 제공자는 줄마다 제안 한 개").isEqualTo(3);
        List<Long> ids = new ArrayList<>();
        for (JsonNode suggestion : detail.path("suggestions")) {
            assertThat(suggestion.path("decision").asString()).isEqualTo("PENDING");
            assertThat(suggestion.path("version").asString()).isEqualTo("0");
            ids.add(Long.parseLong(suggestion.path("contentReviewSuggestionId").asString()));
        }
        return new Prepared(draft, source, review, ids);
    }

    // ---- 요청·검사 도우미 ------------------------------------------------------------------------------------

    private static String apply(Prepared r) {
        return "/api/reviews/" + r.reviewId() + "/apply";
    }

    private static String item(long id, long version) {
        return "{\"contentReviewSuggestionId\":\"" + id + "\",\"expectedVersion\":\"" + version + "\"}";
    }

    private static String applyBody(long documentVersion, String... items) {
        return "{\"expectedDocumentVersion\":\"" + documentVersion + "\",\"suggestions\":[" + String.join(",", items) + "]}";
    }

    private long version(long doc) {
        return jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ?", Long.class, doc);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }

    private String confirmedAt(long revision) {
        return jdbc.queryForObject("SELECT CAST(confirmed_at AS CHAR) FROM content_revision WHERE content_revision_id = ?",
                String.class, revision);
    }

    /** 관련 모든 테이블의 행(시각·version 포함). 시험이 직접 바꾼 값도 그대로 비교된다. */
    private List<List<Map<String, Object>>> allRows() {
        List<List<Map<String, Object>>> rows = new ArrayList<>(Arrays.stream(new String[] {"content_document", "content_revision",
                        "content_review", "content_review_suggestion", "work_project", "product", "creator_profile"})
                .map(table -> jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1")).toList());
        rows.add(jdbc.queryForList("SELECT ai_job_id, purpose, status, product_id, version, updated_at, finished_at, "
                + "input_tokens, output_tokens, CAST(input_snapshot AS CHAR) AS snapshot FROM ai_job ORDER BY ai_job_id"));
        return rows;
    }

    private static List<String> names(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.propertyNames().forEach(names::add);
        return names;
    }

    /** EP-WR-06 목록 항목의 {@code sourceType}(응답 순서 그대로). */
    private static List<String> types(JsonNode page) {
        List<String> types = new ArrayList<>();
        for (JsonNode item : page.path("items")) types.add(item.path("sourceType").asString());
        return types;
    }

    private HttpResult post(String path, String body) throws Exception {
        return send(request(path).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    private HttpResult put(String path, String body) throws Exception {
        return send(request(path).header("Content-Type", "application/json").PUT(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    private HttpResult patch(String path, String body) throws Exception {
        return send(request(path).header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body)).build());
    }

    private HttpResult get(String path) throws Exception {
        HttpResult result = send(request(path).GET().build());
        assertThat(result.status()).as(result.raw()).isEqualTo(200);
        return result;
    }

    /** 테스트 서버는 임의 포트의 IPv4 루프백으로 한정한다. */
    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(20));
    }

    private HttpResult send(HttpRequest request) throws Exception {
        var response = session.send(request);
        return new HttpResult(response, json.readTree(response.body()));
    }

    /** 실제 HTTP 응답의 상태·헤더·envelope. */
    private record HttpResult(HttpResponse<String> response, JsonNode json) {
        int status() { return response.statusCode(); }
        String raw() { return response.body(); }
        JsonNode data() { return json.path("data"); }
        String header(String name) { return response.headers().firstValue(name).orElseThrow(); }
        String headerOrNull(String name) { return response.headers().firstValue(name).orElse(null); }

        /** 공통 오류 envelope의 상태·코드·추적 ID·data 부재를 확인한다. */
        HttpResult assertError(int expected, String code) {
            assertThat(status()).as(raw()).isEqualTo(expected);
            assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
            assertThat(json.at("/error/code").asString()).isEqualTo(code);
            assertThat(json.at("/error/message").isString()).isTrue();
            assertThat(json.at("/error/fieldErrors").isArray()).isTrue();
            assertThat(json.at("/meta/requestId").asString()).startsWith("req_");
            assertThat(json.has("data")).isFalse();
            assertThat(response.headers().firstValue("Location")).isEmpty();
            return this;
        }

        /** VERSION_CONFLICT details: 세 값 모두 JSON 문자열이다. */
        void assertDetails(String type, String id, String currentVersion) {
            JsonNode details = json.at("/error/details");
            assertThat(details.path("resourceType").asString()).isEqualTo(type);
            assertThat(details.path("resourceId").isString()).isTrue();
            assertThat(details.path("resourceId").asString()).isEqualTo(id);
            assertThat(details.path("currentVersion").isString()).isTrue();
            assertThat(details.path("currentVersion").asString()).isEqualTo(currentVersion);
        }

        void assertDetailsOf(int expected, String type, String id, String currentVersion) {
            assertError(expected, "VERSION_CONFLICT");
            assertDetails(type, id, currentVersion);
        }

        /** 실제 JSON 배열(문자열 원소, 숫자 오름차순, 중복 없음)이며 기대한 ID만 든다. */
        HttpResult assertIds(String key, long... expected) {
            JsonNode array = json.at("/error/details/" + key);
            assertThat(array.isArray()).as("details." + key + " must be a JSON array: " + raw()).isTrue();
            List<String> actual = new ArrayList<>();
            for (JsonNode element : array) {
                assertThat(element.isString()).isTrue();
                actual.add(element.asString());
            }
            assertThat(actual).isEqualTo(Arrays.stream(expected).sorted().mapToObj(String::valueOf).toList());
            return this;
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
