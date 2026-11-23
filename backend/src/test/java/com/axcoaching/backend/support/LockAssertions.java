package com.axcoaching.backend.support;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/**
 * Isolated MySQL lock checks: while one transaction holds the lock taken by {@code hold}, a second
 * transaction runs {@code competitor} with a 1 s lock wait timeout. The rows must already be committed by
 * the caller, who also removes them afterwards.
 */
public final class LockAssertions {
    private LockAssertions() {}

    /** The same {@code acquire} in a second transaction times out, and succeeds once the first commits. */
    public static void assertBlocksCompetingTransaction(TransactionTemplate tx, JdbcTemplate jdbc, Runnable acquire)
            throws Exception {
        assertBlocks(tx, jdbc, acquire, acquire);
    }

    /** {@code competitor} times out while {@code hold} is held, and succeeds once the holder commits. */
    public static void assertBlocks(TransactionTemplate tx, JdbcTemplate jdbc, Runnable hold, Runnable competitor)
            throws Exception {
        whileHeld(tx, hold, () -> assertThatThrownBy(() -> withShortLockWait(tx, jdbc, competitor))
                .isInstanceOf(PessimisticLockingFailureException.class));
        tx.executeWithoutResult(status -> competitor.run());
    }

    /** {@code competitor} completes (1 s lock wait timeout) while {@code hold} is still held. */
    public static void assertDoesNotBlock(TransactionTemplate tx, JdbcTemplate jdbc, Runnable hold, Runnable competitor)
            throws Exception {
        whileHeld(tx, hold, () -> withShortLockWait(tx, jdbc, competitor));
    }

    /** Runs {@code competitor} in its own transaction with a 1 s lock wait timeout (reset afterwards). */
    public static void withShortLockWait(TransactionTemplate tx, JdbcTemplate jdbc, Runnable competitor) {
        tx.executeWithoutResult(status -> {
            jdbc.execute("SET SESSION innodb_lock_wait_timeout = 1");
            try { competitor.run(); }
            finally { jdbc.execute("SET SESSION innodb_lock_wait_timeout = DEFAULT"); }
        });
    }

    /** Runs {@code during} while another transaction holds what {@code hold} acquired, then commits it. */
    public static void whileHeld(TransactionTemplate tx, Runnable hold, Runnable during) throws Exception {
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var holder = pool.submit(() -> tx.executeWithoutResult(status -> {
                hold.run();
                locked.countDown();
                try {
                    if (!release.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Lock test timed out");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            during.run();
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdown();
            if (!pool.awaitTermination(20, TimeUnit.SECONDS)) throw new IllegalStateException("Lock holder still running");
        }
    }
}
