package com.axcoaching.backend.onboarding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.dto.ApprovalCommand;
import com.axcoaching.backend.onboarding.dto.CheckpointAcceptCommand;
import com.axcoaching.backend.onboarding.dto.CheckpointResult;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResult;
import com.axcoaching.backend.onboarding.dto.SelectionCommand;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.writing.dto.ResultListQuery;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.writing.entity.DocumentType;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.ResultQueryService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Isolated MySQL only. D-CH-05, D-CP-01/02 and D-RS-01 through the real services and transactions
 * (ERD-32, 39~42; API 9 scenarios). Candidate bundles are inserted with SQL (the mock AI provider's rate limit
 * would not allow 13 generations per test); selection, approval, summaries and result reads go through the
 * services. Every test starts from freshly initialized rows and leaves the schema re-initialized.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class OnboardingResultsMysqlTest {
    private static final String TS = "2026-11-24 12:00:00.000000";
    private static final AtomicInteger KEYS = new AtomicInteger();

    @Autowired ChoiceApprovalService approvals;
    @Autowired ChoiceItemService choices;
    @Autowired CheckpointService checkpoints;
    @Autowired ResultQueryService resultsQuery;
    @Autowired OnboardingInitializer initializer;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    @BeforeEach void freshRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        jdbc.update("UPDATE creator_profile SET creator_name = '예시 작가', work_field = '도자', workshop_name = '새벽공방' "
                + "WHERE creator_profile_id = 1");
    }

    @AfterEach void restore() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // --- fixtures ----------------------------------------------------------------------------------------

    /** Inserts a current bundle (generation 1) of three candidates with the given texts; returns their IDs. */
    private long[] bundle(ChoiceItemKey key, String... texts) {
        String purpose = switch (key.getGroup()) {
            case DIRECTION -> "ONBOARDING_DIRECTION";
            case BRAND -> "BRAND_LAYER";
            case DESIGN -> "DESIGN_ITEM";
        };
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider, "
                + "model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, ?, ?, REPEAT('a', 64), '{}', "
                + "'depth-template-v1', 'mock', 'depth-template-v1', 'SUCCEEDED', ?, ?, ?, ?)",
                purpose, "results-test-job-" + KEYS.incrementAndGet(), TS, TS, TS, TS);
        long job = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        long item = jdbc.queryForObject("SELECT choice_item_id FROM choice_item WHERE item_key = ?", Long.class, key.name());
        long[] ids = new long[3];
        for (int no = 0; no < 3; no++) {
            String attributes = switch (key) {
                case DESIGN_PALETTE -> "{\"swatches\": [\"#111111\", \"#EEEEEE\"]}";
                default -> null;
            };
            jdbc.update("INSERT INTO choice_candidate (choice_item_id, generation_no, candidate_no, title, original_text, "
                    + "attributes, ai_job_id, created_at) VALUES (?, 1, ?, ?, ?, ?, ?, ?)",
                    item, no, "후보 " + no, texts[no], attributes, job, TS);
            ids[no] = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        }
        jdbc.update("UPDATE choice_item SET current_generation_no = 1, basis_hash = REPEAT('e', 64) WHERE choice_item_id = ?", item);
        return ids;
    }

    private long version(ChoiceItemKey key) {
        return jdbc.queryForObject("SELECT version FROM choice_item WHERE item_key = ?", Long.class, key.name());
    }

    private void select(ChoiceItemKey key, long candidate) {
        choices.select(1L, new SelectionCommand(key, version(key), candidate));
    }

    private ChoiceItemResult approve(ChoiceItemKey key) {
        return approvals.approve(1L, new ApprovalCommand(key, version(key)));
    }

    /** DIRECTION with three candidates, the first selected and approved. */
    private long[] approvedDirection() {
        long[] ids = bundle(ChoiceItemKey.DIRECTION, "작은 기쁨을 전하는 공방", "오래 쓰는 그릇", "작은 기쁨을 전하는 공방");
        select(ChoiceItemKey.DIRECTION, ids[0]);
        approve(ChoiceItemKey.DIRECTION);
        return ids;
    }

    private List<ChoiceItemKey> keys(ChoiceItemGroup group) {
        return Arrays.stream(ChoiceItemKey.values()).filter(k -> k.getGroup() == group).toList();
    }

    /** Every BRAND item with candidates "영역 i 문장 A/B/C", A selected; returns candidate IDs per sort order. */
    private List<long[]> brandBundles() {
        List<long[]> ids = new ArrayList<>();
        for (ChoiceItemKey key : keys(ChoiceItemGroup.BRAND)) {
            int i = key.getSortOrder();
            long[] c = bundle(key, "영역 " + i + " 문장 A", "영역 " + i + " 문장 B", "영역 " + i + " 문장 C");
            select(key, c[0]);
            ids.add(c);
        }
        return ids;
    }

    private List<Map<String, Object>> versions(ResultSource source) {
        return jdbc.queryForList("SELECT r.content_revision_id, r.revision_no, r.title, r.body, r.confirmed_at "
                + "FROM content_revision r JOIN content_document d ON d.content_document_id = r.content_document_id "
                + "WHERE d.result_source = ? ORDER BY r.revision_no", source.name());
    }

    private long checkpointVersion(CheckpointStage stage) {
        return jdbc.queryForObject("SELECT version FROM onboarding_checkpoint WHERE stage_key = ?", Long.class, stage.name());
    }

    private CheckpointResult acceptBuilt(CheckpointStage stage) {
        CheckpointResult built = checkpoints.build(1L, stage);
        return checkpoints.accept(1L, new CheckpointAcceptCommand(stage, checkpointVersion(stage), built.checkpoint().inputHash()));
    }

    private long insertProduct(String name, String material, String price, String createdAt) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, created_at, updated_at) VALUES (1, ?, ?, ?, ?, ?)",
                name, material, price, createdAt, createdAt);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private static ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    // --- D-CH-05 -----------------------------------------------------------------------------------------

    @Test void directionApprovalRecordsTheFirstDocumentOnceAndResendsAreSafe() {
        long[] ids = bundle(ChoiceItemKey.DIRECTION, "작은 기쁨을 전하는 공방", "b", "c");
        assertThat(apiError(() -> approve(ChoiceItemKey.DIRECTION)).code()).isEqualTo(ErrorCode.CHOICE_NOT_SELECTED);
        select(ChoiceItemKey.DIRECTION, ids[0]);
        long shown = version(ChoiceItemKey.DIRECTION);

        ChoiceItemResult first = approvals.approve(1L, new ApprovalCommand(ChoiceItemKey.DIRECTION, shown));
        assertThat(first.choiceItem().approved()).isTrue();
        assertThat(first.choiceItem().version()).isEqualTo(Long.toString(shown + 1));
        assertThat(first.results()).singleElement().satisfies(r -> {
            assertThat(r.resultSource()).isEqualTo("BRAND_FIRST_DOCUMENT");
            assertThat(r.documentType()).isEqualTo("BRAND_DOCUMENT");
            assertThat(r.title()).isEqualTo("새벽공방 첫 브랜드 문서");
            assertThat(r.body()).isEqualTo("작은 기쁨을 전하는 공방");
            assertThat(r.version()).isEqualTo(1);
        });

        var resend = apiError(() -> approvals.approve(1L, new ApprovalCommand(ChoiceItemKey.DIRECTION, shown)));
        assertThat(resend.code()).as("lost response resent with the old version").isEqualTo(ErrorCode.VERSION_CONFLICT);
        ChoiceItemResult repeat = approve(ChoiceItemKey.DIRECTION);
        assertThat(repeat.results()).as("already approved: 200 repeat").isEmpty();
        assertThat(version(ChoiceItemKey.DIRECTION)).isEqualTo(shown + 1);
        assertThat(versions(ResultSource.BRAND_FIRST_DOCUMENT)).hasSize(1);
    }

    /** ERD-32/39/40: group records on every whole-group approval; A → B → A is v3; same body adds nothing. */
    @Test void brandDocumentVersionsFollowTheWholeGroupAndOnlyTheirBody() {
        approvedDirection();
        List<long[]> brand = brandBundles();
        var early = apiError(() -> approve(ChoiceItemKey.BRAND_STORY));
        assertThat(early.code()).isEqualTo(ErrorCode.PREREQUISITE_NOT_READY);
        assertThat(early.details()).containsEntry("itemKey", "BRAND_MISSION");

        for (ChoiceItemKey key : keys(ChoiceItemGroup.BRAND)) {
            ChoiceItemResult result = approve(key);
            if (key == ChoiceItemKey.BRAND_VISUAL) {
                assertThat(result.results()).singleElement().satisfies(r -> {
                    assertThat(r.resultSource()).isEqualTo("BRAND_DOCUMENT");
                    assertThat(r.version()).isEqualTo(1);
                    assertThat(r.title()).isEqualTo("새벽공방 브랜드 문서");
                    assertThat(r.body()).startsWith("브랜드의 약속 (미션·비전·가치)\n영역 0 문장 A\n\n")
                            .endsWith("눈에 보이는 인상 (시각 방향)\n영역 6 문장 A");
                });
            } else {
                assertThat(result.results()).as(key + ": group not complete").isEmpty();
            }
        }
        Map<String, Object> v1 = versions(ResultSource.BRAND_DOCUMENT).getFirst();

        select(ChoiceItemKey.BRAND_STORY, brand.get(2)[1]);                     // B: approval released
        assertThat(approve(ChoiceItemKey.BRAND_STORY).results()).extracting(ResultVersionResponse::version).containsExactly(2);
        select(ChoiceItemKey.BRAND_STORY, brand.get(2)[0]);                     // back to A
        assertThat(approve(ChoiceItemKey.BRAND_STORY).results()).extracting(ResultVersionResponse::version).containsExactly(3);

        select(ChoiceItemKey.BRAND_STORY, brand.get(2)[1]);
        select(ChoiceItemKey.BRAND_STORY, brand.get(2)[0]);
        assertThat(approve(ChoiceItemKey.BRAND_STORY).results()).as("same body as v3: no new version").isEmpty();

        List<Map<String, Object>> all = versions(ResultSource.BRAND_DOCUMENT);
        assertThat(all).extracting(r -> r.get("revision_no")).containsExactly(1, 2, 3);
        assertThat(all.get(2).get("body")).isEqualTo(v1.get("body"));
        assertThat(all.get(1).get("body")).asString().contains("영역 2 문장 B");
        assertThat(all.getFirst()).as("v1 unchanged").isEqualTo(v1);
        assertThat(versions(ResultSource.BRAND_FIRST_DOCUMENT)).as("other source untouched").hasSize(1);
    }

    @Test void designSystemNeedsAReadyProductAndUsesCandidateTitles() {
        approvedDirection();
        brandBundles();
        for (ChoiceItemKey key : keys(ChoiceItemGroup.BRAND)) approve(key);
        for (ChoiceItemKey key : keys(ChoiceItemGroup.DESIGN)) {
            long[] c = bundle(key, "디자인 " + key.getSortOrder() + " 문장", "x", "y");
            select(key, c[0]);
        }
        var noProduct = apiError(() -> approve(ChoiceItemKey.DESIGN_PALETTE));
        assertThat(noProduct.details()).containsEntry("stage", "PRODUCTS");
        insertProduct("칠보 팔찌", "순동", "0", TS);
        assertThat(apiError(() -> approve(ChoiceItemKey.DESIGN_PALETTE)).details()).as("price must be > 0")
                .containsEntry("stage", "PRODUCTS");
        insertProduct("칠보 팔찌", "순동", "12000", TS);

        List<ResultVersionResponse> recorded = new ArrayList<>();
        for (ChoiceItemKey key : keys(ChoiceItemGroup.DESIGN)) recorded.addAll(approve(key).results());
        assertThat(recorded).singleElement().satisfies(r -> {
            assertThat(r.resultSource()).isEqualTo("DESIGN_SYSTEM");
            assertThat(r.documentType()).isEqualTo("DESIGN_ASSET");
            assertThat(r.title()).isEqualTo("새벽공방 디자인 자산");
            assertThat(r.body()).startsWith("컬러 팔레트 · 후보 0\n디자인 0 문장\n\n서체 조합 · 후보 0\n");
        });
    }

    @Test void aFailedResultRecordRollsTheApprovalBack() {
        long[] ids = bundle(ChoiceItemKey.DIRECTION, "작은 기쁨을 전하는 공방", "b", "c");
        select(ChoiceItemKey.DIRECTION, ids[0]);
        long before = version(ChoiceItemKey.DIRECTION);
        // A broken result document (no version) makes the record fail inside the approval transaction.
        jdbc.update("INSERT INTO content_document (creator_profile_id, document_type, result_source, created_at, updated_at) "
                + "VALUES (1, 'BRAND_DOCUMENT', 'BRAND_FIRST_DOCUMENT', ?, ?)", TS, TS);
        assertThat(catchThrowable(() -> approve(ChoiceItemKey.DIRECTION))).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT approved_at IS NULL FROM choice_item WHERE item_key = 'DIRECTION'", Boolean.class))
                .as("approval rolled back").isTrue();
        assertThat(version(ChoiceItemKey.DIRECTION)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_revision", Integer.class)).isZero();
    }

    /** Two tabs approve the same item with the same version: one approval, one 409, one result version. */
    @Test void concurrentApprovalsOfOneItemRecordOnce() throws Exception {
        long[] ids = bundle(ChoiceItemKey.DIRECTION, "작은 기쁨을 전하는 공방", "b", "c");
        select(ChoiceItemKey.DIRECTION, ids[0]);
        long shown = version(ChoiceItemKey.DIRECTION);
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            List<Future<Object>> calls = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                Callable<Object> call = () -> {
                    start.await();
                    try {
                        return approvals.approve(1L, new ApprovalCommand(ChoiceItemKey.DIRECTION, shown));
                    } catch (ApiException e) {
                        return e.code();
                    }
                };
                calls.add(pool.submit(call));
            }
            start.countDown();
            List<Object> outcomes = new ArrayList<>();
            for (Future<Object> call : calls) outcomes.add(call.get(20, TimeUnit.SECONDS));
            assertThat(outcomes).filteredOn(o -> o instanceof ChoiceItemResult).hasSize(1);
            assertThat(outcomes).filteredOn(o -> o == ErrorCode.VERSION_CONFLICT).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(versions(ResultSource.BRAND_FIRST_DOCUMENT)).hasSize(1);
    }

    // --- D-CP-01 / D-CP-02 -------------------------------------------------------------------------------

    @Test void aboutSummaryBuildAcceptRepeatAndInputChange() {
        CheckpointResult built = checkpoints.build(1L, CheckpointStage.ABOUT);
        assertThat(built.result()).isNull();
        assertThat(built.checkpoint().status()).isEqualTo("READY");
        assertThat(built.checkpoint().sections().getFirst().body()).startsWith("작가님: 예시 작가\n작업 분야: 도자");
        String hash = built.checkpoint().inputHash();
        assertThat(checkpoints.build(1L, CheckpointStage.ABOUT).checkpoint().version()).as("same inputs: no-op")
                .isEqualTo(built.checkpoint().version());

        long shown = checkpointVersion(CheckpointStage.ABOUT);
        CheckpointResult accepted = checkpoints.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT, shown, hash));
        assertThat(accepted.checkpoint().status()).isEqualTo("ACCEPTED");
        assertThat(accepted.result().resultSource()).isEqualTo("CHECKPOINT_ABOUT");
        assertThat(accepted.result().title()).isEqualTo("작가님 소개 정리 문서");
        assertThat(accepted.result().body()).startsWith("작가님과 작업\n작가님: 예시 작가");
        assertThat(accepted.checkpoint().acceptedResultId()).isEqualTo(accepted.result().resultId());

        CheckpointResult repeat = checkpoints.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT, shown, hash));
        assertThat(repeat.result().resultId()).as("resend with the old version: 200, same version").isEqualTo(accepted.result().resultId());
        assertThat(versions(ResultSource.CHECKPOINT_ABOUT)).hasSize(1);

        jdbc.update("UPDATE creator_profile SET workshop_name = '노을공방' WHERE creator_profile_id = 1");
        var changed = apiError(() -> checkpoints.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT,
                checkpointVersion(CheckpointStage.ABOUT), hash)));
        assertThat(changed.code()).isEqualTo(ErrorCode.CHECKPOINT_INPUT_CHANGED);
        assertThat(changed.details().get("currentInputHash")).isNotEqualTo(hash);

        CheckpointResult rebuilt = checkpoints.build(1L, CheckpointStage.ABOUT);
        assertThat(rebuilt.checkpoint().status()).isEqualTo("READY");
        assertThat(rebuilt.checkpoint().acceptedResultId()).as("rebuilt summary must be accepted again").isNull();
        assertThat(rebuilt.checkpoint().inputHash()).isEqualTo(changed.details().get("currentInputHash"));
        CheckpointResult second = checkpoints.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT,
                checkpointVersion(CheckpointStage.ABOUT), rebuilt.checkpoint().inputHash()));
        assertThat(second.result().version()).isEqualTo(2);
        assertThat(versions(ResultSource.CHECKPOINT_ABOUT)).extracting(r -> r.get("body"))
                .satisfies(bodies -> assertThat(bodies.get(1)).asString().contains("공방·브랜드: 노을공방"))
                .satisfies(bodies -> assertThat(bodies.get(0)).asString().contains("공방·브랜드: 새벽공방"));
    }

    /** START: not ready before DIRECTION approval; a signature-only change reuses the previous version. */
    @Test void startSummaryIsIndependentAndReusesAnUnchangedBody() {
        var notReady = apiError(() -> checkpoints.build(1L, CheckpointStage.START));
        assertThat(notReady.code()).isEqualTo(ErrorCode.STAGE_NOT_READY);
        assertThat(notReady.details()).containsEntry("stageKey", "START");
        acceptBuilt(CheckpointStage.ABOUT);
        approvedDirection();
        jdbc.update("UPDATE story_answer SET answer_text = '처음 배운 날의 기억이에요' WHERE question_key = 'ORIGIN'");

        CheckpointResult first = acceptBuilt(CheckpointStage.START);
        assertThat(first.result().version()).isEqualTo(1);
        assertThat(first.result().body()).contains("시작한 계기: 처음 배운 날의 기억이에요")
                .contains("함께 고른 첫 방향\n작은 기쁨을 전하는 공방");

        // Detail text is in the signature but not in the summary text.
        jdbc.update("UPDATE story_answer SET detail_text = '보충 설명' WHERE question_key = 'ORIGIN'");
        CheckpointResult again = acceptBuilt(CheckpointStage.START);
        assertThat(again.result().resultId()).as("same body: the previous confirmed version").isEqualTo(first.result().resultId());
        assertThat(again.checkpoint().status()).isEqualTo("ACCEPTED");
        assertThat(versions(ResultSource.CHECKPOINT_START)).hasSize(1);
        assertThat(versions(ResultSource.CHECKPOINT_ABOUT)).as("other stage untouched").hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_document WHERE document_type = 'STAGE_SUMMARY'",
                Integer.class)).isEqualTo(2);
    }

    /** Decision: acceptance re-checks readiness the signature does not carry (DIRECTION approval). */
    @Test void acceptanceIsRefusedWhenTheStageIsNoLongerReady() {
        long[] direction = approvedDirection();
        CheckpointResult built = checkpoints.build(1L, CheckpointStage.START);
        select(ChoiceItemKey.DIRECTION, direction[2]);                           // same text, approval released
        var error = apiError(() -> checkpoints.accept(1L, new CheckpointAcceptCommand(CheckpointStage.START,
                checkpointVersion(CheckpointStage.START), built.checkpoint().inputHash())));
        assertThat(error.code()).isEqualTo(ErrorCode.STAGE_NOT_READY);
        assertThat(versions(ResultSource.CHECKPOINT_START)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT accepted_at IS NULL FROM onboarding_checkpoint WHERE stage_key = 'START'",
                Boolean.class)).isTrue();
    }

    @Test void productsSummaryUsesTheRepresentativeProductAndNeverLocksProducts() throws Exception {
        insertProduct(null, "흙", "5000", "2026-11-24 11:00:00.000000");
        long ready = insertProduct("칠보 팔찌", "순동", "1234567", "2026-11-24 11:30:00.000000");
        CheckpointResult accepted = acceptBuilt(CheckpointStage.PRODUCTS);
        assertThat(accepted.result().body()).startsWith("첫 상품\n칠보 팔찌 · 순동 · 1,234,567원\n\n")
                .endsWith("사진\n0장 등록했어요. 사진은 나중에 올려도 돼요.");

        LockAssertions.assertDoesNotBlock(tx, jdbc,
                () -> jdbc.queryForList("SELECT product_id FROM product WHERE product_id = ? FOR UPDATE", ready),
                () -> checkpoints.build(1L, CheckpointStage.PRODUCTS));

        jdbc.update("UPDATE product SET price = 990000 WHERE product_id = ?", ready);
        var changed = apiError(() -> checkpoints.accept(1L, new CheckpointAcceptCommand(CheckpointStage.PRODUCTS,
                checkpointVersion(CheckpointStage.PRODUCTS), accepted.checkpoint().inputHash())));
        assertThat(changed.code()).as("product changed after acceptance: re-check").isEqualTo(ErrorCode.CHECKPOINT_INPUT_CHANGED);
    }

    @Test void aFailedSummaryRecordRollsTheAcceptanceBack() {
        CheckpointResult built = checkpoints.build(1L, CheckpointStage.ABOUT);
        long before = checkpointVersion(CheckpointStage.ABOUT);
        jdbc.update("INSERT INTO content_document (creator_profile_id, document_type, result_source, created_at, updated_at) "
                + "VALUES (1, 'STAGE_SUMMARY', 'CHECKPOINT_ABOUT', ?, ?)", TS, TS);
        assertThat(catchThrowable(() -> checkpoints.accept(1L, new CheckpointAcceptCommand(CheckpointStage.ABOUT, before,
                built.checkpoint().inputHash())))).isInstanceOf(IllegalStateException.class);
        assertThat(checkpointVersion(CheckpointStage.ABOUT)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT accepted_at IS NULL FROM onboarding_checkpoint WHERE stage_key = 'ABOUT'",
                Boolean.class)).isTrue();
    }

    @Test void initializationAddsFiveSummariesOnceAndKeepsAcceptance() {
        acceptBuilt(CheckpointStage.ABOUT);
        var before = jdbc.queryForList("SELECT * FROM onboarding_checkpoint ORDER BY sort_order");
        assertThat(before).hasSize(5);
        initializer.afterSingletonsInstantiated();
        assertThat(jdbc.queryForList("SELECT * FROM onboarding_checkpoint ORDER BY sort_order")).isEqualTo(before);
    }

    // --- D-RS-01 -----------------------------------------------------------------------------------------

    @Test void resultListReReadsEveryConfirmedVersionInOrder() {
        acceptBuilt(CheckpointStage.ABOUT);
        approvedDirection();
        brandBundles();
        for (ChoiceItemKey key : keys(ChoiceItemGroup.BRAND)) approve(key);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, creation_idempotency_key, creation_request_hash, "
                + "created_at, updated_at) VALUES (1, 'PRINT', 'results-test-work-0001', REPEAT('b', 64), ?, ?)", TS, TS);

        var all = resultsQuery.list(1L, new ResultListQuery(0, 100, null, null));
        assertThat(all.items()).extracting(ResultVersionResponse::resultSource)
                .containsExactly("CHECKPOINT_ABOUT", "BRAND_FIRST_DOCUMENT", "BRAND_DOCUMENT");
        assertThat(all.totalElements()).as("work drafts are not results").isEqualTo("3");
        assertThat(resultsQuery.list(1L, new ResultListQuery(0, 100, DocumentType.BRAND_DOCUMENT, null)).items())
                .extracting(ResultVersionResponse::resultSource).containsExactly("BRAND_FIRST_DOCUMENT", "BRAND_DOCUMENT");
        assertThat(resultsQuery.list(1L, new ResultListQuery(0, 100, null, ResultSource.DESIGN_SYSTEM)).items()).isEmpty();
        assertThat(resultsQuery.list(1L, new ResultListQuery(0, 100, null, null))).as("re-read").isEqualTo(all);
    }
}
