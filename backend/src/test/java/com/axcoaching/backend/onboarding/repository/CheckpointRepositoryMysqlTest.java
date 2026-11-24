package com.axcoaching.backend.onboarding.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.CheckpointStatus;
import com.axcoaching.backend.onboarding.entity.OnboardingCheckpoint;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Isolated MySQL only (Flyway V7). The stage summary rows: re-runnable initialization that never
 * overwrites a summary, the per-stage row lock, the V7 CHECKs/FK; and the product read used for the
 * PRODUCTS stage inputs (creation order, no lock). Server-start initialization of these rows is wired in
 * the service layer, so tests insert and remove them with the repository and {@link IsolatedRows}.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class CheckpointRepositoryMysqlTest {
    private static final Instant T0 = Instant.parse("2026-11-24T06:00:00.123456789Z");
    private static final Instant T1 = Instant.parse("2026-11-24T06:00:01Z");
    private static final String TS = "2026-11-24 06:00:00.000000";
    private static final String HASH = "c".repeat(64);
    private static final String SECTIONS = "[{\"heading\": \"작가님과 작업\", \"body\": \"작가님: 예시\"}]";

    @Autowired OnboardingCheckpointRepository checkpoints;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    @BeforeEach void clear() {
        IsolatedRows.deleteResults(jdbc);
    }

    @AfterEach void cleanUp() {
        IsolatedRows.deleteResults(jdbc);
        IsolatedRows.deleteProducts(jdbc);
    }

    private void initialize(Instant now) {
        tx.executeWithoutResult(status -> checkpoints.insertInitialRowsIfAbsent(now));
    }

    private List<Map<String, Object>> rows() {
        return jdbc.queryForList("SELECT stage_key, sort_order, sections, input_hash, signature_version, built_at, "
                + "accepted_at, accepted_revision_id, version, created_at, updated_at FROM onboarding_checkpoint "
                + "WHERE creator_profile_id = 1 ORDER BY sort_order");
    }

    /** ERD-25 (checkpoint part): 5 rows once; a re-run keeps a built summary as it is. */
    @Test void initializationAddsFiveRowsOnceAndKeepsExistingSummaries() {
        initialize(T0);
        List<Map<String, Object>> fresh = rows();
        assertThat(fresh).extracting(r -> r.get("stage_key"))
                .containsExactly("ABOUT", "START", "BRAND", "PRODUCTS", "DESIGN");
        assertThat(fresh).extracting(r -> r.get("sort_order")).containsExactly(0, 1, 2, 3, 4);
        assertThat(fresh).allSatisfy(r -> {
            assertThat(r.get("sections")).isNull();
            assertThat(r.get("signature_version")).isEqualTo(1);
            assertThat(r.get("version")).isEqualTo(0L);
        });
        assertThat(Arrays.stream(CheckpointStage.values()).map(CheckpointStage::getSortOrder))
                .as("Java fixed order matches the inserted rows").containsExactly(0, 1, 2, 3, 4);

        tx.executeWithoutResult(status -> {
            OnboardingCheckpoint about = checkpoints.findByProfileAndStageForUpdate(1L, CheckpointStage.ABOUT).orElseThrow();
            assertThat(about.status(HASH)).isEqualTo(CheckpointStatus.NOT_BUILT);
            assertThat(about.build(SECTIONS, HASH, 1, T1)).isTrue();
            checkpoints.flush();
        });
        List<Map<String, Object>> built = rows();
        assertThat(built.getFirst()).containsEntry("input_hash", HASH).containsEntry("version", 1L);

        initialize(T1);
        assertThat(rows()).as("re-run never overwrites").isEqualTo(built);
        tx.executeWithoutResult(status -> assertThat(checkpoints.findByProfileAndStageForUpdate(1L, CheckpointStage.ABOUT)
                .orElseThrow().status(HASH)).isEqualTo(CheckpointStatus.READY));
    }

    @Test void stageLockBlocksTheSameStageOnly() throws Exception {
        initialize(T0);
        LockAssertions.assertBlocksCompetingTransaction(tx, jdbc,
                () -> checkpoints.findByProfileAndStageForUpdate(1L, CheckpointStage.START).orElseThrow());
        LockAssertions.assertDoesNotBlock(tx, jdbc,
                () -> checkpoints.findByProfileAndStageForUpdate(1L, CheckpointStage.START).orElseThrow(),
                () -> checkpoints.findByProfileAndStageForUpdate(1L, CheckpointStage.BRAND).orElseThrow());
        tx.executeWithoutResult(status ->
                assertThat(checkpoints.findByProfileAndStageForUpdate(2L, CheckpointStage.START)).isEmpty());
    }

    @Test void constraintsRejectInconsistentSummaries() {
        initialize(T0);
        String update = "UPDATE onboarding_checkpoint SET %s WHERE creator_profile_id = 1 AND stage_key = 'ABOUT'";
        rejects(update.formatted("sections = ?"), SECTIONS);                                  // built needs hash/time
        rejects(update.formatted("input_hash = ?"), HASH);
        rejects(update.formatted("accepted_at = ?"), TS);                                     // accepted needs built
        rejects(update.formatted("sections = ?, input_hash = ?, built_at = ?"), "{not json", HASH, TS);
        rejects(update.formatted("accepted_revision_id = ?"), Long.MAX_VALUE);                // revision FK
        rejects(update.formatted("signature_version = 0"));
        rejects(update.formatted("version = -1"));
        rejects(update.formatted("stage_key = 'START'"));                                     // (profile, stage) UNIQUE
        rejects(update.formatted("sort_order = 4"));                                          // (profile, order) UNIQUE
        rejects(update.formatted("sort_order = 5"));
        rejects(update.formatted("stage_key = 'about'"));                                     // case sensitive code
        rejects("INSERT INTO onboarding_checkpoint (creator_profile_id, stage_key, sort_order, created_at, updated_at) "
                + "VALUES (2, 'ABOUT', 0, ?, ?)", TS, TS);                                    // profile FK
        assertThat(jdbc.update(update.formatted("sections = ?, input_hash = ?, built_at = ?"), SECTIONS, HASH, TS))
                .as("a consistent built row is accepted").isEqualTo(1);
        assertThat(rows()).hasSize(5);
    }

    /** PRODUCTS inputs: the profile's products in creation order (created_at, then ID), no lock. */
    @Test void productsAreReadInCreationOrder() {
        tx.executeWithoutResult(status -> {
            String insert = "INSERT INTO product (creator_profile_id, name, created_at, updated_at) VALUES (1, ?, ?, ?)";
            jdbc.update(insert, "늦게 만든 상품", "2026-11-24 06:00:02.000000", TS);
            jdbc.update(insert, "먼저 만든 상품 1", "2026-11-24 06:00:01.000000", TS);
            jdbc.update(insert, "먼저 만든 상품 2", "2026-11-24 06:00:01.000000", TS);
            List<Product> ordered = products.findAllByCreatorProfileIdInCreationOrder(1L);
            assertThat(ordered).extracting(p -> p.content().name())
                    .containsExactly("먼저 만든 상품 1", "먼저 만든 상품 2", "늦게 만든 상품");
            assertThat(ordered.get(0).getProductId()).isLessThan(ordered.get(1).getProductId());
            assertThat(products.findAllByCreatorProfileIdInCreationOrder(2L)).isEmpty();
            status.setRollbackOnly();
        });
    }

    private void rejects(String sql, Object... args) {
        assertThatThrownBy(() -> jdbc.update(sql, args)).as(sql + " " + Arrays.toString(args))
                .isInstanceOf(DataAccessException.class);
    }
}
