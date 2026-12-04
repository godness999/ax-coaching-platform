package com.axcoaching.backend.onboarding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.onboarding.dto.ApprovalCommand;
import com.axcoaching.backend.onboarding.dto.CheckpointAcceptCommand;
import com.axcoaching.backend.onboarding.dto.CheckpointResponse;
import com.axcoaching.backend.onboarding.dto.ChoiceItemResponse;
import com.axcoaching.backend.onboarding.dto.OnboardingStateResponse;
import com.axcoaching.backend.onboarding.dto.SelectionCommand;
import com.axcoaching.backend.onboarding.dto.StoryAnswerPatchCommand;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import com.axcoaching.backend.product.dto.ProductPatchCommand;
import com.axcoaching.backend.product.dto.ProductResponse;
import com.axcoaching.backend.product.service.ProductService;
import com.axcoaching.backend.profile.dto.ProfilePatchCommand;
import com.axcoaching.backend.profile.service.CreatorProfileService;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.writing.dto.ResultHeadResponse;
import com.axcoaching.backend.writing.dto.ResultListQuery;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.writing.service.ResultQueryService;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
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
 * Isolated MySQL only. D-ON-01 through the real services and transactions: the new user's empty state, 503 for
 * missing or partial startup rows (never created by the read), the whole flow to {@code complete=true} with the
 * real write services (D-CH-03/05, D-CP-01/02), reopening after an answer, a profile and a representative-product
 * change, consistency with D-PF-01, D-RS-01 and the D-PD-04 response, that a read changes no row, and that it never
 * waits for writers' row locks. Candidate bundles are inserted with SQL (as in OnboardingResultsMysqlTest) with the
 * real current basis hash, so staleness is exact.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class OnboardingQueryServiceMysqlTest {
    private static final String TS = "2026-11-24 10:00:00.000000";
    private static final AtomicInteger KEYS = new AtomicInteger();
    /** Every table of the schema, for the no-change check. */
    private static final List<String> TABLES = List.of("creator_profile", "onboarding_progress", "story_answer",
            "ai_job", "choice_item", "choice_candidate", "onboarding_checkpoint", "product", "product_image",
            "product_image_original", "work_project", "content_document", "content_revision");

    @Autowired OnboardingQueryService query;
    @Autowired ChoiceItemService choices;
    @Autowired ChoiceApprovalService approvals;
    @Autowired CheckpointService checkpoints;
    @Autowired StoryAnswerService story;
    @Autowired CreatorProfileService profiles;
    @Autowired ProductService products;
    @Autowired ResultQueryService results;
    @Autowired ChoiceInputReader inputs;
    @Autowired OnboardingInitializer initializer;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ---- fixtures ----

    private long id(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private long version(ChoiceItemKey key) {
        return id("SELECT version FROM choice_item WHERE item_key = ?", key.name());
    }

    /** A current bundle (generation 1) with the real current basis hash, the first candidate selected. */
    private void selectedBundle(ChoiceItemKey key, String text) {
        String purpose = switch (key.getGroup()) {
            case DIRECTION -> "ONBOARDING_DIRECTION";
            case BRAND -> "BRAND_LAYER";
            case DESIGN -> "DESIGN_ITEM";
        };
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider, "
                + "model_name, status, started_at, finished_at, created_at, updated_at) VALUES (1, ?, ?, REPEAT('a', 64), '{}', "
                + "'depth-template-v1', 'mock', 'depth-template-v1', 'SUCCEEDED', ?, ?, ?, ?)",
                purpose, "query-test-job-" + KEYS.incrementAndGet(), TS, TS, TS, TS);
        long job = id("SELECT LAST_INSERT_ID()");
        long item = id("SELECT choice_item_id FROM choice_item WHERE item_key = ?", key.name());
        long first = 0;
        for (int no = 0; no < 3; no++) {
            String attributes = key == ChoiceItemKey.DESIGN_PALETTE ? "{\"swatches\": [\"#111111\", \"#EEEEEE\"]}" : null;
            jdbc.update("INSERT INTO choice_candidate (choice_item_id, generation_no, candidate_no, title, original_text, "
                    + "attributes, ai_job_id, created_at) VALUES (?, 1, ?, ?, ?, ?, ?, ?)",
                    item, no, "후보 " + no, no == 0 ? text : text + " 다른 안 " + no, attributes, job, TS);
            if (no == 0) first = id("SELECT LAST_INSERT_ID()");
        }
        String basis = tx.execute(status -> inputs.read(1L).inputs().basisHash(key));
        jdbc.update("UPDATE choice_item SET current_generation_no = 1, basis_hash = ? WHERE choice_item_id = ?", basis, item);
        choices.select(1L, new SelectionCommand(key, version(key), first));
    }

    private void approve(ChoiceItemKey key) {
        approvals.approve(1L, new ApprovalCommand(key, version(key)));
    }

    private void accept(CheckpointStage stage) {
        String hash = checkpoints.build(1L, stage).checkpoint().inputHash();
        long summaryVersion = id("SELECT version FROM onboarding_checkpoint WHERE stage_key = ?", stage.name());
        checkpoints.accept(1L, new CheckpointAcceptCommand(stage, summaryVersion, hash));
    }

    private long insertProduct(String name, String material, String price, String createdAt) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, created_at, updated_at) "
                + "VALUES (1, ?, ?, ?, ?, ?)", name, material, price, createdAt, createdAt);
        return id("SELECT LAST_INSERT_ID()");
    }

    private void insertImage(long productId, int sortOrder, String storageKey) {
        jdbc.update("INSERT INTO product_image (product_id, storage_key, original_filename, content_type, byte_size, "
                + "sort_order, cut_code, created_at, updated_at) VALUES (?, ?, 'front.png', 'image/png', 10, ?, 'FRONT', ?, ?)",
                productId, storageKey, sortOrder, TS, TS);
    }

    private static <T> PatchValue<T> keep() {
        return PatchValue.absent();
    }

    /** IDs of the two products: an earlier one without price and the representative (first basicReady). */
    private record Products(long draft, long representative) {}

    /** Profile, DIRECTION, 7 brand items, 2 products (one ready, with a photo), 5 design items, 5 summaries. */
    private Products completeEverything() {
        profiles.update(1L, new ProfilePatchCommand(0, PatchValue.supplied("예시 작가"), PatchValue.supplied("도자"),
                PatchValue.supplied("그릇"), keep(), PatchValue.supplied("새벽공방"), keep(), keep(), keep(), keep(),
                keep(), keep()));
        selectedBundle(ChoiceItemKey.DIRECTION, "작은 기쁨을 전하는 공방");
        approve(ChoiceItemKey.DIRECTION);
        for (ChoiceItemKey key : keys(ChoiceItemGroup.BRAND)) {
            selectedBundle(key, "브랜드 영역 " + key.getSortOrder() + " 문장");
            approve(key);
        }
        long draft = insertProduct("초안 상품", null, null, "2026-11-24 10:00:01.000000");
        long representative = insertProduct("유기 그릇", "놋쇠", "120000", "2026-11-24 10:00:02.000000");
        insertImage(representative, 0, "query/representative-front");
        for (ChoiceItemKey key : keys(ChoiceItemGroup.DESIGN)) {
            selectedBundle(key, "디자인 " + key.getSortOrder() + " 문장");
            approve(key);
        }
        for (CheckpointStage stage : CheckpointStage.values()) accept(stage);
        return new Products(draft, representative);
    }

    private static List<ChoiceItemKey> keys(ChoiceItemGroup group) {
        return Arrays.stream(ChoiceItemKey.values()).filter(k -> k.getGroup() == group).toList();
    }

    private Map<String, List<Map<String, Object>>> snapshot() {
        var all = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (String table : TABLES) all.put(table, jdbc.queryForList("SELECT * FROM " + table));
        return all;
    }

    private static ChoiceItemResponse item(OnboardingStateResponse state, ChoiceItemKey key) {
        return state.choiceItems().get(key.ordinal());
    }

    private static CheckpointResponse summary(OnboardingStateResponse state, CheckpointStage stage) {
        return state.checkpoints().get(stage.ordinal());
    }

    private static void assertBlocked(OnboardingStateResponse state, CheckpointStage stage, String reason) {
        assertThat(state.status().complete()).isFalse();
        assertThat(state.status().firstBlocked().stageKey()).isEqualTo(stage.name());
        assertThat(state.status().firstBlocked().reason()).isEqualTo(reason);
    }

    private void assertInitializationRequired() {
        assertThat(catchThrowable(() -> query.read(1L))).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED));
    }

    // ---- tests ----

    /** New user: startup rows only → empty state, ABOUT NOT_READY; reading twice changes no row. */
    @Test void newUserReadsTheEmptyStateAndChangesNothing() {
        var before = snapshot();
        OnboardingStateResponse state = query.read(1L);
        OnboardingStateResponse again = query.read(1L);

        assertThat(state.progress().lastQuestionPath()).isNull();
        assertThat(state.storyAnswers()).hasSize(5).allSatisfy(a -> assertThat(a.answerText()).isNull());
        assertThat(state.choiceItems()).hasSize(13).allSatisfy(i -> assertThat(i.candidates()).isEmpty());
        assertThat(state.checkpoints()).extracting(CheckpointResponse::status).containsOnly("NOT_BUILT");
        assertThat(state.products()).isEmpty();
        assertThat(state.primaryProductId()).isNull();
        assertThat(state.resultHeads()).isEmpty();
        assertBlocked(state, CheckpointStage.ABOUT, "NOT_READY");
        assertThat(again).isEqualTo(state);
        assertThat(snapshot()).as("GET changes nothing").isEqualTo(before);
    }

    /** Missing or partial startup rows: 503 every time, and the read never adds the missing rows. */
    @Test void missingStartupRowsAre503AndStayMissing() {
        IsolatedRows.deleteOnboarding(jdbc);
        assertInitializationRequired();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM onboarding_progress", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM choice_item", Integer.class)).isZero();

        for (String delete : List.of("DELETE FROM story_answer WHERE question_key = 'MONTHLY_GOAL'",
                "DELETE FROM choice_item WHERE item_key = 'DESIGN_STYLE'",
                "DELETE FROM onboarding_checkpoint WHERE stage_key = 'DESIGN'")) {
            resetToStartupRows();
            jdbc.update(delete);
            var before = snapshot();
            assertInitializationRequired();
            assertThat(snapshot()).as(delete).isEqualTo(before);
        }
    }

    /** The whole flow reaches complete=true; every part matches the other read and write APIs. */
    @Test void completedFlowReadsCompleteAndAgreesWithTheOtherApis() {
        Products ids = completeEverything();
        var before = snapshot();
        OnboardingStateResponse state = query.read(1L);
        assertThat(snapshot()).isEqualTo(before);

        assertThat(state.status().complete()).isTrue();
        assertThat(state.status().firstBlocked()).isNull();
        assertThat(state.status().stages()).allSatisfy(s -> {
            assertThat(s.ready()).isTrue();
            assertThat(s.checkpointStatus()).isEqualTo("ACCEPTED");
        });
        assertThat(state.choiceItems()).allSatisfy(i -> {
            assertThat(i.approved()).isTrue();
            assertThat(i.candidates()).hasSize(3);
            assertThat(i.candidatesStale()).as(i.itemKey()).isFalse();
        });
        assertThat(state.profile()).as("same as D-PF-01").isEqualTo(profiles.get(1L));

        // Products: creation order, representative = first basicReady, photo mapped like the write responses.
        assertThat(state.products()).extracting(ProductResponse::productId)
                .containsExactly(String.valueOf(ids.draft()), String.valueOf(ids.representative()));
        assertThat(state.primaryProductId()).isEqualTo(String.valueOf(ids.representative()));
        ProductResponse representative = state.products().get(1);
        assertThat(representative.images()).singleElement().satisfies(image ->
                assertThat(image.imageUrl()).isEqualTo("/api/products/" + ids.representative() + "/images/"
                        + image.productImageId() + "/file"));
        assertThat(representative.primaryImageId()).isEqualTo(representative.images().getFirst().productImageId());

        // Result heads: one per recorded source, each the latest D-RS-01 version of that source.
        List<ResultVersionResponse> versions = results.list(1L, new ResultListQuery(0, 100, null, null)).items();
        Map<String, ResultVersionResponse> latest = versions.stream().collect(Collectors.toMap(
                ResultVersionResponse::resultSource, v -> v, (a, b) -> a.version() >= b.version() ? a : b));
        assertThat(state.resultHeads()).extracting(ResultHeadResponse::resultSource).containsExactly(
                "BRAND_FIRST_DOCUMENT", "BRAND_DOCUMENT", "DESIGN_SYSTEM", "CHECKPOINT_ABOUT", "CHECKPOINT_START",
                "CHECKPOINT_BRAND", "CHECKPOINT_PRODUCTS", "CHECKPOINT_DESIGN");
        assertThat(state.resultHeads()).allSatisfy(head -> {
            ResultVersionResponse v = latest.get(head.resultSource());
            assertThat(head.latestResultId()).isEqualTo(v.resultId());
            assertThat(head.latestVersion()).isEqualTo(v.version());
            assertThat(head.confirmedAt()).isEqualTo(v.confirmedAt());
            assertThat(head.documentType()).isEqualTo(v.documentType());
        });
        assertThat(summary(state, CheckpointStage.ABOUT).acceptedResultId())
                .isEqualTo(latest.get("CHECKPOINT_ABOUT").resultId());
    }

    /** Answer changed after completion: DIRECTION released, START reopens, staleness shows, other stages and results stay. */
    @Test void answerChangeAfterCompletionReopensStartAndKeepsEverythingElse() {
        completeEverything();
        OnboardingStateResponse complete = query.read(1L);
        long answerVersion = id("SELECT version FROM story_answer WHERE question_key = 'ORIGIN'");

        story.patch(1L, new StoryAnswerPatchCommand(StoryQuestionKey.ORIGIN, answerVersion,
                PatchValue.supplied("처음 흙을 만진 날이에요"), keep(), keep()));
        OnboardingStateResponse changed = query.read(1L);

        assertBlocked(changed, CheckpointStage.START, "NOT_READY");
        assertThat(item(changed, ChoiceItemKey.DIRECTION).approved()).isFalse();
        assertThat(item(changed, ChoiceItemKey.DIRECTION).text()).as("selection and text kept")
                .isEqualTo(item(complete, ChoiceItemKey.DIRECTION).text());
        assertThat(item(changed, ChoiceItemKey.DIRECTION).candidatesStale()).isTrue();
        assertThat(item(changed, ChoiceItemKey.BRAND_STORY).candidatesStale()).as("basis uses ORIGIN").isTrue();
        assertThat(item(changed, ChoiceItemKey.BRAND_MISSION).candidatesStale()).as("basis without ORIGIN").isFalse();
        assertThat(summary(changed, CheckpointStage.START).status()).isEqualTo("NEEDS_RECHECK");
        for (CheckpointStage stage : List.of(CheckpointStage.ABOUT, CheckpointStage.BRAND, CheckpointStage.PRODUCTS,
                CheckpointStage.DESIGN)) {
            assertThat(summary(changed, stage).status()).as(stage.name()).isEqualTo("ACCEPTED");
        }
        assertThat(keys(ChoiceItemGroup.BRAND).stream().map(k -> item(changed, k).approved())).containsOnly(true);
        assertThat(changed.resultHeads()).as("result versions are kept").isEqualTo(complete.resultHeads());
        assertThat(changed.storyAnswers().getFirst().valid()).isTrue();
    }

    /** Profile change: ABOUT needs a recheck; candidates built on the workshop name become stale. */
    @Test void profileChangeReopensAboutAndMarksWorkshopNameCandidatesStale() {
        completeEverything();
        long profileVersion = id("SELECT version FROM creator_profile WHERE creator_profile_id = 1");
        profiles.update(1L, new ProfilePatchCommand(profileVersion, keep(), keep(), keep(), keep(),
                PatchValue.supplied("해질녘공방"), keep(), keep(), keep(), keep(), keep(), keep()));
        OnboardingStateResponse state = query.read(1L);

        assertBlocked(state, CheckpointStage.ABOUT, "NOT_ACCEPTED");
        assertThat(summary(state, CheckpointStage.ABOUT).status()).isEqualTo("NEEDS_RECHECK");
        assertThat(item(state, ChoiceItemKey.DIRECTION).candidatesStale()).isTrue();
        assertThat(item(state, ChoiceItemKey.DESIGN_LOGO).candidatesStale()).isTrue();
        assertThat(item(state, ChoiceItemKey.DESIGN_PALETTE).candidatesStale()).isFalse();
        assertThat(item(state, ChoiceItemKey.DIRECTION).approved()).as("profile change releases nothing").isTrue();
        assertThat(state.profile()).isEqualTo(profiles.get(1L));
    }

    /**
     * Only the representative product reopens PRODUCTS (the same product the summary signature used), and the
     * product in D-ON-01 equals the D-PD-04 write response.
     */
    @Test void representativeProductChangeReopensProductsAndMatchesTheWriteResponse() {
        Products ids = completeEverything();
        long draftVersion = id("SELECT version FROM product WHERE product_id = ?", ids.draft());
        ProductResponse draft = products.update(1L, ids.draft(), new ProductPatchCommand(draftVersion, keep(), keep(), keep(),
                keep(), keep(), PatchValue.supplied("아직 준비 중")));
        OnboardingStateResponse afterDraft = query.read(1L);
        assertThat(afterDraft.status().complete()).as("a non-representative product is not in the signature").isTrue();
        assertThat(afterDraft.products().getFirst()).isEqualTo(draft);

        long repVersion = id("SELECT version FROM product WHERE product_id = ?", ids.representative());
        ProductResponse rep = products.update(1L, ids.representative(), new ProductPatchCommand(repVersion, keep(), keep(),
                PatchValue.supplied(new BigDecimal("130000")), keep(), keep(), keep()));
        OnboardingStateResponse afterRep = query.read(1L);
        assertBlocked(afterRep, CheckpointStage.PRODUCTS, "NOT_ACCEPTED");
        assertThat(summary(afterRep, CheckpointStage.PRODUCTS).status()).isEqualTo("NEEDS_RECHECK");
        assertThat(afterRep.products().get(1)).as("same as the D-PD-04 response").isEqualTo(rep);
        assertThat(afterRep.primaryProductId()).isEqualTo(String.valueOf(ids.representative()));

        // Accept again, then a photo file swapped under the same file name still reopens it (storage key in signature).
        accept(CheckpointStage.PRODUCTS);
        assertThat(query.read(1L).status().complete()).isTrue();
        jdbc.update("UPDATE product_image SET storage_key = 'query/representative-front-v2' WHERE product_id = ?",
                ids.representative());
        assertThat(summary(query.read(1L), CheckpointStage.PRODUCTS).status()).isEqualTo("NEEDS_RECHECK");
    }

    /** The read takes no locks: it completes while another transaction holds every row of every table. */
    @Test void readNeverWaitsForWritersRowLocks() throws Exception {
        completeEverything();
        LockAssertions.assertDoesNotBlock(tx, jdbc,
                () -> TABLES.forEach(table -> jdbc.queryForList("SELECT * FROM " + table + " FOR UPDATE")),
                () -> assertThat(query.read(1L).status().complete()).isTrue());
    }
}
