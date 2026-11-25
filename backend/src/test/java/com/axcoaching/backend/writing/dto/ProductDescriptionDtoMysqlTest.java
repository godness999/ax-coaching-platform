package com.axcoaching.backend.writing.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W1-1-3 on the isolated {@code ax_coaching_isolated_test} schema only: the product description DTOs map
 * rows that were read by the W1-1-2 repositories after their transaction ended (open-in-view is off, the
 * entities are detached). Product, work draft and owning document are lazy references, so any hidden
 * lazy load would throw instead of querying. Versions are inserted with SQL because the entity has no
 * product description version factory yet (W1-2); AI drafts need an {@code ai_job} row and are covered by
 * the DB-free {@code ProductDescriptionDtoTest}.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionDtoMysqlTest {
    private static final Instant T0 = Instant.parse("2026-11-26T03:00:00.123456Z");
    private static final String STAMP = "2026-11-26 03:00:00.123456";

    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired WorkProjectRepository works;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;
    @Autowired JsonMapper mapper;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void storedDocumentsMapAfterTheTransactionWithoutLoadingProductWorkOrOwner() {
        long product = insertProduct("dto-mysql-product-0001");
        long work = tx.execute(status -> works.saveAndFlush(new WorkProject(em.find(CreatorProfile.class, 1L),
                WorkProject.WorkType.DETAIL_PAGE, em.getReference(Product.class, product), "유기 그릇 상세페이지",
                "dto-mysql-work-00000001", "b".repeat(64), T0)).getWorkProjectId());
        long document = tx.execute(status -> documents.saveAndFlush(ContentDocument.forProductDescription(
                em.find(WorkProject.class, work), em.find(Product.class, product), T0)).getContentDocumentId());

        // EMPTY, as EP-WR-12/13/03 would answer right after the document was prepared
        ContentDocument empty = documents.findProductDescriptionByWorkProjectId(1L, work).orElseThrow();
        JsonNode emptyJson = json(new WorkDocumentResponse(Long.toString(work),
                new DocumentDetailResponse(ContentDocumentResponse.from(empty, product), null, null)));
        assertThat(emptyJson.get("document").get("document").get("state").asString()).isEqualTo("EMPTY");
        assertThat(emptyJson.get("document").get("document").get("version").asString()).isEqualTo("0");
        assertThat(emptyJson.get("document").get("document").get("createdAt").asString())
                .isEqualTo("2026-11-26T03:00:00.123456Z");
        assertThat(emptyJson.get("document").get("currentRevision").isNull()).isTrue();

        // current v2 differs from confirmed v1
        long first = insertRevision(document, 1, "확정 제목", "확정 본문", "2026-11-26 05:00:00.000000");
        long second = insertRevision(document, 2, "수정 제목", "수정 본문", null);
        jdbc.update("UPDATE content_document SET current_revision_id = ?, confirmed_revision_id = ?, version = 2 "
                + "WHERE content_document_id = ?", second, first, document);

        ContentDocument stored = documents.findProductDescriptionById(1L, document).orElseThrow();
        ContentRevision current = revisions.findByIdAndDocumentId(second, document).orElseThrow();
        ContentRevision confirmed = revisions.findByIdAndDocumentId(first, document).orElseThrow();
        DocumentDetailResponse detail = new DocumentDetailResponse(ContentDocumentResponse.from(stored, product),
                ContentRevisionResponse.from(current, stored, null), ContentRevisionResponse.from(confirmed, stored, null));
        JsonNode data = json(detail);

        assertThat(data.get("document").get("state").asString()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(data.get("document").get("version").asString()).isEqualTo("2");
        assertThat(data.get("document").get("currentRevisionId").asString()).isEqualTo(Long.toString(second));
        assertThat(data.get("document").get("productMatchesWork").asBoolean()).isTrue();
        assertThat(data.get("currentRevision").get("isCurrent").asBoolean()).isTrue();
        assertThat(data.get("currentRevision").get("revisionNo").asInt()).isEqualTo(2);
        assertThat(data.get("confirmedRevision").get("isLatestConfirmed").asBoolean()).isTrue();
        assertThat(data.get("confirmedRevision").get("confirmedAt").asString()).isEqualTo("2026-11-26T05:00:00.000000Z");
        assertThat(data.get("confirmedRevision").get("sourceType").asString()).isEqualTo("MANUAL_EDIT");
        assertThat(data.get("confirmedRevision").get("aiJobId").isNull()).isTrue();
        assertThat(data.get("confirmedRevision").get("sourceChanged").isNull()).isTrue();

        // the work's product was changed: the stored document keeps its own product and reports the mismatch
        assertThat(ContentDocumentResponse.from(stored, null).productMatchesWork()).isFalse();
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    private long insertProduct(String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 120000, ?, ?, ?, ?)",
                key, "a".repeat(64), STAMP, STAMP);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private long insertRevision(long document, int no, String title, String body, String confirmedAt) {
        jdbc.update("INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, "
                + "confirmed_at, created_at) VALUES (?, ?, ?, ?, 'MANUAL_EDIT', ?, ?)",
                document, no, title, body, confirmedAt, STAMP);
        return jdbc.queryForObject("SELECT content_revision_id FROM content_revision WHERE content_document_id = ? "
                + "AND revision_no = ?", Long.class, document, no);
    }
}
