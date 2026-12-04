package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.dto.AiJobResponse;
import com.axcoaching.backend.ai.dto.AiJobResultResponse;
import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiJobTargets;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

/**
 * W1-3-4 result apply of {@code PRODUCT_DESCRIPTION} jobs through the real {@code AiJobExecution}, {@code AiJobService}
 * and MySQL rows (B13.6): the applied draft, late drafts kept in the history only, result link and
 * {@code sourceChanged}, and every non-success end. "During generation" changes run in the provider moment of the
 * hook generator (outside any transaction, committed before the completion transaction starts). Concurrent races
 * are in {@link ProductDescriptionGenerationConcurrencyMysqlTest}. Mock template only; no external AI call.
 */
@SpringBootTest(properties = "logging.level.org.hibernate.SQL=DEBUG")
@Tag("mysql")
@ExtendWith(OutputCaptureExtension.class)
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
@Import(ProductDescriptionGenerationMysqlSupport.GenerationTestConfiguration.class)
class ProductDescriptionGenerationMysqlTest extends ProductDescriptionGenerationMysqlSupport {

    /** Hibernate's MySQL locking read: {@code ... for update} or {@code ... for update of <alias>}. */
    private static final String LOCKING = ".* for update( of [a-z0-9_]+)?$";

    @Autowired AiJobTargets targets;

    // ---- applied draft ---------------------------------------------------------------------------------------

    @Test void eachPurposeInUseHasExactlyOneTarget() {
        assertThat(targets.forPurpose(AiJobPurpose.PRODUCT_DESCRIPTION)).isInstanceOf(ProductDescriptionGenerationJobs.class);
        for (AiJobPurpose purpose : List.of(AiJobPurpose.ONBOARDING_DIRECTION, AiJobPurpose.BRAND_LAYER, AiJobPurpose.DESIGN_ITEM)) {
            assertThat(targets.forPurpose(purpose)).as(purpose.name()).isNotInstanceOf(ProductDescriptionGenerationJobs.class);
        }
    }

