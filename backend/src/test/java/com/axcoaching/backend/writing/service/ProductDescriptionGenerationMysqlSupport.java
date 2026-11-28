package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.dto.AiJobResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiJobService;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.work.dto.WorkPatchCommand;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.service.WorkProjectService;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import jakarta.persistence.EntityManager;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ClassUtils;

/**
 * Shared rows, jobs and test doubles of the W1-3-4 isolated MySQL tests (schema {@code ax_coaching_isolated_test}
 * only, V1~V8, no migration). Jobs are real {@code PRODUCT_DESCRIPTION} rows accepted as EP-WR-05 will (inputs read
 * and snapshot built in one transaction) and run through the real {@link AiJobExecution} (worker off,
 * {@code ai.provider=mock}).
 *
 * <p>Test doubles, all registered by {@link GenerationTestConfiguration} for these contexts only:
 * <ul>
 *   <li>{@link HookGenerator} ({@code provider='test-hook'}): the mock template's draft, after running the calling
 *   thread's {@link #DURING} hook — the "while the provider is generating" moment, outside any transaction — or the
 *   thread's {@link #OUTPUT} override. Jobs accepted with {@link AiJob#MOCK_PROVIDER} use the real mock generator.
 *   No generator calls a network.</li>
 *   <li>{@link GatedClock} (primary {@link Clock}): a thread armed with a {@link Gate} stops in its next
 *   {@code clock.instant()}. The callers make that call after taking their locks (EP-WR-08/10 and D-WK-04 after
 *   their row locks, AiJobExecution's completion, cancellation and recovery after the {@code ai_job} lock).</li>
 *   <li>Wrapped {@link ContentRevisionRepository#saveAndFlush} / {@link ContentDocumentRepository#flush}: the
 *   calling thread's {@link Fault} fails one call before or after the real call, and a thread's
 *   {@link #INSERT_GATE} pauses the AI result apply right before its version INSERT (document lock held, plain
 *   reads done).</li>
 * </ul>
 */
abstract class ProductDescriptionGenerationMysqlSupport {
    static final long PROFILE = CreatorProfile.SINGLETON_ID;
    static final Instant T0 = Instant.parse("2026-11-25T03:00:00Z");
    static final String STAMP = "2026-11-25 00:00:00.000000";
    static final String HOOK_PROVIDER = "test-hook";
    static final long WAIT_SECONDS = 15;

    static final ThreadLocal<Runnable> DURING = new ThreadLocal<>();
    static final ThreadLocal<Function<ProductDescriptionInputs, GeneratedProductDescription>> OUTPUT = new ThreadLocal<>();
    static final AtomicInteger GENERATED = new AtomicInteger();

    enum Fault { NONE, BEFORE_INSERT, AFTER_INSERT, AFTER_POINTER_FLUSH }

    static final ThreadLocal<Fault> FAULT = ThreadLocal.withInitial(() -> Fault.NONE);
    static final ThreadLocal<Gate> INSERT_GATE = new ThreadLocal<>();

    @Autowired AiJobExecution execution;
    @Autowired AiJobService aiJobs;
    @Autowired AiJobRepository jobs;
    @Autowired ProductDescriptionService service;
    @Autowired ProductDescriptionInputReader reader;
    @Autowired ResultRecorder recorder;
    @Autowired WorkProjectService workService;
    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;
    @Autowired GatedClock clock;

    private int keys;

