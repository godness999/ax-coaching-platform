package com.axcoaching.backend.writing.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.service.RecordedResult;
import com.axcoaching.backend.writing.service.ResultRecorder;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W1-2-2: the version list queries of {@link ContentRevisionRepository} for EP-WR-06 (API B13.4) and the reuse
 * of the existing single-version / {@code MAX(revision_no)} lookups for EP-WR-07/08/10, against the isolated
 * {@code ax_coaching_isolated_test} schema only (V7/V8, no new migration). There is no service yet: the W1
 * document check ({@code findProductDescriptionById}, 404), the {@code confirmedOnly} query parameter mapping
 * (omitted = false) and the {@code isCurrent}/{@code isLatestConfirmed} flags are the caller's. Hibernate's SQL
 * log is captured to check the statements (list and derived count) that reach MySQL. List calls run outside a
 * transaction (open-in-view is off), like a read-only service call, so results are detached when checked.
 */
@SpringBootTest(properties = "logging.level.org.hibernate.SQL=DEBUG")
@Tag("mysql")
@ExtendWith(OutputCaptureExtension.class)
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionRevisionListMysqlTest {
    private static final long PROFILE = CreatorProfile.SINGLETON_ID;
    private static final Instant T0 = Instant.parse("2026-11-27T02:00:00Z");
    private static final String STAMP = "2026-11-27 00:00:00.000000";

    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired ResultRecorder recorder;
    @Autowired EntityManager em;
    @Autowired EntityManagerFactory emf;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ---- EP-WR-06 list --------------------------------------------------------------------------------

    @Test void emptyDocumentHasEmptyPagesAndNoVersionNumber() {
        long doc = description(work(product("rev-list-p-0001"), "rev-list-w-00000001"));

        for (int page : new int[] {0, 1, 7}) {
            for (Page<ContentRevision> result : List.of(all(doc, page, 20), confirmed(doc, page, 20))) {
                assertThat(result.getContent()).as("page " + page).isEmpty();
                assertThat(result.getTotalElements()).isZero();
                assertThat(result.getTotalPages()).isZero();
                assertThat(result.hasNext()).isFalse();
            }
        }
        assertThat(revisions.findMaxRevisionNo(doc)).as("existing document without versions").isZero();
    }

    @Test void versionsArePagedNewestFirstPerDocumentWithoutGapsOrDuplicates(CapturedOutput output) {
        long product = product("rev-list-p-0002");
        long docA = description(work(product, "rev-list-w-00000002"));
        long docB = description(work(product, "rev-list-w-00000003"));        // same product, other work draft
        List<Long> a = new ArrayList<>();
        for (int i = 1; i <= 5; i++) a.add(edit(docA, "제목", "A 본문 " + i, T0.plusSeconds(i)));
        long b1 = edit(docB, "제목", "B 본문 1", T0);
        long b2 = edit(docB, "제목", "B 본문 2", T0.plusSeconds(1));
        RecordedResult result = tx.execute(s -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드", "브랜드 본문",
                "result-v1", T0));
        assertThat(result).isNotNull();
        List<Long> newestFirst = a.reversed();

        Page<ContentRevision> whole = all(docA, 0, 100);
        assertThat(whole.getContent()).extracting(ContentRevision::getContentRevisionId).isEqualTo(newestFirst);
        assertThat(whole.getContent()).extracting(ContentRevision::getRevisionNo).containsExactly(5, 4, 3, 2, 1);
        assertThat(whole.getContent()).allSatisfy(r -> {
            assertThat(emf.getPersistenceUnitUtil().isLoaded(r, "contentDocument")).as("document not loaded").isFalse();
            assertThat(r.getContentDocument().getContentDocumentId()).as("FK id readable while detached").isEqualTo(docA);
        });
        assertThat(whole.getTotalElements()).isEqualTo(5);
        assertThat(all(docB, 0, 100).getContent()).extracting(ContentRevision::getContentRevisionId)
                .as("other work draft of the same product has its own versions").containsExactly(b2, b1);
        assertThat(all(docB, 0, 100).getTotalElements()).isEqualTo(2);
        assertThat(whole.getContent()).extracting(ContentRevision::getContentRevisionId)
                .doesNotContain(b1, b2, result.revisionId());

        List<Long> walked = new ArrayList<>();
        int[][] expectedNumbers = {{5, 4}, {3, 2}, {1}};
        for (int page = 0; page < 3; page++) {
            Page<ContentRevision> slice = all(docA, page, 2);
            assertThat(slice.getContent()).extracting(ContentRevision::getRevisionNo)
                    .containsExactly(java.util.Arrays.stream(expectedNumbers[page]).boxed().toArray(Integer[]::new));
            assertThat(slice.getTotalElements()).as("count = list predicate, page " + page).isEqualTo(5);
            assertThat(slice.getTotalPages()).isEqualTo(3);
            assertThat(slice.hasNext()).isEqualTo(page < 2);
            slice.forEach(r -> walked.add(r.getContentRevisionId()));
        }
        assertThat(walked).as("pages joined: no gap, no duplicate").isEqualTo(newestFirst);
        for (int page : new int[] {3, 50}) {
            Page<ContentRevision> beyond = all(docA, page, 2);
            assertThat(beyond.getContent()).as("beyond the last page").isEmpty();
            assertThat(beyond.getTotalElements()).isEqualTo(5);
            assertThat(beyond.getTotalPages()).isEqualTo(3);
            assertThat(beyond.hasNext()).isFalse();
        }

        // SQL: a full first page forces Spring Data's derived count query.
        List<String> sql = selectsOf(output, () -> all(docA, 0, 2));
        assertThat(sql).hasSize(2);
        assertThat(sql.get(0)).startsWith("select ").contains("from content_revision ").doesNotContain(" join ")
                .contains("content_document_id=?").doesNotContain("confirmed_at is not null")
                .matches(".* order by \\w+\\.revision_no desc,\\w+\\.content_revision_id desc limit \\?.*")
                .doesNotContain(" for ");
        assertThat(sql.get(1)).startsWith("select count(").contains("from content_revision ")
                .doesNotContain(" join ").doesNotContain("order by").doesNotContain(" for ")
                .contains("content_document_id=?").doesNotContain("confirmed_at");
    }

    /** The order key is {@code revision_no}, not insertion order or ID (rows inserted out of number order). */
    @Test void orderFollowsTheRevisionNumberNotTheInsertionOrder() {
        long doc = description(work(product("rev-list-p-0003"), "rev-list-w-00000004"));
        long second = insertRevision(doc, 2, null);
        long first = insertRevision(doc, 1, null);
        long third = insertRevision(doc, 3, STAMP);
        assertThat(first).isGreaterThan(second);

        assertThat(all(doc, 0, 20).getContent()).extracting(ContentRevision::getContentRevisionId)
                .containsExactly(third, second, first);
        assertThat(confirmed(doc, 0, 20).getContent()).extracting(ContentRevision::getContentRevisionId)
                .containsExactly(third);
    }

    @Test void confirmedOnlyListsTheWholeConfirmationHistoryNotOnlyTheLatestPointer(CapturedOutput output) {
        long product = product("rev-list-p-0004");
        long doc = description(work(product, "rev-list-w-00000005"));
        long v1 = edit(doc, "제목", "첫 확정", T0);
        confirm(doc, T0.plusSeconds(1));
        long v2 = edit(doc, "제목", "확정하지 않은 수정", T0.plusSeconds(2));
        long v3 = edit(doc, "제목", "다시 확정", T0.plusSeconds(3));
        confirm(doc, T0.plusSeconds(4));
        long v4 = edit(doc, "제목", "확정 뒤 새 초안", T0.plusSeconds(5));
        assertThat(documentRow(doc)).as("DRAFT_WITH_CONFIRMED_VERSION").containsEntry("current_revision_id", v4)
                .containsEntry("confirmed_revision_id", v3);

        Page<ContentRevision> history = confirmed(doc, 0, 20);
        assertThat(history.getContent()).extracting(ContentRevision::getContentRevisionId)
                .as("past confirmed v1 included, never-confirmed v2 and new draft v4 excluded").containsExactly(v3, v1);
        assertThat(history.getContent()).extracting(ContentRevision::getConfirmedAt)
                .containsExactly(T0.plusSeconds(4), T0.plusSeconds(1));
        assertThat(history.getTotalElements()).isEqualTo(2);
        Page<ContentRevision> everything = all(doc, 0, 20);
        assertThat(everything.getContent()).extracting(ContentRevision::getContentRevisionId)
                .as("confirmedOnly=false: drafts and confirmed alike").containsExactly(v4, v3, v2, v1);
        assertThat(everything.getTotalElements()).isEqualTo(4);

        Page<ContentRevision> p0 = confirmed(doc, 0, 1);
        Page<ContentRevision> p1 = confirmed(doc, 1, 1);
        Page<ContentRevision> p2 = confirmed(doc, 2, 1);
        assertThat(p0.getContent()).extracting(ContentRevision::getContentRevisionId).containsExactly(v3);
        assertThat(p1.getContent()).extracting(ContentRevision::getContentRevisionId).containsExactly(v1);
        assertThat(p2.getContent()).isEmpty();
        for (Page<ContentRevision> page : List.of(p0, p1, p2)) {
            assertThat(page.getTotalElements()).as("count uses the confirmed filter").isEqualTo(2);
            assertThat(page.getTotalPages()).isEqualTo(2);
        }
        assertThat(p0.hasNext()).isTrue();
        assertThat(p1.hasNext()).isFalse();

        List<String> sql = selectsOf(output, () -> confirmed(doc, 0, 1));
        assertThat(sql).hasSize(2);
        assertThat(sql.get(0)).contains("content_document_id=?").contains("confirmed_at is not null")
                .contains("order by").doesNotContain(" join ");
        assertThat(sql.get(1)).startsWith("select count(").contains("content_document_id=?")
                .contains("confirmed_at is not null").doesNotContain("order by").doesNotContain(" join ");

        long drafts = description(work(product, "rev-list-w-00000006"));
        edit(drafts, "제목", "초안 1", T0);
        edit(drafts, "제목", "초안 2", T0.plusSeconds(1));
        assertThat(confirmed(drafts, 0, 20).getContent()).as("never confirmed").isEmpty();
        assertThat(confirmed(drafts, 0, 20).getTotalElements()).isZero();
        assertThat(all(drafts, 0, 20).getTotalElements()).isEqualTo(2);

        long once = description(work(product, "rev-list-w-00000007"));
        long only = edit(once, "제목", "확정본", T0);
        confirm(once, T0.plusSeconds(1));
        assertThat(confirmed(once, 0, 20).getContent()).extracting(ContentRevision::getContentRevisionId)
                .as("CONFIRMED: current = confirmed").containsExactly(only);
        assertThat(confirmed(doc, 0, 20).getContent()).extracting(ContentRevision::getContentRevisionId)
                .as("other documents' confirmations not mixed in").containsExactly(v3, v1);
    }

    /** Plain reads: no lock clause, no write statement, rows unchanged, not blocked by the document write lock. */
    @Test void listingTakesNoLockAndChangesNothing(CapturedOutput output) throws Exception {
        long doc = description(work(product("rev-list-p-0005"), "rev-list-w-00000008"));
        edit(doc, "제목", "본문 1", T0);
        confirm(doc, T0.plusSeconds(1));
        edit(doc, "제목", "본문 2", T0.plusSeconds(2));
        List<Map<String, Object>> revisionRows = revisionRows(doc);
        Map<String, Object> documentRow = documentRow(doc);

        int start = output.getOut().length();
        tx.executeWithoutResult(s -> {
            all(doc, 0, 1).getContent().forEach(ContentRevision::getBody);
            confirmed(doc, 0, 1).getContent().forEach(ContentRevision::getBody);
            all(doc, 4, 1);
        });
        all(doc, 0, 20);
        List<String> statements = statements(output, start);
        assertThat(statements).isNotEmpty().allSatisfy(s -> assertThat(s).startsWith("select ").doesNotContain(" for "));

        LockAssertions.assertDoesNotBlock(tx, jdbc,
                () -> documents.findProductDescriptionByIdForUpdate(PROFILE, doc).orElseThrow(),
                () -> assertThat(all(doc, 0, 20).getTotalElements()).isEqualTo(2));
        assertThat(revisionRows(doc)).isEqualTo(revisionRows);
        assertThat(documentRow(doc)).isEqualTo(documentRow);
    }

    /** MySQL's plan for the exact SQL Hibernate sends (bound like Hibernate binds it). Printed for the report. */
    @Test void plansUseTheDocumentIndexes(CapturedOutput output) {
        long doc = description(work(product("rev-list-p-0006"), "rev-list-w-00000009"));
        for (int i = 1; i <= 6; i++) {
            edit(doc, "제목", "본문 " + i, T0.plusSeconds(i));
            if (i % 2 == 0) confirm(doc, T0.plusSeconds(i));
        }
        jdbc.execute("ANALYZE TABLE content_revision");

        Map<String, List<String>> queries = Map.of(
                "all", selectsOf(output, () -> all(doc, 1, 2)),
                "confirmed", selectsOf(output, () -> confirmed(doc, 1, 1)));
        for (var entry : queries.entrySet()) {
            for (String sql : entry.getValue()) {
                long placeholders = sql.chars().filter(c -> c == '?').count();
                Object[] args = placeholders == 1 ? new Object[] {doc}
                        : placeholders == 2 ? new Object[] {doc, 2} : new Object[] {doc, 2, 2};
                List<Map<String, Object>> plan = jdbc.queryForList("EXPLAIN " + sql, args);
                System.out.println("[W1-2-2 EXPLAIN " + entry.getKey() + "] " + sql + " => " + plan);
                assertThat(plan).hasSize(1);
                assertThat(plan.getFirst().get("type")).as(entry.getKey() + " no full scan").isNotEqualTo("ALL");
                assertThat((String) plan.getFirst().get("key")).as(entry.getKey() + " document-prefixed index")
                        .isIn("uq_content_revision_document_no", "uq_content_revision_document_revision",
                                "ix_content_revision_document_confirmed");
            }
        }
    }

    // ---- reused lookups (EP-WR-07/08/10) --------------------------------------------------------------

    @Test void reusedLookupsStayWithinTheirDocument() {
        long product = product("rev-list-p-0007");
        long docA = description(work(product, "rev-list-w-00000010"));
        long docB = description(work(product, "rev-list-w-00000011"));
        long a1 = edit(docA, "제목", "A1", T0);
        edit(docA, "제목", "A2", T0.plusSeconds(1));
        long a3 = edit(docA, "제목", "A3", T0.plusSeconds(2));
        long b1 = edit(docB, "제목", "B1", T0);
        RecordedResult result = tx.execute(s -> recorder.recordComposed(1L, ResultSource.CHECKPOINT_ABOUT, "정리", "작가 정리",
                "result-v1", T0));
        assertThat(result).isNotNull();
        long resultDocument = jdbc.queryForObject("SELECT content_document_id FROM content_revision "
                + "WHERE content_revision_id = ?", Long.class, result.revisionId());

        // EP-WR-07: the document ID is part of the predicate.
        assertThat(revisions.findByIdAndDocumentId(a3, docA)).get().extracting(ContentRevision::getBody).isEqualTo("A3");
        assertThat(revisions.findByIdAndDocumentId(b1, docA)).as("other work draft's version").isEmpty();
        assertThat(revisions.findByIdAndDocumentId(a1, docB)).isEmpty();
        assertThat(revisions.findByIdAndDocumentId(result.revisionId(), docA)).as("result version").isEmpty();
        assertThat(revisions.findByIdAndDocumentId(a1, resultDocument)).isEmpty();
        assertThat(revisions.findByIdAndDocumentId(Long.MAX_VALUE, docA)).as("missing ID").isEmpty();

        // EP-WR-08: MAX per document, independent of the current pointer.
        tx.executeWithoutResult(s -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(PROFILE, docA).orElseThrow();
            assertThat(document.moveCurrent(revisions.findByIdAndDocumentId(a1, docA).orElseThrow(), T0.plusSeconds(3)))
                    .isTrue();
            documents.flush();
        });
        assertThat(documentRow(docA)).containsEntry("current_revision_id", a1);
        assertThat(revisions.findMaxRevisionNo(docA)).as("current is v1, highest is still 3").isEqualTo(3);
        assertThat(revisions.findMaxRevisionNo(docB)).isEqualTo(1);
        assertThat(revisions.findMaxRevisionNo(resultDocument)).isEqualTo(1);
        assertThat(edit(docA, "제목", "A4", T0.plusSeconds(4))).isPositive();
        assertThat(all(docA, 0, 20).getContent()).extracting(ContentRevision::getRevisionNo).containsExactly(4, 3, 2, 1);

        // A part unchanged: the product descriptions are not results.
        assertThat(revisions.findResults(PROFILE, null, null, PageRequest.of(0, 100)).getContent())
                .extracting(ContentRevision::getContentRevisionId).containsExactly(result.revisionId());
    }

    // ---- helpers --------------------------------------------------------------------------------------

    private Page<ContentRevision> all(long documentId, int page, int size) {
        return revisions.findPageByDocumentId(documentId, PageRequest.of(page, size));
    }

    private Page<ContentRevision> confirmed(long documentId, int page, int size) {
        return revisions.findConfirmedPageByDocumentId(documentId, PageRequest.of(page, size));
    }

    /** The W1-2 write sequence: lock the document, MAX+1, INSERT the MANUAL_EDIT version, move current. */
    private long edit(long documentId, String title, String body, Instant at) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(PROFILE, documentId).orElseThrow();
            int next = revisions.findMaxRevisionNo(documentId) + 1;
            ContentRevision revision = revisions.saveAndFlush(ContentRevision.manualEdit(document, next, title, body, at));
            assertThat(document.moveCurrent(revision, at)).isTrue();
            documents.flush();
            return revision.getContentRevisionId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private void confirm(long documentId, Instant at) {
        tx.executeWithoutResult(status -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(PROFILE, documentId).orElseThrow();
            ContentRevision current = revisions.findByIdAndDocumentId(document.getCurrentRevisionId(), documentId)
                    .orElseThrow();
            assertThat(document.confirmCurrent(current, at)).isTrue();
            documents.flush();
        });
    }

    /** A MANUAL_EDIT row written directly (no pointer move), to control insertion order. */
    private long insertRevision(long documentId, int revisionNo, String confirmedAt) {
        jdbc.update("INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, "
                + "confirmed_at, created_at) VALUES (?, ?, '제목', ?, 'MANUAL_EDIT', ?, ?)",
                documentId, revisionNo, "본문 " + revisionNo, confirmedAt, STAMP);
        return jdbc.queryForObject("SELECT content_revision_id FROM content_revision WHERE content_document_id = ? "
                + "AND revision_no = ?", Long.class, documentId, revisionNo);
    }

    private long product(String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 120000, ?, ?, ?, ?)",
                key, "a".repeat(64), STAMP, STAMP);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private long work(long productId, String key) {
        Long id = tx.execute(status -> {
            WorkProject work = new WorkProject(em.find(CreatorProfile.class, PROFILE), WorkProject.WorkType.DETAIL_PAGE,
                    em.getReference(Product.class, productId), "유기 그릇 상세페이지", key, "b".repeat(64), T0);
            em.persist(work);
            em.flush();
            return work.getWorkProjectId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private long description(long workId) {
        Long id = tx.execute(status -> {
            WorkProject work = em.find(WorkProject.class, workId);
            return documents.saveAndFlush(ContentDocument.forProductDescription(work,
                    em.find(Product.class, work.getProductId()), T0)).getContentDocumentId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private List<Map<String, Object>> revisionRows(long documentId) {
        return jdbc.queryForList("SELECT * FROM content_revision WHERE content_document_id = ? ORDER BY content_revision_id",
                documentId);
    }

    private Map<String, Object> documentRow(long documentId) {
        return jdbc.queryForMap("SELECT * FROM content_document WHERE content_document_id = ?", documentId);
    }

    /** The select statements Hibernate logged while {@code action} ran, in order, lower case. */
    private static List<String> selectsOf(CapturedOutput output, Supplier<?> action) {
        int start = output.getOut().length();
        action.get();
        return statements(output, start).stream().filter(s -> s.startsWith("select ")).toList();
    }

    private static List<String> statements(CapturedOutput output, int start) {
        List<String> statements = new ArrayList<>();
        for (String line : output.getOut().substring(start).split("\\R")) {
            int at = line.indexOf("org.hibernate.SQL");
            if (at < 0) continue;
            int colon = line.indexOf(" : ", at);
            if (colon < 0) continue;
            statements.add(line.substring(colon + 3).trim().toLowerCase(Locale.ROOT));
        }
        return statements;
    }
}
