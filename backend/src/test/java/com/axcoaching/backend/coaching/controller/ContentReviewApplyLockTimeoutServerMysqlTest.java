package com.axcoaching.backend.coaching.controller;

import static com.axcoaching.backend.support.ReviewApplyServerSupport.WAIT;
import static com.axcoaching.backend.support.ReviewApplyServerSupport.item;
import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.TestAccounts;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.support.ReviewApplyServerSupport;
import com.axcoaching.backend.support.ReviewApplyServerSupport.Prepared;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import com.axcoaching.backend.writing.service.ProductDescriptionInputReader;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-4-6(API B14.3 EP-RV-05 실패 항목, B14.7): EP-RV-05가 실제 잠금 대기 시간 초과(MySQL 1205)를 만나면 실제 Tomcat에서 503
 * SERVICE_UNAVAILABLE 공통 envelope이고, 아무것도 쓰지 않으며, 그 요청이 이미 얻었던 잠금(작업 공유·문서·앞선 제안)이 모두 풀리고,
 * 잠금이 풀린 뒤 같은 요청이 201로 성공한다. 시험 트랜잭션이 요청에 필요한 행(작업·문서·고른 제안 중 큰 ID)을 {@code FOR UPDATE}로
 * 쥔다. 여기서 관찰하는 1205는 <b>의도적으로 만든 시간 초과</b>다(정상 경합의 시간 초과와 구분).
 *
 * <p>문맥은 {@code ProductDescriptionRevisionLockTimeoutServerMysqlTest}·{@code AiJobClaimLockTimeoutMysqlTest}와 같은 설정이다
 * (같은 캐시 문맥·연결 풀). 이 문맥의 풀만 Hikari 초기 SQL로 연결마다 세션 {@code innodb_lock_wait_timeout = 2}를 쓴다. 서버 전역
 * 값은 바꾸지 않으며(50 확인), 세션 값은 풀 연결의 기존 설정이라 시험이 따로 바꾸거나 복원하지 않는다. 자료는
 * {@link ReviewApplyServerSupport}와 같다. 실제 외부 AI 호출은 0회다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"server.address=127.0.0.1",
        "spring.datasource.hikari.connection-init-sql=SET SESSION innodb_lock_wait_timeout = 2"})
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewApplyLockTimeoutServerMysqlTest extends ReviewMysqlTestSupport {
    /** 응답 본문에 새면 안 되는 내부 문구(W1 시간 초과 시험과 같은 목록에 제안 테이블을 더함). */
    private static final List<String> SECRETS = List.of("select ", "for update", "for share", "content_document",
            "content_review_suggestion", "work_project", "ax_coaching", "ax_isolated", "jdbc", "mysql", "hikari", "exception",
            "lock wait", "1205", "sqlstate", "hibernate");

    @LocalServerPort int port;
    @Autowired JsonMapper mapper;
    @Autowired ProductDescriptionInputReader reader;
    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired AiJobRepository jobs;
    /** AUTH-FINAL: 프로필 1에 붙인 시험 계정의 실제 로그인 세션(쿠키·세션 문맥·CSRF)으로 반영 요청을 보낸다. */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;

    private ReviewApplyServerSupport s;

    /** 상위 클래스의 행 초기화(프로필 1 재생성) 뒤에 실행된다. 로그인은 잠금을 쥐기 전에 끝낸다. */
    @BeforeEach void setUp() throws Exception {
        s = new ReviewApplyServerSupport(port, mapper, jdbc, tx, em, reader, documents, revisions, jobs);
        TestAccounts.resetLoginLimits(limits);
        s.authenticate(AuthHttpSession.login(port, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("p1")),
                TestAccounts.PASSWORD));
    }

    /** 이 문맥의 풀 연결은 세션 2초, 서버 전역 값은 기본 50 그대로다. */
    @Test void onlyThisPoolUsesTheShortLockWait() {
        assertThat(jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT @@GLOBAL.innodb_lock_wait_timeout", Integer.class)).isEqualTo(50);
    }

    /** 작업 행을 쥐면 첫 문장(작업 {@code FOR SHARE})에서, 문서 행을 쥐면 문서 잠금에서 시간 초과 503이다. */
    @Test void timeoutsAtTheWorkAndDocumentLocksAre503AndChangeNothing() throws Exception {
        Prepared r = s.prepare(true);
        timesOut(r, "SELECT work_project_id FROM work_project WHERE work_project_id = ? FOR UPDATE", r.work(),
                "from work_project", "for share", new String[] {item(r.s(1), 0), item(r.s(2), 0)}, new int[] {1, 2});
        timesOut(r, "SELECT content_document_id FROM content_document WHERE content_document_id = ? FOR UPDATE", r.doc(),
                "from content_document", "for update", new String[] {item(r.s(1), 0), item(r.s(2), 0)}, new int[] {1, 2});
        long x = s.assertFirstApply(s.send(s.apply(r.reviewId(), s.version(r.doc()), item(r.s(1), 0), item(r.s(2), 0))), r.doc());
        assertThat(s.revisionRow(x)).containsEntry("revision_no", 2);
    }

    /**
     * 고른 제안 {1,3} 중 3을 쥐고 요청에는 3을 먼저 적는다: 반영은 작업·문서·제안 1을 잠근 뒤 3에서 기다리다 503이며, 그 요청이 쥐었던
     * 작업·문서·제안 1 잠금이 모두 풀린다. 풀린 뒤 같은 요청은 201이다.
     */
    @Test void aTimeoutAtALaterSuggestionReleasesTheEarlierLocks() throws Exception {
        Prepared r = s.prepare(false);
        timesOut(r, "SELECT content_review_suggestion_id FROM content_review_suggestion WHERE content_review_suggestion_id = ? "
                + "FOR UPDATE", r.s(3), "from content_review_suggestion", "for update",
                new String[] {item(r.s(3), 0), item(r.s(1), 0)}, new int[] {1, 3});
        long x = s.assertFirstApply(s.send(s.apply(r.reviewId(), s.version(r.doc()), item(r.s(3), 0), item(r.s(1), 0))), r.doc());
        assertThat(s.suggestionRow(r.s(1))).containsEntry("applied_revision_id", x);
        assertThat(s.suggestionRow(r.s(3))).containsEntry("applied_revision_id", x);
        assertThat(s.suggestionRow(r.s(2))).containsEntry("decision", "PENDING").containsEntry("version", 0L);
    }

    /**
     * 시험 트랜잭션이 {@code holdSql}로 행을 쥔 동안 반영을 보내고, 그 요청이 {@code table}·{@code clause} 잠금에서 기다리는 것을
     * 본 뒤 응답을 받는다: 503 공통 envelope, 대기 1.5초 이상, 내부 문구 없음, 모든 행 불변. 잡고 있던 행을 놓은 뒤에는 그 요청이
     * 얻었던 잠금이 남지 않았다(다른 연결이 NOWAIT로 모두 잠글 수 있음).
     */
    private void timesOut(Prepared r, String holdSql, long holdId, String table, String clause, String[] items, int[] selected)
            throws Exception {
        var before = s.rows();
        List<HttpResponse<String>> answered = new ArrayList<>();
        long[] elapsed = new long[1];
        LockAssertions.whileHeld(tx, () -> jdbc.queryForList(holdSql, holdId), () -> {
            long start = System.nanoTime();
            var response = s.async(s.apply(r.reviewId(), s.version(r.doc()), items));
            s.awaitWaiting(table, clause, 1);
            try {
                answered.add(response.get(WAIT, TimeUnit.SECONDS));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            elapsed[0] = System.nanoTime() - start;
        });
        HttpResponse<String> response = answered.getFirst();
        s.assertError(response, 503, "SERVICE_UNAVAILABLE");
        assertThat(elapsed[0]).as("실제 잠금 대기 뒤의 시간 초과").isGreaterThanOrEqualTo(TimeUnit.MILLISECONDS.toNanos(1500));
        String text = response.body().toLowerCase();
        for (String secret : SECRETS) assertThat(text).doesNotContain(secret);
        assertThat(s.rows()).as("시간 초과는 아무것도 쓰지 않는다").isEqualTo(before);
        assertThat(s.workLockable(r.work())).isTrue();
        assertThat(s.documentLockable(r.doc())).isTrue();
        for (int sequence : selected) assertThat(s.suggestionLockable(r.s(sequence))).isTrue();
        System.out.printf("W2-4-6 lock timeout at %s %s -> %s after %d ms%n", table, clause, response.statusCode(),
                TimeUnit.NANOSECONDS.toMillis(elapsed[0]));
    }
}