    @BeforeEach void resetRows() {
        clearThread();
        GENERATED.set(0);
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @AfterEach void cleanRows() {
        clearThread();
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    static void clearThread() {
        DURING.remove();
        OUTPUT.remove();
        FAULT.remove();
        INSERT_GATE.remove();
    }

    // ---- rows -----------------------------------------------------------------------------------------------

    record Draft(long documentId, long workId, long productId) {}

    /** Profile values, a product, a ready DETAIL_PAGE work draft and its (empty) product description. */
    Draft draft(String key) {
        jdbc.update("UPDATE creator_profile SET workshop_name = '놋 공방', creator_name = '김유기', work_field = '유기', "
                + "activity_years = 30, region = NULL WHERE creator_profile_id = 1");
        long product = product(key + "-product");
        long[] ids = tx.execute(status -> {
            WorkProject work = new WorkProject(em.find(CreatorProfile.class, PROFILE), WorkProject.WorkType.DETAIL_PAGE,
                    em.getReference(Product.class, product), "유기 그릇 상세페이지", key + "-work00", "b".repeat(64), T0);
            em.persist(work);
            em.flush();
            long document = documents.saveAndFlush(ContentDocument.forProductDescription(work, em.find(Product.class, product), T0))
                    .getContentDocumentId();
            return new long[] {document, work.getWorkProjectId()};
        });
        assertThat(ids).isNotNull();
        jdbc.update("UPDATE work_project SET context = '선물용', concept = '단정함', step = 3 WHERE work_project_id = ?", ids[1]);
        return new Draft(ids[0], ids[1], product);
    }

    long product(String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, production_method, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 38000, '방짜', ?, REPEAT('a', 64), ?, ?)",
                key, STAMP, STAMP);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    /** As EP-WR-05 will: inputs and snapshot in one transaction, then the PENDING job (hook generator). */
    long accept(Draft d) {
        return accept(d, HOOK_PROVIDER);
    }

    long accept(Draft d, String provider) {
        String key = "gen-job-" + System.nanoTime() + "-" + (++keys);
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionById(PROFILE, d.documentId).orElseThrow();
            ProductDescriptionSnapshot snapshot = ProductDescriptionSnapshot.of(document, reader.read(document));
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, d.productId, key, "c".repeat(64),
                    snapshot.write(), ProductDescriptionSnapshot.SCHEMA_VERSION, MockProductDescriptionGenerator.PROMPT_VERSION,
                    provider, MockProductDescriptionGenerator.MODEL_NAME, T0));
            jobs.flush();
            return job.getAiJobId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    /** Runs the job on the calling thread with {@code during} as the provider moment. */
    boolean run(long job, Runnable during) {
        DURING.set(during);
        try {
            return execution.run(job);
        } finally {
            DURING.remove();
        }
    }

    long save(long doc, long version, String body) {
        return Long.parseLong(service.saveRevision(1L, doc, new RevisionCreateCommand(version, "직접 쓴 제목", body))
                .result().revision().contentRevisionId());
    }

    void confirm(long doc, long version, long revision) {
        service.confirm(1L, doc, new ConfirmRevisionCommand(version, revision));
    }

