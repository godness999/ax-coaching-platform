package com.axcoaching.backend.writing.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.ResultRecorder;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W1-1-2: the product description queries of {@link ContentDocumentRepository} and the work share lock of
 * {@link WorkProjectRepository} against the isolated {@code ax_coaching_isolated_test} schema only (API B13.4,
 * B13.8; ERD 4.9). There is no service yet, so this checks the repository contract: which rows a query
 * matches, the SQL Hibernate sends (Hibernate's SQL log is captured), which rows a lock takes and which
 * transactions wait. Results are used after the repository transaction ended (open-in-view is off).
 * Lock tests use {@link LockAssertions}: a 1 s lock wait timeout for the competitor, bounded latches, no
 * sleeping. Not covered here (needs the services): EP-WR-12 end to end, concurrent requests through HTTP,
 * and interleaving with {@link ResultRecorder} inside the onboarding root lock.
 */
@SpringBootTest(properties = "logging.level.org.hibernate.SQL=DEBUG")
@Tag("mysql")
@ExtendWith(OutputCaptureExtension.class)
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionRepositoryMysqlTest {
    private static final long PROFILE = CreatorProfile.SINGLETON_ID;
    private static final Instant T0 = Instant.parse("2026-11-26T03:00:00.123456Z");
    private static final String STAMP = "2026-11-26 00:00:00.000000";

    @Autowired ContentDocumentRepository documents;
    @Autowired WorkProjectRepository works;
    @Autowired ProductRepository products;
    @Autowired ResultRecorder recorder;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ---- reads ----------------------------------------------------------------------------------------

    @Test void documentIsFoundByItsWorkDraftAndIdAndDraftsOfTheSameProductStayApart() {
        long product = product("doc-repo-product-0001");
        long workA = work(product, "doc-repo-work-00000001");
        long workB = work(product, "doc-repo-work-00000002");
        long workNone = work(product, "doc-repo-work-00000003");
        long docA = description(workA, product);
        long docB = description(workB, product);

        assertThat(documents.findProductDescriptionByWorkProjectId(PROFILE, workA)).get()
                .extracting(ContentDocument::getContentDocumentId).isEqualTo(docA);
        assertThat(documents.findProductDescriptionByWorkProjectId(PROFILE, workB)).get()
                .extracting(ContentDocument::getContentDocumentId).isEqualTo(docB);
        assertThat(documents.findProductDescriptionById(PROFILE, docA)).get()
                .extracting(ContentDocument::getWorkProjectId).isEqualTo(workA);
        assertThat(documents.findProductDescriptionById(PROFILE, docB)).get()
                .extracting(ContentDocument::getWorkProjectId).isEqualTo(workB);

        ContentDocument found = documents.findProductDescriptionByWorkProjectId(PROFILE, workA).orElseThrow();
        assertThat(found.getProductId()).as("lazy references: IDs readable after the transaction").isEqualTo(product);
        assertThat(found.getWorkProjectId()).isEqualTo(workA);
        assertThat(found.isWorkProductDescription()).isTrue();
        assertThat(found.getVersion()).isZero();
        assertThat(found.getCurrentRevisionId()).isNull();

        assertThat(documents.findProductDescriptionByWorkProjectId(PROFILE, workNone)).as("no document yet").isEmpty();
        assertThat(documents.findProductDescriptionByWorkProjectId(PROFILE, workNone + 1000)).as("no such work").isEmpty();
        assertThat(documents.findProductDescriptionById(PROFILE, docB + 1000)).as("no such document").isEmpty();
        assertThat(documents.findProductDescriptionByWorkProjectId(2L, workA)).as("owner scope").isEmpty();
        assertThat(documents.findProductDescriptionById(2L, docA)).as("owner scope").isEmpty();
    }

    @Test void onlyWorkDraftProductDescriptionsMatch() {
        long product = product("doc-repo-product-0002");
        long work = work(product, "doc-repo-work-00000004");
        long otherWork = work(product, "doc-repo-work-00000005");
        long w1 = description(work, product);
        tx.executeWithoutResult(status ->
                recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "본문", "result-v1", T0));
        long resultDoc = documentId("result_source = 'BRAND_DOCUMENT'");
        // A text without a work draft (EP-WR-01 style, a later phase) and, defensively, a FUNDING_STORY row
        // that a later phase may link to a work draft: neither is a W1 document.
        jdbc.update("INSERT INTO content_document (creator_profile_id, product_id, document_type, created_at, updated_at) "
                + "VALUES (1, ?, 'PRODUCT_DESCRIPTION', ?, ?)", product, STAMP, STAMP);
        long withoutWork = documentId("product_id = " + product + " AND work_project_id IS NULL");
        jdbc.update("INSERT INTO content_document (creator_profile_id, product_id, work_project_id, funding_plan_id, "
                + "document_type, created_at, updated_at) VALUES (1, ?, ?, 7, 'FUNDING_STORY', ?, ?)",
                product, otherWork, STAMP, STAMP);
        long funding = documentId("document_type = 'FUNDING_STORY'");

        for (long excluded : new long[] {resultDoc, withoutWork, funding}) {
            assertThat(documents.findProductDescriptionById(PROFILE, excluded)).as("plain read of " + excluded).isEmpty();
            tx.executeWithoutResult(status -> assertThat(documents.findProductDescriptionByIdForUpdate(PROFILE, excluded))
                    .as("lock read of " + excluded).isEmpty());
        }
        assertThat(documents.findProductDescriptionByWorkProjectId(PROFILE, otherWork))
                .as("the only document of this work draft is not PRODUCT_DESCRIPTION").isEmpty();
        assertThat(documents.findProductDescriptionById(PROFILE, w1)).isPresent();
        assertThat(documents.findProductDescriptionByWorkProjectId(PROFILE, work)).isPresent();
    }

    /** ERD-51 style regression: the A-part result queries ignore W1 documents and are unchanged by them. */
    @Test void resultQueriesAreUnaffectedByProductDescriptions() {
        long product = product("doc-repo-product-0003");
        description(work(product, "doc-repo-work-00000006"), product);
        tx.executeWithoutResult(status ->
                recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "본문", "result-v1", T0));

        tx.executeWithoutResult(status -> {
            ContentDocument locked = documents.findResultDocumentForUpdate(PROFILE, ResultSource.BRAND_DOCUMENT).orElseThrow();
            assertThat(locked.getResultSource()).isEqualTo(ResultSource.BRAND_DOCUMENT);
            assertThat(locked.getWorkProjectId()).isNull();
            assertThat(documents.findResultDocumentForUpdate(PROFILE, ResultSource.DESIGN_SYSTEM)).isEmpty();
            assertThat(documents.findResultHeads(PROFILE)).extracting(ResultHeadRow::resultSource)
                    .containsExactly(ResultSource.BRAND_DOCUMENT);
        });
    }

    // ---- SQL ------------------------------------------------------------------------------------------

    @Test void sqlSentByTheQueriesIsASingleTableSelectWithTheContractedLockClause(CapturedOutput output) {
        long product = product("doc-repo-product-0004");
        long work = work(product, "doc-repo-work-00000007");
        long doc = description(work, product);

        String byWork = sqlOf(output, () -> documents.findProductDescriptionByWorkProjectId(PROFILE, work));
        String byId = sqlOf(output, () -> documents.findProductDescriptionById(PROFILE, doc));
        String forUpdate = sqlOf(output, () -> tx.executeWithoutResult(
                status -> documents.findProductDescriptionByIdForUpdate(PROFILE, doc)));
        String workShare = sqlOf(output, () -> tx.executeWithoutResult(
                status -> works.findByIdAndCreatorProfileIdForShare(work, PROFILE)));
        String productShare = sqlOf(output, () -> tx.executeWithoutResult(
                status -> products.findByIdAndCreatorProfileIdForShare(product, PROFILE)));

        for (String sql : new String[] {byWork, byId, forUpdate}) {
            assertThat(sql).startsWith("select ").contains("from content_document ").doesNotContain(" join ");
            assertThat(sql).contains("document_type=").contains("result_source is null");
        }
        assertThat(byWork).contains("work_project_id=?").doesNotContain(" for ");
        assertThat(byId).doesNotContain(" for ").contains("work_project_id is not null");
        assertThat(forUpdate).matches(".* for update of \\w+$").contains("content_document_id=?")
                .contains("work_project_id is not null");
        assertThat(workShare).contains("from work_project ").doesNotContain(" join ").matches(".* for share of \\w+$");
        assertThat(productShare).as("existing product share lock, reused by EP-WR-12").matches(".* for share of \\w+$");
    }

    // ---- document row lock ----------------------------------------------------------------------------

    @Test void documentLockBlocksTheSameDocumentThenReleasesAtCommit() throws Exception {
        long product = product("doc-repo-product-0005");
        long doc = description(work(product, "doc-repo-work-00000008"), product);
        LockAssertions.assertBlocksCompetingTransaction(tx, jdbc,
                () -> documents.findProductDescriptionByIdForUpdate(PROFILE, doc).orElseThrow());
    }

    @Test void documentLockTakesOnlyItsRow() throws Exception {
        long product = product("doc-repo-product-0006");
        long workA = work(product, "doc-repo-work-00000009");
        long workB = work(product, "doc-repo-work-00000010");
        long docA = description(workA, product);
        long docB = description(workB, product);
        tx.executeWithoutResult(status ->
                recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "본문", "result-v1", T0));
        Runnable lockA = () -> documents.findProductDescriptionByIdForUpdate(PROFILE, docA).orElseThrow();

        LockAssertions.assertDoesNotBlock(tx, jdbc, lockA,
                () -> documents.findProductDescriptionByIdForUpdate(PROFILE, docB).orElseThrow());
        LockAssertions.assertDoesNotBlock(tx, jdbc, lockA,
                () -> documents.findResultDocumentForUpdate(PROFILE, ResultSource.BRAND_DOCUMENT).orElseThrow());
        LockAssertions.assertDoesNotBlock(tx, jdbc, lockA,
                () -> works.findByIdAndCreatorProfileIdForUpdate(workA, PROFILE).orElseThrow());
        LockAssertions.assertDoesNotBlock(tx, jdbc, lockA,
                () -> products.findByIdAndCreatorProfileIdForUpdate(product, PROFILE).orElseThrow());
        LockAssertions.assertDoesNotBlock(tx, jdbc, lockA, () -> {
            documents.findProductDescriptionById(PROFILE, docA).orElseThrow();
            documents.findProductDescriptionByWorkProjectId(PROFILE, workA).orElseThrow();
        });
    }

    /** The lock is what makes the later version check meaningful: a plain read still sees the old version. */
    @Test void competingWriterWaitsForTheLockAndThenSeesTheCommittedVersion() throws Exception {
        long product = product("doc-repo-product-0007");
        long doc = description(work(product, "doc-repo-work-00000011"), product);

        LockAssertions.whileHeld(tx, () -> {
            assertThat(documents.findProductDescriptionByIdForUpdate(PROFILE, doc).orElseThrow().getVersion()).isZero();
            // stands in for the W1-2 pointer move (the entity has no product description mutator yet)
            jdbc.update("UPDATE content_document SET version = version + 1 WHERE content_document_id = ?", doc);
        }, () -> {
            assertThatThrownBy(() -> LockAssertions.withShortLockWait(tx, jdbc,
                    () -> documents.findProductDescriptionByIdForUpdate(PROFILE, doc).orElseThrow()))
                    .as("second writer waits on the row lock").isInstanceOf(PessimisticLockingFailureException.class);
            assertThat(documents.findProductDescriptionById(PROFILE, doc).orElseThrow().getVersion())
                    .as("a plain read does not wait and sees the committed state").isZero();
        });

        tx.executeWithoutResult(status -> assertThat(documents.findProductDescriptionByIdForUpdate(PROFILE, doc)
                .orElseThrow().getVersion()).as("expectedVersion 0 is now stale (service: 409)").isEqualTo(1L));
    }

    /**
     * What a lock read that finds no W1 document still holds (InnoDB, REPEATABLE READ). The query is
     * predicated, but the examined primary-key record stays locked until the transaction ends, so a service
     * must confirm the document with the plain read first and lock only existing W1 documents.
     */
    @Test void lockReadOfANonW1RowStillHoldsItsRecordLockUntilTheTransactionEnds() throws Exception {
        long product = product("doc-repo-product-0008");
        description(work(product, "doc-repo-work-00000012"), product);
        tx.executeWithoutResult(status ->
                recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "본문", "result-v1", T0));
        long resultDoc = documentId("result_source = 'BRAND_DOCUMENT'");

        LockAssertions.assertBlocks(tx, jdbc,
                () -> assertThat(documents.findProductDescriptionByIdForUpdate(PROFILE, resultDoc)).isEmpty(),
                () -> documents.findResultDocumentForUpdate(PROFILE, ResultSource.BRAND_DOCUMENT).orElseThrow());
        LockAssertions.assertDoesNotBlock(tx, jdbc,
                () -> assertThat(documents.findProductDescriptionById(PROFILE, resultDoc)).isEmpty(),
                () -> documents.findResultDocumentForUpdate(PROFILE, ResultSource.BRAND_DOCUMENT).orElseThrow());
    }

    /** A lock read of an ID that does not exist locks the gap after the last row, so new documents wait. */
    @Test void lockReadOfAMissingIdTakesAGapLockThatDelaysNewDocuments() throws Exception {
        long product = product("doc-repo-product-0010");
        long doc = description(work(product, "doc-repo-work-00000014"), product);
        long otherWork = work(product, "doc-repo-work-00000015");
        long missing = doc + 1000;

        LockAssertions.assertBlocks(tx, jdbc,
                () -> assertThat(documents.findProductDescriptionByIdForUpdate(PROFILE, missing)).isEmpty(),
                () -> documents.saveAndFlush(ContentDocument.forProductDescription(
                        works.findByIdAndCreatorProfileIdForShare(otherWork, PROFILE).orElseThrow(),
                        products.findByIdAndCreatorProfileIdForShare(product, PROFILE).orElseThrow(), T0)));
        assertThat(documents.findProductDescriptionByWorkProjectId(PROFILE, otherWork)).isPresent();
    }

    // ---- work share lock and document creation ----------------------------------------------------------

    /**
     * EP-WR-12 repository sequence (work share lock → product share lock → INSERT): two requests of the same
     * work draft both get the shared lock, the second one waits at the document's UNIQUE key, and after the
     * first commit it sees the duplicate. The shared lock alone serializes nothing; the UNIQUE index does.
     */
    @Test void workShareLockDoesNotSerializeCreationButTheUniqueKeyDoes() throws Exception {
        long product = product("doc-repo-product-0009");
        long work = work(product, "doc-repo-work-00000013");

        LockAssertions.whileHeld(tx, () -> prepare(work, product), () -> {
            tx.executeWithoutResult(status -> assertThat(works.findByIdAndCreatorProfileIdForShare(work, PROFILE))
                    .as("shared holders do not wait for each other").isPresent());
            assertThatThrownBy(() -> LockAssertions.withShortLockWait(tx, jdbc, () -> prepare(work, product)))
                    .as("the second INSERT waits on the uncommitted UNIQUE key")
                    .isInstanceOf(PessimisticLockingFailureException.class);
            assertThat(documents.findProductDescriptionByWorkProjectId(PROFILE, work))
                    .as("nothing is visible before the first commit").isEmpty();
        });

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> prepare(work, product)))
                .as("after the first commit").isInstanceOf(DataIntegrityViolationException.class)
                .rootCause().hasMessageContaining("uq_content_document_work_project");
        assertThat(documents.findProductDescriptionByWorkProjectId(PROFILE, work)).isPresent();
        assertThat(count("content_document WHERE work_project_id = " + work)).isOne();
    }

    private void prepare(long workId, long productId) {
        WorkProject work = works.findByIdAndCreatorProfileIdForShare(workId, PROFILE).orElseThrow();
        Product product = products.findByIdAndCreatorProfileIdForShare(productId, PROFILE).orElseThrow();
        documents.saveAndFlush(ContentDocument.forProductDescription(work, product, T0));
    }

    // ---- helpers --------------------------------------------------------------------------------------

    /** The last SQL statement Hibernate logged while {@code action} ran, normalized to lower case. */
    private static String sqlOf(CapturedOutput output, Runnable action) {
        int before = output.getOut().length();
        action.run();
        String added = output.getOut().substring(before);
        String statement = null;
        for (String line : added.split("\\R")) {
            int at = line.indexOf(" : select ");
            if (at >= 0) statement = line.substring(at + 3);
        }
        assertThat(statement).as("a select was logged").isNotNull();
        return statement.toLowerCase(Locale.ROOT).trim();
    }

    private long description(long workId, long productId) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.saveAndFlush(ContentDocument.forProductDescription(
                    em.find(WorkProject.class, workId), em.find(Product.class, productId), T0));
            return document.getContentDocumentId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private long product(String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 120000, ?, ?, ?, ?)",
                key, "a".repeat(64), STAMP, STAMP);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private long work(long productId, String key) {
        return tx.execute(status -> {
            WorkProject work = new WorkProject(em.find(CreatorProfile.class, PROFILE), WorkProject.WorkType.DETAIL_PAGE,
                    em.getReference(Product.class, productId), "유기 그릇 상세페이지", key, "b".repeat(64), T0);
            return works.saveAndFlush(work).getWorkProjectId();
        });
    }

    private long documentId(String where) {
        return jdbc.queryForObject("SELECT content_document_id FROM content_document WHERE " + where, Long.class);
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }
}