    /** The real mock provider: PENDING → RUNNING → SUCCEEDED, one AI version, current moves, confirmed stays. */
    @Test void unchangedDocumentTakesTheDraftAsItsCurrentText() {
        Draft d = draft("gen-ok-001");
        long v1 = save(d.documentId(), 0, "직접 쓴 본문");
        confirm(d.documentId(), 1, v1);
        List<?> resultsBefore = results();
        List<?> headsBefore = resultHeads();
        long job = accept(d, AiJob.MOCK_PROVIDER);
        assertThat(job(job).status()).isEqualTo("PENDING");
        ProductDescriptionInputs snapshotInputs = ProductDescriptionSnapshot.parse(jdbc.queryForObject(
                "SELECT input_snapshot FROM ai_job WHERE ai_job_id = ?", String.class, job)).inputs();

        assertThat(execution.run(job)).isTrue();

        long ai = aiRevisionId(job);
        GeneratedProductDescription expected = MockProductDescriptionGenerator.compose(snapshotInputs);
        assertThat(aiRevision(job)).containsEntry("source_type", "AI_GENERATED").containsEntry("revision_no", 2)
                .containsEntry("title", expected.title()).containsEntry("body", expected.body())
                .containsEntry("content_document_id", d.documentId()).containsEntry("confirmed_at", null);
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", ai)
                .containsEntry("confirmed_revision_id", v1).containsEntry("version", 3L);
        assertThat(count("content_revision WHERE content_document_id = " + d.documentId())).isEqualTo(2);

        AiJobResponse response = job(job);
        assertThat(response.status()).isEqualTo("SUCCEEDED");
        assertThat(response.simulated()).isTrue();
        assertThat(response.startedAt()).isNotNull();
        assertThat(response.inputTokens()).isNull();
        assertThat(response.sourceChanged()).isFalse();
        assertThat(response.pollAfterMs()).isZero();
        assertThat(response.result()).isEqualTo(AiJobResultResponse.contentRevision(d.documentId(), ai));
        assertThat(response.result().url()).isEqualTo("/api/documents/" + d.documentId() + "/revisions/" + ai);

        DocumentDetailResponse detail = service.document(1L, d.documentId());
        assertThat(detail.document().state()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(detail.currentRevision().contentRevisionId()).isEqualTo(String.valueOf(ai));
        assertThat(detail.currentRevision().sourceType()).isEqualTo("AI_GENERATED");
        assertThat(detail.currentRevision().sourceChanged()).isFalse();
        assertThat(detail.confirmedRevision().contentRevisionId()).isEqualTo(String.valueOf(v1));
        assertThat(service.revisionDetail(1L, d.documentId(), ai).aiJobId()).isEqualTo(String.valueOf(job));

        assertThat(results()).as("D-RS-01 unchanged").isEqualTo(resultsBefore);
        assertThat(resultHeads()).as("D-ON-01 resultHeads unchanged").isEqualTo(headsBefore);
    }

    @Test void emptyDocumentTakesTheDraftAsItsFirstVersion() {
        Draft d = draft("gen-ok-002");
        long job = accept(d);
        run(job, null);
        long ai = aiRevisionId(job);
        assertThat(aiRevision(job)).containsEntry("revision_no", 1);
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", ai)
                .containsEntry("confirmed_revision_id", null).containsEntry("version", 1L);
        assertThat(service.document(1L, d.documentId()).document().state()).isEqualTo("DRAFT");
    }

    /** ai_job FOR UPDATE, then content_document FOR UPDATE, with no plain read in between (B13.8). */
    @Test void completionLocksTheJobThenTheDocumentBeforeAnyPlainRead(CapturedOutput output) {
        Draft d = draft("gen-sql-001");
        save(d.documentId(), 0, "본문");
        long job = accept(d);
        int start = output.getOut().length();
        run(job, null);
        List<String> sql = statements(output, start);

        int claimLock = indexOf(sql, 0, s -> s.contains("from ai_job") && locking(s));
        int completeLock = indexOf(sql, claimLock + 1, s -> s.contains("from ai_job") && locking(s));
        assertThat(claimLock).as("claim").isZero();
        // W2-3-7A-R1-2 claim: job row → gate → RUNNING count (first plain read) → start
        assertThat(sql.get(1)).as("claim gate").contains("from creator_profile").matches(LOCKING);
        assertThat(sql.get(2)).as("claim RUNNING count").startsWith("select count(").contains("from ai_job")
                .doesNotContain(" for update").doesNotContain(" for share");
        assertThat(sql.get(3)).startsWith("update ai_job");
        assertThat(completeLock).as("completion transaction starts with the job lock").isEqualTo(4);
        assertThat(sql.get(5)).as("then the document lock").contains("from content_document").matches(LOCKING);
        List<String> rest = sql.subList(6, sql.size());
        assertThat(rest).noneMatch(s -> s.contains(" for update") || s.contains(" for share"));
        assertThat(rest).anyMatch(s -> s.startsWith("insert into content_revision"));
        assertThat(rest).anyMatch(s -> s.startsWith("update content_document"));
        assertThat(rest.getLast()).startsWith("update ai_job");
        assertThat(rest).noneMatch(s -> s.contains("onboarding_progress"));
    }

    // ---- late drafts: history only ------------------------------------------------------------------------------

    @Test void editDuringGenerationKeepsTheEditAndStoresTheDraftInTheHistory() {
        Draft d = draft("gen-late-001");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        long[] edit = new long[1];
        run(job, () -> edit[0] = save(d.documentId(), 1, "생성 중 직접 수정"));
        assertHistoryOnly(d, job, edit[0], null, 2L, false);
        assertThat(aiRevision(job)).containsEntry("revision_no", 3);
        assertThat(v1).isNotEqualTo(edit[0]);
    }

    @Test void confirmationDuringGenerationKeepsTheConfirmedText() {
        Draft d = draft("gen-late-002");
        long v1 = save(d.documentId(), 0, "확정할 본문");
        long job = accept(d);
        run(job, () -> confirm(d.documentId(), 1, v1));
        assertHistoryOnly(d, job, v1, v1, 2L, false);
        assertThat(service.document(1L, d.documentId()).document().state()).isEqualTo("CONFIRMED");
    }

    @Test void productMaterialChangeDuringGenerationMarksTheDraftStale() {
        Draft d = draft("gen-late-003");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        run(job, () -> jdbc.update("UPDATE product SET material = '청동' WHERE product_id = ?", d.productId()));
        assertHistoryOnly(d, job, v1, null, 1L, true);
    }

    @Test void workshopNameChangeDuringGenerationMarksTheDraftStale() {
        Draft d = draft("gen-late-004");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        run(job, () -> jdbc.update("UPDATE creator_profile SET workshop_name = '새 공방' WHERE creator_profile_id = 1"));
        assertHistoryOnly(d, job, v1, null, 1L, true);
    }

    @Test void workContextChangeDuringGenerationMarksTheDraftStale() {
        Draft d = draft("gen-late-005");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        run(job, () -> jdbc.update("UPDATE work_project SET context = '혼수용' WHERE work_project_id = ?", d.workId()));
        assertHistoryOnly(d, job, v1, null, 1L, true);
    }

    @Test void newConfirmedBrandResultDuringGenerationMarksTheDraftStale() {
        Draft d = draft("gen-late-006");
        brand("브랜드 A");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        run(job, () -> brand("브랜드 B"));
        assertHistoryOnly(d, job, v1, null, 1L, true);
    }

    @Test void workProductChangedOrClearedDuringGenerationKeepsCurrentAndConfirmed() {
        Draft d = draft("gen-late-007");
        long other = product("gen-late-007-other");
        long v1 = save(d.documentId(), 0, "v1");
        confirm(d.documentId(), 1, v1);
        long job = accept(d);
        run(job, () -> changeProduct(d.workId(), other));
        assertHistoryOnly(d, job, v1, v1, 2L, false);
        assertThat(service.document(1L, d.documentId()).document().productMatchesWork()).isFalse();

        changeProduct(d.workId(), d.productId());
        long cleared = accept(d);
        run(cleared, () -> changeProduct(d.workId(), null));
        assertThat(aiRevision(cleared)).isNotNull();
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", v1)
                .containsEntry("confirmed_revision_id", v1).containsEntry("version", 2L);
        assertThat(job(cleared).status()).isEqualTo("SUCCEEDED");
    }

    @Test void documentVersionChangeAloneKeepsTheDraftInTheHistory() {
        Draft d = draft("gen-late-008");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        run(job, () -> jdbc.update("UPDATE content_document SET version = version + 1 WHERE content_document_id = ?",
                d.documentId()));
        assertHistoryOnly(d, job, v1, null, 2L, false);
    }

    /** Inputs changed and restored before completion: the final hash matches, so the draft is applied. */
    @Test void inputsRestoredBeforeCompletionAreComparedByTheirFinalHash() {
        Draft d = draft("gen-late-009");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        run(job, () -> {
            jdbc.update("UPDATE product SET material = '청동', version = version + 1 WHERE product_id = ?", d.productId());
            jdbc.update("UPDATE product SET material = '놋쇠', version = version + 1 WHERE product_id = ?", d.productId());
        });
        long ai = aiRevisionId(job);
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", ai).containsEntry("version", 2L);
        assertThat(job(job).sourceChanged()).isFalse();
        assertThat(v1).isNotEqualTo(ai);
    }

    // ---- non-success ends ------------------------------------------------------------------------------------

    @Test void pendingCancellationNeverCallsTheProvider() {
        Draft d = draft("gen-end-001");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        AiJobResponse cancelled = aiJobs.cancel(1L, job);
        assertThat(cancelled.status()).isEqualTo("CANCELLED");
        assertThat(cancelled.sourceChanged()).isFalse();
        assertThat(run(job, null)).isFalse();
        assertThat(GENERATED.get()).isZero();
        assertNothingStored(d, job, v1, 1L);
        assertThat(aiJobs.cancel(1L, job).status()).as("repeat is a no-op").isEqualTo("CANCELLED");
    }

    @Test void runningCancellationDiscardsTheFinishedDraft() {
        Draft d = draft("gen-end-002");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        AiJobResponse[] during = new AiJobResponse[1];
        run(job, () -> during[0] = aiJobs.cancel(1L, job));
        assertThat(during[0].status()).isEqualTo("RUNNING");
        assertThat(during[0].cancelRequestedAt()).isNotNull();
        assertThat(GENERATED.get()).as("the in-flight call is not interrupted").isOne();
        AiJobResponse after = job(job);
        assertThat(after.status()).isEqualTo("CANCELLED");
        assertThat(after.errorCode()).isNull();
        assertThat(after.result()).as("no result link after cancellation").isNull();
        assertNothingStored(d, job, v1, 1L);
    }

    @Test void providerFailureStoresNothing() {
        Draft d = draft("gen-end-003");
        long v1 = save(d.documentId(), 0, "v1");
        confirm(d.documentId(), 1, v1);
        long job = accept(d);
        OUTPUT.set(inputs -> { throw new AiJobFailure(AiJobErrorCode.PROVIDER_RATE_LIMITED, "잠시 뒤 다시 시도해 주세요."); });
        run(job, null);
        assertThat(job(job).errorCode()).isEqualTo("PROVIDER_RATE_LIMITED");
        assertNothingStored(d, job, v1, 2L);
        assertThat(documentRow(d.documentId())).containsEntry("confirmed_revision_id", v1);
    }

    @Test void invalidOutputStoresNothing() {
        Draft d = draft("gen-end-004");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        OUTPUT.set(inputs -> new GeneratedProductDescription("유기 그릇", "효능이 뛰어난 그릇입니다.", AiJobUsage.NONE));
        run(job, null);
        AiJobResponse response = job(job);
        assertThat(response.status()).isEqualTo("FAILED");
        assertThat(response.errorCode()).isEqualTo("INVALID_AI_OUTPUT");
        assertThat(response.errorMessage()).doesNotContain("효능이 뛰어난");
        assertNothingStored(d, job, v1, 1L);
    }

    @Test void unexpectedExecutionErrorIsSanitizedAndPurposeNeutral() {
        Draft d = draft("gen-end-005");
        long v1 = save(d.documentId(), 0, "v1");
        long job = accept(d);
        OUTPUT.set(inputs -> { throw new IllegalStateException("prompt body and key sk-test"); });
        run(job, null);
        AiJobResponse response = job(job);
        assertThat(response.errorCode()).isEqualTo("PROVIDER_UNAVAILABLE");
        assertThat(response.errorMessage()).isEqualTo("결과를 만들지 못했어요. 다시 시도해 주세요.");
        assertNothingStored(d, job, v1, 1L);
    }

    @Test void recoveryEndsStaleJobsWithoutVersions() {
        Draft d = draft("gen-end-006");
        long v1 = save(d.documentId(), 0, "v1");
        long queued = accept(d);
        jdbc.update("UPDATE ai_job SET created_at = '2020-01-01 00:00:00' WHERE ai_job_id = ?", queued);
        execution.recover();
        assertThat(job(queued).errorCode()).isEqualTo("QUEUE_EXPIRED");
        assertThat(run(queued, null)).isFalse();

        long running = accept(d);
        run(running, () -> {
            jdbc.update("UPDATE ai_job SET started_at = started_at - INTERVAL 1 HOUR WHERE ai_job_id = ?", running);
            execution.recover();     // the worker was declared dead while the provider was still answering
        });
        AiJobResponse interrupted = job(running);
        assertThat(interrupted.status()).isEqualTo("FAILED");
        assertThat(interrupted.errorCode()).isEqualTo("WORKER_INTERRUPTED");
        assertThat(interrupted.result()).isNull();
        assertNothingStored(d, running, v1, 1L);
        assertThat(aiRevision(queued)).isNull();
    }

    /** A late draft of a failed retry's predecessor never blocks the next one: a new job applies normally. */
    @Test void retryAfterFailureAppliesWithTheNextNumber() {
        Draft d = draft("gen-end-007");
        save(d.documentId(), 0, "v1");
        long failed = accept(d);
        OUTPUT.set(inputs -> new GeneratedProductDescription("", "본문", AiJobUsage.NONE));
        run(failed, null);
        OUTPUT.remove();
        long retry = accept(d);
        run(retry, null);
        assertThat(aiRevision(retry)).containsEntry("revision_no", 2);
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", aiRevisionId(retry));
    }

    // ---- helpers -------------------------------------------------------------------------------------------------

    /** The job succeeded, its draft is stored after every other version, nothing else changed. */
    private void assertHistoryOnly(Draft d, long job, long current, Long confirmed, long version, boolean sourceChanged) {
        AiJobResponse response = job(job);
        assertThat(response.status()).as("late draft is not a failure").isEqualTo("SUCCEEDED");
        long ai = aiRevisionId(job);
        assertThat(response.result()).isEqualTo(AiJobResultResponse.contentRevision(d.documentId(), ai));
        assertThat(response.sourceChanged()).isEqualTo(sourceChanged);
        Map<String, Object> row = documentRow(d.documentId());
        assertThat(row).containsEntry("current_revision_id", current).containsEntry("confirmed_revision_id", confirmed)
                .containsEntry("version", version);
        assertThat(aiRevision(job)).containsEntry("confirmed_at", null).containsEntry("source_type", "AI_GENERATED");
        var draft = service.revisionDetail(1L, d.documentId(), ai);
        assertThat(draft.isCurrent()).isFalse();
        assertThat(draft.sourceChanged()).isEqualTo(sourceChanged);
        int max = jdbc.queryForObject("SELECT MAX(revision_no) FROM content_revision WHERE content_document_id = ?",
                Integer.class, d.documentId());
        assertThat(aiRevision(job).get("revision_no")).isEqualTo(max);
    }

    private void assertNothingStored(Draft d, long job, long current, long version) {
        assertThat(aiRevision(job)).isNull();
        assertThat(count("content_revision WHERE source_type = 'AI_GENERATED'")).isZero();
        assertThat(documentRow(d.documentId())).containsEntry("current_revision_id", current).containsEntry("version", version);
        assertThat(job(job).result()).isNull();
    }

    private static boolean locking(String sql) {
        return sql.matches(LOCKING);
    }

    private static int indexOf(List<String> statements, int from, java.util.function.Predicate<String> match) {
        for (int i = from; i < statements.size(); i++) if (match.test(statements.get(i))) return i;
        return -1;
    }

    private static List<String> statements(CapturedOutput output, int start) {
        List<String> statements = new ArrayList<>();
        for (String line : output.getOut().substring(start).split("\\R")) {
            int at = line.indexOf("org.hibernate.SQL");
            if (at < 0) continue;
            int colon = line.indexOf(" : ", at);
            if (colon >= 0) statements.add(line.substring(colon + 3).trim().toLowerCase(Locale.ROOT));
        }
        return statements;
    }
}
