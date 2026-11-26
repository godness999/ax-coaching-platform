package com.axcoaching.backend.writing.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import jakarta.persistence.Column;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * W1-2-1 DB-free entity rules of product description versions (API B13.3/B13.4 EP-WR-08/10, ERD 4.9/4.10):
 * the MANUAL_EDIT factory, the independent current/confirmed pointers, the one-time {@code confirmed_at}, and
 * that onboarding result documents keep {@code forResult}/{@code recordComposed}/{@code composed}. Mapping,
 * constraints and persisted values are {@code ProductDescriptionRevisionMysqlTest}.
 */
class ProductDescriptionRevisionTest {
    private static final Instant T0 = Instant.parse("2026-11-27T01:00:00.123456789Z");
    private static final Instant T0_STORED = Instant.parse("2026-11-27T01:00:00.123456Z");
    private static final Instant T1 = Instant.parse("2026-11-27T01:00:01Z");
    private static final Instant T2 = Instant.parse("2026-11-27T01:00:02Z");
    private static final Instant T3 = Instant.parse("2026-11-27T01:00:03Z");

    // ---- MANUAL_EDIT factory ---------------------------------------------------------------------------

    @Test void firstManualEditOfAnEmptyDocumentIsAnUnconfirmedAuthorVersion() {
        ContentDocument document = description(41L);
        String title = "  유기 그릇 ";
        String body = "\n손으로 두드린 결\n\n  ";

        ContentRevision revision = ContentRevision.manualEdit(document, 1, title, body, T0);

        assertThat(revision.getContentDocument()).isSameAs(document);
        assertThat(revision.getRevisionNo()).isEqualTo(1);
        assertThat(revision.getTitle()).as("stored exactly").isEqualTo(title);
        assertThat(revision.getBody()).isEqualTo(body);
        assertThat(revision.getSourceType()).isEqualTo(RevisionSourceType.MANUAL_EDIT);
        assertThat(revision.getAiJobId()).isNull();
        assertThat(revision.getCompositionVersion()).isNull();
        assertThat(revision.getConfirmedAt()).as("confirmed later by the author").isNull();
        assertThat(revision.getCreatedAt()).as("microseconds, UTC").isEqualTo(T0_STORED);
        assertThat(document.getCurrentRevisionId()).as("factory does not move pointers").isNull();
    }

    @Test void manualEditRejectsResultDocumentsBadNumbersAndOversizedText() {
        ContentDocument result = ContentDocument.forResult(profile(), ResultSource.BRAND_DOCUMENT, T0);
        assertThatIllegalArgumentException().as("onboarding result document")
                .isThrownBy(() -> ContentRevision.manualEdit(result, 1, "제목", "본문", T0));
        ContentDocument document = description(41L);
        assertThatIllegalArgumentException().isThrownBy(() -> ContentRevision.manualEdit(document, 0, "제목", "본문", T0));
        assertThatIllegalArgumentException().isThrownBy(() -> ContentRevision.manualEdit(document, -1, "제목", "본문", T0));
        assertThatIllegalArgumentException().as("VARCHAR(300)")
                .isThrownBy(() -> ContentRevision.manualEdit(document, 1, "가".repeat(301), "본문", T0));
        assertThat(ContentRevision.manualEdit(document, 1, "가".repeat(300), "본문", T0).getTitle()).hasSize(300);
        assertThatNullPointerException().isThrownBy(() -> ContentRevision.manualEdit(document, 1, null, "본문", T0));
        assertThatNullPointerException().isThrownBy(() -> ContentRevision.manualEdit(document, 1, "제목", null, T0));
        assertThatNullPointerException().isThrownBy(() -> ContentRevision.manualEdit(document, 1, "제목", "본문", null));
        assertThatNullPointerException().isThrownBy(() -> ContentRevision.manualEdit(null, 1, "제목", "본문", T0));
    }

