package com.axcoaching.backend.writing.controller;

import static com.axcoaching.backend.support.ReviewApplyServerSupport.BODY;
import static com.axcoaching.backend.support.ReviewApplyServerSupport.ORIGINALS;
import static com.axcoaching.backend.support.ReviewApplyServerSupport.WAIT;
import static com.axcoaching.backend.support.ReviewApplyServerSupport.item;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.service.ContentReviewApplicationService;
import com.axcoaching.backend.coaching.service.ContentReviewDecisionService;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.support.ReviewApplyServerSupport;
import com.axcoaching.backend.support.ReviewApplyServerSupport.Prepared;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.work.service.WorkProjectService;
import com.axcoaching.backend.writing.controller.ProductDescriptionRevisionServerMysqlTest.Gate;
import com.axcoaching.backend.writing.controller.ProductDescriptionRevisionServerMysqlTest.GatedClock;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionInputReader;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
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
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-4-6(API B14.3 EP-RV-04·05, B14.7, B14.10): EP-RV-05 반영과 W1·W2 쓰기 API의 동시 실행을 <b>실제 Tomcat 소켓 HTTP</b>와 격리
 * MySQL로 확인한다. 잠금 순서·잠금 뒤 최신 상태 판독·중복 반영 방지·실패 시 전체 롤백·응답 유실 뒤 반복이 대상이다.
 *
 * <p><b>선행 커밋 방향을 정하는 방법</b>(잠자기 없음): 문맥의 기본 {@link java.time.Clock}은 {@link GatedClock}이다. 서비스 메서드에
 * 맞춰 무장하면 그 메서드 안의 다음 {@code clock.instant()} 호출(어느 Tomcat 스레드든)이 풀어 줄 때까지 멈춘다. 각 쓰기는 잠금을 다
 * 얻은 뒤 시계를 부른다: EP-RV-05는 작업 {@code FOR SHARE}·문서 {@code FOR UPDATE}·고른 제안 {@code FOR UPDATE}·일반 읽기·근거 해시·
 * 범위 검사가 끝난 뒤 반영 버전 INSERT 직전(W1 {@code appendCurrent}), EP-WR-08은 INSERT 직전, EP-WR-09·10은 포인터 변경 직전,
 * EP-RV-04는 결정 변경 직전, D-WK-04는 작업 변경 직전이다. 그래서 멈춘 요청은 실제 잠금을 쥔 커밋 전 상태다. 상대 요청이 실제로
 * 기다리는지는 {@code information_schema.PROCESSLIST}로 본다. 먼저 멈춘 요청이 먼저 커밋한다(상대는 그 잠금이 풀린 뒤에만 진행).
 * 게이트 없이 동시에 출발시키는 라운드(장벽)도 둔다: 이때는 네트워크 완료 순서가 아니라 응답 상태와 DB로 누가 먼저였는지 판정한다.
 *
 * <p><b>자료</b>: 상품·작업·빈 소개글은 직접 INSERT, 원문 저장·확정은 HTTP(EP-WR-08·10), 검토·작업·제안은 엔티티 팩터리 자료
 * ({@link ReviewApplyServerSupport} 참조), EP-WR-09 대상 AI 초안은 직접 DB 자료다. 근거 변경·임시 CHECK 제약은 시험의 직접 DB
 * 변경이다. 실제 외부 AI 호출은 0회다.
 *
 * <p><b>문맥</b>: {@code ProductDescriptionRevisionServerMysqlTest}·{@code ProductDescriptionGenerationServerMysqlTest}·
 * {@code AiJobAcceptanceGateServerMysqlTest}와 같은 설정이다(같은 캐시 문맥·연결 풀; {@code GatedClock}이 package-private이라 이
 * 패키지에 둔다). 동시에 쓰는 연결은 요청 2~3개 + 시험 연결 2개 이하로 풀(10개) 안이다. "교착 없음"은 이 실행들에서 관찰되지
 * 않았다는 뜻이며 보장이 아니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@Import(ProductDescriptionRevisionServerMysqlTest.GatedClockConfiguration.class)
class ContentReviewApplyConcurrencyServerMysqlTest extends ReviewMysqlTestSupport {
    /** 핵심 시나리오의 라운드 수(게이트·장벽 각각). */
    private static final int ROUNDS = 5;
    private static final String APPLY = "lambda$apply";
    private static final String FORCED_DOCUMENT = "chk_w246_forced_document";
    private static final String FORCED_SUGGESTION = "chk_w246_forced_suggestion";

    @LocalServerPort int port;
    @Autowired JsonMapper mapper;
    @Autowired GatedClock clock;
    @Autowired ProductDescriptionInputReader reader;
    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired AiJobRepository jobs;
    /** AUTH-1-2B: 프로필 1에 붙인 시험 계정의 실제 로그인 세션으로 요청한다. */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;

    private ReviewApplyServerSupport s;
    /** 의도적으로 5xx를 만드는 시험(강제 실패)만 true로 둔다. 그 밖의 시험은 끝에 5xx가 하나도 없어야 한다. */
    private boolean serverErrorsExpected;