    long brand(String body) {
        Long id = tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서", body,
                "result-v1", T0).revisionId());
        assertThat(id).isNotNull();
        return id;
    }

    void changeProduct(long work, Long productId) {
        long version = jdbc.queryForObject("SELECT version FROM work_project WHERE work_project_id = ?", Long.class, work);
        workService.update(1L, work, new WorkPatchCommand(version, PatchValue.absent(), PatchValue.supplied(productId),
                PatchValue.absent(), PatchValue.absent(), PatchValue.absent()));
    }

    AiJobResponse job(long id) {
        return aiJobs.get(1L, id);
    }

    Map<String, Object> documentRow(long doc) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, updated_at "
                + "FROM content_document WHERE content_document_id = ?", doc);
    }

    List<Map<String, Object>> revisionRows(long doc) {
        return jdbc.queryForList("SELECT * FROM content_revision WHERE content_document_id = ? ORDER BY content_revision_id", doc);
    }

    /** The AI version of {@code job}, or null. */
    Map<String, Object> aiRevision(long job) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT content_revision_id, content_document_id, revision_no, "
                + "title, body, source_type, ai_job_id, confirmed_at FROM content_revision WHERE ai_job_id = ?", job);
        assertThat(rows.size()).isLessThanOrEqualTo(1);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    long aiRevisionId(long job) {
        Map<String, Object> row = aiRevision(job);
        assertThat(row).as("AI version of job " + job).isNotNull();
        return ((Number) row.get("content_revision_id")).longValue();
    }

    int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    List<?> results() {
        return tx.execute(status -> revisions.findResults(PROFILE, null, null, PageRequest.of(0, 100))
                .map(r -> r.getContentRevisionId() + ":" + r.getRevisionNo() + ":" + r.getBody()).getContent());
    }

    List<?> resultHeads() {
        return tx.execute(status -> documents.findResultHeads(PROFILE));
    }

    /**
     * Waits (bounded) until {@code count} other connections of this account run a statement containing both
     * fragments, i.e. are blocked on a lock someone holds.
     */
    void awaitWaiting(String table, String lockClause, int count) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID <> "
                    + "CONNECTION_ID() AND COMMAND = 'Query' AND LOWER(INFO) LIKE ? AND LOWER(INFO) LIKE ?",
                    Integer.class, "%" + table + "%", "%" + lockClause + "%");
            if (waiting != null && waiting >= count) return;
            TimeUnit.MILLISECONDS.sleep(20);
        }
        throw new AssertionError("no " + count + " statement(s) waiting on " + table + " " + lockClause);
    }

    static void await(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) throw new IllegalStateException("timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // ---- test doubles ----------------------------------------------------------------------------------------

    /** The mock template behind a per-thread hook (see the class comment). */
    static final class HookGenerator implements ProductDescriptionGenerator {
        @Override public String provider() { return HOOK_PROVIDER; }
        @Override public String promptVersion() { return MockProductDescriptionGenerator.PROMPT_VERSION; }
        @Override public String currentModelName() { return MockProductDescriptionGenerator.MODEL_NAME; }

        @Override public GeneratedProductDescription generate(ProductDescriptionInputs inputs, String modelName) {
            GENERATED.incrementAndGet();
            Runnable during = DURING.get();
            if (during != null) during.run();
            Function<ProductDescriptionInputs, GeneratedProductDescription> output = OUTPUT.get();
            return output != null ? output.apply(inputs) : MockProductDescriptionGenerator.compose(inputs);
        }
    }

    /** Where an armed thread stops: {@link #awaitReached} returns once it stopped, {@link #release} lets it go on. */
    static final class Gate {
        private final CountDownLatch reached = new CountDownLatch(1);
        private final CountDownLatch released = new CountDownLatch(1);

        void awaitReached() throws InterruptedException {
            if (!reached.await(WAIT_SECONDS, TimeUnit.SECONDS)) throw new AssertionError("gate not reached");
        }

        boolean wasReached() {
            return reached.getCount() == 0;
        }

        void release() {
            released.countDown();
        }

        void pass() {
            reached.countDown();
            await(released);
        }
    }

    /** The UTC system clock; a thread armed with a gate stops once inside {@code instant()}. */
    static final class GatedClock extends Clock {
        private final Clock base = Clock.systemUTC();
        private final ThreadLocal<Gate> armed = new ThreadLocal<>();
        private final ThreadLocal<Integer> skip = ThreadLocal.withInitial(() -> 0);

        void arm(Gate gate) { arm(gate, 0); }

        /** Stops in the call after the next {@code skipCalls} calls of this thread. */
        void arm(Gate gate, int skipCalls) {
            armed.set(gate);
            skip.set(skipCalls);
        }

        void disarm() {
            armed.remove();
            skip.remove();
        }

        @Override public Instant instant() {
            Gate gate = armed.get();
            if (gate != null) {
                int remaining = skip.get();
                if (remaining > 0) {
                    skip.set(remaining - 1);
                } else {
                    disarm();
                    gate.pass();
                }
            }
            return base.instant();
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return base.withZone(zone); }
    }

    /** Delegates every call; applies the calling thread's insert gate and one-shot fault. */
    static final class RepositoryHooks implements InvocationHandler {
        private final Object target;
        private final boolean revisions;

        RepositoryHooks(Object target, boolean revisions) {
            this.target = target;
            this.revisions = revisions;
        }

        @Override public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            boolean insert = revisions && method.getName().equals("saveAndFlush");
            boolean pointerFlush = !revisions && method.getName().equals("flush") && method.getParameterCount() == 0;
            if (insert) {
                Gate gate = INSERT_GATE.get();
                if (gate != null) {
                    INSERT_GATE.remove();
                    gate.pass();
                }
                if (FAULT.get() == Fault.BEFORE_INSERT) {
                    FAULT.remove();
                    throw new IllegalStateException("injected failure before the version INSERT");
                }
            }
            Object result;
            try {
                result = method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            if ((insert && FAULT.get() == Fault.AFTER_INSERT) || (pointerFlush && FAULT.get() == Fault.AFTER_POINTER_FLUSH)) {
                FAULT.remove();
                throw new IllegalStateException("injected failure after " + method.getName());
            }
            return result;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class GenerationTestConfiguration {
        @Bean HookGenerator hookProductDescriptionGenerator() {
            return new HookGenerator();
        }

        @Bean @Primary GatedClock gatedClock() {
            return new GatedClock();
        }

        @Bean static BeanPostProcessor writingRepositoryHooks() {
            return new BeanPostProcessor() {
                @Override public Object postProcessAfterInitialization(Object bean, String beanName) {
                    boolean revisionRepository = bean instanceof ContentRevisionRepository;
                    if (!revisionRepository && !(bean instanceof ContentDocumentRepository)) return bean;
                    return Proxy.newProxyInstance(bean.getClass().getClassLoader(),
                            ClassUtils.getAllInterfacesForClass(bean.getClass()), new RepositoryHooks(bean, revisionRepository));
                }
            };
        }
    }
}