    @Test void composedStaysForResultDocumentsOnly() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ContentRevision.composed(description(41L), 1, "제목", "본문", "result-v1", T0));
    }

    // ---- current pointer -----------------------------------------------------------------------------

    @Test void firstVersionBecomesCurrentAndLaterEditsMoveOnlyTheCurrentPointer() {
        ContentDocument document = description(41L);
        ContentRevision v1 = persisted(ContentRevision.manualEdit(document, 1, "제목", "첫 본문", T0), 7L);

        assertThat(document.moveCurrent(v1, T1)).isTrue();
        assertThat(document.getCurrentRevisionId()).isEqualTo(7L);
        assertThat(document.getConfirmedRevisionId()).isNull();
        assertThat(document.getUpdatedAt()).isEqualTo(T1);
        assertThat(document.moveCurrent(v1, T2)).as("already current: no-op").isFalse();
        assertThat(document.getUpdatedAt()).as("unchanged by the no-op").isEqualTo(T1);

        assertThat(document.confirmCurrent(v1, T2)).isTrue();
        ContentRevision v2 = persisted(ContentRevision.manualEdit(document, 2, "제목", "고친 본문", T3), 8L);
        assertThat(document.moveCurrent(v2, T3)).isTrue();
        assertThat(document.getCurrentRevisionId()).isEqualTo(8L);
        assertThat(document.getConfirmedRevisionId()).as("confirmed version kept while editing").isEqualTo(7L);
        assertThat(v1.getBody()).as("earlier text untouched").isEqualTo("첫 본문");
        assertThat(v1.getConfirmedAt()).isEqualTo(T2);
    }

    @Test void currentPointerAcceptsOnlyPersistedOwnProductTextVersions() {
        ContentDocument document = description(41L);
        ContentDocument other = description(42L);
        assertThatIllegalArgumentException().as("another document's version")
                .isThrownBy(() -> document.moveCurrent(persisted(ContentRevision.manualEdit(other, 1, "제목", "본문", T0), 9L), T1));
        assertThatIllegalStateException().as("not inserted yet")
                .isThrownBy(() -> document.moveCurrent(ContentRevision.manualEdit(document, 1, "제목", "본문", T0), T1));
        for (RevisionSourceType type : new RevisionSourceType[] {RevisionSourceType.COMPOSED, RevisionSourceType.REVIEW_APPLIED}) {
            ContentRevision foreignType = persisted(ContentRevision.manualEdit(document, 1, "제목", "본문", T0), 7L);
            ReflectionTestUtils.setField(foreignType, "sourceType", type);
            assertThatIllegalArgumentException().as(type.name()).isThrownBy(() -> document.moveCurrent(foreignType, T1));
        }
        ContentRevision aiDraft = persisted(ContentRevision.manualEdit(document, 1, "제목", "본문", T0), 7L);
        ReflectionTestUtils.setField(aiDraft, "sourceType", RevisionSourceType.AI_GENERATED);
        assertThat(document.moveCurrent(aiDraft, T1)).as("W1-3 AI drafts use the same pointer move").isTrue();
        assertThat(document.getCurrentRevisionId()).isEqualTo(7L);
    }

    // ---- confirmation --------------------------------------------------------------------------------

    @Test void confirmingTheCurrentVersionStampsItOnceAndRepeatsChangeNothing() {
        ContentDocument document = description(41L);
        ContentRevision v1 = current(document, 1, 7L);

        assertThat(document.confirmCurrent(v1, T1)).isTrue();
        assertThat(document.getConfirmedRevisionId()).isEqualTo(7L);
        assertThat(document.getCurrentRevisionId()).isEqualTo(7L);
        assertThat(v1.getConfirmedAt()).isEqualTo(T1);
        assertThat(document.getUpdatedAt()).isEqualTo(T1);

        assertThat(document.confirmCurrent(v1, T3)).as("repeat: no change").isFalse();
        assertThat(v1.getConfirmedAt()).as("first confirmation time kept").isEqualTo(T1);
        assertThat(document.getUpdatedAt()).isEqualTo(T1);
    }

    @Test void reselectingAnOlderConfirmedVersionKeepsItsFirstConfirmationTime() {
        ContentDocument document = description(41L);
        ContentRevision v1 = current(document, 1, 7L);
        document.confirmCurrent(v1, T1);
        ContentRevision v2 = current(document, 2, 8L);
        assertThat(document.confirmCurrent(v2, T2)).isTrue();
        assertThat(v1.getConfirmedAt()).as("past confirmed version keeps its time").isEqualTo(T1);
        assertThat(v2.getConfirmedAt()).isEqualTo(T2);

        // W1-3: an AI draft chosen again could be v1 itself; here the pointer moves back to v1 directly
        assertThat(document.moveCurrent(v1, T3)).isTrue();
        assertThat(document.confirmCurrent(v1, T3)).as("pointer moves, time stays").isTrue();
        assertThat(document.getConfirmedRevisionId()).isEqualTo(7L);
        assertThat(v1.getConfirmedAt()).isEqualTo(T1);
        assertThat(v2.getConfirmedAt()).isEqualTo(T2);
    }

    @Test void onlyTheCurrentVersionOfANonEmptyDocumentCanBeConfirmed() {
        ContentDocument document = description(41L);
        ContentRevision unsaved = persisted(ContentRevision.manualEdit(document, 1, "제목", "본문", T0), 7L);
        assertThatIllegalStateException().as("EMPTY document").isThrownBy(() -> document.confirmCurrent(unsaved, T1));

        ContentRevision v1 = current(document, 1, 7L);
        ContentRevision v2 = current(document, 2, 8L);
        assertThatIllegalArgumentException().as("not the current version").isThrownBy(() -> document.confirmCurrent(v1, T1));
        assertThat(v1.getConfirmedAt()).as("rejected without side effects").isNull();
        assertThat(document.getConfirmedRevisionId()).isNull();

        ContentDocument other = description(42L);
        ContentRevision foreign = current(other, 1, 8L);
        assertThatIllegalArgumentException().as("same ID, other document").isThrownBy(() -> document.confirmCurrent(foreign, T1));
        assertThat(document.confirmCurrent(v2, T1)).isTrue();
    }

    // ---- onboarding result documents keep their rules -------------------------------------------------------

    @Test void resultDocumentsRejectTheW1MethodsAndW1DocumentsRejectRecordComposed() {
        ContentDocument result = ContentDocument.forResult(profile(), ResultSource.BRAND_DOCUMENT, T0);
        ReflectionTestUtils.setField(result, "contentDocumentId", 40L);
        ContentRevision composed = persisted(ContentRevision.composed(result, 1, "결과", "본문", "result-v1", T0), 5L);
        result.recordComposed(composed, T0);
        assertThat(result.getCurrentRevisionId()).isEqualTo(5L);
        assertThat(result.getConfirmedRevisionId()).as("both pointers move together").isEqualTo(5L);
        assertThat(composed.getConfirmedAt()).isEqualTo(T0_STORED);

        assertThatIllegalStateException().isThrownBy(() -> result.moveCurrent(composed, T1));
        assertThatIllegalStateException().isThrownBy(() -> result.confirmCurrent(composed, T1));
        assertThatIllegalStateException().as("COMPOSED is confirmed at insert").isThrownBy(() -> composed.confirmOnce(T1));
        assertThat(composed.getConfirmedAt()).isEqualTo(T0_STORED);

        ContentDocument document = description(41L);
        ContentRevision manual = current(document, 1, 7L);
        assertThatIllegalStateException().isThrownBy(() -> document.recordComposed(manual, T1));
    }

    /** Only {@code confirmed_at} becomes updatable; every other column of the version stays insert-only. */
    @Test void onlyConfirmedAtIsUpdatable() throws Exception {
        for (var field : ContentRevision.class.getDeclaredFields()) {
            Column column = field.getAnnotation(Column.class);
            if (column == null) continue;
            assertThat(column.updatable()).as(column.name()).isEqualTo(column.name().equals("confirmed_at"));
        }
        assertThat(ContentRevision.class.getDeclaredField("contentDocument")
                .getAnnotation(jakarta.persistence.JoinColumn.class).updatable()).isFalse();
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    /** A persisted version (ID assigned) that the document now names as current. */
    private static ContentRevision current(ContentDocument document, int no, long id) {
        ContentRevision revision = persisted(ContentRevision.manualEdit(document, no, "제목 " + no, "본문 " + no, T0), id);
        document.moveCurrent(revision, T0);
        return revision;
    }

    private static ContentRevision persisted(ContentRevision revision, long id) {
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        return revision;
    }

    private static ContentDocument description(long id) {
        CreatorProfile profile = profile();
        Product product = instance(Product.class);
        ReflectionTestUtils.setField(product, "productId", 12L);
        ReflectionTestUtils.setField(product, "creatorProfile", profile);
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "유기 그릇 상세페이지",
                "revision-key-" + id + "-00000", "a".repeat(64), T0);
        ReflectionTestUtils.setField(work, "workProjectId", id + 100);
        ContentDocument document = ContentDocument.forProductDescription(work, product, T0);
        ReflectionTestUtils.setField(document, "contentDocumentId", id);
        return document;
    }

    private static CreatorProfile profile() {
        CreatorProfile profile = instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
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
