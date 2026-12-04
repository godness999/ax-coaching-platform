package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.dto.ApplySuggestionsCommand;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.RecordingStatementInspector;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * W2-4-6(API B14.3 EP-RV-05 실패 항목, B14.11): 반영 쓰기 트랜잭션의 각 SQL이 <b>실제로 실행된 뒤</b> 실패하면 새 버전·포인터·문서
 * version·제안 결정이 모두 롤백되고, 같은 요청을 다시 보내면 처음부터 반영된다.
 *
 * <p>실패 지점과 "실행됨"의 증거(같은 트랜잭션의 같은 JDBC 연결로 읽은 커밋 전 값):
 * <ol>
 *   <li>{@link Point#AFTER_REVISION_INSERT}: 문서 UPDATE 문장 준비 직전에 실패. 새 버전 행이 보이고 문서 version은 그대로다.</li>
 *   <li>{@link Point#AFTER_DOCUMENT_UPDATE}: 첫 제안 UPDATE 준비 직전에 실패. 문서 current = 새 버전, version +1이 보이고 제안은 아직
 *       PENDING이다.</li>
 *   <li>{@link Point#AFTER_FIRST_SUGGESTION_UPDATE}: 둘째 제안 UPDATE 준비 직전에 실패. 고른 두 제안 중 정확히 하나가 APPLIED로 보인다.</li>
 *   <li>{@link Point#AFTER_ALL_SUGGESTION_UPDATES}: 모든 UPDATE가 flush된 뒤 커밋 직전({@code beforeCommit})에 실패. 두 제안 모두
 *       APPLIED, 문서·새 버전이 보인다.</li>
 * </ol>
 * 실패는 기존 시험 도구로만 만든다: SQL 준비 직전에 그 스레드에서 한 번 실행되는 {@link RecordingStatementInspector#beforeFirst}와,
 * 그 안에서 등록하는 트랜잭션 동기화 {@code beforeCommit}. 제품 코드에 실패 플래그를 두지 않는다. Hibernate JDBC 배치는 꺼져 있어
 * (설정 없음) 각 UPDATE가 따로 준비·실행된다. 롤백 뒤 값은 새 연결·새 트랜잭션의 조회로 본다. 실패한 INSERT가 쓴 AUTO_INCREMENT 번호의
 * 빈칸은 MySQL의 정상 동작이며 판정에 쓰지 않는다({@code revision_no}·포인터로 판정).
 *
 * <p>Spring 문맥은 {@code ContentReviewApplicationServiceMysqlTest}와 똑같다(같은 캐시 문맥·연결 풀, SQL 기록기 등록). 검토 작업·
 * 검토·제안은 엔티티 팩터리 자료이며(제공자 실행 없음) 실제 외부 AI 호출은 0회다.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.axcoaching.backend.support.RecordingStatementInspector")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewApplicationRollbackMysqlTest extends ReviewMysqlTestSupport {
    private static final Instant T0 = Instant.parse("2026-12-01T01:00:00.123456Z");
    private static final String TITLE = "유기 그릇";
    private static final String BODY = "첫 문장. 두 번째 문장. 세 번째 문장.";
    private static final String[] ORIGINALS = {"첫 문장.", "두 번째 문장.", "세 번째 문장."};
    private static final String INJECTED = "W2-4-6 injected failure";

    @Autowired ContentReviewApplicationService service;
    @Autowired ProductDescriptionService descriptions;
    @Autowired ProductDescriptionReviewSupport writing;
    @Autowired AiJobRepository jobs;

    /** 실제 SQL 실행 뒤의 실패 지점. */
    enum Point { AFTER_REVISION_INSERT, AFTER_DOCUMENT_UPDATE, AFTER_FIRST_SUGGESTION_UPDATE, AFTER_ALL_SUGGESTION_UPDATES }

    private record Case(long doc, long confirmed, long source, long reviewId, List<Long> ids) {}

    @AfterEach void clearHook() {
        RecordingStatementInspector.clearHook();
    }

    /**
     * 확정본(1)과 미확정 현재 글(2)이 있는 문서에서 2의 제안 {1,3}을 반영하다 {@code point}에서 실패한다. 실패 직전 같은 트랜잭션 안에서
     * 그 지점까지의 SQL이 실행됐음을 확인하고, 롤백 뒤 새 연결에서 모든 관련 행(문서·버전·검토·제안·작업·상품·AI 작업)이 그대로이며,
     * 같은 명령을 다시 보내면 201(created)로 버전 3이 생긴다.
     */
    @ParameterizedTest
    @EnumSource(Point.class)
    void aFailureAfterTheStatementRanRollsEverythingBack(Point point) {
        Case c = prepare();
        var before = rows();
        long version = documentVersion(c.doc());
        ApplySuggestionsCommand command = new ApplySuggestionsCommand(version, List.of(
                new ApplySuggestionsCommand.Item(c.ids().get(2), 0), new ApplySuggestionsCommand.Item(c.ids().get(0), 0)));
        List<String> evidence = new ArrayList<>();
        arm(point, c, version, evidence);

        RecordingStatementInspector.start();
        Throwable thrown = catchThrowable(() -> service.apply(1L, c.reviewId(), command));
        List<String> sql = RecordingStatementInspector.stop();

        assertThat(thrown).as(point.name()).isNotNull();
        assertThat(rootMessage(thrown)).contains(INJECTED);
        assertThat(evidence).as("실패 직전 같은 트랜잭션에서 본 실행 결과").containsExactly(point.name());
        long inserts = sql.stream().filter(s -> s.startsWith("insert into content_revision")).count();
        long documentUpdates = sql.stream().filter(s -> s.startsWith("update content_document")).count();
        long suggestionUpdates = sql.stream().filter(s -> s.startsWith("update content_review_suggestion")).count();
        assertThat(inserts).isOne();
        switch (point) {
            case AFTER_REVISION_INSERT -> assertThat(documentUpdates + suggestionUpdates).isZero();
            case AFTER_DOCUMENT_UPDATE -> {
                assertThat(documentUpdates).isOne();
                assertThat(suggestionUpdates).isZero();
            }
            case AFTER_FIRST_SUGGESTION_UPDATE -> {
                assertThat(documentUpdates).isOne();
                assertThat(suggestionUpdates).isOne();
            }
            case AFTER_ALL_SUGGESTION_UPDATES -> {
                assertThat(documentUpdates).isOne();
                assertThat(suggestionUpdates).isEqualTo(2);
            }
        }

        assertThat(rows()).as(point + ": 새 연결에서 본 모든 행이 그대로").isEqualTo(before);
        assertThat(jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version FROM content_document "
                + "WHERE content_document_id = ?", c.doc())).containsEntry("current_revision_id", c.source())
                .containsEntry("confirmed_revision_id", c.confirmed()).containsEntry("version", version);

        var retry = service.apply(1L, c.reviewId(), command);
        assertThat(retry.created()).isTrue();
        assertThat(retry.result().revision().revisionNo()).isEqualTo(3);
        long applied = Long.parseLong(retry.result().revision().contentRevisionId());
        for (int index : new int[] {0, 2}) {
            assertThat(jdbc.queryForMap("SELECT decision, applied_revision_id, version FROM content_review_suggestion "
                    + "WHERE content_review_suggestion_id = ?", c.ids().get(index))).containsEntry("decision", "APPLIED")
                    .containsEntry("applied_revision_id", applied).containsEntry("version", 1L);
        }
        assertThat(jdbc.queryForMap("SELECT decision, version FROM content_review_suggestion WHERE content_review_suggestion_id = ?",
                c.ids().get(1))).containsEntry("decision", "PENDING").containsEntry("version", 0L);
        assertThat(jdbc.queryForObject("SELECT confirmed_revision_id FROM content_document WHERE content_document_id = ?",
                Long.class, c.doc())).isEqualTo(c.confirmed());
    }

    /** {@code point}에 맞는 끼워 넣기를 등록한다. 증거를 확인하면 {@code evidence}에 지점 이름을 남기고 실패를 던진다. */
    private void arm(Point point, Case c, long version, List<String> evidence) {
        long selectedFirst = c.ids().get(0);
        long selectedSecond = c.ids().get(2);
        switch (point) {
            case AFTER_REVISION_INSERT -> RecordingStatementInspector.beforeFirst(startsWith("update content_document"), () -> {
                assertThat(inTx("SELECT COUNT(*) FROM content_revision WHERE content_document_id = ?", c.doc())).isEqualTo(3);
                assertThat(inTx("SELECT version FROM content_document WHERE content_document_id = ?", c.doc())).isEqualTo(version);
                evidence.add(point.name());
                throw new IllegalStateException(INJECTED);
            });
            case AFTER_DOCUMENT_UPDATE -> RecordingStatementInspector.beforeFirst(startsWith("update content_review_suggestion"), () -> {
                assertThat(inTx("SELECT version FROM content_document WHERE content_document_id = ?", c.doc())).isEqualTo(version + 1);
                assertThat(inTx("SELECT current_revision_id FROM content_document WHERE content_document_id = ?", c.doc()))
                        .isEqualTo(inTx("SELECT MAX(content_revision_id) FROM content_revision WHERE content_document_id = ?", c.doc()));
                assertThat(appliedCount(selectedFirst, selectedSecond)).isZero();
                evidence.add(point.name());
                throw new IllegalStateException(INJECTED);
            });
            case AFTER_FIRST_SUGGESTION_UPDATE -> {
                AtomicInteger seen = new AtomicInteger();
                RecordingStatementInspector.beforeFirst(sql -> sql.startsWith("update content_review_suggestion")
                        && seen.incrementAndGet() == 2, () -> {
                    assertThat(appliedCount(selectedFirst, selectedSecond)).as("둘 중 하나만 UPDATE 실행됨").isOne();
                    evidence.add(point.name());
                    throw new IllegalStateException(INJECTED);
                });
            }
            case AFTER_ALL_SUGGESTION_UPDATES -> RecordingStatementInspector.beforeFirst(startsWith("update content_review_suggestion"),
                    () -> TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override public void beforeCommit(boolean readOnly) {
                            assertThat(appliedCount(selectedFirst, selectedSecond)).as("두 UPDATE 모두 실행됨").isEqualTo(2);
                            assertThat(inTx("SELECT version FROM content_document WHERE content_document_id = ?", c.doc()))
                                    .isEqualTo(version + 1);
                            evidence.add(point.name());
                            throw new IllegalStateException(INJECTED);
                        }
                    }));
        }
    }

    private static Predicate<String> startsWith(String prefix) {
        return sql -> sql.startsWith(prefix);
    }

    /** 지금 스레드의 트랜잭션(같은 JDBC 연결)에서 커밋 전 값을 읽는다. */
    private Long inTx(String sql, Object... args) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private long appliedCount(long first, long second) {
        return inTx("SELECT COUNT(*) FROM content_review_suggestion WHERE content_review_suggestion_id IN (?, ?) "
                + "AND decision = 'APPLIED'", first, second);
    }

    // ---- 자료 ---------------------------------------------------------------------------------------------------

    /** 확정본 1·미확정 현재 글 2(W1 서비스로 저장·확정)와 2의 검토·PENDING 제안 세 개(엔티티 팩터리). */
    private Case prepare() {
        jdbc.update("UPDATE creator_profile SET workshop_name = '놋 공방', creator_name = '김유기', work_field = '유기', "
                + "activity_years = 30 WHERE creator_profile_id = 1");
        var d = new ReviewMysqlFixtures(jdbc).document();
        jdbc.update("UPDATE work_project SET context = '선물용', concept = '단정함', step = 3 WHERE work_project_id = ?", d.workId());
        long v1 = Long.parseLong(descriptions.saveRevision(1L, d.documentId(), new RevisionCreateCommand(0, TITLE, "확정한 글."))
                .result().revision().contentRevisionId());
        descriptions.confirm(1L, d.documentId(), new ConfirmRevisionCommand(1, v1));
        long v2 = Long.parseLong(descriptions.saveRevision(1L, d.documentId(), new RevisionCreateCommand(2, TITLE, BODY))
                .result().revision().contentRevisionId());
        List<Long> ids = new ArrayList<>();
        long reviewId = tx.execute(status -> {
            ContentDocument document = writing.requireDocument(1L, d.documentId());
            ContentRevision source = writing.requireRevision(document, v2);
            String snapshot = ContentReviewSnapshot.of(document, source, writing.currentInputs(document)).canonicalJson();
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.CONTENT_REVIEW, document.getProductId(), UUID.randomUUID().toString(),
                    "d".repeat(64), snapshot, ContentReviewSnapshot.SCHEMA_VERSION, "content-review-template-v1",
                    AiJob.MOCK_PROVIDER, "depth-template-v1", T0));
            jobs.flush();
            job.start(T0);
            job.succeed(T0, null, null);
            ContentReview review = ContentReview.create(v2, job.getAiJobId(), "검토 요약", null, "확인할 사실", T0);
            em.persist(review);
            em.flush();
            for (int i = 0; i < ORIGINALS.length; i++) {
                int start = BODY.indexOf(ORIGINALS[i]);
                ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(review, i + 1, ORIGINALS[i], "이유",
                        "고친 " + ORIGINALS[i], start, start + ORIGINALS[i].length(), T0);
                em.persist(suggestion);
                em.flush();
                ids.add(suggestion.getContentReviewSuggestionId());
            }
            return review.getContentReviewId();
        });
        return new Case(d.documentId(), v1, v2, reviewId, ids);
    }

    private long documentVersion(long doc) {
        return jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ?", Long.class, doc);
    }

    private List<List<Map<String, Object>>> rows() {
        List<List<Map<String, Object>>> rows = new ArrayList<>();
        for (String table : new String[] {"content_document", "content_revision", "content_review", "content_review_suggestion",
                "work_project", "product", "creator_profile", "ai_job"}) {
            rows.add(jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1"));
        }
        return rows;
    }

    private static String rootMessage(Throwable thrown) {
        StringBuilder messages = new StringBuilder();
        for (Throwable t = thrown; t != null; t = t.getCause()) messages.append(t.getMessage()).append(" | ");
        return messages.toString();
    }
}
