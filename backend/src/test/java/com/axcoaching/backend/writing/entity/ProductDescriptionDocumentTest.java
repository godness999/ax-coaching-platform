package com.axcoaching.backend.writing.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * DB-free rules of the W1 product description document (API B13.3, ERD 4.9) and the V8 SQL text. Whether
 * MySQL applies V8, enforces the UNIQUE/FK and passes {@code ddl-auto=validate} is verified by
 * {@code ProductDescriptionDocumentMysqlTest} (isolated MySQL). Service rules (product readiness, work type
 * and step, one document per work draft lookup) belong to the later service tests.
 */
class ProductDescriptionDocumentTest {
    private static final String V8 = "/db/migration/V8__add_work_project_to_content_document.sql";
    private static final Instant T0 = Instant.parse("2026-11-26T03:00:00.123456789Z");
    private static final Instant T0_STORED = Instant.parse("2026-11-26T03:00:00.123456Z");

    @Test void productDescriptionStartsEmptyLinkedToTheWorkDraftAndItsProduct() {
        CreatorProfile profile = profile(1L);
        Product product = product(12L, profile);
        WorkProject work = work(31L, profile, product);

        ContentDocument document = ContentDocument.forProductDescription(work, product, T0);

        assertThat(document.getDocumentType()).isEqualTo(DocumentType.PRODUCT_DESCRIPTION);
        assertThat(document.getResultSource()).isNull();
        assertThat(document.isResultDocument()).isFalse();
        assertThat(document.isWorkProductDescription()).isTrue();
        assertThat(document.getCreatorProfile()).isSameAs(profile);
        assertThat(document.getProduct()).isSameAs(product);
        assertThat(document.getProductId()).isEqualTo(12L);
        assertThat(document.getWorkProject()).isSameAs(work);
        assertThat(document.getWorkProjectId()).isEqualTo(31L);
        assertThat(document.getFundingPlanId()).isNull();
        assertThat(document.getCurrentRevisionId()).as("EMPTY").isNull();
        assertThat(document.getConfirmedRevisionId()).isNull();
        assertThat(document.getArchivedAt()).isNull();
        assertThat(document.getVersion()).as("assigned by JPA on insert (DB default 0)").isNull();
        assertThat(document.getCreatedAt()).isEqualTo(T0_STORED).isEqualTo(document.getUpdatedAt());
    }

    @Test void resultDocumentsKeepTheirOwnRulesAndHaveNoWorkDraft() {
        ContentDocument result = ContentDocument.forResult(profile(1L), ResultSource.BRAND_DOCUMENT, T0);
        assertThat(result.isResultDocument()).isTrue();
        assertThat(result.isWorkProductDescription()).isFalse();
        assertThat(result.getWorkProject()).isNull();
        assertThat(result.getWorkProjectId()).isNull();
        assertThat(result.getProductId()).isNull();
        assertThat(result.getDocumentType()).isEqualTo(DocumentType.BRAND_DOCUMENT);
    }

    @Test void productDescriptionNeverTakesComposedResultVersions() {
        CreatorProfile profile = profile(1L);
        Product product = product(12L, profile);
        ContentDocument document = ContentDocument.forProductDescription(work(31L, profile, product), product, T0);
        assertThatIllegalArgumentException().as("COMPOSED belongs to result documents only")
                .isThrownBy(() -> ContentRevision.composed(document, 1, "제목", "본문", "result-v1", T0));

        ContentDocument result = ContentDocument.forResult(profile, ResultSource.BRAND_DOCUMENT, T0);
        ContentRevision resultVersion = ContentRevision.composed(result, 1, "제목", "본문", "result-v1", T0);
        ReflectionTestUtils.setField(resultVersion, "contentRevisionId", 7L);
        assertThatIllegalStateException().as("recordComposed is for result documents only")
                .isThrownBy(() -> document.recordComposed(resultVersion, T0));
        assertThat(document.getCurrentRevisionId()).isNull();
        assertThat(document.getConfirmedRevisionId()).isNull();
    }

    @Test void rejectsAProductThatIsNotTheWorkDraftsProduct() {
        CreatorProfile profile = profile(1L);
        Product linked = product(12L, profile);
        Product other = product(13L, profile);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ContentDocument.forProductDescription(work(31L, profile, linked), other, T0));
        assertThatIllegalArgumentException().as("work draft without a product")
                .isThrownBy(() -> ContentDocument.forProductDescription(work(32L, profile, null), linked, T0));
    }

    @Test void rejectsUnsavedRowsMissingArgumentsAndAnotherProfilesProduct() {
        CreatorProfile profile = profile(1L);
        Product product = product(12L, profile);
        assertThatNullPointerException().isThrownBy(() -> ContentDocument.forProductDescription(null, product, T0));
        assertThatNullPointerException()
                .isThrownBy(() -> ContentDocument.forProductDescription(work(31L, profile, product), null, T0));
        assertThatNullPointerException()
                .isThrownBy(() -> ContentDocument.forProductDescription(work(31L, profile, product), product, null));
        assertThatIllegalStateException().as("work draft without ID")
                .isThrownBy(() -> ContentDocument.forProductDescription(work(null, profile, product), product, T0));
        Product unsaved = product(null, profile);
        assertThatIllegalStateException().as("product without ID")
                .isThrownBy(() -> ContentDocument.forProductDescription(work(31L, profile, unsaved), unsaved, T0));

        Product foreign = product(12L, profile(2L));
        assertThatIllegalArgumentException().as("product of another creator profile")
                .isThrownBy(() -> ContentDocument.forProductDescription(work(31L, profile, foreign), foreign, T0));
    }

    @Test void migrationAddsANullableUniqueRestrictForeignKeyAndNothingElse() throws IOException {
        String sql = sql();
        assertThat(sql).contains(
                "ALTER TABLE content_document",
                "ADD COLUMN work_project_id BIGINT NULL DEFAULT NULL",
                "ADD CONSTRAINT uq_content_document_work_project UNIQUE (work_project_id)",
                "ADD CONSTRAINT fk_content_document_work_project FOREIGN KEY (work_project_id)",
                "REFERENCES work_project (work_project_id) ON DELETE RESTRICT ON UPDATE RESTRICT");
        String statements = withoutComments(sql);
        assertThat(statements.split(";")).as("one atomic ALTER statement")
                .filteredOn(s -> !s.isBlank()).hasSize(1);
        assertThat(statements).as("no data change, no check, no drop")
                .doesNotContain("INSERT INTO", "UPDATE content_document", "DELETE FROM", "DROP ", "CHECK",
                        "CASCADE", "SET NULL", "MODIFY", "CHANGE ");
    }

    private static String sql() throws IOException {
        try (InputStream in = ProductDescriptionDocumentTest.class.getResourceAsStream(V8)) {
            assertThat(in).as(V8).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String withoutComments(String sql) {
        return sql.lines().filter(line -> !line.strip().startsWith("--")).reduce("", (a, b) -> a + b + "\n");
    }

    private static WorkProject work(Long id, CreatorProfile profile, Product product) {
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "유기 그릇 상세페이지",
                "work-document-key-0001", "a".repeat(64), T0);
        ReflectionTestUtils.setField(work, "workProjectId", id);
        return work;
    }

    private static Product product(Long id, CreatorProfile profile) {
        Product product = instance(Product.class);
        ReflectionTestUtils.setField(product, "productId", id);
        ReflectionTestUtils.setField(product, "creatorProfile", profile);
        return product;
    }

    private static CreatorProfile profile(long id) {
        CreatorProfile profile = instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", id);
        return profile;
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
}
