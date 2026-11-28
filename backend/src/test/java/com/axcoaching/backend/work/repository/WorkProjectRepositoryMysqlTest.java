package com.axcoaching.backend.work.repository;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.entity.WorkProject;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/**
 * {@link WorkProjectRepository} and the product share lock against the isolated
 * {@code ax_coaching_isolated_test} schema only. Results are used after the repository transaction ended
 * (open-in-view is off), so reading an unfetched product would throw instead of issuing a hidden query.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class WorkProjectRepositoryMysqlTest {
    private static final long PROFILE = CreatorProfile.SINGLETON_ID;
    private static final Instant T = Instant.parse("2026-11-23T05:00:00.123456Z");
    private static final String HASH = "a".repeat(64);

    @Autowired WorkProjectRepository works;
    @Autowired ProductRepository products;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void emptyListIsAnEmptyPage() {
        var page = works.findPageByCreatorProfileId(PROFILE, PageRequest.of(0, 100));
        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
        assertThat(page.getTotalPages()).isZero();
        assertThat(page.hasNext()).isFalse();
    }

    @Test void listIsNewestFirstWithIdBreakingTiesAndPagesInSql() {
        long first = create(null, "work-repo-order-0001", T);
        long sameTime = create(null, "work-repo-order-0002", T);
        long newest = create(null, "work-repo-order-0003", T.plusSeconds(1));
        long oldest = create(null, "work-repo-order-0004", T.minusSeconds(1));

        var page0 = works.findPageByCreatorProfileId(PROFILE, PageRequest.of(0, 2));
        assertThat(page0.getContent()).extracting(WorkProject::getWorkProjectId).containsExactly(newest, sameTime);
        assertThat(page0.getTotalElements()).isEqualTo(4);
        assertThat(page0.getTotalPages()).isEqualTo(2);
        assertThat(page0.hasNext()).isTrue();

        var page1 = works.findPageByCreatorProfileId(PROFILE, PageRequest.of(1, 2));
        assertThat(page1.getContent()).extracting(WorkProject::getWorkProjectId).containsExactly(first, oldest);
        assertThat(page1.hasNext()).isFalse();

        var beyond = works.findPageByCreatorProfileId(PROFILE, PageRequest.of(5, 2));
        assertThat(beyond.getContent()).isEmpty();
        assertThat(beyond.getTotalElements()).as("count stays correct past the last page").isEqualTo(4);
    }

    @Test void responseReadsFetchTheProductInTheSameQuery() {
        long product = product("work-repo-product-0001");
        long archived = product("work-repo-product-0002");
        jdbc.update("UPDATE product SET archived_at = '2026-11-23 06:00:00.000000' WHERE product_id = ?", archived);
        long withProduct = create(product, "work-repo-fetch-0001", T);
        long withArchived = create(archived, "work-repo-fetch-0002", T.plusSeconds(1));
        long withoutProduct = create(null, "work-repo-fetch-0003", T.plusSeconds(2));

        var listed = works.findPageByCreatorProfileId(PROFILE, PageRequest.of(0, 100)).getContent();
        assertThat(listed).extracting(WorkProject::getWorkProjectId).containsExactly(withoutProduct, withArchived, withProduct);
        assertThat(listed.get(0).getProduct()).isNull();
        assertFetched(listed.get(1), true);
        assertFetched(listed.get(2), false);

        assertFetched(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(withArchived, PROFILE).orElseThrow(), true);
        assertFetched(works.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, "work-repo-fetch-0001").orElseThrow(), false);
    }

    @Test void missingOrForeignIdsAreEmpty() {
        long id = create(null, "work-repo-missing-01", T);
        assertThat(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(id + 1000, PROFILE)).isEmpty();
        assertThat(works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(id, 2L)).isEmpty();
        tx.executeWithoutResult(status -> {
            assertThat(works.findByIdAndCreatorProfileIdForUpdate(id + 1000, PROFILE)).isEmpty();
            assertThat(works.findByIdAndCreatorProfileIdForUpdate(id, 2L)).isEmpty();
        });
        assertThat(works.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, "work-repo-missing-02")).isEmpty();
    }

    @Test void replayLookupIsCaseSensitiveAndReturnsTheCurrentState() {
        long product = product("work-repo-product-0003");
        long id = create(null, "work-repo-replay-0001", T);
        assertThat(works.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, "WORK-REPO-REPLAY-0001")).as("ASCII binary").isEmpty();

        tx.executeWithoutResult(status -> works.findByIdAndCreatorProfileIdForUpdate(id, PROFILE).orElseThrow()
                .changeDraft("바뀐 이름", em.getReference(Product.class, product), "이야기", null, 2, T.plusSeconds(5)));

        WorkProject replay = works.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, "work-repo-replay-0001").orElseThrow();
        assertThat(replay.getWorkProjectId()).isEqualTo(id);
        assertThat(replay.getVersion()).as("modified after creation").isEqualTo(1L);
        assertThat(replay.draft()).isEqualTo(new WorkProject.Draft("바뀐 이름", product, "이야기", null, 2));
        assertThat(replay.getCreationRequestHash()).isEqualTo(HASH);
    }

    @Test void committedDuplicateKeyIsRejectedByUnique() {
        create(null, "work-repo-dup-000001", T);
        assertThatThrownBy(() -> create(null, "work-repo-dup-000001", T.plusSeconds(1)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_work_project_creation_idempotency_key");
        assertThat(rows()).isOne();
    }

    @Test void sameKeyInFlightWaitsForTheFirstInsertThenSeesTheDuplicate() throws Exception {
        LockAssertions.whileHeld(tx, () -> works.saveAndFlush(draft(null, "work-repo-flight-0001", T)),
                () -> assertThatThrownBy(() -> LockAssertions.withShortLockWait(tx, jdbc,
                        () -> works.saveAndFlush(draft(null, "work-repo-flight-0001", T))))
                        .as("waits on the uncommitted unique key").isInstanceOf(PessimisticLockingFailureException.class));

        assertThatThrownBy(() -> create(null, "work-repo-flight-0001", T))
                .as("after the first commit").isInstanceOf(DataIntegrityViolationException.class);
        assertThat(rows()).isOne();
        assertThat(works.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(1L, "work-repo-flight-0001")).isPresent();
    }

    @Test void sameVersionWritersAreSerializedAndTheLaterOneSeesTheNewVersion() throws Exception {
        long id = create(null, "work-repo-lock-00001", T);

        LockAssertions.whileHeld(tx, () -> {
            WorkProject work = works.findByIdAndCreatorProfileIdForUpdate(id, PROFILE).orElseThrow();
            assertThat(work.getVersion()).isZero();
            work.changeDraft("먼저 저장", null, null, null, 0, T.plusSeconds(1));
            works.flush();
        }, () -> assertThatThrownBy(() -> LockAssertions.withShortLockWait(tx, jdbc,
                () -> works.findByIdAndCreatorProfileIdForUpdate(id, PROFILE).orElseThrow()))
                .as("second writer waits on the row lock").isInstanceOf(PessimisticLockingFailureException.class));

        tx.executeWithoutResult(status -> {
            WorkProject later = works.findByIdAndCreatorProfileIdForUpdate(id, PROFILE).orElseThrow();
            assertThat(later.getVersion()).as("expectedVersion 0 is now stale (service: 409)").isEqualTo(1L);
            assertThat(later.getTitle()).isEqualTo("먼저 저장");
        });
    }

    @Test void workLockDoesNotLockItsProduct() throws Exception {
        long product = product("work-repo-product-0004");
        long id = create(product, "work-repo-nolock-001", T);
        LockAssertions.assertDoesNotBlock(tx, jdbc,
                () -> works.findByIdAndCreatorProfileIdForUpdate(id, PROFILE).orElseThrow(),
                () -> products.findByIdAndCreatorProfileIdForUpdate(product, PROFILE).orElseThrow());
    }

    @Test void productShareLockAllowsOtherReadersButBlocksProductWriters() throws Exception {
        long product = product("work-repo-product-0005");
        long first = create(product, "work-repo-share-0001", T);
        long second = create(product, "work-repo-share-0002", T);
        Runnable workSave = () -> {
            works.findByIdAndCreatorProfileIdForUpdate(first, PROFILE).orElseThrow();
            products.findByIdAndCreatorProfileIdForShare(product, PROFILE).orElseThrow();
        };

        LockAssertions.assertDoesNotBlock(tx, jdbc, workSave, () -> {
            works.findByIdAndCreatorProfileIdForUpdate(second, PROFILE).orElseThrow();
            products.findByIdAndCreatorProfileIdForShare(product, PROFILE).orElseThrow();
        });
        LockAssertions.assertBlocks(tx, jdbc, workSave,
                () -> products.findByIdAndCreatorProfileIdForUpdate(product, PROFILE).orElseThrow());
        tx.executeWithoutResult(status ->
                assertThat(products.findByIdAndCreatorProfileIdForShare(product, 2L)).as("owner scope").isEmpty());
    }

    /**
     * W1 EP-WR-12 (API B13.8): the work share lock lets other shared holders and plain reads through, makes
     * writers (D-WK-04 {@code FOR UPDATE}, plain UPDATE) wait until commit, and is released then. A work
     * writer in turn holds the shared lock request back.
     */
    @Test void workShareLockAllowsReadersButBlocksWritersUntilCommit() throws Exception {
        long id = create(null, "work-repo-wshare-001", T);
        long other = create(null, "work-repo-wshare-002", T);
        Runnable share = () -> works.findByIdAndCreatorProfileIdForShare(id, PROFILE).orElseThrow();

        LockAssertions.assertDoesNotBlock(tx, jdbc, share, share);
        LockAssertions.assertDoesNotBlock(tx, jdbc, share,
                () -> works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(id, PROFILE).orElseThrow());
        LockAssertions.assertBlocks(tx, jdbc, share,
                () -> works.findByIdAndCreatorProfileIdForUpdate(id, PROFILE).orElseThrow());
        LockAssertions.assertBlocks(tx, jdbc, share,
                () -> jdbc.update("UPDATE work_project SET updated_at = updated_at WHERE work_project_id = ?", id));
        LockAssertions.assertBlocks(tx, jdbc,
                () -> works.findByIdAndCreatorProfileIdForUpdate(id, PROFILE).orElseThrow(), share);
        LockAssertions.assertDoesNotBlock(tx, jdbc, share,
                () -> works.findByIdAndCreatorProfileIdForUpdate(other, PROFILE).orElseThrow());
    }

    @Test void workShareLockIsOwnerScopedAndLocksNeitherTheProductNorTheDocument() throws Exception {
        long product = product("work-repo-product-0006");
        long id = create(product, "work-repo-wshare-003", T);
        tx.executeWithoutResult(status -> {
            assertThat(works.findByIdAndCreatorProfileIdForShare(id + 1000, PROFILE)).as("missing").isEmpty();
            assertThat(works.findByIdAndCreatorProfileIdForShare(id, 2L)).as("foreign owner").isEmpty();
        });
        Runnable share = () -> works.findByIdAndCreatorProfileIdForShare(id, PROFILE).orElseThrow();
        LockAssertions.assertDoesNotBlock(tx, jdbc, share,
                () -> products.findByIdAndCreatorProfileIdForUpdate(product, PROFILE).orElseThrow());
        tx.executeWithoutResult(status -> assertThat(works.findByIdAndCreatorProfileIdForShare(id, PROFILE)
                .orElseThrow().getWorkProjectId()).isEqualTo(id));
    }

    private static void assertFetched(WorkProject work, boolean archived) {
        assertThat(Hibernate.isInitialized(work.getProduct())).as("fetched with the work row").isTrue();
        assertThat(work.getProduct().getArchivedAt() != null).isEqualTo(archived);
    }

    private long create(Long productId, String key, Instant createdAt) {
        return tx.execute(status -> works.saveAndFlush(draft(productId, key, createdAt)).getWorkProjectId());
    }

    /** Must run inside a transaction (references). */
    private WorkProject draft(Long productId, String key, Instant createdAt) {
        CreatorProfile profile = em.getReference(CreatorProfile.class, PROFILE);
        Product product = productId == null ? null : em.getReference(Product.class, productId);
        return new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "작업", key, HASH, createdAt);
    }

    private long product(String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 120000, ?, ?, ?, ?)",
                key, HASH, "2026-11-23 00:00:00.000000", "2026-11-23 00:00:00.000000");
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private int rows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM work_project", Integer.class);
    }
}
