package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.dto.RevisionListQuery;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W1-3-2 input snapshot and {@code sourceChanged} against the isolated {@code ax_coaching_isolated_test} schema
 * only (existing V1~V8 schema, no migration). Jobs are real {@code PRODUCT_DESCRIPTION} rows whose snapshot is
 * built by {@link ProductDescriptionInputReader}/{@link ProductDescriptionSnapshot} in a transaction, as EP-WR-05
 * will (mock provider values; nothing is called, acceptance and result apply are not exercised). AI versions are
 * inserted with the W1-3-1 factory. Endpoint behaviour is read through the real service (EP-WR-03/06/07/13 and the
 * EP-WR-08/10 responses).
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ProductDescriptionSourceChangedMysqlTest {
    private static final Instant T0 = Instant.parse("2026-11-27T03:00:00Z");
    private static final String STAMP = "2026-11-27 00:00:00.000000";

    @Autowired ProductDescriptionService service;
    @Autowired ProductDescriptionInputReader reader;
    @Autowired ResultRecorder recorder;
    @Autowired ContentDocumentRepository documents;
    @Autowired ContentRevisionRepository revisions;
    @Autowired AiJobRepository jobs;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void snapshotIsStoredAsJsonAndReadsBackWithTheSameHash() {
        Draft d = draft("src-mysql-001");
        long brandV1 = brand("브랜드 A");
        long job = accept(d, "src-mysql-job-0001");

        String stored = jdbc.queryForObject("SELECT input_snapshot FROM ai_job WHERE ai_job_id = ?", String.class, job);
        ProductDescriptionSnapshot parsed = ProductDescriptionSnapshot.parse(stored);
        assertThat(parsed.target()).isEqualTo(new ProductDescriptionSnapshot.Target(d.documentId, d.workId, d.productId, 0L, null));
        assertThat(parsed.inputs().product().values()).containsEntry("material", "놋쇠").containsEntry("price", "38000")
                .containsEntry("sizeDescription", null);
        assertThat(parsed.inputs().creatorProfile().values()).containsEntry("workshopName", "놋 공방")
                .containsEntry("activityYears", 30).containsEntry("region", null);
        assertThat(parsed.inputs().workProject().values()).containsEntry("context", "선물용").containsEntry("workType", "DETAIL_PAGE");
        assertThat(parsed.inputs().brandDocument()).isEqualTo(new ProductDescriptionInputs.BrandResult(brandV1, 1, "브랜드 A"));
        String currentHash = tx.execute(status -> reader.read(document(d.documentId)).inputHash());
        assertThat(parsed.inputHash()).isEqualTo(currentHash);
        assertThat(jdbc.queryForMap("SELECT JSON_UNQUOTE(JSON_EXTRACT(input_snapshot, '$.inputHash')) AS hash, "
                + "JSON_EXTRACT(input_snapshot, '$.schemaVersion') AS schema_version, snapshot_schema_version, purpose "
                + "FROM ai_job WHERE ai_job_id = ?", job)).containsEntry("hash", currentHash)
                .containsEntry("snapshot_schema_version", 1).containsEntry("purpose", "PRODUCT_DESCRIPTION");
    }

    @Test void sourceChangedFollowsHashedValuesOnEveryReadEndpointAndChangesNothing() {
        Draft d = draft("src-mysql-002");
        brand("브랜드 A");
        long job = accept(d, "src-mysql-job-0002");
        long ai = insertAi(d.documentId, job, true);
        Map<String, Object> rowsBefore = rows(d, job, ai);

        assertEndpoints(d, ai, false);

        jdbc.update("UPDATE product SET material = '청동' WHERE product_id = ?", d.productId);
        assertEndpoints(d, ai, true);
        jdbc.update("UPDATE product SET material = '놋쇠' WHERE product_id = ?", d.productId);
        assertEndpoints(d, ai, false);

        jdbc.update("UPDATE creator_profile SET workshop_name = '새 공방' WHERE creator_profile_id = 1");
        assertEndpoints(d, ai, true);
        jdbc.update("UPDATE creator_profile SET workshop_name = '놋 공방' WHERE creator_profile_id = 1");
        jdbc.update("UPDATE work_project SET context = '혼수용' WHERE work_project_id = ?", d.workId);
        assertEndpoints(d, ai, true);
        jdbc.update("UPDATE work_project SET context = '선물용' WHERE work_project_id = ?", d.workId);
        assertEndpoints(d, ai, false);

        // management-only changes: versions, step, excluded fields
        jdbc.update("UPDATE product SET version = version + 5, features = '특징', care_instructions = '관리' WHERE product_id = ?", d.productId);
        jdbc.update("UPDATE work_project SET version = version + 3, step = 1 WHERE work_project_id = ?", d.workId);
        jdbc.update("UPDATE creator_profile SET version = version + 2, career_description = '경력', introduction = '소개' WHERE creator_profile_id = 1");
        assertEndpoints(d, ai, false);
        jdbc.update("UPDATE product SET version = version - 5, features = NULL, care_instructions = NULL WHERE product_id = ?", d.productId);
        jdbc.update("UPDATE work_project SET version = version - 3, step = 3 WHERE work_project_id = ?", d.workId);
        jdbc.update("UPDATE creator_profile SET version = version - 2, career_description = NULL, introduction = NULL WHERE creator_profile_id = 1");

        assertThat(rows(d, job, ai)).as("reads wrote nothing: document, version, job, sources").isEqualTo(rowsBefore);
    }

    @Test void newConfirmedBrandResultMarksOlderDraftsAndNewDraftsFollowIt() {
        Draft d = draft("src-mysql-003");
        long brandV1 = brand("브랜드 A");
        long oldJob = accept(d, "src-mysql-job-0003");
        long old = insertAi(d.documentId, oldJob, false);
        assertThat(detail(d.documentId, old).sourceChanged()).isFalse();

        long brandV2 = brand("브랜드 B");
        assertThat(brandV2).isNotEqualTo(brandV1);
        long newJob = accept(d, "src-mysql-job-0004");
        long fresh = insertAi(d.documentId, newJob, false);
        assertThat(brand("브랜드 B")).as("same body again: same result, no new version").isEqualTo(brandV2);

        Map<String, Boolean> page = changedByRevision(service.revisionPage(1L, d.documentId, new RevisionListQuery(0, 20, false)).items());
        assertThat(page).containsEntry(String.valueOf(old), true).containsEntry(String.valueOf(fresh), false);
        assertThat(ProductDescriptionSnapshot.parse(snapshot(newJob)).inputs().brandDocument().resultId()).isEqualTo(brandV2);
        assertThat(ProductDescriptionSnapshot.parse(snapshot(oldJob)).inputs().brandDocument().resultId())
                .as("old snapshot unchanged").isEqualTo(brandV1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_revision r JOIN content_document c "
                + "ON c.content_document_id = r.content_document_id WHERE c.result_source = 'BRAND_DOCUMENT'", Integer.class)).isEqualTo(2);
    }

    @Test void draftWithoutABrandResultIsComparedLikeAnyOther() {
        Draft d = draft("src-mysql-004");
        long job = accept(d, "src-mysql-job-0005");
        long ai = insertAi(d.documentId, job, true);
        assertThat(ProductDescriptionSnapshot.parse(snapshot(job)).inputs().brandDocument()).isNull();
        assertEndpoints(d, ai, false);

        brand("브랜드 A");
        assertEndpoints(d, ai, true);
    }

    /** EP-WR-08/10 responses map AI versions too; manual versions stay null; A part results are unchanged. */
    @Test void writeResponsesCarrySourceChangedAndManualVersionsStayNull() {
        Draft d = draft("src-mysql-005");
        brand("브랜드 A");
        List<?> resultsBefore = results();
        long job = accept(d, "src-mysql-job-0006");
        long ai = insertAi(d.documentId, job, true);
        jdbc.update("UPDATE product SET material = '청동' WHERE product_id = ?", d.productId);

        DocumentDetailResponse confirmed = service.confirm(1L, d.documentId, new ConfirmRevisionCommand(1L, ai)).document();
        assertThat(confirmed.confirmedRevision().contentRevisionId()).isEqualTo(String.valueOf(ai));
        assertThat(confirmed.confirmedRevision().sourceChanged()).isTrue();
        assertThat(confirmed.currentRevision()).isSameAs(confirmed.confirmedRevision());

        var saved = service.saveRevision(1L, d.documentId, new RevisionCreateCommand(2L, "직접 쓴 제목", "직접 쓴 본문"));
        assertThat(saved.created()).isTrue();
        assertThat(saved.result().revision().sourceChanged()).as("MANUAL_EDIT").isNull();
        DocumentDetailResponse after = service.document(1L, d.documentId);
        assertThat(after.currentRevision().sourceChanged()).isNull();
        assertThat(after.confirmedRevision().sourceChanged()).as("confirmed AI draft keeps its comparison").isTrue();
        assertThat(after.document().version()).isEqualTo("3");
        assertThat(revisionRow(ai)).containsEntry("source_type", "AI_GENERATED").containsEntry("ai_job_id", job);

        assertThat(results()).as("D-RS-01: the confirmed AI draft is added after the onboarding results (W2-7)")
                .hasSize(resultsBefore.size() + 1);
        assertThat(results().subList(0, resultsBefore.size())).as("onboarding results unchanged").isEqualTo(resultsBefore);
        List<?> heads = tx.execute(status -> documents.findResultHeads(1L));
        assertThat(heads).hasSize(1);
    }

    // ---- helpers --------------------------------------------------------------------------------------

    private record Draft(long documentId, long workId, long productId) {}

    private void assertEndpoints(Draft d, long revisionId, boolean expected) {
        DocumentDetailResponse byId = service.document(1L, d.documentId);
        DocumentDetailResponse byWork = service.workDocument(1L, d.workId).document();
        ContentRevisionResponse one = detail(d.documentId, revisionId);
        Map<String, Boolean> page = changedByRevision(service.revisionPage(1L, d.documentId, new RevisionListQuery(0, 20, false)).items());
        String id = String.valueOf(revisionId);
        assertThat(one.sourceChanged()).as("EP-WR-07").isEqualTo(expected);
        assertThat(page.get(id)).as("EP-WR-06").isEqualTo(expected);
        if (id.equals(byId.document().currentRevisionId())) {
            assertThat(byId.currentRevision().sourceChanged()).as("EP-WR-03").isEqualTo(expected);
            assertThat(byWork.currentRevision().sourceChanged()).as("EP-WR-13").isEqualTo(expected);
        }
        assertThat(byWork).as("EP-WR-13 = EP-WR-03").isEqualTo(byId);
    }

    private ContentRevisionResponse detail(long documentId, long revisionId) {
        return service.revisionDetail(1L, documentId, revisionId);
    }

    private static Map<String, Boolean> changedByRevision(List<ContentRevisionResponse> items) {
        return items.stream().filter(r -> r.sourceChanged() != null)
                .collect(Collectors.toMap(ContentRevisionResponse::contentRevisionId, ContentRevisionResponse::sourceChanged));
    }

    /** As EP-WR-05 will: read the inputs and build the snapshot in one transaction, then insert the job. */
    private long accept(Draft d, String key) {
        Long id = tx.execute(status -> {
            ContentDocument document = document(d.documentId);
            ProductDescriptionSnapshot snapshot = ProductDescriptionSnapshot.of(document, reader.read(document));
            AiJob job = jobs.save(AiJob.accept(1L, AiJobPurpose.PRODUCT_DESCRIPTION, d.productId, key, "c".repeat(64),
                    snapshot.write(), ProductDescriptionSnapshot.SCHEMA_VERSION, "product-description-template-v1",
                    AiJob.MOCK_PROVIDER, "depth-template-v1", T0));
            jobs.flush();
            return job.getAiJobId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    /** W1-3-1 factory under the document lock; {@code makeCurrent} also moves the current pointer. */
    private long insertAi(long documentId, long jobId, boolean makeCurrent) {
        Long id = tx.execute(status -> {
            ContentDocument document = documents.findProductDescriptionByIdForUpdate(1L, documentId).orElseThrow();
            int next = revisions.findMaxRevisionNo(documentId) + 1;
            ContentRevision revision = revisions.saveAndFlush(
                    ContentRevision.aiGenerated(document, next, "초안 제목", "초안 본문", jobId, T0));
            if (makeCurrent) {
                document.moveCurrent(revision, T0);
                documents.flush();
            }
            return revision.getContentRevisionId();
        });
        assertThat(id).isNotNull();
        return id;
    }

    private ContentDocument document(long id) {
        return documents.findProductDescriptionById(1L, id).orElseThrow();
    }

    private long brand(String body) {
        Long id = tx.execute(status -> recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "브랜드 문서", body,
                "result-v1", T0).revisionId());
        assertThat(id).isNotNull();
        return id;
    }

    private String snapshot(long job) {
        return jdbc.queryForObject("SELECT input_snapshot FROM ai_job WHERE ai_job_id = ?", String.class, job);
    }

    private List<?> results() {
        return tx.execute(status -> revisions.findResults(1L, null, null, PageRequest.of(0, 100))
                .map(r -> r.getContentRevisionId() + ":" + r.getRevisionNo() + ":" + r.getBody()).getContent());
    }

    private Map<String, Object> revisionRow(long id) {
        return jdbc.queryForMap("SELECT source_type, ai_job_id, title, body FROM content_revision WHERE content_revision_id = ?", id);
    }

    private Map<String, Object> rows(Draft d, long job, long revision) {
        return Map.of(
                "document", jdbc.queryForMap("SELECT current_revision_id, confirmed_revision_id, version, updated_at "
                        + "FROM content_document WHERE content_document_id = ?", d.documentId).toString(),
                "job", jdbc.queryForMap("SELECT status, version, updated_at, CAST(input_snapshot AS CHAR) AS snapshot "
                        + "FROM ai_job WHERE ai_job_id = ?", job).toString(),
                "revision", jdbc.queryForMap("SELECT * FROM content_revision WHERE content_revision_id = ?", revision).toString(),
                "product", jdbc.queryForMap("SELECT version, updated_at FROM product WHERE product_id = ?", d.productId).toString(),
                "work", jdbc.queryForMap("SELECT version, updated_at FROM work_project WHERE work_project_id = ?", d.workId).toString(),
                "profile", jdbc.queryForMap("SELECT version, updated_at FROM creator_profile WHERE creator_profile_id = 1").toString(),
                "brand", jdbc.queryForList("SELECT c.version, c.confirmed_revision_id FROM content_document c "
                        + "WHERE c.result_source IS NOT NULL").toString());
    }

    /** Profile values, a product, a ready DETAIL_PAGE work draft and its (empty) product description. */
    private Draft draft(String key) {
        jdbc.update("UPDATE creator_profile SET workshop_name = '놋 공방', creator_name = '김유기', work_field = '유기', "
                + "activity_years = 30, region = NULL WHERE creator_profile_id = 1");
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, production_method, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 38000, '방짜', ?, REPEAT('a', 64), ?, ?)",
                key + "-product", STAMP, STAMP);
        long product = jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?",
                Long.class, key + "-product");
        long[] ids = tx.execute(status -> {
            WorkProject work = new WorkProject(em.find(CreatorProfile.class, CreatorProfile.SINGLETON_ID),
                    WorkProject.WorkType.DETAIL_PAGE, em.getReference(Product.class, product), "유기 그릇 상세페이지",
                    key + "-work00", "b".repeat(64), T0);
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
}
