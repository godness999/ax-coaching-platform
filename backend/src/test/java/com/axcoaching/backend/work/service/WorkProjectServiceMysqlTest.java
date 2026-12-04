package com.axcoaching.backend.work.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.LockAssertions;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.transaction.support.TransactionTemplate;
import com.axcoaching.backend.work.dto.WorkCreateCommand;
import com.axcoaching.backend.work.dto.WorkCreateRequest;
import com.axcoaching.backend.work.dto.WorkListQuery;
import com.axcoaching.backend.work.dto.WorkPatchCommand;
import com.axcoaching.backend.work.dto.WorkPatchRequest;
import com.axcoaching.backend.work.dto.WorkProjectResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

/**
 * D-WK-01~04 service flows against the isolated {@code ax_coaching_isolated_test} schema only: commits and
 * re-reads, replay and key reuse, product relations, same-version races and rollback of rejected saves.
 * Requests go through the real DTOs (normalization) and the Spring JSON mapper.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class WorkProjectServiceMysqlTest {
    @Autowired WorkProjectService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired OnboardingInitializer initializer;
    @Autowired ProductRepository products;
    @Autowired WorkProjectRepository works;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    /**
     * D-WK-02 reads the product FOR SHARE: while a product writer holds the row (archiving it, uncommitted),
     * creation waits instead of reading the old state, then sees the committed archive and stores nothing.
     * An unlocked read would see "not archived" and insert a draft pointing to an archived product.
     */
    @Test void creationWaitsForAConcurrentProductWriterAndSeesItsCommit() throws Exception {
        long product = product("work-svc-product-0005", "놋쇠", "1000");
        var request = create("{\"workType\":\"PRINT\",\"productId\":\"" + product + "\"}");
        var pool = Executors.newSingleThreadExecutor();
        try {
            AtomicReference<Future<WorkProjectService.CreationResult>> creation = new AtomicReference<>();
            LockAssertions.whileHeld(tx, () -> {
                products.findByIdAndCreatorProfileIdForUpdate(product, 1L).orElseThrow();
                jdbc.update("UPDATE product SET archived_at = '2026-11-23 06:00:00.000000' WHERE product_id = ?", product);
            }, () -> {
                creation.set(pool.submit(() -> service.create(1L, "work-svc-share-000001", request)));
                assertThatThrownBy(() -> creation.get().get(1, TimeUnit.SECONDS))
                        .as("blocked by the writer's row lock").isInstanceOf(TimeoutException.class);
            });
            var outcome = catchThrowable(() -> creation.get().get(15, TimeUnit.SECONDS));
            assertThat(outcome).isInstanceOf(ExecutionException.class).cause().isInstanceOf(ApiException.class);
            var error = (ApiException) outcome.getCause();
            assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
            assertThat(error.fieldErrors()).extracting(e -> e.field()).containsExactly("productId");
            assertThat(rows()).isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    /** The creation's shared lock lasts through the INSERT until commit: a product writer waits for it. */
    @Test void creationSequenceHoldsTheProductShareLockUntilCommit() throws Exception {
        long product = product("work-svc-product-0006", "놋쇠", "1000");
        LockAssertions.assertBlocks(tx, jdbc, () -> {
            Product read = products.findByIdAndCreatorProfileIdForShare(product, 1L).orElseThrow();
            works.saveAndFlush(new WorkProject(em.getReference(CreatorProfile.class, 1L), WorkProject.WorkType.PRINT,
                    read, null, "work-svc-share-000002", "a".repeat(64), Instant.parse("2026-11-23T00:00:00Z")));
        }, () -> products.findByIdAndCreatorProfileIdForUpdate(product, 1L).orElseThrow());
        assertThat(rows()).isOne();
    }

    @Test void createGetAndListReturnTheCommittedState() {
        long product = product("work-svc-product-0001", "놋쇠", "120000");
        var first = service.create(1L, "work-svc-create-0001",
                create("{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\",\"title\":\" 유기 그릇 상세페이지 \"}"));
        var second = service.create(1L, "work-svc-create-0002", create("{\"workType\":\"PRINT\",\"title\":\"  \"}"));

        assertThat(first.replayed()).isFalse();
        var created = first.workProject();
        assertThat(created.title()).isEqualTo(" 유기 그릇 상세페이지 ");
        assertThat(created.productId()).isEqualTo(Long.toString(product));
        assertThat(created.productAvailable()).isTrue();
        assertThat(created.status()).isEqualTo("DRAFT");
        assertThat(created.step()).isZero();
        assertThat(created.version()).isEqualTo("0");
        assertThat(second.workProject().title()).as("blank → null").isNull();

        assertThat(service.get(1L, Long.parseLong(created.workProjectId()))).isEqualTo(created);
        var page = service.list(1L, new WorkListQuery(0, 100));
        assertThat(page.items()).extracting(WorkProjectResponse::workProjectId)
                .as("newest first").containsExactly(second.workProject().workProjectId(), created.workProjectId());
        assertThat(page.items().get(1)).isEqualTo(created);
        assertThat(page.totalElements()).isEqualTo("2");
        assertThat(code(() -> service.get(1L, Long.parseLong(created.workProjectId()) + 1000)))
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test void emptyListIsNormalButMissingProfileIs503() {
        assertThat(service.list(1L, new WorkListQuery(0, 100)).items()).isEmpty();
        IsolatedRows.deleteAll(jdbc);
        assertThat(code(() -> service.list(1L, new WorkListQuery(0, 100)))).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(code(() -> service.create(1L, "work-svc-noprof-0001", create("{\"workType\":\"PRINT\"}"))))
                .isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(rows()).isZero();
    }

    @Test void resentCreationReplaysTheCurrentStateAndKeyReuseIsRejected() {
        var request = create("{\"workType\":\"SNS_IMAGE\",\"title\":\"한 장\"}");
        var created = service.create(1L, "work-svc-replay-0001", request).workProject();
        service.update(1L, Long.parseLong(created.workProjectId()), patch("{\"expectedVersion\":\"0\",\"context\":\"이야기\"}"));

        var replay = service.create(1L, "work-svc-replay-0001", create("{\"workType\":\"SNS_IMAGE\",\"title\":\"한 장\",\"productId\":null}"));
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.workProject().workProjectId()).isEqualTo(created.workProjectId());
        assertThat(replay.workProject().version()).as("current state after the edit").isEqualTo("1");
        assertThat(replay.workProject().context()).isEqualTo("이야기");

        assertThat(code(() -> service.create(1L, "work-svc-replay-0001", create("{\"workType\":\"SNS_IMAGE\",\"title\":\"다른 이름\"}"))))
                .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        assertThat(rows()).isOne();
    }

    @Test void concurrentSameKeyCreationsMakeOneRow() throws Exception {
        var request = create("{\"workType\":\"DETAIL_PAGE\",\"title\":\"동시\"}");
        List<WorkProjectService.CreationResult> results = race(2, () -> service.create(1L, "work-svc-race-000001", request));

        assertThat(rows()).isOne();
        assertThat(results).extracting(r -> r.workProject().workProjectId()).containsOnly(
                results.get(0).workProject().workProjectId());
        assertThat(results).filteredOn(WorkProjectService.CreationResult::replayed).hasSize(1);
    }

    @Test void productReferenceMustExistAndNotBeArchivedOnCreateAndUpdate() {
        long archived = product("work-svc-product-0002", "놋쇠", "1000");
        jdbc.update("UPDATE product SET archived_at = '2026-11-23 06:00:00.000000' WHERE product_id = ?", archived);

        // AUTH-1-1 계약(API.md 인증 절): 없거나 남의 상품은 404, 보관된 자기 상품은 422 productId 필드 오류다.
        assertThat(code(() -> service.create(1L, "work-svc-relation-01",
                create("{\"workType\":\"PRINT\",\"productId\":\"999999999\"}")))).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(fieldError(() -> service.create(1L, "work-svc-relation-02",
                create("{\"workType\":\"PRINT\",\"productId\":\"" + archived + "\"}")))).isEqualTo("productId");
        assertThat(rows()).as("rejected creations store nothing").isZero();

        long id = id(service.create(1L, "work-svc-relation-03", create("{\"workType\":\"PRINT\"}")).workProject());
        assertThat(code(() -> service.update(1L, id, patch("{\"expectedVersion\":\"0\",\"productId\":\"999999999\"}"))))
                .as("not a 500 from the FK").isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(fieldError(() -> service.update(1L, id, patch("{\"expectedVersion\":\"0\",\"productId\":\"" + archived + "\"}"))))
                .isEqualTo("productId");
        assertThat(service.get(1L, id).version()).isEqualTo("0");
        assertThat(service.get(1L, id).productId()).isNull();
    }

    @Test void keptProductArchivedLaterStaysReferencedButBlocksAdvance() {
        long product = product("work-svc-product-0003", "놋쇠", "1000");
        long id = id(service.create(1L, "work-svc-archive-001",
                create("{\"workType\":\"PRINT\",\"productId\":\"" + product + "\"}")).workProject());
        jdbc.update("UPDATE product SET archived_at = '2026-11-23 06:00:00.000000' WHERE product_id = ?", product);

        var saved = service.update(1L, id, patch("{\"expectedVersion\":\"0\",\"title\":\"이름\"}"));
        assertThat(saved.productId()).isEqualTo(Long.toString(product));
        assertThat(saved.productAvailable()).isFalse();
        assertThat(code(() -> service.update(1L, id, patch("{\"expectedVersion\":\"1\",\"step\":1}"))))
                .isEqualTo(ErrorCode.PRODUCT_NOT_READY);
    }

    @Test void sameVersionConcurrentSavesLetExactlyOneWin() throws Exception {
        long id = id(service.create(1L, "work-svc-version-001", create("{\"workType\":\"PRINT\"}")).workProject());
        List<Object> outcomes = race(2, () -> {
            try {
                return service.update(1L, id, patch("{\"expectedVersion\":\"0\",\"title\":\"" + Thread.currentThread().getName() + "\"}"));
            } catch (ApiException error) {
                return error;
            }
        });

        assertThat(outcomes).filteredOn(WorkProjectResponse.class::isInstance).hasSize(1);
        var conflict = (ApiException) outcomes.stream().filter(ApiException.class::isInstance).findFirst().orElseThrow();
        assertThat(conflict.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(conflict.details()).containsEntry("currentVersion", "1").containsEntry("resourceType", "WORK_PROJECT");
        var winner = (WorkProjectResponse) outcomes.stream().filter(WorkProjectResponse.class::isInstance).findFirst().orElseThrow();
        assertThat(service.get(1L, id)).as("the winner's state is stored").isEqualTo(winner);
        assertThat(winner.version()).isEqualTo("1");
    }

    @Test void stepAdvanceChecksEarlierStepsAndRejectedSavesRollBack() {
        long product = product("work-svc-product-0004", null, "1000");
        long id = id(service.create(1L, "work-svc-step-000001",
                create("{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\"}")).workProject());

        assertThat(code(() -> service.update(1L, id, patch("{\"expectedVersion\":\"0\",\"title\":\"함께 보낸 이름\",\"step\":1}"))))
                .as("no material").isEqualTo(ErrorCode.PRODUCT_NOT_READY);
        var unchanged = service.get(1L, id);
        assertThat(unchanged.version()).as("rolled back").isEqualTo("0");
        assertThat(unchanged.title()).as("the title sent with the move is not stored").isNull();
        assertThat(unchanged.step()).isZero();

        jdbc.update("UPDATE product SET material = '놋쇠' WHERE product_id = ?", product);
        assertThat(service.update(1L, id, patch("{\"expectedVersion\":\"0\",\"step\":1}")).step()).isEqualTo(1);

        var missing = apiError(() -> service.update(1L, id, patch("{\"expectedVersion\":\"1\",\"step\":3}")));
        assertThat(missing.code()).isEqualTo(ErrorCode.WORK_STEP_INCOMPLETE);
        assertThat(missing.fieldErrors()).extracting(e -> e.field()).containsExactly("title", "context");
        assertThat(service.get(1L, id).step()).isEqualTo(1);

        var moved = service.update(1L, id, patch("{\"expectedVersion\":\"1\",\"title\":\"이름\",\"context\":\"이야기\",\"step\":3}"));
        assertThat(moved.step()).isEqualTo(3);
        assertThat(moved.version()).isEqualTo("2");

        var back = service.update(1L, id, patch("{\"expectedVersion\":\"2\",\"title\":null,\"context\":\"\",\"step\":1}"));
        assertThat(back.step()).as("going back is a temporary save").isEqualTo(1);
        assertThat(back.title()).isNull();
        assertThat(back.context()).isNull();
        assertThat(back.version()).isEqualTo("3");
    }

    @Test void identicalSaveIsANoOpAndStaleVersionIsRejectedFirst() {
        long id = id(service.create(1L, "work-svc-noop-000001", create("{\"workType\":\"PRINT\",\"title\":\"이름\"}")).workProject());
        var saved = service.update(1L, id, patch("{\"expectedVersion\":\"0\",\"context\":\"이야기\"}"));

        var noOp = service.update(1L, id, patch("{\"expectedVersion\":\"1\",\"title\":\"이름\",\"context\":\"이야기\",\"step\":0}"));
        assertThat(noOp).isEqualTo(saved);
        assertThat(service.get(1L, id)).as("version and updatedAt unchanged").isEqualTo(saved);

        var stale = apiError(() -> service.update(1L, id, patch("{\"expectedVersion\":\"0\",\"title\":\"이름\"}")));
        assertThat(stale.code()).as("resent identical request after the edit").isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(stale.details()).containsAllEntriesOf(Map.of("currentVersion", "1", "resourceId", Long.toString(id)));
        assertThat(code(() -> service.update(1L, id + 1000, patch("{\"expectedVersion\":\"0\",\"step\":0}"))))
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    // ---- helpers ------------------------------------------------------------------------------------

    private WorkCreateCommand create(String json) {
        return mapper.readValue(json, WorkCreateRequest.class).toCommand();
    }

    private WorkPatchCommand patch(String json) {
        return mapper.readValue(json, WorkPatchRequest.class).toCommand();
    }

    private static long id(WorkProjectResponse response) {
        return Long.parseLong(response.workProjectId());
    }

    /** Starts the calls together on separate threads and returns their results. */
    private static <T> List<T> race(int count, Callable<T> call) throws Exception {
        var pool = Executors.newFixedThreadPool(count);
        var start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private long product(String key, String material, String price) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', ?, ?, ?, REPEAT('a', 64), "
                + "'2026-11-23 00:00:00.000000', '2026-11-23 00:00:00.000000')", material, price, key);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private int rows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM work_project", Integer.class);
    }

    private static ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    private static ErrorCode code(Runnable call) {
        return apiError(call).code();
    }

    private static String fieldError(Runnable call) {
        var error = apiError(call);
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).hasSize(1);
        return error.fieldErrors().get(0).field();
    }
}
