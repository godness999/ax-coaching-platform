package com.axcoaching.backend.support;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/**
 * Isolated MySQL lock check: while one transaction holds the lock taken by {@code acquire}, a second
 * transaction running the same {@code acquire} must fail with a lock timeout (1 s), and succeed once the
 * first commits. The rows must already be committed by the caller, who also removes them afterwards.
 */
public final class LockAssertions {
    private LockAssertions() {}

    public static void assertBlocksCompetingTransaction(TransactionTemplate tx, JdbcTemplate jdbc, Runnable acquire)
            throws Exception {
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var holder = pool.submit(() -> tx.executeWithoutResult(status -> {
                acquire.run();
                locked.countDown();
                try {
                    if (!release.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Lock test timed out");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                jdbc.execute("SET SESSION innodb_lock_wait_timeout = 1");
                try { acquire.run(); }
                finally { jdbc.execute("SET SESSION innodb_lock_wait_timeout = DEFAULT"); }
            })).isInstanceOf(PessimisticLockingFailureException.class);
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
            tx.executeWithoutResult(status -> acquire.run());
        } finally {
            release.countDown();
            pool.shutdown();
            if (!pool.awaitTermination(20, TimeUnit.SECONDS)) throw new IllegalStateException("Lock holder still running");
        }
    }
}
