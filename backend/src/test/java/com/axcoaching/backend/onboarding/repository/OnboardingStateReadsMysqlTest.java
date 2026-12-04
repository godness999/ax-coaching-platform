package com.axcoaching.backend.onboarding.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.OnboardingCheckpoint;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.repository.ProductImageRepository;
import com.axcoaching.backend.product.repository.ProductPhoto;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.writing.entity.DocumentType;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ResultHeadRow;
import com.axcoaching.backend.writing.service.ResultRecorder;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * Isolated MySQL only. The D-ON-01 reads added for the whole-onboarding query (API 6.1): every item in API
 * order, every current candidate bundle in one query, the stage summaries in stage order, every product's
 * current photos in one query, and the latest confirmed version per result source. Checks order, filtering
 * (current bundle / current photo / confirmed pointer only), no lazy association loading, that the reads never
 * create or change rows (startup rows missing → empty, the caller reports 503), and that they take no locks.
 * The reused reads (profile, root, answers, products, group selections) already have their own tests.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class OnboardingStateReadsMysqlTest {
    private static final String TS = "2026-11-24 07:00:00.000000";
    private static final Instant T1 = Instant.parse("2026-11-24T07:00:01.123456Z");
    private static final Instant T2 = Instant.parse("2026-11-24T07:00:02Z");
    private static final Instant T3 = Instant.parse("2026-11-24T07:00:03Z");
    /** Every table D-ON-01 reads (API 6.1), for the no-change and no-lock checks. */
    private static final List<String> READ_TABLES = List.of("creator_profile", "onboarding_progress", "story_answer",
            "choice_item", "choice_candidate", "onboarding_checkpoint", "product", "product_image",
            "content_document", "content_revision");

    @Autowired ChoiceItemRepository items;
    @Autowired ChoiceCandidateRepository candidates;
    @Autowired OnboardingCheckpointRepository checkpoints;
    @Autowired OnboardingProgressRepository progress;
    @Autowired StoryAnswerRepository answers;
    @Autowired CreatorProfileRepository profiles;
    @Autowired ProductRepository products;
    @Autowired ProductImageRepository images;
    @Autowired ContentDocumentRepository documents;
    @Autowired ResultRecorder recorder;
    @Autowired OnboardingInitializer initializer;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManagerFactory emf;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ---- fixtures ----

    private long id(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private long itemId(ChoiceItemKey key) {
        return id("SELECT choice_item_id FROM choice_item WHERE creator_profile_id = 1 AND item_key = ?", key.name());
    }

    private long insertJob(String key) {
        // V12: 작업 소유 프로필(NOT NULL FK). 이 시험 자료는 프로필 1 소유다(AUTH-FINAL).
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, "
                + "provider, model_name, status, created_at, updated_at) VALUES (1, 'BRAND_LAYER', ?, REPEAT('a', 64), "
                + "'{}', 'depth-template-v1', 'mock', 'depth-template-v1', 'PENDING', ?, ?)", key, TS, TS);
        return id("SELECT LAST_INSERT_ID()");
    }

    /** Inserts candidates 2, 1, 0 (reverse order: the read must order by candidate_no, not by ID). */
    private long[] insertBundle(long itemId, int generationNo, String jobKey) {
        long job = insertJob(jobKey);
        long[] ids = new long[3];
        for (int no = 2; no >= 0; no--) {
            jdbc.update("INSERT INTO choice_candidate (choice_item_id, generation_no, candidate_no, title, "
                    + "original_text, ai_job_id, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    itemId, generationNo, no, "후보 " + no, "묶음 " + generationNo + " 문장 " + no, job, TS);
            ids[no] = id("SELECT LAST_INSERT_ID()");
        }
        return ids;
    }

    private void makeCurrent(long itemId, int generationNo) {
        jdbc.update("UPDATE choice_item SET current_generation_no = ?, basis_hash = REPEAT('b', 64) "
                + "WHERE choice_item_id = ?", generationNo, itemId);
    }

    private long insertProduct(String name, String createdAt) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, created_at, updated_at) VALUES (1, ?, ?, ?)",
                name, createdAt, TS);
        return id("SELECT LAST_INSERT_ID()");
    }

    private long insertImage(long productId, int sortOrder, String storageKey) {
        jdbc.update("INSERT INTO product_image (product_id, storage_key, original_filename, content_type, byte_size, "
                + "sort_order, cut_code, created_at, updated_at) VALUES (?, ?, ?, 'image/png', 10, ?, 'FRONT', ?, ?)",
                productId, storageKey, storageKey + ".png", sortOrder, TS, TS);
        return id("SELECT LAST_INSERT_ID()");
    }

    private long record(ResultSource source, String body, Instant at) {
        Long revisionId = tx.execute(status ->
                recorder.recordComposed(1L, source, "우리 공방 결과", body, "result-v1", at).revisionId());
        assertThat(revisionId).isNotNull();
        return revisionId;
    }

    /** Every row of every read table, to prove that reads change nothing. */
    private Map<String, List<Map<String, Object>>> snapshot() {
        var all = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (String table : READ_TABLES) all.put(table, jdbc.queryForList("SELECT * FROM " + table));
        return all;
    }

    /** All D-ON-01 reads, new and reused, in the order the service will call them (no locks anywhere). */
    private void readEverything() {
        progress.findByProfileId(1L);
        profiles.findById(1L);
        answers.findByProfileOrderBySortOrder(1L);
        items.findAllByProfileInDisplayOrder(1L);
        candidates.findCurrentBundlesByProfile(1L);
        checkpoints.findAllByProfileInStageOrder(1L);
        products.findAllByCreatorProfileIdInCreationOrder(1L);
        images.findCurrentPhotosByCreatorProfileId(1L);
        documents.findResultHeads(1L);
    }

    // ---- tests ----

    /** New user: only startup rows → 13 items and 5 summaries in API order, everything else empty, no writes. */
    @Test void startupRowsReadAsTheEmptyStateInApiOrderWithoutChangingRows() {
        var before = snapshot();
        tx.executeWithoutResult(status -> {
            assertThat(items.findAllByProfileInDisplayOrder(1L)).extracting(ChoiceItem::getItemKey)
                    .as("DIRECTION, BRAND 0~6, DESIGN 0~4 (not the alphabetical group order)")
                    .containsExactly(ChoiceItemKey.values());
            assertThat(checkpoints.findAllByProfileInStageOrder(1L)).extracting(OnboardingCheckpoint::getStageKey)
                    .containsExactly(CheckpointStage.values());
            assertThat(candidates.findCurrentBundlesByProfile(1L)).isEmpty();
            assertThat(images.findCurrentPhotosByCreatorProfileId(1L)).isEmpty();
            assertThat(documents.findResultHeads(1L)).isEmpty();
        });
        assertThat(snapshot()).as("reads change nothing").isEqualTo(before);
    }

    /** Missing startup rows read as fewer rows (the caller reports 503); a read never creates them. */
    @Test void missingStartupRowsStayMissingAfterReading() {
        IsolatedRows.deleteOnboarding(jdbc);
        tx.executeWithoutResult(status -> {
            assertThat(progress.findByProfileId(1L)).isEmpty();
            assertThat(answers.findByProfileOrderBySortOrder(1L)).isEmpty();
            assertThat(items.findAllByProfileInDisplayOrder(1L)).isEmpty();
            assertThat(checkpoints.findAllByProfileInStageOrder(1L)).isEmpty();
            readEverything();
        });
        for (String table : List.of("onboarding_progress", "story_answer", "choice_item", "onboarding_checkpoint")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class)).as(table).isZero();
        }
        // A partially initialized group is visible as a short list, never padded.
        initializer.afterSingletonsInstantiated();
        jdbc.update("DELETE FROM choice_item WHERE item_key = 'DESIGN_STYLE'");
        jdbc.update("DELETE FROM onboarding_checkpoint WHERE stage_key = 'DESIGN'");
        tx.executeWithoutResult(status -> {
            assertThat(items.findAllByProfileInDisplayOrder(1L)).hasSize(12);
            assertThat(checkpoints.findAllByProfileInStageOrder(1L)).hasSize(4);
        });
    }

    /** Only each item's current bundle, one query, item then candidate order, item ID per row, item not loaded. */
    @Test void currentBundlesOfEveryItemComeFromOneQuery() {
        long story = itemId(ChoiceItemKey.BRAND_STORY);
        long direction = itemId(ChoiceItemKey.DIRECTION);
        long logo = itemId(ChoiceItemKey.DESIGN_LOGO);
        long[] storyPast = insertBundle(story, 1, "state-reads-job-0001");
        long[] storyCurrent = insertBundle(story, 2, "state-reads-job-0002");
        long[] directionCurrent = insertBundle(direction, 1, "state-reads-job-0003");
        long[] logoPast = insertBundle(logo, 1, "state-reads-job-0004");
        makeCurrent(story, 2);
        makeCurrent(direction, 1);
        // DESIGN_LOGO keeps its stored bundle but has no current bundle pointer: nothing is served for it.
        jdbc.update("UPDATE choice_candidate SET edited_text = '', edited_at = ? WHERE choice_candidate_id = ?",
                TS, storyCurrent[1]);
        jdbc.update("UPDATE choice_candidate SET edited_text = '지난 편집', edited_at = ? WHERE choice_candidate_id = ?",
                TS, storyPast[0]);

        var before = snapshot();
        tx.executeWithoutResult(status -> {
            List<ItemCandidate> rows = candidates.findCurrentBundlesByProfile(1L);
            var expected = new java.util.ArrayList<Long>();
            for (long[] bundle : direction < story
                    ? List.of(directionCurrent, storyCurrent) : List.of(storyCurrent, directionCurrent)) {
                for (long candidateId : bundle) expected.add(candidateId);
            }
            assertThat(rows).extracting(row -> row.candidate().getChoiceCandidateId()).containsExactlyElementsOf(expected);
            assertThat(rows).allSatisfy(row -> {
                assertThat(row.choiceItemId()).isIn(story, direction);
                assertThat(emf.getPersistenceUnitUtil().isLoaded(row.candidate(), "choiceItem"))
                        .as("item joined, not fetched").isFalse();
            });
            assertThat(rows).filteredOn(row -> row.choiceItemId() == story)
                    .extracting(row -> row.candidate().getGenerationNo()).containsOnly(2);
            assertThat(rows).extracting(row -> row.candidate().getChoiceCandidateId())
                    .as("earlier bundles and an unpointed bundle are kept but not served")
                    .doesNotContain(storyPast[0], storyPast[1], storyPast[2], logoPast[0], logoPast[1], logoPast[2]);
            assertThat(rows).filteredOn(row -> row.candidate().getChoiceCandidateId() == storyCurrent[1])
                    .singleElement().satisfies(row -> assertThat(row.candidate().getEditedText())
                            .as("an emptied edit stays \"\"").isEmpty());
        });
        assertThat(snapshot()).isEqualTo(before);
    }

    /** Current photos of every product: product creation order, then sort order; originals never listed. */
    @Test void currentPhotosOfEveryProductComeFromOneQueryInProductThenSlotOrder() {
        long late = insertProduct("늦게 만든 상품", "2026-11-24 07:00:03.000000");
        long early1 = insertProduct("먼저 만든 상품 1", "2026-11-24 07:00:01.000000");
        long early2 = insertProduct("먼저 만든 상품 2", "2026-11-24 07:00:01.000000");
        long empty = insertProduct("사진 없는 상품", "2026-11-24 07:00:02.000000");
        long late1 = insertImage(late, 1, "reads/late-1");
        long late0 = insertImage(late, 0, "reads/late-0");
        long e2b = insertImage(early2, 5, "reads/early2-5");
        long e2a = insertImage(early2, 2, "reads/early2-2");
        long e1 = insertImage(early1, 0, "reads/early1-0");
        jdbc.update("INSERT INTO product_image_original (product_image_id, storage_key, original_filename, content_type, "
                + "byte_size, uploaded_at, created_at) VALUES (?, 'reads/replaced', 'replaced.png', 'image/png', 20, ?, ?)",
                e1, TS, TS);

        var before = snapshot();
        tx.executeWithoutResult(status -> {
            List<ProductPhoto> rows = images.findCurrentPhotosByCreatorProfileId(1L);
            assertThat(rows).extracting(row -> row.image().getProductImageId())
                    .containsExactly(e1, e2a, e2b, late0, late1);
            assertThat(rows).extracting(ProductPhoto::productId)
                    .containsExactly(early1, early2, early2, late, late)
                    .as("a product without photos contributes nothing").doesNotContain(empty);
            assertThat(rows).allSatisfy(row -> assertThat(emf.getPersistenceUnitUtil().isLoaded(row.image(), "product"))
                    .as("product joined, not fetched").isFalse());
            assertThat(rows).extracting(row -> row.image().storedFile().storageKey())
                    .as("current slot only").doesNotContain("reads/replaced");
            assertThat(products.findAllByCreatorProfileIdInCreationOrder(1L)).extracting(p -> p.getProductId())
                    .as("same product order as the reused product read").containsExactly(early1, early2, empty, late);
        });
        assertThat(snapshot()).isEqualTo(before);
    }

    /**
     * One head per recorded source, in source code order, naming the confirmed pointer's version (not the
     * highest number); product texts and sources without a record are absent.
     */
    @Test void resultHeadsNameTheConfirmedVersionPerSourceInCodeOrder() {
        long about = record(ResultSource.CHECKPOINT_ABOUT, "작가 정리", T1);
        record(ResultSource.BRAND_FIRST_DOCUMENT, "A", T1);
        record(ResultSource.BRAND_FIRST_DOCUMENT, "B", T2);
        long firstV3 = record(ResultSource.BRAND_FIRST_DOCUMENT, "A", T3);
        long design = record(ResultSource.DESIGN_SYSTEM, "디자인", T2);
        long brand = record(ResultSource.BRAND_DOCUMENT, "브랜드", T2);
        assertThat(record(ResultSource.BRAND_DOCUMENT, "브랜드", T3)).as("same body reuses v1").isEqualTo(brand);

        // A product text with a confirmed pointer is not an onboarding result.
        long product = insertProduct("상품", TS);
        jdbc.update("INSERT INTO content_document (creator_profile_id, product_id, document_type, created_at, updated_at) "
                + "VALUES (1, ?, 'PRODUCT_DESCRIPTION', ?, ?)", product, TS, TS);
        long productText = id("SELECT LAST_INSERT_ID()");
        jdbc.update("INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, "
                + "confirmed_at, created_at) VALUES (?, 1, '상품 글', '상품 글', 'MANUAL_EDIT', ?, ?)", productText, TS, TS);
        long productRevision = id("SELECT LAST_INSERT_ID()");
        jdbc.update("UPDATE content_document SET current_revision_id = ?, confirmed_revision_id = ? "
                + "WHERE content_document_id = ?", productRevision, productRevision, productText);

        var before = snapshot();
        tx.executeWithoutResult(status -> {
            List<ResultHeadRow> heads = documents.findResultHeads(1L);
            assertThat(heads).extracting(ResultHeadRow::resultSource).containsExactly(
                    ResultSource.BRAND_FIRST_DOCUMENT, ResultSource.BRAND_DOCUMENT, ResultSource.DESIGN_SYSTEM,
                    ResultSource.CHECKPOINT_ABOUT);
            assertThat(heads).extracting(ResultHeadRow::revisionId).containsExactly(firstV3, brand, design, about);
            assertThat(heads).extracting(ResultHeadRow::revisionNo).containsExactly(3, 1, 1, 1);
            assertThat(heads).extracting(ResultHeadRow::documentType).containsExactly(DocumentType.BRAND_DOCUMENT,
                    DocumentType.BRAND_DOCUMENT, DocumentType.DESIGN_ASSET, DocumentType.STAGE_SUMMARY);
            assertThat(heads.getFirst().confirmedAt()).isEqualTo(T3);
            assertThat(heads.get(3).confirmedAt()).as("microsecond precision kept").isEqualTo(T1);
            assertThat(heads).extracting(ResultHeadRow::revisionId).doesNotContain(productRevision);
        });
        assertThat(snapshot()).isEqualTo(before);

        // The head follows the confirmed pointer even when it is not the highest version number.
        long firstDocument = id("SELECT content_document_id FROM content_document WHERE result_source = 'BRAND_FIRST_DOCUMENT'");
        long firstV1 = id("SELECT content_revision_id FROM content_revision WHERE content_document_id = ? AND revision_no = 1",
                firstDocument);
        jdbc.update("UPDATE content_document SET current_revision_id = ?, confirmed_revision_id = ? "
                + "WHERE content_document_id = ?", firstV1, firstV1, firstDocument);
        tx.executeWithoutResult(status -> assertThat(documents.findResultHeads(1L).getFirst())
                .satisfies(head -> {
                    assertThat(head.revisionId()).isEqualTo(firstV1);
                    assertThat(head.revisionNo()).isEqualTo(1);
                    assertThat(head.confirmedAt()).isEqualTo(T1);
                }));
    }

    /** D-ON-01 takes no locks: every read completes while another transaction holds every row of every read table. */
    @Test void readsDoNotWaitForRowLocksHeldByWriters() throws Exception {
        long story = itemId(ChoiceItemKey.BRAND_STORY);
        insertBundle(story, 1, "state-reads-job-0005");
        makeCurrent(story, 1);
        insertImage(insertProduct("상품", TS), 0, "reads/locked");
        record(ResultSource.CHECKPOINT_ABOUT, "작가 정리", T1);

        LockAssertions.assertDoesNotBlock(tx, jdbc,
                () -> READ_TABLES.forEach(table -> jdbc.queryForList("SELECT * FROM " + table + " FOR UPDATE")),
                this::readEverything);
        // Control: the same competitor would block on a locking read of a held row.
        LockAssertions.assertBlocks(tx, jdbc,
                () -> jdbc.queryForList("SELECT * FROM onboarding_progress FOR UPDATE"),
                () -> progress.findByProfileIdForUpdate(1L));
    }
}
