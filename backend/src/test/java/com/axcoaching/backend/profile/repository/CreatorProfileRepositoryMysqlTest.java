package com.axcoaching.backend.profile.repository;

import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.entity.CreatorProfileContent;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/**
 * Repository-level checks against the isolated {@code ax_coaching_isolated_test} schema only
 * ({@link IsolatedMysqlInitializer} refuses any other target). Run with {@code integrationTest}.
 *
 * <p>Each test resets the single profile row by DELETE + initializer INSERT. This is allowed only
 * because the schema is the dedicated test schema. Onboarding rows (created at startup) reference
 * creator_profile with RESTRICT FKs, so {@link IsolatedRows#deleteAll} removes them first.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class CreatorProfileRepositoryMysqlTest {
    private static final Instant T0 = Instant.parse("2026-11-23T01:02:03.123456789Z");
    private static final DateTimeFormatter DB_TEXT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSSSS").withZone(ZoneOffset.UTC);

    @Autowired CreatorProfileRepository repository;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    @BeforeEach void resetSingletonRow() {
        IsolatedRows.deleteAll(jdbc);
        tx.executeWithoutResult(status -> repository.insertInitialRowIfAbsent(T0));
    }

    private int rowCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM creator_profile", Integer.class);
    }

    @Test void initialRowIsEmptyVersionZeroAndStoredAsUtcMicroseconds() {
        var profile = repository.findById(CreatorProfile.SINGLETON_ID).orElseThrow();
        assertThat(profile.content()).isEqualTo(
                new CreatorProfileContent(null, null, null, null, null, null, null, null, null, null, null));
        assertThat(profile.getVersion()).isZero();
        Instant stored = Instant.parse("2026-11-23T01:02:03.123456Z");
        assertThat(profile.getCreatedAt()).isEqualTo(stored);
        assertThat(profile.getUpdatedAt()).isEqualTo(stored);
        assertThat(jdbc.queryForObject("SELECT DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s.%f') FROM creator_profile",
                String.class)).as("UTC wall clock, not JVM zone").isEqualTo(DB_TEXT.format(stored));
    }

    @Test void rerunningInitializerKeepsExistingInputVersionAndTimestamps() {
        jdbc.update("UPDATE creator_profile SET creator_name = '유기', activity_years = 30, version = 4, "
                + "updated_at = '2026-11-23 05:00:00.000001'");
        var before = jdbc.queryForMap("SELECT * FROM creator_profile");
        tx.executeWithoutResult(status -> repository.insertInitialRowIfAbsent(Instant.parse("2027-01-01T00:00:00Z")));
        tx.executeWithoutResult(status -> repository.insertInitialRowIfAbsent(Instant.parse("2027-01-02T00:00:00Z")));
        assertThat(rowCount()).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT * FROM creator_profile")).isEqualTo(before);
    }

    @Test void missingRowIsEmptyAndReadsNeverCreateIt() {
        IsolatedRows.deleteAll(jdbc);
        assertThat(repository.findById(CreatorProfile.SINGLETON_ID)).isEmpty();
        Optional<CreatorProfile> locked =
                tx.execute(status -> repository.findByIdForUpdate(CreatorProfile.SINGLETON_ID));
        assertThat(locked).isEmpty();
        assertThat(rowCount()).isZero();
    }

    @Test void changeFlushIncrementsVersionAndNoOpDoesNot() {
        Instant changed = Instant.parse("2026-11-23T02:00:00.654321999Z");
        var content = new CreatorProfileContent("  유기  ", "칠보", "팔찌\n반지", null, "유기공방", 12,
                "경기도 안성시", "C", "@yugi", null, null);
        tx.executeWithoutResult(status -> {
            var profile = repository.findByIdForUpdate(CreatorProfile.SINGLETON_ID).orElseThrow();
            assertThat(profile.changeContent(content, changed)).isTrue();
        });
        var saved = repository.findById(CreatorProfile.SINGLETON_ID).orElseThrow();
        assertThat(saved.content()).isEqualTo(content);
        assertThat(saved.getVersion()).isEqualTo(1L);
        assertThat(saved.getUpdatedAt()).isEqualTo(Instant.parse("2026-11-23T02:00:00.654321Z"));

        tx.executeWithoutResult(status -> assertThat(repository.findByIdForUpdate(CreatorProfile.SINGLETON_ID)
                .orElseThrow().changeContent(content, Instant.parse("2027-01-01T00:00:00Z"))).isFalse());
        var unchanged = repository.findById(CreatorProfile.SINGLETON_ID).orElseThrow();
        assertThat(unchanged.getVersion()).isEqualTo(1L);
        assertThat(unchanged.getUpdatedAt()).isEqualTo(saved.getUpdatedAt());
    }

    @Test void checkConstraintsUseErdRanges() {
        for (String sql : new String[]{
                "UPDATE creator_profile SET activity_years = 0",
                "UPDATE creator_profile SET activity_years = 100",
                "UPDATE creator_profile SET region_code = 'a'",
                "UPDATE creator_profile SET region_code = '1'",
                "UPDATE creator_profile SET region_code = ''",
                "UPDATE creator_profile SET version = -1",
                "INSERT INTO creator_profile (creator_profile_id, version, created_at, updated_at) "
                        + "VALUES (2, 0, '2026-11-23 00:00:00', '2026-11-23 00:00:00')"}) {
            // MySQL 3819 = "Check constraint ... is violated". Plain JdbcTemplate leaves 3819
            // uncategorized; the JPA path translates it to DataIntegrityViolationException (service test).
            var thrown = catchThrowable(() -> jdbc.update(sql));
            assertThat(thrown).as(sql).isInstanceOf(DataAccessException.class);
            assertThat(((DataAccessException) thrown).getMostSpecificCause()).as(sql)
                    .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getErrorCode()).isEqualTo(3819));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM creator_profile", Integer.class)).isEqualTo(1);
        // DB range is A~Z (ERD 4.1); the narrower A~Q allow-list is a service rule.
        assertThat(jdbc.update("UPDATE creator_profile SET region_code = 'Z', activity_years = 99")).isEqualTo(1);
        assertThat(jdbc.update("UPDATE creator_profile SET region_code = NULL, activity_years = NULL")).isEqualTo(1);
    }

    @Test void forUpdateBlocksSecondWriterUntilLockTimeout() throws Exception {
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var holder = pool.submit(() -> tx.executeWithoutResult(status -> {
                repository.findByIdForUpdate(CreatorProfile.SINGLETON_ID).orElseThrow();
                locked.countDown();
                try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                jdbc.execute("SET SESSION innodb_lock_wait_timeout = 1");
                try {
                    repository.findByIdForUpdate(CreatorProfile.SINGLETON_ID);
                } finally {
                    jdbc.execute("SET SESSION innodb_lock_wait_timeout = DEFAULT");
                }
            })).isInstanceOf(PessimisticLockingFailureException.class);
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    /** Characterizes the commit-time @Version check. Its HTTP mapping is an open item (not decided here). */
    @Test void staleUnlockedEntityFailsAtFlushWithOptimisticLockException() {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            var stale = repository.findById(CreatorProfile.SINGLETON_ID).orElseThrow();
            jdbc.update("UPDATE creator_profile SET version = version + 1");
            stale.changeContent(new CreatorProfileContent("늦은 쪽", null, null, null, null, null, null, null,
                    null, null, null), Instant.parse("2026-11-23T03:00:00Z"));
        })).isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(jdbc.queryForObject("SELECT creator_name FROM creator_profile", String.class)).isNull();
    }
}
