package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import jakarta.persistence.EntityManager;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ClassUtils;

/**
 * W1-2-4 failures of EP-WR-08/10 against the isolated {@code ax_coaching_isolated_test} schema only: a failure after
 * statements already ran inside the write transaction rolls back the version INSERT, the {@code confirmed_at} UPDATE
 * and the document UPDATE together, and a lock wait timeout leaves nothing; a later request then succeeds. No
 * production code has a failure branch: this context wraps the {@link ContentDocumentRepository} bean (test-only
 * {@link BeanPostProcessor}) so that one {@code flush()} can fail before or after the real flush, and its pool
 * starts every connection with a 2 s {@code innodb_lock_wait_timeout} (Hikari init SQL, like
 * {@code ProductDescriptionLockTimeoutMysqlTest}).
 */
@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=SET SESSION innodb_lock_wait_timeout = 2")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@Import(ProductDescriptionRevisionFailureMysqlTest.FlushFaultConfiguration.class)
class ProductDescriptionRevisionFailureMysqlTest {
    private static final long PROFILE = CreatorProfile.SINGLETON_ID;
    private static final Instant T0 = Instant.parse("2026-11-27T02:00:00Z");
    private static final String STAMP = "2026-11-27 00:00:00.000000";

    /** One-shot fault of the next {@code ContentDocumentRepository.flush()}. */
    enum Fault { NONE, BEFORE_FLUSH, AFTER_FLUSH }

    static volatile Fault fault = Fault.NONE;

    @Autowired ProductDescriptionService service;
    @Autowired ContentDocumentRepository documents;
    @Autowired WorkProjectRepository works;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;
    @Autowired ProductDescriptionReviewSupport reviewSupport;

    @BeforeEach @AfterEach void reset() {
        fault = Fault.NONE;
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void thisContextUsesTheShortLockWaitAndTheWrappedRepository() {
        assertThat(jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class)).isEqualTo(2);
        assertThat(Proxy.isProxyClass(documents.getClass())).isTrue();
        assertThat(Proxy.getInvocationHandler(documents)).isInstanceOf(FaultingHandler.class);
    }

    /** INSERT ran (saveAndFlush), the pointer UPDATE never did: the version row is rolled back. */
    @Test void failureAfterTheVersionInsertLeavesNeitherVersionNorPointer() {
        long doc = document(work(product("fail-p-0001"), "fail-w-00000001"));
        save(doc, 0, "v1");
        Map<String, Object> before = documentRow(doc);
        List<Map<String, Object>> versions = revisionRows(doc);

        fault = Fault.BEFORE_FLUSH;
        assertThatThrownBy(() -> save(doc, 1, "실패할 본문")).hasMessageContaining("injected");
        assertThat(revisionRows(doc)).isEqualTo(versions);
        assertThat(documentRow(doc)).isEqualTo(before);

        fault = Fault.AFTER_FLUSH;                     // INSERT and pointer UPDATE both executed, then failure
        assertThatThrownBy(() -> save(doc, 1, "실패할 본문")).hasMessageContaining("injected");
        assertThat(revisionRows(doc)).isEqualTo(versions);
        assertThat(documentRow(doc)).isEqualTo(before);

        var retry = service.saveRevision(1L, doc, new RevisionCreateCommand(1, "제목", "다시 저장"));
        assertThat(retry.created()).isTrue();
        assertThat(retry.result().revision().revisionNo()).as("no number was used by the failed attempts").isEqualTo(2);
        assertThat(documentRow(doc)).containsEntry("version", 2L);
    }

