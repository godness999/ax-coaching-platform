package com.axcoaching.backend.work.entity;

import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;

/**
 * DB-free entity rules and the V6 SQL text only. Whether MySQL applies V6, enforces the FKs/UNIQUE/CHECKs
 * and passes ddl-auto=validate is verified by the isolated MySQL tests of the later layers.
 */
class WorkProjectTest {
    private static final String V6 = "/db/migration/V6__create_work_project.sql";
    private static final Instant T0 = Instant.parse("2026-11-23T01:02:03.123456789Z");
    private static final Instant T0_STORED = Instant.parse("2026-11-23T01:02:03.123456Z");
    private static final Instant T1 = Instant.parse("2026-11-23T02:00:00Z");

    @Test void codesMatchMigrationChecks() throws IOException {
        String sql = sql();
        assertThat(checkList(sql, "ck_work_project_work_type"))
                .containsExactlyElementsOf(Arrays.stream(WorkProject.WorkType.values()).map(Enum::name).toList());
        assertThat(checkList(sql, "ck_work_project_status"))
                .containsExactlyElementsOf(Arrays.stream(WorkProject.Status.values()).map(Enum::name).toList());
        assertThat(sql).contains("CHECK (step BETWEEN 0 AND " + WorkProject.MAX_STORED_STEP + ")");
    }

    @Test void migrationDeclaresErdKeysIndexesAndNoSeedRows() throws IOException {
        String sql = sql();
        assertThat(sql).contains(
                "REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT",
                "REFERENCES product (product_id) ON DELETE RESTRICT ON UPDATE RESTRICT",
                "UNIQUE (creation_idempotency_key)",
                "INDEX ix_work_project_profile_created (creator_profile_id, created_at, work_project_id)",
                "INDEX ix_work_project_product (product_id)",
                "creation_idempotency_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL",
                "creation_request_hash    CHAR(64)    CHARACTER SET ascii COLLATE ascii_bin NOT NULL",
                "product_id               BIGINT      NULL DEFAULT NULL",
                "step                     TINYINT     NOT NULL DEFAULT 0",
                "version                  BIGINT      NOT NULL DEFAULT 0");
        assertThat(sql).doesNotContain("INSERT INTO");
    }

    @Test void initialSaveIsDraftAtStepZeroWithEmptyStoryAndMicrosecondTimestamps() {
        Product product = product(12L);
        var work = new WorkProject(profile(), WorkProject.WorkType.DETAIL_PAGE, product, "유기 그릇 상세페이지",
                "work-create-key-0001", "a".repeat(64), T0);
        assertThat(work.getStatus()).isEqualTo(WorkProject.Status.DRAFT);
        assertThat(work.getStep()).isZero();
        assertThat(work.getContext()).isNull();
        assertThat(work.getConcept()).isNull();
        assertThat(work.getProductId()).isEqualTo(12L);
        assertThat(work.getCreatedAt()).isEqualTo(T0_STORED);
        assertThat(work.getUpdatedAt()).isEqualTo(T0_STORED);
        assertThat(work.getVersion()).as("assigned by JPA on insert").isNull();

        var withoutProduct = new WorkProject(profile(), WorkProject.WorkType.PRINT, null, null,
                "work-create-key-0002", "b".repeat(64), T0);
        assertThat(withoutProduct.getProductId()).isNull();
        assertThat(withoutProduct.getTitle()).isNull();
    }

    @Test void requiredCreationValuesAreEnforced() {
        assertThatNullPointerException().isThrownBy(() -> new WorkProject(profile(), null, null, null,
                "work-create-key-0003", "c".repeat(64), T0));
        assertThatNullPointerException().isThrownBy(() -> new WorkProject(profile(), WorkProject.WorkType.SNS_IMAGE,
                null, null, null, "c".repeat(64), T0));
    }

    @Test void identicalDraftIsNoOpEvenWithAnotherInstanceOfTheSameProduct() {
        var work = draft(product(12L));
        assertThat(work.changeDraft("이름", product(12L), null, null, 0, T1)).isFalse();
        assertThat(work.getUpdatedAt()).isEqualTo(T0_STORED);
    }

    @Test void changesAreAppliedAndClearingTheProductIsAllowed() {
        var work = draft(product(12L));
        assertThat(work.changeDraft("이름", product(13L), "작은 선물을 찾는 분께", null, 2, T1)).isTrue();
        assertThat(work.draft()).isEqualTo(new WorkProject.Draft("이름", 13L, "작은 선물을 찾는 분께", null, 2));
        assertThat(work.getUpdatedAt()).isEqualTo(T1);
        assertThat(work.getCreatedAt()).isEqualTo(T0_STORED);

        assertThat(work.changeDraft(null, null, "작은 선물을 찾는 분께", null, 1, T1.plusSeconds(1))).isTrue();
        assertThat(work.draft()).isEqualTo(new WorkProject.Draft(null, null, "작은 선물을 찾는 분께", null, 1));
    }

    @Test void stepOutsideStoredRangeIsRejectedWithoutChanges() {
        var work = draft(null);
        assertThatIllegalArgumentException().isThrownBy(() -> work.changeDraft("이름", null, null, null, -1, T1));
        assertThatIllegalArgumentException().isThrownBy(() -> work.changeDraft("이름", null, null, null, 8, T1));
        assertThat(work.draft()).isEqualTo(new WorkProject.Draft("이름", null, null, null, 0));
        assertThat(work.changeDraft("이름", null, null, null, WorkProject.MAX_STORED_STEP, T1))
                .as("API range 0~3 is a DTO rule").isTrue();
    }

    @Test void onlyALargerStepIsAnAdvance() {
        var work = draft(null);
        work.changeDraft("이름", null, null, null, 2, T1);
        assertThat(work.isAdvanceTo(3)).isTrue();
        assertThat(work.isAdvanceTo(2)).as("same-step save").isFalse();
        assertThat(work.isAdvanceTo(1)).as("going back").isFalse();
    }

    private static WorkProject draft(Product product) {
        return new WorkProject(profile(), WorkProject.WorkType.DETAIL_PAGE, product, "이름",
                "work-create-key-0009", "d".repeat(64), T0);
    }

    private static CreatorProfile profile() {
        return instance(CreatorProfile.class);
    }

    private static Product product(long id) {
        Product product = instance(Product.class);
        ReflectionTestUtils.setField(product, "productId", id);
        return product;
    }

    private static <T> T instance(Class<T> type) {
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sql() throws IOException {
        try (InputStream in = WorkProjectTest.class.getResourceAsStream(V6)) {
            assertThat(in).as(V6).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Quoted codes of {@code CONSTRAINT <name> CHECK (... IN (...))}, in order. */
    private static List<String> checkList(String sql, String constraint) {
        Matcher block = Pattern.compile("CONSTRAINT " + constraint + " CHECK \\(\\w+ IN \\(([^)]*)\\)\\)")
                .matcher(sql);
        assertThat(block.find()).as(constraint).isTrue();
        List<String> codes = new ArrayList<>();
        Matcher code = Pattern.compile("'([A-Z_0-9]+)'").matcher(block.group(1));
        while (code.find()) codes.add(code.group(1));
        return codes;
    }
}
