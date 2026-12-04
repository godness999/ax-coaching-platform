package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/**
 * Background dispatcher and recovery (on unless {@code ai.worker-enabled=false}). Every
 * {@code ai.poll-interval} it hands the oldest PENDING jobs to at most {@code ai.max-running} worker
 * threads; every {@code ai.recovery-interval} it runs {@link AiJobExecution#recover}. Claiming happens
 * inside the worker thread, so a rejected hand-off leaves the job PENDING (no stuck RUNNING job). The
 * pool is private to this class (not a Spring Executor bean, so Boot's default task executor stays).
 * The pool and {@code inFlight} only manage this process's threads and keep one job from being handed off twice
 * here; the global RUNNING limit across every worker on the database is enforced by the claim
 * ({@link AiJobExecution#run}): a job handed off while no global slot is free is not started, stays PENDING and is
 * handed off again by a later dispatch.
 * Leaving the screen never cancels a job (API 4.3): jobs run to the end unless cancelled.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "ai", name = "worker-enabled", havingValue = "true", matchIfMissing = true)
public class AiJobWorker implements SchedulingConfigurer, DisposableBean {
    private static final Logger log = LoggerFactory.getLogger(AiJobWorker.class);

    private final AiJobRepository jobs;
    private final AiJobExecution execution;
    private final AiProperties properties;
    private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor pool;

    public AiJobWorker(AiJobRepository jobs, AiJobExecution execution, AiProperties properties) {
        this.jobs = jobs;
        this.execution = execution;
        this.properties = properties;
        int threads = properties.getMaxRunning();
        var counter = new AtomicInteger();
        this.pool = new ThreadPoolExecutor(threads, threads, 60, TimeUnit.SECONDS, new ArrayBlockingQueue<>(threads),
                runnable -> {
                    Thread thread = new Thread(runnable, "ai-job-" + counter.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                });
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(this::dispatch, properties.getPollInterval());
        registrar.addFixedDelayTask(this::recover, properties.getRecoveryInterval());
    }

    void dispatch() {
        try {
            int free = properties.getMaxRunning() - inFlight.size();
            if (free <= 0) return;
            List<Long> pending = jobs.findIdsByStatusInCreationOrder(AiJobStatus.PENDING,
                    PageRequest.of(0, properties.getMaxRunning() + inFlight.size()));
            for (Long id : pending) {
                if (free <= 0) break;
                if (!inFlight.add(id)) continue;
                try {
                    pool.execute(() -> {
                        try {
                            execution.run(id);
                        } catch (RuntimeException e) {
                            log.warn("AI job {} could not be run", id, e);
                        } finally {
                            inFlight.remove(id);
                        }
                    });
                    free--;
                } catch (RejectedExecutionException e) {
                    inFlight.remove(id);
                    break;
                }
            }
        } catch (RuntimeException e) {
            log.warn("AI job dispatch failed", e);
        }
    }

    void recover() {
        try {
            execution.recover();
        } catch (RuntimeException e) {
            log.warn("AI job recovery failed", e);
        }
    }

    @Override
    public void destroy() throws InterruptedException {
        pool.shutdown();
        if (!pool.awaitTermination(10, TimeUnit.SECONDS)) pool.shutdownNow();
    }
}