    /** confirmed_at UPDATE and document UPDATE both executed, then failure: both are rolled back. */
    @Test void failureAfterTheConfirmationStatementsRestoresConfirmedAtAndThePointer() {
        long doc = document(work(product("fail-p-0002"), "fail-w-00000002"));
        long v1 = save(doc, 0, "본문");
        Map<String, Object> before = documentRow(doc);

        fault = Fault.AFTER_FLUSH;
        assertThatThrownBy(() -> service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1))).hasMessageContaining("injected");
        assertThat(jdbc.queryForObject("SELECT confirmed_at FROM content_revision WHERE content_revision_id = ?",
                Object.class, v1)).as("confirmed_at rolled back").isNull();
        assertThat(documentRow(doc)).isEqualTo(before);

        var retry = service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1));
        assertThat(retry.confirmedNow()).as("not mistaken for a repeat").isTrue();
        assertThat(documentRow(doc)).containsEntry("confirmed_revision_id", v1).containsEntry("version", 2L);
    }

    @Test void lockWaitTimeoutOnTheDocumentWritesNothingAndTheRetrySucceeds() throws Exception {
        long doc = document(work(product("fail-p-0003"), "fail-w-00000003"));
        long v1 = save(doc, 0, "본문");
        Map<String, Object> before = documentRow(doc);

        LockAssertions.whileHeld(tx, () -> documents.findProductDescriptionByIdForUpdate(PROFILE, doc).orElseThrow(), () -> {
            assertThatThrownBy(() -> save(doc, 1, "잠금 대기")).isInstanceOf(PessimisticLockingFailureException.class);
            assertThatThrownBy(() -> service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1)))
                    .isInstanceOf(PessimisticLockingFailureException.class);
        });
        assertThat(documentRow(doc)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_revision WHERE content_document_id = ?",
                Integer.class, doc)).isOne();
        assertThat(service.saveRevision(1L, doc, new RevisionCreateCommand(1, "제목", "잠금 뒤")).created()).isTrue();
    }

    /** D-WK-04 holds the work row: the document write waits on its shared work lock, times out, writes nothing. */
    @Test void lockWaitTimeoutOnTheWorkLockWritesNothing() throws Exception {
        long work = work(product("fail-p-0004"), "fail-w-00000004");
        long doc = document(work);
        save(doc, 0, "본문");
        Map<String, Object> before = documentRow(doc);

        LockAssertions.whileHeld(tx, () -> works.findByIdAndCreatorProfileIdForUpdate(work, PROFILE).orElseThrow(),
                () -> assertThatThrownBy(() -> save(doc, 1, "작업 잠금 대기"))
                        .isInstanceOf(PessimisticLockingFailureException.class));
        assertThat(documentRow(doc)).isEqualTo(before);
        assertThat(service.saveRevision(1L, doc, new RevisionCreateCommand(1, "제목", "작업 잠금 뒤")).created()).isTrue();
    }

    // ---- W2-4-3: 검토 제안 반영 버전 기록(API B14.3 EP-RV-05 12번, ‘부분 반영 없음’) --------------------------------
    // 같은 실패 주입 컨텍스트를 재사용한다(새 Spring 컨텍스트·연결 풀을 만들지 않음). 호출 순서는 W2-4-4가 따를 순서와 같다.

    /** 반영 버전 INSERT(flush)는 실행됐고 포인터 UPDATE는 실행되기 전에 실패: 버전 행도 포인터도 남지 않는다. */
    @Test void reviewApplicationFailingAfterTheVersionInsertLeavesNothing() {
        long doc = document(work(product("fail-p-0005"), "fail-w-00000005"));
        long v1 = save(doc, 0, "첫 문장. 두 번째 문장.");
        Map<String, Object> before = documentRow(doc);
        List<Map<String, Object>> versions = revisionRows(doc);

        fault = Fault.BEFORE_FLUSH;
        assertThatThrownBy(() -> applyReview(doc, v1, "고친 첫 문장. 두 번째 문장.")).hasMessageContaining("injected");
        assertThat(revisionRows(doc)).isEqualTo(versions);
        assertThat(documentRow(doc)).isEqualTo(before);

        var retry = applyReview(doc, v1, "고친 첫 문장. 두 번째 문장.");
        assertThat(retry.revision().revisionNo()).as("실패한 시도는 번호를 쓰지 않았다").isEqualTo(2);
        assertThat(retry.revision().sourceType()).isEqualTo("REVIEW_APPLIED");
        assertThat(documentRow(doc)).containsEntry("current_revision_id", Long.parseLong(retry.revision().contentRevisionId()))
                .containsEntry("version", 2L);
    }

    /** 포인터 UPDATE와 version 증가까지 flush된 뒤 실패: 모두 롤백되고 확정본(confirmed_at 포함)도 그대로다. */
    @Test void reviewApplicationFailingAfterThePointerFlushLeavesNothing() {
        long doc = document(work(product("fail-p-0006"), "fail-w-00000006"));
        long v1 = save(doc, 0, "첫 문장. 두 번째 문장.");
        service.confirm(1L, doc, new ConfirmRevisionCommand(1, v1));
        Map<String, Object> before = documentRow(doc);
        List<Map<String, Object>> versions = revisionRows(doc);

        fault = Fault.AFTER_FLUSH;
        assertThatThrownBy(() -> applyReview(doc, v1, "고친 본문")).hasMessageContaining("injected");
        assertThat(revisionRows(doc)).isEqualTo(versions);
        assertThat(documentRow(doc)).isEqualTo(before);

        var retry = applyReview(doc, v1, "고친 본문");
        assertThat(retry.revision().revisionNo()).isEqualTo(2);
        assertThat(retry.document().confirmedRevisionId()).isEqualTo(String.valueOf(v1));
        assertThat(documentRow(doc)).containsEntry("confirmed_revision_id", v1).containsEntry("version", 3L);
    }

    /** 사전 조회(별도 읽기 전용) → 호출자 쓰기 트랜잭션: 잠금 → 반영 버전 기록 → 커밋. */
    private com.axcoaching.backend.writing.dto.DocumentRevisionMutationResponse applyReview(long doc, long source,
                                                                                            String body) {
        long workId = reviewSupport.writeTarget(1L, doc);
        TransactionTemplate write = new TransactionTemplate(tx.getTransactionManager());
        write.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return write.execute(status -> reviewSupport.recordReviewApplied(
                reviewSupport.lockForApplication(1L, doc, workId), source, body));
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private long save(long doc, long version, String body) {
        return Long.parseLong(service.saveRevision(1L, doc, new RevisionCreateCommand(version, "제목", body))
                .result().revision().contentRevisionId());
    }

    private Map<String, Object> documentRow(long id) {
        return jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, updated_at "
                + "FROM content_document WHERE content_document_id = ?", id);
    }

    private List<Map<String, Object>> revisionRows(long doc) {
        return jdbc.queryForList("SELECT * FROM content_revision WHERE content_document_id = ? ORDER BY content_revision_id",
                doc);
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

    private long document(long workId) {
        Long id = tx.execute(status -> {
            WorkProject work = em.find(WorkProject.class, workId);
            return documents.saveAndFlush(ContentDocument.forProductDescription(work,
                    em.find(Product.class, work.getProductId()), T0)).getContentDocumentId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    // ---- test-only repository wrapper ---------------------------------------------------------------------

    /** Delegates every call; the next {@code flush()} fails once when {@link #fault} is set. */
    static final class FaultingHandler implements java.lang.reflect.InvocationHandler {
        private final Object target;

        FaultingHandler(Object target) { this.target = target; }

        @Override public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) throws Throwable {
            boolean flush = method.getName().equals("flush") && method.getParameterCount() == 0;
            Fault current = fault;
            if (flush && current == Fault.BEFORE_FLUSH) {
                fault = Fault.NONE;
                throw new IllegalStateException("injected failure before the document flush");
            }
            Object result;
            try {
                result = method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            if (flush && current == Fault.AFTER_FLUSH) {
                fault = Fault.NONE;
                throw new IllegalStateException("injected failure after the document flush");
            }
            return result;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FlushFaultConfiguration {
        @Bean static BeanPostProcessor contentDocumentRepositoryFaults() {
            return new BeanPostProcessor() {
                @Override public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (!(bean instanceof ContentDocumentRepository)) return bean;
                    return Proxy.newProxyInstance(ContentDocumentRepository.class.getClassLoader(),
                            ClassUtils.getAllInterfacesForClass(bean.getClass()), new FaultingHandler(bean));
                }
            };
        }
    }
}
