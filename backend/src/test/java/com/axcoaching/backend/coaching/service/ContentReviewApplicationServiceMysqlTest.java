package com.axcoaching.backend.coaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.coaching.dto.ApplySuggestionsCommand;
import com.axcoaching.backend.coaching.dto.SuggestionDecisionCommand;
import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.RecordingStatementInspector;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.dto.SelectGeneratedRevisionCommand;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.ProductDescriptionInputReader;
import com.axcoaching.backend.writing.service.ProductDescriptionReviewSupport;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import com.axcoaching.backend.writing.service.ProductDescriptionSnapshot;
import com.axcoaching.backend.writing.service.ResultRecorder;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;

/**
 * W2-4-4(API B14.3 EP-RV-05, B14.7): {@link ContentReviewApplicationService}를 실제 Spring Bean과 격리 MySQL
 * ({@code ax_coaching_isolated_test})로 확인한다. 정상 반영(1~3개, PENDING·DEFERRED 혼합, 확정본 보존, version +1, 응답 = DB),
 * 반복·부분집합·확장 집합·서로 다른 반영 버전, 반영 뒤 다른 저장과 남은 제안, EP-WR-09로 원문을 되돌린 뒤의 별도 반영, 근거 변경·복원,
 * 저장 범위 불일치, 본문 상한, 다른 업무 행 불변, 제안 UPDATE 실패 시 전체 롤백, 쓰기 트랜잭션의 잠금·일반 읽기 순서.
 *
 * <p>Spring 문맥 설정은 {@code ContentReviewQueryServiceMysqlTest}·{@code ContentReviewJobsMysqlTest}와 똑같이 둔다(같은 캐시
 * 문맥과 연결 풀 공유, 새 문맥을 만들면 격리 MySQL {@code max_connections} 151을 넘을 수 있음). 실패 주입은 그 문맥에 이미 있는
 * {@link RecordingStatementInspector#beforeFirst}로 한다. 검토 작업은 EP-RV-01과 같은 스냅샷을 담아 DB에서 성공 상태로 만들 뿐
 * 제공자를 실행하지 않는다(실제 외부 AI 호출 0회). 결과는 새 연결·새 트랜잭션의 조회로 본다.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.axcoaching.backend.support.RecordingStatementInspector")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewApplicationServiceMysqlTest extends ReviewMysqlTestSupport {
    private static final Instant T0 = Instant.parse("2026-12-04T01:00:00.123456Z");
    private static final String TITLE = " 유기 그릇 반상기\t";
    private static final String BODY = "첫 문장 👍🏽. 두 번째 é 문장.\r\n세 번째 문장. 네 번째 문장.";

    @Autowired ContentReviewApplicationService service;
    @Autowired ContentReviewDecisionService decisions;
    @Autowired ProductDescriptionReviewSupport writing;
    @Autowired ProductDescriptionService descriptions;
    @Autowired ProductDescriptionInputReader reader;
    @Autowired AiJobRepository jobs;
    @Autowired ResultRecorder recorder;
    @Autowired ContentReviewQueryService queries;

    /** 반영 대상 검토와 그 제안 ID(순번 순). */
    record Review(long reviewId, List<Long> suggestionIds) {
        long s(int sequence) { return suggestionIds.get(sequence - 1); }
    }

    @AfterEach void clearHook() {
        RecordingStatementInspector.clearHook();
    }

    // ---- 1·5·6: 제안 하나 ---------------------------------------------------------------------------------

    @Test void appliesOneSuggestionAndTheResponseMatchesTheCommittedRows() {
        var d = draft();
        long v1 = manual(d.documentId(), BODY, 0);
        Review r = review(d.documentId(), v1, "두 번째 é 문장.", "세 번째 문장.");
        Map<String, Object> before = documentRow(d.documentId());

        var result = service.apply(1L, r.reviewId(), command(1, item(r.s(1), 0)));

        assertThat(result.created()).isTrue();
        long v2 = Long.parseLong(result.result().revision().contentRevisionId());
        Map<String, Object> revision = revisionRow(v2);
        assertThat(revision.get("body")).isEqualTo("첫 문장 👍🏽. 고친 두 번째 é 문장!\r\n세 번째 문장. 네 번째 문장.");
        assertThat(revision.get("title")).isEqualTo(TITLE);
        assertThat(revision.get("source_type")).isEqualTo("REVIEW_APPLIED");
        assertThat(revision.get("revision_no")).isEqualTo(2);
        assertThat(revision.get("ai_job_id")).isNull();
        assertThat(revision.get("confirmed_at")).isNull();
        Map<String, Object> after = documentRow(d.documentId());
        assertThat(after.get("current_revision_id")).isEqualTo(v2);
        assertThat(after.get("version")).isEqualTo((Long) before.get("version") + 1);
        Map<String, Object> applied = suggestionRow(r.s(1));
        assertThat(applied.get("decision")).isEqualTo("APPLIED");
        assertThat(applied.get("applied_revision_id")).isEqualTo(v2);
        assertThat(applied.get("decided_at")).isNotNull();
        assertThat(applied.get("version")).isEqualTo(1L);
        assertThat(suggestionRow(r.s(2))).as("고르지 않은 제안").containsEntry("decision", "PENDING")
                .containsEntry("version", 0L).containsEntry("applied_revision_id", null);

        // 응답 = 커밋된 행(새 트랜잭션의 W1 조회와 EP-RV-03)
        var reread = descriptions.document(1L, d.documentId());
        assertThat(reread.document()).isEqualTo(result.result().document());
        assertThat(reread.currentRevision()).isEqualTo(result.result().revision());
        var suggestion = result.result().suggestions().getFirst();
        assertThat(suggestion.version()).isEqualTo("1");
        assertThat(suggestion.appliedRevisionId()).isEqualTo(String.valueOf(v2));
        var detail = queries.reviewDetail(1L, r.reviewId());
        assertThat(detail.suggestions().getFirst()).isEqualTo(suggestion);
        assertThat(detail.review().isCurrentRevision()).isFalse();
    }

    // ---- 2·3·4·18: 여러 개, PENDING·DEFERRED 혼합, 확정본, 다른 행 불변 -----------------------------------------

    @Test void appliesSeveralPendingAndDeferredSuggestionsKeepingTheConfirmedVersionAndOtherRows() {
        var d = draft();
        long v1 = manual(d.documentId(), BODY, 0);
        descriptions.confirm(1L, d.documentId(), new ConfirmRevisionCommand(1, v1));
        Review r = review(d.documentId(), v1, "첫 문장 👍🏽.", "두 번째 é 문장.", "네 번째 문장.");
        decisions.decide(1L, r.reviewId(), r.s(3), new SuggestionDecisionCommand(0, SuggestionDecision.DEFERRED));
        Map<String, Object> v1Before = revisionRow(v1);
        Map<String, List<Map<String, Object>>> others = otherRows(r.reviewId());

        var result = service.apply(1L, r.reviewId(), command(2, item(r.s(3), 1), item(r.s(1), 0)));

        long v2 = Long.parseLong(result.result().revision().contentRevisionId());
        assertThat(revisionRow(v2).get("body")).isEqualTo("고친 첫 문장 👍🏽! 두 번째 é 문장.\r\n세 번째 문장. 고친 네 번째 문장!");
        assertThat(documentRow(d.documentId())).containsEntry("confirmed_revision_id", v1).containsEntry("current_revision_id", v2)
                .containsEntry("version", 3L);
        assertThat(revisionRow(v1)).as("확정본 제목·본문·confirmed_at 불변").isEqualTo(v1Before);
        assertThat(result.result().document().state()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(result.result().suggestions()).extracting(s -> s.sequenceNo()).containsExactly(1, 3);
        assertThat(suggestionRow(r.s(1))).containsEntry("version", 1L).containsEntry("applied_revision_id", v2);
        assertThat(suggestionRow(r.s(3))).as("보류 뒤 반영: version 1 → 2").containsEntry("version", 2L)
                .containsEntry("decision", "APPLIED");
        assertThat(suggestionRow(r.s(1)).get("decided_at")).as("같은 결정 시각").isEqualTo(suggestionRow(r.s(3)).get("decided_at"));
        assertThat(otherRows(r.reviewId())).as("상품·작업·ai_job·검토 행 불변").isEqualTo(others);
        assertThat(suggestionRow(r.s(2))).containsEntry("decision", "PENDING").containsEntry("version", 0L);
    }

    // ---- 7·8·9·10·11: 반복과 그 뒤 -------------------------------------------------------------------------

    @Test void exactRepeatsWriteNothingWhileSubsetsSupersetsAndRemainingSuggestionsAreRefused() {
        var d = draft();
        long v1 = manual(d.documentId(), BODY, 0);
        Review r = review(d.documentId(), v1, "첫 문장 👍🏽.", "세 번째 문장.", "네 번째 문장.");
        var first = service.apply(1L, r.reviewId(), command(1, item(r.s(1), 0), item(r.s(2), 0)));
        long v2 = Long.parseLong(first.result().revision().contentRevisionId());
        Map<String, Object> document = documentRow(d.documentId());
        List<Map<String, Object>> suggestionRows = suggestionRows(r.reviewId());
        int revisions = revisionCount(d.documentId());

        // 7·8: 같은 요청·순서만 다른 요청, 오래된 version 그대로
        var repeat = service.apply(1L, r.reviewId(), command(1, item(r.s(2), 0), item(r.s(1), 0)));
        assertThat(repeat.created()).isFalse();
        assertThat(repeat.result()).isEqualTo(first.result());
        assertThat(documentRow(d.documentId())).isEqualTo(document);
        assertThat(suggestionRows(r.reviewId())).isEqualTo(suggestionRows);
        assertThat(revisionCount(d.documentId())).isEqualTo(revisions);

        // 9: 부분집합·확장 집합
        assertAlreadyApplied(() -> service.apply(1L, r.reviewId(), command(2, item(r.s(1), 1))),
                List.of(r.s(1)), List.of(v2));
        assertAlreadyApplied(() -> service.apply(1L, r.reviewId(), command(2, item(r.s(1), 1), item(r.s(2), 1), item(r.s(3), 0))),
                List.of(r.s(1), r.s(2)), List.of(v2));

        // 11: 남은 제안은 원문이 더 이상 현재 글이 아니므로 반영할 수 없다
        assertCode(() -> service.apply(1L, r.reviewId(), command(2, item(r.s(3), 0))), ErrorCode.CURRENT_REVISION_CHANGED);

        // 10: 반영 뒤 다른 저장으로 글이 바뀌어도 같은 반영의 반복은 200이며 포인터를 되돌리지 않는다
        long v3 = manual(d.documentId(), "직접 고친 글", 2);
        Map<String, Object> afterEdit = documentRow(d.documentId());
        var later = service.apply(1L, r.reviewId(), command(2, item(r.s(1), 1), item(r.s(2), 1)));
        assertThat(later.created()).isFalse();
        assertThat(later.result().revision().contentRevisionId()).isEqualTo(String.valueOf(v2));
        assertThat(later.result().revision().isCurrent()).isFalse();
        assertThat(later.result().document().currentRevisionId()).isEqualTo(String.valueOf(v3));
        assertThat(documentRow(d.documentId())).isEqualTo(afterEdit);
        assertThat(suggestionRows(r.reviewId())).isEqualTo(suggestionRows);
        assertThat(suggestionRow(r.s(3))).containsEntry("decision", "PENDING").containsEntry("version", 0L);
    }

    // ---- 12·13: AI 초안 원문을 EP-WR-09로 되돌린 뒤 남은 제안 ---------------------------------------------------

    @Test void afterReselectingTheAiSourceTheRemainingSuggestionIsAppliedToANewVersionAndMixingIsRefused() {
        var d = draft();
        long v1 = aiDraft(d);
        Review r = review(d.documentId(), v1, "첫 문장 👍🏽.", "네 번째 문장.");
        var first = service.apply(1L, r.reviewId(), command(1, item(r.s(1), 0)));
        long v2 = Long.parseLong(first.result().revision().contentRevisionId());

        descriptions.selectGenerated(1L, d.documentId(), new SelectGeneratedRevisionCommand(2, v1));   // current = v1
        var second = service.apply(1L, r.reviewId(), command(3, item(r.s(2), 0)));
        long v3 = Long.parseLong(second.result().revision().contentRevisionId());

        assertThat(second.created()).isTrue();
        assertThat(second.result().revision().revisionNo()).isEqualTo(3);
        assertThat(revisionRow(v3).get("body")).as("두 번째 반영은 원문 v1 기준(첫 제안 미포함)")
                .isEqualTo("첫 문장 👍🏽. 두 번째 é 문장.\r\n세 번째 문장. 고친 네 번째 문장!");
        assertThat(suggestionRow(r.s(1)).get("applied_revision_id")).isEqualTo(v2);
        assertThat(suggestionRow(r.s(2)).get("applied_revision_id")).isEqualTo(v3);
        Map<String, Object> document = documentRow(d.documentId());

        // 13: 서로 다른 반영 버전의 제안을 함께 보내면 409(반영 버전 ID 오름차순·중복 없음)
        assertAlreadyApplied(() -> service.apply(1L, r.reviewId(), command(4, item(r.s(2), 1), item(r.s(1), 1))),
                List.of(r.s(1), r.s(2)), List.of(v2, v3));
        // 각자의 반복은 여전히 200
        assertThat(service.apply(1L, r.reviewId(), command(0, item(r.s(1), 0))).created()).isFalse();
        assertThat(service.apply(1L, r.reviewId(), command(0, item(r.s(2), 0))).result().revision().isCurrent()).isTrue();
        assertThat(documentRow(d.documentId())).isEqualTo(document);
    }

    // ---- 14·15: 근거 변경과 복원 ----------------------------------------------------------------------------

    @Test void changedSourcesAreRefusedAndRestoredValuesAreAcceptedByTheHash() {
        var d = draft();
        long v1 = manual(d.documentId(), BODY, 0);
        Review r = review(d.documentId(), v1, "세 번째 문장.");
        Map<String, Object> document = documentRow(d.documentId());

        List<String[]> changes = List.of(
                new String[] {"UPDATE product SET material = '방짜 놋쇠' WHERE product_id = ?", "UPDATE product SET material = '놋쇠' WHERE product_id = ?"},
                new String[] {"UPDATE creator_profile SET workshop_name = '다른 공방' WHERE creator_profile_id = 1 AND ? > 0",
                        "UPDATE creator_profile SET workshop_name = '놋 공방' WHERE creator_profile_id = 1 AND ? > 0"},
                new String[] {"UPDATE work_project SET concept = '화려함' WHERE product_id = ?", "UPDATE work_project SET concept = '단정함' WHERE product_id = ?"});
        for (String[] change : changes) {
            jdbc.update(change[0], d.productId());
            assertCode(() -> service.apply(1L, r.reviewId(), command(1, item(r.s(1), 0))), ErrorCode.REVIEW_SOURCE_CHANGED);
            assertThat(documentRow(d.documentId())).isEqualTo(document);
            assertThat(suggestionRow(r.s(1))).containsEntry("decision", "PENDING").containsEntry("version", 0L);
            jdbc.update(change[1], d.productId());
        }
        // 브랜드 결과는 새 결과 ID가 해시에 들어가므로 되돌릴 수 없다
        long brand = tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서", "브랜드 본문",
                "result-v1", T0).revisionId());
        assertThat(brand).isPositive();
        assertCode(() -> service.apply(1L, r.reviewId(), command(1, item(r.s(1), 0))), ErrorCode.REVIEW_SOURCE_CHANGED);
        assertThat(revisionCount(d.documentId())).isOne();

        // 상품·공방·작업 값만 바뀌었다가 복원된 다른 검토는 반영된다(해시는 값과 브랜드 결과 ID 기준, 행 version 제외)
        var d2 = draft();
        long w1 = manual(d2.documentId(), BODY, 0);
        Review r2 = review(d2.documentId(), w1, "세 번째 문장.");
        jdbc.update("UPDATE product SET material = '방짜 놋쇠' WHERE product_id = ?", d2.productId());
        assertCode(() -> service.apply(1L, r2.reviewId(), command(1, item(r2.s(1), 0))), ErrorCode.REVIEW_SOURCE_CHANGED);
        jdbc.update("UPDATE product SET material = '놋쇠' WHERE product_id = ?", d2.productId());
        assertThat(service.apply(1L, r2.reviewId(), command(1, item(r2.s(1), 0))).created()).isTrue();
    }

    // ---- 16·17: 저장 범위 불일치·본문 상한 ---------------------------------------------------------------------

    @Test void aStoredRangeThatNoLongerMatchesAndAnOversizedBodyChangeNothing() {
        var d = draft();
        long v1 = manual(d.documentId(), BODY, 0);
        Review r = review(d.documentId(), v1, "첫 문장 👍🏽.", "세 번째 문장.");
        jdbc.update("UPDATE content_review_suggestion SET original_text = '다른 발췌' WHERE content_review_suggestion_id = ?",
                r.s(2));
        Map<String, Object> document = documentRow(d.documentId());

        assertCode(() -> service.apply(1L, r.reviewId(), command(1, item(r.s(1), 0), item(r.s(2), 0))),
                ErrorCode.SUGGESTION_RANGE_INVALID);
        assertThat(documentRow(d.documentId())).isEqualTo(document);
        assertThat(revisionCount(d.documentId())).isOne();
        assertThat(suggestionRow(r.s(1))).containsEntry("decision", "PENDING").containsEntry("version", 0L);

        var big = draft();
        String longBody = "가".repeat(49_990) + " 짧은 문장.";
        long b1 = manual(big.documentId(), longBody, 0);
        Review rb = review(big.documentId(), b1, "짧은 문장.");
        jdbc.update("UPDATE content_review_suggestion SET replacement_text = ? WHERE content_review_suggestion_id = ?",
                "충분히 길게 늘어나서 상한을 넘기는 문장입니다.", rb.s(1));
        Map<String, Object> bigDocument = documentRow(big.documentId());
        Throwable thrown = catchThrowable(() -> service.apply(1L, rb.reviewId(), command(1, item(rb.s(1), 0))));
        assertThat(thrown).isInstanceOf(ApiException.class);
        assertThat(((ApiException) thrown).code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(((ApiException) thrown).fieldErrors()).extracting(ApiError.FieldError::field).containsExactly("body");
        assertThat(documentRow(big.documentId())).isEqualTo(bigDocument);
        assertThat(revisionCount(big.documentId())).isOne();
        assertThat(suggestionRow(rb.s(1))).containsEntry("decision", "PENDING").containsEntry("version", 0L);
    }

    // ---- 19: writing 기록 뒤 제안 UPDATE 실패 ---------------------------------------------------------------

    /** 반영 버전 INSERT·문서 UPDATE가 실행된 뒤 제안 UPDATE 직전에 실패하면 모두 롤백되고, 다시 보내면 처음부터 반영된다. */
    @Test void aSuggestionUpdateFailureAfterTheWritingStepRollsBackEverything() {
        var d = draft();
        long v1 = manual(d.documentId(), BODY, 0);
        Review r = review(d.documentId(), v1, "첫 문장 👍🏽.", "세 번째 문장.");
        Map<String, Object> document = documentRow(d.documentId());
        List<Map<String, Object>> suggestionRows = suggestionRows(r.reviewId());

        RecordingStatementInspector.start();
        RecordingStatementInspector.beforeFirst(sql -> sql.startsWith("update content_review_suggestion"), () -> {
            throw new IllegalStateException("injected suggestion update failure");
        });
        Throwable thrown = catchThrowable(() -> service.apply(1L, r.reviewId(), command(1, item(r.s(1), 0), item(r.s(2), 0))));
        List<String> sql = RecordingStatementInspector.stop();

        assertThat(thrown).isNotNull();
        assertThat(rootMessage(thrown)).contains("injected suggestion update failure");
        assertThat(sql).anyMatch(s -> s.startsWith("insert into content_revision"));
        assertThat(sql).anyMatch(s -> s.startsWith("update content_document"));
        assertThat(documentRow(d.documentId())).isEqualTo(document);
        assertThat(revisionCount(d.documentId())).isOne();
        assertThat(suggestionRows(r.reviewId())).isEqualTo(suggestionRows);

        var retry = service.apply(1L, r.reviewId(), command(1, item(r.s(1), 0), item(r.s(2), 0)));
        assertThat(retry.created()).isTrue();
        assertThat(retry.result().revision().revisionNo()).isEqualTo(2);
    }

    // ---- 잠금 순서와 첫 일반 읽기 ------------------------------------------------------------------------------

    /**
     * 쓰기 트랜잭션의 첫 SQL은 작업 {@code FOR SHARE}, 다음은 문서 {@code FOR UPDATE}, 다음은 제안 {@code FOR UPDATE} 고른 개수만큼이며,
     * 그 앞뒤로 일반 SELECT가 끼지 않는다. 일반 읽기는 모든 잠금 뒤에 시작하고 그다음 INSERT·UPDATE가 온다.
     */
    @Test void theWriteTransactionTakesAllLocksBeforeItsFirstPlainRead() {
        var d = draft();
        long v1 = manual(d.documentId(), BODY, 0);
        Review r = review(d.documentId(), v1, "첫 문장 👍🏽.", "세 번째 문장.", "네 번째 문장.");

        RecordingStatementInspector.start();
        service.apply(1L, r.reviewId(), command(1, item(r.s(3), 0), item(r.s(1), 0), item(r.s(2), 0)));
        List<String> sql = RecordingStatementInspector.stop();

        int first = indexOf(sql, s -> s.contains("from work_project") && s.contains("for share"));
        assertThat(first).as("쓰기 트랜잭션 시작").isPositive();
        List<String> write = sql.subList(first, sql.size());
        assertThat(write.get(1)).contains("from content_document").contains("for update");
        for (int i = 2; i <= 4; i++) {
            assertThat(write.get(i)).contains("from content_review_suggestion").contains("for update");
        }
        assertThat(write.get(5)).as("첫 일반 읽기는 잠금 뒤").doesNotContain("for update").doesNotContain("for share");
        assertThat(write.subList(5, write.size())).noneMatch(s -> s.contains("for update") || s.contains("for share"));
        int insert = indexOf(write, s -> s.startsWith("insert into content_revision"));
        int pointer = indexOf(write, s -> s.startsWith("update content_document"));
        int suggestionUpdate = indexOf(write, s -> s.startsWith("update content_review_suggestion"));
        assertThat(insert).isLessThan(pointer);
        assertThat(pointer).isLessThan(suggestionUpdate);
        assertThat(write).noneMatch(s -> s.contains("from ai_job") && s.contains("for update"));
        assertThat(write).noneMatch(s -> s.contains("from creator_profile") && s.contains("for update"));
    }

    // ---- 자료 준비 -------------------------------------------------------------------------------------------

    /** 상품·작업·빈 소개글과 입력 스냅샷이 읽는 프로필·작업 값. */
    private ReviewMysqlFixtures.Document draft() {
        jdbc.update("UPDATE creator_profile SET workshop_name = '놋 공방', creator_name = '김유기', work_field = '유기', "
                + "activity_years = 30 WHERE creator_profile_id = 1");
        var document = new ReviewMysqlFixtures(jdbc).document();
        jdbc.update("UPDATE work_project SET context = '선물용', concept = '단정함', step = 3 WHERE work_project_id = ?",
                document.workId());
        return document;
    }

    private long manual(long documentId, String body, long version) {
        return Long.parseLong(descriptions.saveRevision(1L, documentId, new RevisionCreateCommand(version, TITLE, body))
                .result().revision().contentRevisionId());
    }

    /** 지금 입력 스냅샷의 상품 소개글 생성 작업(실행 안 함)과 그 AI 초안을 현재 글로 만든다(EP-WR-05 결과와 같은 형태). */
    private long aiDraft(ReviewMysqlFixtures.Document d) {
        Long jobId = tx.execute(status -> {
            ContentDocument document = writing.requireDocument(1L, d.documentId());
            String snapshot = ProductDescriptionSnapshot.of(document, reader.read(document)).write();
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, d.productId(), key(), "c".repeat(64),
                    snapshot, ProductDescriptionSnapshot.SCHEMA_VERSION, "product-description-template-v1",
                    AiJob.MOCK_PROVIDER, "depth-template-v1", T0));
            jobs.flush();
            return job.getAiJobId();
        });
        long v1 = new ReviewMysqlFixtures(jdbc).insert("""
                INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, ai_job_id, created_at)
                VALUES (?, 1, ?, ?, 'AI_GENERATED', ?, ?)
                """, d.documentId(), TITLE, BODY, jobId, ReviewMysqlFixtures.STAMP);
        jdbc.update("UPDATE content_document SET current_revision_id = ?, version = 1 WHERE content_document_id = ?",
                v1, d.documentId());
        return v1;
    }

    /**
     * EP-RV-01과 같은 스냅샷을 담아 성공한 mock 검토 작업, 검토, 원문 위치 순 제안(대체 = "고친 " + 원문, 끝의 '.'은 '!')을 만든다.
     * 위치는 결과 저장과 같이 원문에서 유일하게 찾은 UTF-16 위치다.
     */
    private Review review(long documentId, long sourceId, String... originals) {
        return tx.execute(status -> {
            ContentDocument document = writing.requireDocument(1L, documentId);
            ContentRevision source = writing.requireRevision(document, sourceId);
            String snapshot = ContentReviewSnapshot.of(document, source, writing.currentInputs(document)).canonicalJson();
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.CONTENT_REVIEW, document.getProductId(), key(), "d".repeat(64),
                    snapshot, ContentReviewSnapshot.SCHEMA_VERSION, "content-review-template-v1", AiJob.MOCK_PROVIDER,
                    "depth-template-v1", T0));
            jobs.flush();
            job.start(T0);
            job.succeed(T0, null, null);
            ContentReview review = ContentReview.create(sourceId, job.getAiJobId(), "검토 요약", null, "확인할 사실", T0);
            em.persist(review);
            em.flush();
            List<Long> ids = new ArrayList<>();
            int sequence = 1;
            for (String original : originals) {
                int start = source.getBody().indexOf(original);
                assertThat(start).isNotNegative();
                assertThat(source.getBody().indexOf(original, start + 1)).isNegative();
                String replacement = "고친 " + original.substring(0, original.length() - 1) + "!";
                ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(review, sequence++, original, "이유",
                        replacement, start, start + original.length(), T0);
                em.persist(suggestion);
                em.flush();
                ids.add(suggestion.getContentReviewSuggestionId());
            }
            return new Review(review.getContentReviewId(), ids);
        });
    }

    private static ApplySuggestionsCommand command(long documentVersion, ApplySuggestionsCommand.Item... items) {
        return new ApplySuggestionsCommand(documentVersion, List.of(items));
    }

    private static ApplySuggestionsCommand.Item item(long id, long version) {
        return new ApplySuggestionsCommand.Item(id, version);
    }

    private void assertCode(Runnable call, ErrorCode code) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        assertThat(((ApiException) thrown).code()).isEqualTo(code);
    }

    private void assertAlreadyApplied(Runnable call, List<Long> suggestionIds, List<Long> revisionIds) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        ApiException error = (ApiException) thrown;
        assertThat(error.code()).isEqualTo(ErrorCode.SUGGESTION_ALREADY_APPLIED);
        assertThat(error.details().get("suggestionIds")).isEqualTo(suggestionIds.stream().sorted().map(String::valueOf).toList());
        assertThat(error.details().get("appliedRevisionIds")).isEqualTo(revisionIds.stream().sorted().map(String::valueOf).toList());
    }

    private Map<String, Object> documentRow(long id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, updated_at "
                + "FROM content_document WHERE content_document_id = ?", id);
    }

    private Map<String, Object> revisionRow(long id) {
        return jdbc.queryForMap("SELECT * FROM content_revision WHERE content_revision_id = ?", id);
    }

    private int revisionCount(long documentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM content_revision WHERE content_document_id = ?", Integer.class,
                documentId);
    }

    private Map<String, Object> suggestionRow(long id) {
        return jdbc.queryForMap("SELECT * FROM content_review_suggestion WHERE content_review_suggestion_id = ?", id);
    }

    private List<Map<String, Object>> suggestionRows(long reviewId) {
        return jdbc.queryForList("SELECT * FROM content_review_suggestion WHERE content_review_id = ? "
                + "ORDER BY content_review_suggestion_id", reviewId);
    }

    private Map<String, List<Map<String, Object>>> otherRows(long reviewId) {
        return Map.of(
                "product", jdbc.queryForList("SELECT * FROM product ORDER BY product_id"),
                "work_project", jdbc.queryForList("SELECT * FROM work_project ORDER BY work_project_id"),
                "ai_job", jdbc.queryForList("SELECT * FROM ai_job ORDER BY ai_job_id"),
                "content_review", jdbc.queryForList("SELECT * FROM content_review WHERE content_review_id = ?", reviewId));
    }

    private static int indexOf(List<String> sql, java.util.function.Predicate<String> match) {
        for (int i = 0; i < sql.size(); i++) {
            if (match.test(sql.get(i))) return i;
        }
        return -1;
    }

    private static String rootMessage(Throwable thrown) {
        StringBuilder messages = new StringBuilder();
        for (Throwable t = thrown; t != null; t = t.getCause()) messages.append(t.getMessage()).append(" | ");
        return messages.toString();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }
}