    @BeforeEach void setUp() throws Exception {
        clock.disarm();
        s = new ReviewApplyServerSupport(port, mapper, jdbc, tx, em, reader, documents, revisions, jobs);
        TestAccounts.resetLoginLimits(limits);
        s.authenticate(AuthHttpSession.login(port, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("p1")),
                TestAccounts.PASSWORD));
        s.dropCheck("content_document", FORCED_DOCUMENT);
        s.dropCheck("content_review_suggestion", FORCED_SUGGESTION);
        serverErrorsExpected = false;
    }

    @AfterEach void tearDown() {
        clock.disarm();
        s.dropCheck("content_document", FORCED_DOCUMENT);
        s.dropCheck("content_review_suggestion", FORCED_SUGGESTION);
        if (!serverErrorsExpected) {
            assertThat(s.statuses()).as("정상 경합에서 500·503(교착 1213·잠금 시간 초과 1205 포함)이 없어야 한다")
                    .noneMatch(status -> status >= 500);
        }
        System.out.printf("W2-4-6 statuses %s%n", summarize(s.statuses()));
    }

    // ---- A. 정확히 같은 제안 집합 -------------------------------------------------------------------------------

    /**
     * 같은 제안 집합·같은 초기 version의 두 요청(제안 순서는 서로 반대): 첫 요청이 모든 잠금을 쥔 채 멈춘 동안 둘째 요청이 문서 잠금에서
     * 기다리고, 첫 요청이 커밋하면 둘째는 잠금을 얻은 뒤 최신 APPLIED를 읽어 반복 200이 된다. 201 하나·200 하나, 같은 반영 버전, 새 버전
     * 정확히 1개, 문서·제안 version 각각 +1, 기존 확정본 불변. 게이트 5라운드 + 장벽 동시 출발 5라운드.
     */
    @Test void sameSuggestionSetIsAppliedExactlyOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            String label = "gated round " + round;
            Prepared r = s.prepare(true);
            long v = s.version(r.doc());
            String[] order = round % 2 == 0 ? new String[] {item(r.s(1), 0), item(r.s(2), 0)}
                    : new String[] {item(r.s(2), 0), item(r.s(1), 0)};
            var before = Before.of(s, r);
            Race race = firstHolding(ContentReviewApplicationService.class, APPLY, s.apply(r.reviewId(), v, order),
                    s.apply(r.reviewId(), v, reversed(order)), "from content_document", "for update");
            long x = s.assertFirstApply(race.first(), r.doc());
            assertThat(s.assertRepeatApply(race.second())).as(label).isEqualTo(x);
            assertThat(s.data(race.second())).as(label + ": 반복 응답 = 최초 응답").isEqualTo(s.data(race.first()));
            assertAppliedOnce(label, r, before, x, 1, 2);
        }
        for (int round = 0; round < ROUNDS; round++) {
            String label = "barrier round " + round;
            Prepared r = s.prepare(true);
            long v = s.version(r.doc());
            var before = Before.of(s, r);
            List<HttpResponse<String>> both = simultaneously(s.apply(r.reviewId(), v, item(r.s(1), 0), item(r.s(3), 0)),
                    s.apply(r.reviewId(), v, item(r.s(3), 0), item(r.s(1), 0)));
            HttpResponse<String> created = only(both, 201, label);
            HttpResponse<String> repeated = only(both, 200, label);
            long x = s.assertFirstApply(created, r.doc());
            assertThat(s.assertRepeatApply(repeated)).as(label).isEqualTo(x);
            assertAppliedOnce(label, r, before, x, 1, 3);
        }
    }

    // ---- B. 겹치는 다른 제안 집합 --------------------------------------------------------------------------------

    /**
     * {1,2}와 {3,2}(둘째는 큰 ID를 먼저 적음): 먼저 커밋한 쪽만 201이고 다른 쪽은 409 SUGGESTION_ALREADY_APPLIED이며 details는 그
     * 요청에서 이미 반영된 제안(2)과 반영 버전 하나뿐인 실제 배열이다. 진 쪽에만 있는 제안은 그대로다. 게이트 5라운드(선행 방향을
     * 번갈아) + 장벽 5라운드.
     */
    @Test void overlappingSetsApplyOnlyTheFirstAndRefuseTheOther() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            String label = "gated round " + round;
            Prepared r = s.prepare(false);
            long v = s.version(r.doc());
            HttpRequest a = s.apply(r.reviewId(), v, item(r.s(1), 0), item(r.s(2), 0));
            HttpRequest b = s.apply(r.reviewId(), v, item(r.s(3), 0), item(r.s(2), 0));
            boolean aFirst = round % 2 == 0;
            var before = Before.of(s, r);
            Race race = firstHolding(ContentReviewApplicationService.class, APPLY, aFirst ? a : b, aFirst ? b : a,
                    "from content_document", "for update");
            long x = s.assertFirstApply(race.first(), r.doc());
            s.assertAlreadyApplied(race.second(), List.of(r.s(2)), List.of(x));
            assertAppliedOnce(label, r, before, x, aFirst ? new int[] {1, 2} : new int[] {2, 3});
        }
        for (int round = 0; round < ROUNDS; round++) {
            String label = "barrier round " + round;
            Prepared r = s.prepare(false);
            long v = s.version(r.doc());
            var before = Before.of(s, r);
            HttpRequest a = s.apply(r.reviewId(), v, item(r.s(1), 0), item(r.s(2), 0));
            HttpRequest b = s.apply(r.reviewId(), v, item(r.s(3), 0), item(r.s(2), 0));
            List<HttpResponse<String>> both = simultaneously(a, b);
            boolean aWon = both.get(0).statusCode() == 201;
            HttpResponse<String> created = only(both, 201, label);
            long x = s.assertFirstApply(created, r.doc());
            s.assertAlreadyApplied(only(both, 409, label), List.of(r.s(2)), List.of(x));
            assertAppliedOnce(label, r, before, x, aWon ? new int[] {1, 2} : new int[] {2, 3});
        }
    }

    // ---- C. 겹치지 않는 제안 집합 --------------------------------------------------------------------------------

    /**
     * {1}과 {2}를 같은 문서 version으로: 먼저 커밋한 쪽만 201, 기다린 쪽은 잠금 뒤 최신 문서 version을 읽어 409 VERSION_CONFLICT
     * (CONTENT_DOCUMENT, 지금 version)이고 그 제안은 그대로다. 최신 version으로 다시 보내면 원문이 current가 아니라 409
     * CURRENT_REVISION_CHANGED다. 두 방향 모두.
     */
    @Test void disjointSetsLetOnlyTheFirstApplyAndTheOtherSeesTheNewVersion() throws Exception {
        for (int round = 0; round < 2; round++) {
            String label = "round " + round;
            Prepared r = s.prepare(false);
            long v = s.version(r.doc());
            int winner = round == 0 ? 1 : 2;
            int loser = 3 - winner;
            var before = Before.of(s, r);
            Race race = firstHolding(ContentReviewApplicationService.class, APPLY,
                    s.apply(r.reviewId(), v, item(r.s(winner), 0)), s.apply(r.reviewId(), v, item(r.s(loser), 0)),
                    "from content_document", "for update");
            long x = s.assertFirstApply(race.first(), r.doc());
            s.assertVersionConflict(race.second(), "CONTENT_DOCUMENT", r.doc(), v + 1);
            assertAppliedOnce(label, r, before, x, winner);
            var settled = s.rows();
            s.assertError(s.send(s.apply(r.reviewId(), v + 1, item(r.s(loser), 0))), 409, "CURRENT_REVISION_CHANGED");
            assertThat(s.rows()).as(label).isEqualTo(settled);
        }
    }

    // ---- D. EP-WR-08 직접 수정 ---------------------------------------------------------------------------------

    /**
     * 반영이 먼저 커밋: 같은 초기 version의 직접 수정은 문서 잠금을 기다린 뒤 409 VERSION_CONFLICT, 최신 version으로는 정상 저장(번호
     * 중복 없음). 직접 수정이 먼저 커밋: 반영은 기다린 뒤 409 VERSION_CONFLICT(제안·문서 불변), 최신 version으로는 원문이 current가
     * 아니라 409 CURRENT_REVISION_CHANGED. 실제로 본문이 바뀌는 수정만 쓴다(no-op 아님). 방향마다 5라운드.
     */
    @Test void applyAndDirectEditRaceInBothDirections() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            String label = "apply first " + round;
            Prepared r = s.prepare(true);
            long v = s.version(r.doc());
            var before = Before.of(s, r);
            Race race = firstHolding(ContentReviewApplicationService.class, APPLY, s.apply(r.reviewId(), v, item(r.s(1), 0)),
                    s.save(r.doc(), v, "직접 고친 글 " + round), "from content_document", "for update");
            long x = s.assertFirstApply(race.first(), r.doc());
            s.assertVersionConflict(race.second(), "CONTENT_DOCUMENT", r.doc(), v + 1);
            assertAppliedOnce(label, r, before, x, 1);
            long edited = s.saved(r.doc(), "반영 뒤 직접 고친 글 " + round);
            assertThat(s.revisionRow(edited)).containsEntry("revision_no", 3).containsEntry("source_type", "MANUAL_EDIT");
            s.assertDistinctRevisionNumbers(r.doc());
        }
        for (int round = 0; round < ROUNDS; round++) {
            String label = "edit first " + round;
            Prepared r = s.prepare(true);
            long v = s.version(r.doc());
            var before = Before.of(s, r);
            Race race = firstHolding(ProductDescriptionService.class, "lambda$saveRevision",
                    s.save(r.doc(), v, "먼저 고친 글 " + round), s.apply(r.reviewId(), v, item(r.s(1), 0)),
                    "from content_document", "for update");
            long edited = s.revisionId(race.first());
            assertThat(race.first().statusCode()).isEqualTo(201);
            s.assertVersionConflict(race.second(), "CONTENT_DOCUMENT", r.doc(), v + 1);
            assertThat(s.documentRow(r.doc())).as(label).containsEntry("current_revision_id", edited)
                    .containsEntry("version", v + 1).containsEntry("confirmed_revision_id", r.sourceId());
            assertThat(s.revisionCount(r.doc())).isEqualTo(before.revisions() + 1);
            assertSuggestionsUntouched(label, r, before, 1, 2, 3);
            s.assertError(s.send(s.apply(r.reviewId(), v + 1, item(r.s(1), 0))), 409, "CURRENT_REVISION_CHANGED");
            assertSuggestionsUntouched(label, r, before, 1, 2, 3);
            s.assertDistinctRevisionNumbers(r.doc());
        }
    }

    // ---- E. EP-WR-09 AI 초안 선택 ---------------------------------------------------------------------------------

    /**
     * 문서: AI 초안(1, 직접 DB) → 직접 수정(2, 현재 글, HTTP) → 2의 검토. 반영이 먼저 커밋하면 같은 version의 AI 초안 선택은 409
     * VERSION_CONFLICT이고, 최신 version으로 고르면 current가 AI 초안으로 옮겨 가며 그 뒤 반영 반복은 200 {@code isCurrent=false}다.
     * 선택이 먼저 커밋하면 반영은 409 VERSION_CONFLICT, 최신 version으로는 409 CURRENT_REVISION_CHANGED이고 새 버전이 없다. 방향마다 2회.
     */
    @Test void applyAndAiDraftSelectionRaceInBothDirections() throws Exception {
        for (int round = 0; round < 2; round++) {
            String label = "apply first " + round;
            Ai a = aiDocument();
            Prepared r = a.prepared();
            long v = s.version(r.doc());
            var before = Before.of(s, r);
            Race race = firstHolding(ContentReviewApplicationService.class, APPLY, s.apply(r.reviewId(), v, item(r.s(2), 0)),
                    s.select(r.doc(), v, a.aiRevision()), "from content_document", "for update");
            long x = s.assertFirstApply(race.first(), r.doc());
            s.assertVersionConflict(race.second(), "CONTENT_DOCUMENT", r.doc(), v + 1);
            assertAppliedOnce(label, r, before, x, 2);
            var selected = s.send(s.select(r.doc(), v + 1, a.aiRevision()));
            assertThat(selected.statusCode()).as(selected.body()).isEqualTo(200);
            assertThat(s.documentRow(r.doc())).containsEntry("current_revision_id", a.aiRevision()).containsEntry("version", v + 2);
            var repeat = s.send(s.apply(r.reviewId(), v, item(r.s(2), 0)));
            assertThat(s.assertRepeatApply(repeat)).isEqualTo(x);
            assertThat(s.data(repeat).at("/revision/isCurrent").asBoolean()).isFalse();
            assertThat(s.data(repeat).at("/document/currentRevisionId").asString()).isEqualTo("" + a.aiRevision());
            assertThat(s.revisionCount(r.doc())).isEqualTo(3);
        }
        for (int round = 0; round < 2; round++) {
            String label = "select first " + round;
            Ai a = aiDocument();
            Prepared r = a.prepared();
            long v = s.version(r.doc());
            var before = Before.of(s, r);
            Race race = firstHolding(ProductDescriptionService.class, "lambda$selectGenerated",
                    s.select(r.doc(), v, a.aiRevision()), s.apply(r.reviewId(), v, item(r.s(2), 0)),
                    "from content_document", "for update");
            assertThat(race.first().statusCode()).as(race.first().body()).isEqualTo(200);
            s.assertVersionConflict(race.second(), "CONTENT_DOCUMENT", r.doc(), v + 1);
            s.assertError(s.send(s.apply(r.reviewId(), v + 1, item(r.s(2), 0))), 409, "CURRENT_REVISION_CHANGED");
            assertThat(s.documentRow(r.doc())).as(label).containsEntry("current_revision_id", a.aiRevision())
                    .containsEntry("version", v + 1);
            assertThat(s.revisionCount(r.doc())).isEqualTo(before.revisions());
            assertSuggestionsUntouched(label, r, before, 1, 2, 3);
        }
    }

    // ---- F. EP-WR-10 확정 -----------------------------------------------------------------------------------------

    /**
     * 미확정 현재 글에서: 반영이 먼저면 같은 version의 확정은 409 VERSION_CONFLICT, 최신 version으로 원문을 확정하려 하면 409
     * CURRENT_REVISION_CHANGED이고 아무것도 확정되지 않는다(자동 확정 없음). 확정이 먼저면 반영은 409 VERSION_CONFLICT이고 최신
     * version으로 다시 보내면 201이며 새 반영 버전은 미확정, 확정 포인터와 원문의 {@code confirmed_at}은 그대로다. 방향마다 2회.
     */
    @Test void applyAndConfirmationRaceInBothDirections() throws Exception {
        for (int round = 0; round < 2; round++) {
            String label = "apply first " + round;
            Prepared r = s.prepare(false);
            long v = s.version(r.doc());
            var before = Before.of(s, r);
            Race race = firstHolding(ContentReviewApplicationService.class, APPLY, s.apply(r.reviewId(), v, item(r.s(3), 0)),
                    s.confirm(r.doc(), v, r.sourceId()), "from content_document", "for update");
            long x = s.assertFirstApply(race.first(), r.doc());
            s.assertVersionConflict(race.second(), "CONTENT_DOCUMENT", r.doc(), v + 1);
            assertAppliedOnce(label, r, before, x, 3);
            s.assertError(s.send(s.confirm(r.doc(), v + 1, r.sourceId())), 409, "CURRENT_REVISION_CHANGED");
            assertThat(s.documentRow(r.doc())).containsEntry("confirmed_revision_id", null);
            assertThat(s.revisionRow(r.sourceId())).containsEntry("confirmed_at", null);
            assertThat(s.revisionRow(x)).containsEntry("confirmed_at", null);
        }
        for (int round = 0; round < 2; round++) {
            String label = "confirm first " + round;
            Prepared r = s.prepare(false);
            long v = s.version(r.doc());
            Race race = firstHolding(ProductDescriptionService.class, "lambda$confirm", s.confirm(r.doc(), v, r.sourceId()),
                    s.apply(r.reviewId(), v, item(r.s(3), 0)), "from content_document", "for update");
            assertThat(race.first().statusCode()).as(race.first().body()).isEqualTo(200);
            s.assertVersionConflict(race.second(), "CONTENT_DOCUMENT", r.doc(), v + 1);
            Object confirmedAt = s.revisionRow(r.sourceId()).get("confirmed_at");
            assertThat(confirmedAt).as(label).isNotNull();
            var afterConfirm = Before.of(s, r);
            var applied = s.send(s.apply(r.reviewId(), v + 1, item(r.s(3), 0)));
            long x = s.assertFirstApply(applied, r.doc());
            assertAppliedOnce(label, r, afterConfirm, x, 3);
            assertThat(s.data(applied).at("/document/state").asString()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
            assertThat(s.revisionRow(r.sourceId()).get("confirmed_at")).isEqualTo(confirmedAt);
        }
    }

    // ---- G. EP-RV-04 보류·복원 -----------------------------------------------------------------------------------

    /**
     * 결정이 먼저(제안 잠금을 쥔 채 멈춤): 반영은 작업·문서 잠금 뒤 그 제안 잠금에서 기다리고, 결정 커밋 뒤 최신 제안 version을 읽어 409
     * VERSION_CONFLICT(CONTENT_REVIEW_SUGGESTION)이며 새 버전이 없다. 맞는 version으로는 201(보류한 제안도 반영, RU-04). 짝수 라운드는
     * 보류, 홀수 라운드는 보류한 제안의 미결정 복원. 반영이 먼저: 뒤따른 결정은 제안 잠금을 기다린 뒤 409 SUGGESTION_ALREADY_APPLIED
     * (version 검사보다 먼저, 맞는 version이어도 같음)이며 반영된 제안의 결정 시각·version은 그대로다. 방향마다 5라운드.
     */
    @Test void applyAndSuggestionDecisionRaceInBothDirections() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            String label = "decision first " + round;
            Prepared r = s.prepare(false);
            long v = s.version(r.doc());
            long suggestionVersion = 0;
            String decision = "DEFERRED";
            if (round % 2 == 1) {
                assertThat(s.send(s.decide(r.reviewId(), r.s(2), 0, "DEFERRED")).statusCode()).isEqualTo(200);
                suggestionVersion = 1;
                decision = "PENDING";
            }
            var before = Before.of(s, r);
            Race race = firstHolding(ContentReviewDecisionService.class, "lambda$decide",
                    s.decide(r.reviewId(), r.s(2), suggestionVersion, decision),
                    s.apply(r.reviewId(), v, item(r.s(2), suggestionVersion)), "from content_review_suggestion", "for update");
            assertThat(race.first().statusCode()).as(race.first().body()).isEqualTo(200);
            assertThat(s.data(race.first()).path("version").asString()).isEqualTo("" + (suggestionVersion + 1));
            s.assertVersionConflict(race.second(), "CONTENT_REVIEW_SUGGESTION", r.s(2), suggestionVersion + 1);
            assertThat(s.documentRow(r.doc())).as(label).isEqualTo(before.document());
            assertThat(s.revisionCount(r.doc())).isEqualTo(before.revisions());
            assertThat(s.suggestionRow(r.s(2))).containsEntry("decision", decision).containsEntry("version", suggestionVersion + 1);
            long x = s.assertFirstApply(s.send(s.apply(r.reviewId(), v, item(r.s(2), suggestionVersion + 1))), r.doc());
            assertThat(s.suggestionRow(r.s(2))).containsEntry("decision", "APPLIED").containsEntry("applied_revision_id", x)
                    .containsEntry("version", suggestionVersion + 2);
        }
        for (int round = 0; round < ROUNDS; round++) {
            String label = "apply first " + round;
            Prepared r = s.prepare(false);
            long v = s.version(r.doc());
            String decision = round % 2 == 0 ? "DEFERRED" : "PENDING";
            var before = Before.of(s, r);
            Race race = firstHolding(ContentReviewApplicationService.class, APPLY, s.apply(r.reviewId(), v, item(r.s(2), 0)),
                    s.decide(r.reviewId(), r.s(2), 0, decision), "from content_review_suggestion", "for update");
            long x = s.assertFirstApply(race.first(), r.doc());
            s.assertError(race.second(), 409, "SUGGESTION_ALREADY_APPLIED");
            assertAppliedOnce(label, r, before, x, 2);
            Map<String, Object> applied = s.suggestionRow(r.s(2));
            s.assertError(s.send(s.decide(r.reviewId(), r.s(2), 1, decision)), 409, "SUGGESTION_ALREADY_APPLIED");
            assertThat(s.suggestionRow(r.s(2))).as(label + ": 반영된 제안 불변").isEqualTo(applied);
        }
    }

    // ---- H. D-WK-04 작업 상품 변경 ---------------------------------------------------------------------------------

    /**
     * 상품 변경이 먼저(작업 {@code FOR UPDATE}를 쥔 채 멈춤): 반영은 첫 문장인 작업 {@code FOR SHARE}에서 기다리고, 변경 커밋 뒤
     * 바뀐 작업 상품을 읽어 409 WORK_PRODUCT_CHANGED이며 아무것도 쓰지 않는다. 반영이 먼저(작업 공유 잠금을 쥔 채 멈춤): 상품 변경은
     * 작업 {@code FOR UPDATE}에서 기다렸다가 반영 커밋 뒤 자기 계약대로 200이고, 그 뒤 반영 반복은 상품 판정보다 앞서 200이다.
     */
    @Test void applyAndWorkProductChangeRaceInBothDirections() throws Exception {
        for (int round = 0; round < 2; round++) {
            String label = "product change first " + round;
            Prepared r = s.prepare(false);
            long other = s.otherProduct();
            long v = s.version(r.doc());
            var before = Before.of(s, r);
            Race race = firstHolding(WorkProjectService.class, "lambda$update", s.patchProduct(r.work(), other),
                    s.apply(r.reviewId(), v, item(r.s(1), 0)), "from work_project", "for share");
            assertThat(race.first().statusCode()).as(race.first().body()).isEqualTo(200);
            JsonNode details = s.assertError(race.second(), 409, "WORK_PRODUCT_CHANGED");
            assertThat(details.path("workProductId").asString()).isEqualTo("" + other);
            assertThat(s.documentRow(r.doc())).as(label).isEqualTo(before.document());
            assertThat(s.revisionCount(r.doc())).isEqualTo(before.revisions());
            assertSuggestionsUntouched(label, r, before, 1, 2, 3);
        }
        for (int round = 0; round < 2; round++) {
            String label = "apply first " + round;
            Prepared r = s.prepare(false);
            long other = s.otherProduct();
            long v = s.version(r.doc());
            var before = Before.of(s, r);
            Race race = firstHolding(ContentReviewApplicationService.class, APPLY, s.apply(r.reviewId(), v, item(r.s(1), 0)),
                    s.patchProduct(r.work(), other), "from work_project", "for update");
            long x = s.assertFirstApply(race.first(), r.doc());
            assertThat(race.second().statusCode()).as(race.second().body()).isEqualTo(200);
            assertThat(jdbc.queryForObject("SELECT product_id FROM work_project WHERE work_project_id = ?", Long.class, r.work()))
                    .isEqualTo(other);
            assertAppliedOnce(label, r, before, x, 1);
            var repeat = s.send(s.apply(r.reviewId(), v, item(r.s(1), 0)));
            assertThat(s.assertRepeatApply(repeat)).isEqualTo(x);
            assertThat(s.data(repeat).at("/document/productMatchesWork").asBoolean()).isFalse();
        }
    }

    // ---- I. 근거 변경과 스냅샷 시점 ---------------------------------------------------------------------------------

    /**
     * (1) 반영이 문서 잠금을 기다리는 동안 다른 트랜잭션이 상품 근거를 바꾸고 커밋하면, 잠금 뒤 첫 일반 읽기의 스냅샷이 그 값을 보므로
     * 409 REVIEW_SOURCE_CHANGED이고 아무것도 쓰지 않는다. (2) 반영이 해시 검증을 마치고 멈춘 동안(작업·문서·제안 잠금 보유) 상품·공방
     * 근거는 잠기지 않아 다른 연결의 UPDATE가 곧바로 커밋되고, 반영은 그대로 201이다(새 계약을 더하지 않음). 그 뒤 검토는
     * {@code sourceChanged=true}로 드러나고 반영 버전은 {@code sourceChanged=null}이다.
     */
    @Test void sourceChangesAreJudgedOnTheSnapshotTakenAfterTheLocks() throws Exception {
        Prepared r = s.prepare(false);
        long v = s.version(r.doc());
        var before = Before.of(s, r);
        List<CompletableFuture<HttpResponse<String>>> waiting = new ArrayList<>();
        LockAssertions.whileHeld(tx, () -> {
            jdbc.queryForList("SELECT content_document_id FROM content_document WHERE content_document_id = ? FOR UPDATE", r.doc());
            jdbc.update("UPDATE product SET material = '방짜 놋쇠' WHERE product_id = ?", r.product());
        }, () -> {
            waiting.add(s.async(s.apply(r.reviewId(), v, item(r.s(1), 0))));
            s.awaitWaiting("from content_document", "for update", 1);
        });
        s.assertError(waiting.getFirst().get(WAIT, TimeUnit.SECONDS), 409, "REVIEW_SOURCE_CHANGED");
        assertThat(s.documentRow(r.doc())).isEqualTo(before.document());
        assertSuggestionsUntouched("before hash", r, before, 1, 2, 3);

        Prepared r2 = s.prepare(false);
        long v2 = s.version(r2.doc());
        Gate gate = clock.arm(ContentReviewApplicationService.class, APPLY);
        CompletableFuture<HttpResponse<String>> applying;
        try {
            applying = s.async(s.apply(r2.reviewId(), v2, item(r2.s(1), 0)));
            gate.awaitReached();
            CompletableFuture.runAsync(() -> {
                jdbc.update("UPDATE product SET material = '방짜 놋쇠' WHERE product_id = ?", r2.product());
                jdbc.update("UPDATE creator_profile SET workshop_name = '다른 공방' WHERE creator_profile_id = 1");
            }).get(10, TimeUnit.SECONDS);
            assertThat(applying.isDone()).as("반영은 아직 멈춰 있다").isFalse();
        } finally {
            gate.release();
        }
        long x = s.assertFirstApply(applying.get(WAIT, TimeUnit.SECONDS), r2.doc());
        assertThat(s.data(applying.get()).at("/revision/sourceChanged").isNull()).isTrue();
        JsonNode review = s.data(s.send(s.get("/api/reviews/" + r2.reviewId())));
        assertThat(review.at("/review/sourceChanged").asBoolean()).isTrue();
        assertThat(review.at("/review/isCurrentRevision").asBoolean()).isFalse();
        assertThat(s.documentRow(r2.doc())).containsEntry("current_revision_id", x);
    }

    // ---- 잠금 순서·보유 범위 관측 ---------------------------------------------------------------------------------

    /**
     * 실제 HTTP 요청이 어떤 행을 어떤 순서로 쥐는지 다른 연결의 {@code FOR UPDATE NOWAIT}로 본다.
     * <ol>
     *   <li>문서를 시험 트랜잭션이 쥐면 반영은 문서 잠금에서 기다리며, 그때 이미 작업 행을 공유 잠금으로 쥐고(배타 NOWAIT 실패) 제안은
     *       아직 하나도 쥐지 않았다: 작업 → 문서 → 제안 순서.</li>
     *   <li>고른 제안 중 큰 ID(3)를 시험 트랜잭션이 쥐고 요청에는 3을 먼저 적으면, 반영은 3에서 기다리며 그때 문서와 작은 ID(1)는 이미
     *       쥐었고 고르지 않은 2는 쥐지 않았다: 요청 순서와 무관한 ID 오름차순.</li>
     *   <li>반영이 모든 잠금을 쥔 채 멈춘 동안: 작업·문서·고른 제안은 잠겨 있고, 고르지 않은 제안·상품·공방(공통 AI 게이트)·검토 작업·
     *       검토 행은 잠기지 않았다. 그 사이 고르지 않은 제안의 EP-RV-04 보류는 기다리지 않고 200이다.</li>
     * </ol>
     */
    @Test void locksAreTakenInContractOrderAndOnlyOnTheSelectedRows() throws Exception {
        Prepared r = s.prepare(false);
        long v = s.version(r.doc());
        List<CompletableFuture<HttpResponse<String>>> started = new ArrayList<>();
        LockAssertions.whileHeld(tx, () -> jdbc.queryForList(
                "SELECT content_document_id FROM content_document WHERE content_document_id = ? FOR UPDATE", r.doc()), () -> {
            started.add(s.async(s.apply(r.reviewId(), v, item(r.s(3), 0), item(r.s(1), 0))));
            s.awaitWaiting("from content_document", "for update", 1);
            assertThat(s.workLockable(r.work())).as("작업 공유 잠금을 이미 쥠").isFalse();
            assertThat(s.suggestionLockable(r.s(1))).as("제안은 문서 뒤").isTrue();
            assertThat(s.suggestionLockable(r.s(3))).as("제안은 문서 뒤").isTrue();
        });
        s.assertFirstApply(started.getFirst().get(WAIT, TimeUnit.SECONDS), r.doc());

        Prepared r2 = s.prepare(false);
        long v2 = s.version(r2.doc());
        List<CompletableFuture<HttpResponse<String>>> second = new ArrayList<>();
        LockAssertions.whileHeld(tx, () -> jdbc.queryForList("SELECT content_review_suggestion_id FROM content_review_suggestion "
                + "WHERE content_review_suggestion_id = ? FOR UPDATE", r2.s(3)), () -> {
            second.add(s.async(s.apply(r2.reviewId(), v2, item(r2.s(3), 0), item(r2.s(1), 0))));
            s.awaitWaiting("from content_review_suggestion", "for update", 1);
            assertThat(s.workLockable(r2.work())).isFalse();
            assertThat(s.documentLockable(r2.doc())).as("문서 배타 잠금 보유").isFalse();
            assertThat(s.suggestionLockable(r2.s(1))).as("작은 ID를 먼저 잠금(요청에는 뒤에 적음)").isFalse();
            assertThat(s.suggestionLockable(r2.s(2))).as("고르지 않은 제안은 잠그지 않음").isTrue();
        });
        s.assertFirstApply(second.getFirst().get(WAIT, TimeUnit.SECONDS), r2.doc());

        Prepared r3 = s.prepare(false);
        long v3 = s.version(r3.doc());
        long job = jdbc.queryForObject("SELECT ai_job_id FROM content_review WHERE content_review_id = ?", Long.class, r3.reviewId());
        Gate gate = clock.arm(ContentReviewApplicationService.class, APPLY);
        CompletableFuture<HttpResponse<String>> applying;
        try {
            applying = s.async(s.apply(r3.reviewId(), v3, item(r3.s(3), 0), item(r3.s(1), 0)));
            gate.awaitReached();
            assertThat(s.workLockable(r3.work())).isFalse();
            assertThat(s.documentLockable(r3.doc())).isFalse();
            assertThat(s.suggestionLockable(r3.s(1))).isFalse();
            assertThat(s.suggestionLockable(r3.s(3))).isFalse();
            assertThat(s.suggestionLockable(r3.s(2))).as("고르지 않은 제안").isTrue();
            assertThat(s.lockable("product", "product_id", r3.product())).as("상품 근거").isTrue();
            assertThat(s.lockable("creator_profile", "creator_profile_id", 1)).as("공방·공통 AI 게이트").isTrue();
            assertThat(s.lockable("ai_job", "ai_job_id", job)).as("검토 작업").isTrue();
            assertThat(s.lockable("content_review", "content_review_id", r3.reviewId())).as("검토 행").isTrue();
            HttpResponse<String> deferred = s.async(s.decide(r3.reviewId(), r3.s(2), 0, "DEFERRED")).get(10, TimeUnit.SECONDS);
            assertThat(deferred.statusCode()).as("고르지 않은 제안의 보류는 기다리지 않는다").isEqualTo(200);
            assertThat(applying.isDone()).isFalse();
        } finally {
            gate.release();
        }
        long x = s.assertFirstApply(applying.get(WAIT, TimeUnit.SECONDS), r3.doc());
        assertThat(s.suggestionRow(r3.s(2))).containsEntry("decision", "DEFERRED").containsEntry("version", 1L);
        assertThat(s.suggestionRow(r3.s(1))).containsEntry("applied_revision_id", x);
        // 반영이 커밋한 뒤 잠금은 모두 풀린다.
        assertThat(s.workLockable(r3.work())).isTrue();
        assertThat(s.documentLockable(r3.doc())).isTrue();
        assertThat(s.suggestionLockable(r3.s(1))).isTrue();
    }

    // ---- 응답 유실 ---------------------------------------------------------------------------------------------

    /**
     * 반영 요청이 잠금을 쥐고 멈춘 동안 클라이언트가 2초 만에 응답을 포기한다(HttpTimeoutException, 연결 끊김). 서버는 그 뒤 반영을
     * 커밋한다(커밋 후 응답만 유실). 클라이언트는 EP-RV-03·EP-WR-03으로 반영 상태를 확인하고 같은 제안 집합을 다시 보내면 반복 200이며
     * 아무것도 쓰지 않는다(새 버전·UPDATE 없음, 문서·제안 version 불변).
     */
    @Test void aLostResponseAfterTheCommitIsRepeatedAs200() throws Exception {
        Prepared r = s.prepare(true);
        long v = s.version(r.doc());
        var before = Before.of(s, r);
        HttpRequest request = s.apply(r.reviewId(), v, item(r.s(1), 0), item(r.s(2), 0));
        Gate gate = clock.arm(ContentReviewApplicationService.class, APPLY);
        try {
            CompletableFuture<HttpResponse<String>> lost = s.async(s.withTimeout(request, 2));
            gate.awaitReached();
            Throwable thrown = catchThrowable(() -> lost.get(WAIT, TimeUnit.SECONDS));
            assertThat(thrown).isInstanceOf(ExecutionException.class).hasCauseInstanceOf(HttpTimeoutException.class);
            assertThat(s.documentRow(r.doc())).as("응답을 포기한 시점에는 아직 커밋 전").isEqualTo(before.document());
        } finally {
            gate.release();
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT);
        while (s.revisionCount(r.doc()) == before.revisions() && System.nanoTime() < deadline) Thread.onSpinWait();
        long x = (Long) s.documentRow(r.doc()).get("current_revision_id");
        assertAppliedOnce("lost response", r, before, x, 1, 2);

        JsonNode detail = s.data(s.send(s.get("/api/reviews/" + r.reviewId())));
        assertThat(detail.at("/suggestions/0/decision").asString()).isEqualTo("APPLIED");
        assertThat(detail.at("/suggestions/0/appliedRevisionId").asString()).isEqualTo("" + x);
        assertThat(s.data(s.send(s.get("/api/documents/" + r.doc()))).at("/document/currentRevisionId").asString())
                .isEqualTo("" + x);
        var committed = s.rows();
        HttpResponse<String> resent = s.send(request);
        assertThat(s.assertRepeatApply(resent)).isEqualTo(x);
        assertThat(s.rows()).as("반복은 아무것도 쓰지 않는다").isEqualTo(committed);
    }

    // ---- HTTP 실패 주입(임시 CHECK 제약) ----------------------------------------------------------------------

    /**
     * 실제 SQL 실행 중 실패를 HTTP 경로에서 만든다(격리 스키마의 임시 CHECK 제약, 항상 지움; 트리거는 권한 없음).
     * (1) 문서 version이 v+1이 되는 UPDATE를 막으면, 반영 버전 INSERT가 실행된 뒤 문서 포인터 UPDATE에서 실패한다. (2) 순번 3 제안의
     * APPLIED UPDATE를 막고 {1,3}을 고르면, INSERT·문서 UPDATE(·먼저 실행된 제안 UPDATE) 뒤 실패한다. 둘 다 500 공통 envelope이고
     * 모든 행이 그대로이며 잠금이 풀리고, 제약을 지운 같은 요청은 201이다. 각 SQL이 실제 실행된 뒤의 실패라는 증거(같은 트랜잭션 안의
     * 읽기)는 서비스 단계 {@code ContentReviewApplicationRollbackMysqlTest}에 있다.
     */
    @Test void aFailingWriteStatementRollsTheWholeApplicationBack() throws Exception {
        serverErrorsExpected = true;
        Prepared r = s.prepare(true);
        long v = s.version(r.doc());
        var before = s.rows();
        jdbc.execute("ALTER TABLE content_document ADD CONSTRAINT " + FORCED_DOCUMENT + " CHECK (version < " + (v + 1) + ")");
        try {
            var failed = s.send(s.apply(r.reviewId(), v, item(r.s(1), 0), item(r.s(2), 0)));
            s.assertError(failed, 500, "INTERNAL_ERROR");
            assertThat(failed.body()).doesNotContain("chk_w246").doesNotContain("content_document").doesNotContain("3819");
        } finally {
            s.dropCheck("content_document", FORCED_DOCUMENT);
        }
        assertThat(s.rows()).as("부분 반영 없음").isEqualTo(before);
        assertReleased(r, 1, 2);
        long x = s.assertFirstApply(s.send(s.apply(r.reviewId(), v, item(r.s(1), 0), item(r.s(2), 0))), r.doc());
        assertThat(s.revisionRow(x)).containsEntry("revision_no", 2);

        Prepared r2 = s.prepare(true);
        long v2 = s.version(r2.doc());
        var before2 = s.rows();
        jdbc.execute("ALTER TABLE content_review_suggestion ADD CONSTRAINT " + FORCED_SUGGESTION
                + " CHECK (decision <> 'APPLIED' OR sequence_no <> 3)");
        try {
            var failed = s.send(s.apply(r2.reviewId(), v2, item(r2.s(1), 0), item(r2.s(3), 0)));
            s.assertError(failed, 500, "INTERNAL_ERROR");
        } finally {
            s.dropCheck("content_review_suggestion", FORCED_SUGGESTION);
        }
        assertThat(s.rows()).as("부분 반영 없음").isEqualTo(before2);
        assertReleased(r2, 1, 3);
        long x2 = s.assertFirstApply(s.send(s.apply(r2.reviewId(), v2, item(r2.s(1), 0), item(r2.s(3), 0))), r2.doc());
        assertThat(s.revisionRow(x2)).containsEntry("revision_no", 2);
    }

    // ---- 도우미 -----------------------------------------------------------------------------------------------

    /** 두 요청의 응답(먼저 커밋한 쪽이 {@code first}). */
    private record Race(HttpResponse<String> first, HttpResponse<String> second) {}

    /**
     * {@code type}의 {@code method} 안에서 시계를 부르는 순간 첫 요청을 멈추고(잠금 보유, 커밋 전), 둘째 요청이 {@code table}·
     * {@code clause} 잠금 문장에서 기다리는 것을 확인한 뒤 풀어 준다. 둘째가 기다리는 동안 DB 행은 아직 그대로다(첫 요청은 커밋 전).
     * 첫 요청이 먼저 커밋하므로 둘째는 잠금을 얻은 뒤 그 결과를 읽는다.
     */
    private Race firstHolding(Class<?> type, String method, HttpRequest first, HttpRequest second, String table, String clause)
            throws Exception {
        var rowsBefore = s.rows();
        Gate gate = clock.arm(type, method);
        CompletableFuture<HttpResponse<String>> a;
        CompletableFuture<HttpResponse<String>> b;
        try {
            a = s.async(first);
            gate.awaitReached();
            b = s.async(second);
            s.awaitWaiting(table, clause, 1);
            assertThat(s.rows()).as("첫 요청은 아직 커밋 전").isEqualTo(rowsBefore);
            assertThat(a.isDone()).isFalse();
            assertThat(b.isDone()).isFalse();
        } finally {
            gate.release();
        }
        return new Race(a.get(WAIT, TimeUnit.SECONDS), b.get(WAIT, TimeUnit.SECONDS));
    }

    /** 두 요청을 장벽으로 동시에 출발시킨다(각자 다른 스레드, 유한 대기). 결과는 요청 순서대로다. */
    private List<HttpResponse<String>> simultaneously(HttpRequest a, HttpRequest b) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        try {
            Future<HttpResponse<String>> fa = pool.submit(() -> { barrier.await(WAIT, TimeUnit.SECONDS); return s.send(a); });
            Future<HttpResponse<String>> fb = pool.submit(() -> { barrier.await(WAIT, TimeUnit.SECONDS); return s.send(b); });
            return List.of(fa.get(WAIT, TimeUnit.SECONDS), fb.get(WAIT, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(WAIT, TimeUnit.SECONDS)).isTrue();
        }
    }

    /** 상태가 {@code status}인 응답이 정확히 하나여야 한다. */
    private static HttpResponse<String> only(List<HttpResponse<String>> responses, int status, String label) {
        List<HttpResponse<String>> matching = responses.stream().filter(r -> r.statusCode() == status).toList();
        assertThat(matching).as(label + " " + responses.stream().map(HttpResponse::body).toList()).hasSize(1);
        return matching.getFirst();
    }

    private static String[] reversed(String[] items) {
        return new String[] {items[1], items[0]};
    }

    /** 경합 전 상태(문서 행·버전 수·제안 행·원문의 확정 시각). */
    private record Before(Map<String, Object> document, int revisions, Map<Long, Map<String, Object>> suggestions,
                          Object sourceConfirmedAt) {
        static Before of(ReviewApplyServerSupport s, Prepared r) {
            Map<Long, Map<String, Object>> suggestions = new java.util.HashMap<>();
            for (long id : r.ids()) suggestions.put(id, s.suggestionRow(id));
            return new Before(s.documentRow(r.doc()), s.revisionCount(r.doc()), suggestions,
                    s.revisionRow(r.sourceId()).get("confirmed_at"));
        }
    }

    /**
     * 반영이 정확히 한 번 일어났다: 새 {@code REVIEW_APPLIED} 버전 X 하나(번호 = 이전 최대 + 1, 미확정, 작업 ID 없음, 본문 = 고른 제안만
     * 치환), 문서 current = X·version +1·확정 포인터 불변, 원문의 확정 시각 불변, 고른 제안만 APPLIED·X·version +1, 나머지 제안 불변,
     * 번호 중복 없음.
     */
    private void assertAppliedOnce(String label, Prepared r, Before before, long x, int... selected) {
        assertThat(s.revisionCount(r.doc())).as(label + ": 새 버전 하나").isEqualTo(before.revisions() + 1);
        Map<String, Object> revision = s.revisionRow(x);
        assertThat(revision).as(label).containsEntry("source_type", "REVIEW_APPLIED").containsEntry("confirmed_at", null)
                .containsEntry("ai_job_id", null);
        Integer maxBefore = jdbc.queryForObject("SELECT MAX(revision_no) FROM content_revision WHERE content_document_id = ? "
                + "AND content_revision_id <> ?", Integer.class, r.doc(), x);
        assertThat(revision.get("revision_no")).as(label).isEqualTo(maxBefore + 1);
        assertThat(revision.get("body")).as(label).isEqualTo(appliedBody(selected));
        Map<String, Object> document = s.documentRow(r.doc());
        assertThat(document.get("current_revision_id")).as(label).isEqualTo(x);
        assertThat(document.get("version")).as(label).isEqualTo((Long) before.document().get("version") + 1);
        assertThat(document.get("confirmed_revision_id")).as(label + ": 확정 포인터").isEqualTo(before.document().get("confirmed_revision_id"));
        assertThat(s.revisionRow(r.sourceId()).get("confirmed_at")).as(label + ": 확정 시각").isEqualTo(before.sourceConfirmedAt());
        Object decidedAt = null;
        for (int sequence = 1; sequence <= 3; sequence++) {
            long id = r.s(sequence);
            Map<String, Object> row = s.suggestionRow(id);
            Map<String, Object> was = before.suggestions().get(id);
            if (contains(selected, sequence)) {
                assertThat(row).as(label + " 제안 " + sequence).containsEntry("decision", "APPLIED")
                        .containsEntry("applied_revision_id", x).containsEntry("version", (Long) was.get("version") + 1);
                assertThat(row.get("decided_at")).isNotNull();
                if (decidedAt != null) assertThat(row.get("decided_at")).as("같은 결정 시각").isEqualTo(decidedAt);
                decidedAt = row.get("decided_at");
            } else {
                assertThat(row).as(label + " 고르지 않은 제안 " + sequence).isEqualTo(was);
            }
        }
        s.assertDistinctRevisionNumbers(r.doc());
    }

    private void assertSuggestionsUntouched(String label, Prepared r, Before before, int... sequences) {
        for (int sequence : sequences) {
            assertThat(s.suggestionRow(r.s(sequence))).as(label + " 제안 " + sequence)
                    .isEqualTo(before.suggestions().get(r.s(sequence)));
        }
    }

    /** 실패한 요청이 쥐었던 작업·문서·고른 제안 잠금이 모두 풀렸다(다른 연결이 NOWAIT로 잠글 수 있음). */
    private void assertReleased(Prepared r, int... selected) {
        assertThat(s.workLockable(r.work())).isTrue();
        assertThat(s.documentLockable(r.doc())).isTrue();
        for (int sequence : selected) assertThat(s.suggestionLockable(r.s(sequence))).isTrue();
    }

    private static String appliedBody(int... selected) {
        String body = BODY;
        for (int sequence : selected) {
            String original = ORIGINALS.get(sequence - 1);
            body = body.replace(original, "고친 " + original);
        }
        return body;
    }

    private static boolean contains(int[] values, int value) {
        for (int v : values) if (v == value) return true;
        return false;
    }

    private static Map<Integer, Long> summarize(List<Integer> statuses) {
        Map<Integer, Long> counts = new java.util.TreeMap<>();
        for (int status : statuses) counts.merge(status, 1L, Long::sum);
        return counts;
    }

    /** AI 초안(1)과 직접 수정(2, 현재 글)이 있는 문서와 2의 검토. */
    private record Ai(Prepared prepared, long aiRevision) {}

    private Ai aiDocument() throws Exception {
        var draft = s.draft();
        long ai = s.aiDraft(draft);
        long manual = s.saved(draft.documentId(), BODY);
        assertThat(s.documentRow(draft.documentId())).containsEntry("current_revision_id", manual).containsEntry("version", 2L);
        return new Ai(s.review(draft, manual), ai);
    }
}
