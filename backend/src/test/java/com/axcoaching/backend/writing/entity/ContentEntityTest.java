package com.axcoaching.backend.writing.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.axcoaching.backend.profile.entity.CreatorProfile;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * DB-free rules of content_document / content_revision for onboarding result documents (ERD 4.9, 4.10,
 * 8.9; API 8.5). The document lock, {@code MAX(revision_no)+1}, the "same body as the previous confirmed
 * version" decision, UNIQUE/composite FK/CHECK enforcement and concurrency need the service and the
 * isolated MySQL tests (later layers).
 */
class ContentEntityTest {
    private static final Instant T0 = Instant.parse("2026-11-24T01:00:00Z");
    private static final Instant T1 = Instant.parse("2026-11-24T01:00:01.000000999Z");
    private static final Instant T2 = Instant.parse("2026-11-24T01:00:02Z");
    private static final Instant T3 = Instant.parse("2026-11-24T01:00:03Z");

    private static CreatorProfile profile() {
        try {
            var constructor = CreatorProfile.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A revision as if inserted and flushed (ID assigned). */
    private static ContentRevision inserted(ContentDocument document, int no, String body, Instant at, long id) {
        ContentRevision revision = ContentRevision.composed(document, no, "우리 공방 브랜드 문서", body, "result-v1", at);
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        return revision;
    }

    @Test void resultDocumentStartsEmptyWithTheSourcesListType() {
        ContentDocument document = ContentDocument.forResult(profile(), ResultSource.BRAND_FIRST_DOCUMENT, T1);
        assertThat(document.isResultDocument()).isTrue();
        assertThat(document.getDocumentType()).isEqualTo(DocumentType.BRAND_DOCUMENT);
        assertThat(document.getCurrentRevisionId()).isNull();
        assertThat(document.getConfirmedRevisionId()).isNull();
        assertThat(document.getProduct()).isNull();
        assertThat(document.getFundingPlanId()).isNull();
        assertThat(document.getArchivedAt()).isNull();
        assertThat(document.getCreatedAt()).isEqualTo(Instant.parse("2026-11-24T01:00:01Z")).isEqualTo(document.getUpdatedAt());
        assertThat(ContentDocument.forResult(profile(), ResultSource.DESIGN_SYSTEM, T0).getDocumentType())
                .isEqualTo(DocumentType.DESIGN_ASSET);
        assertThat(ContentDocument.forResult(profile(), ResultSource.CHECKPOINT_PRODUCTS, T0).getDocumentType())
                .isEqualTo(DocumentType.STAGE_SUMMARY);
    }

    @Test void composedVersionIsConfirmedAtCreationAndKeepsTextAsGiven() {
        ContentDocument document = ContentDocument.forResult(profile(), ResultSource.BRAND_DOCUMENT, T0);
        String body = "  브랜드의 약속 (미션·비전·가치)\n문장\n\n";
        ContentRevision revision = ContentRevision.composed(document, 1, " 제목 ", body, "result-v1", T1);
        assertThat(revision.getContentDocument()).isSameAs(document);
        assertThat(revision.getRevisionNo()).isEqualTo(1);
        assertThat(revision.getTitle()).isEqualTo(" 제목 ");
        assertThat(revision.getBody()).isEqualTo(body);
        assertThat(revision.getSourceType()).isEqualTo(RevisionSourceType.COMPOSED);
        assertThat(revision.getCompositionVersion()).isEqualTo("result-v1");
        assertThat(revision.getAiJobId()).isNull();
        assertThat(revision.getConfirmedAt()).isEqualTo(Instant.parse("2026-11-24T01:00:01Z")).isEqualTo(revision.getCreatedAt());
    }

    @Test void sameBodyIgnoresTheTitleAndComparesExactly() {
        ContentDocument document = ContentDocument.forResult(profile(), ResultSource.BRAND_DOCUMENT, T0);
        ContentRevision revision = ContentRevision.composed(document, 1, "A 공방 브랜드 문서", "본문", "result-v1", T0);
        assertThat(revision.hasBody("본문")).isTrue();
        assertThat(revision.hasBody("본문 ")).as("whitespace is content").isFalse();
        assertThat(revision.hasBody("본문\n")).isFalse();
        assertThat(revision.hasBody(null)).isFalse();
    }

    /** A → B → A: each record moves both pointers; earlier rows are never modified (insert-only). */
    @Test void recordingMovesBothPointersAndLeavesEarlierVersionsAsTheyWere() {
        ContentDocument document = ContentDocument.forResult(profile(), ResultSource.BRAND_DOCUMENT, T0);
        ContentRevision v1 = inserted(document, 1, "A", T0, 11L);
        document.recordComposed(v1, T0);
        assertThat(document.getCurrentRevisionId()).isEqualTo(11L);
        assertThat(document.getConfirmedRevisionId()).isEqualTo(11L);

        ContentRevision v2 = inserted(document, 2, "B", T2, 12L);
        document.recordComposed(v2, T2);
        ContentRevision v3 = inserted(document, 3, "A", T3, 13L);
        document.recordComposed(v3, T3);

        assertThat(document.getCurrentRevisionId()).isEqualTo(13L);
        assertThat(document.getConfirmedRevisionId()).isEqualTo(13L);
        assertThat(document.getUpdatedAt()).isEqualTo(T3);
        assertThat(v1.getBody()).isEqualTo("A");
        assertThat(v1.getRevisionNo()).isEqualTo(1);
        assertThat(v1.getConfirmedAt()).isEqualTo(T0);
        assertThat(v2.getBody()).isEqualTo("B");
    }

    @Test void recordingRejectsForeignUnflushedOrRepeatedVersions() {
        ContentDocument document = ContentDocument.forResult(profile(), ResultSource.CHECKPOINT_ABOUT, T0);
        ContentDocument other = ContentDocument.forResult(profile(), ResultSource.CHECKPOINT_START, T0);
        assertThatIllegalArgumentException().isThrownBy(() -> document.recordComposed(inserted(other, 1, "x", T0, 21L), T1));
        ContentRevision unflushed = ContentRevision.composed(document, 1, "제목", "x", "result-v1", T0);
        assertThatIllegalStateException().isThrownBy(() -> document.recordComposed(unflushed, T1));
        ContentRevision v1 = inserted(document, 1, "x", T0, 22L);
        document.recordComposed(v1, T1);
        assertThatIllegalStateException().as("the same version is reused, not recorded again")
                .isThrownBy(() -> document.recordComposed(v1, T2));
        assertThat(document.getConfirmedRevisionId()).isEqualTo(22L);
    }

    /** A loaded LAZY proxy of the same row is accepted by ID, a different ID is not. */
    @Test void ownershipAcceptsTheSameDocumentIdentifiedById() {
        ContentDocument document = ContentDocument.forResult(profile(), ResultSource.DESIGN_SYSTEM, T0);
        ReflectionTestUtils.setField(document, "contentDocumentId", 5L);
        ContentDocument sameRow = ContentDocument.forResult(profile(), ResultSource.DESIGN_SYSTEM, T0);
        ReflectionTestUtils.setField(sameRow, "contentDocumentId", 5L);
        document.recordComposed(inserted(sameRow, 1, "x", T0, 31L), T1);
        assertThat(document.getConfirmedRevisionId()).isEqualTo(31L);
        ReflectionTestUtils.setField(sameRow, "contentDocumentId", 6L);
        assertThatIllegalArgumentException().isThrownBy(() -> document.recordComposed(inserted(sameRow, 2, "y", T2, 32L), T2));
    }

    @Test void composedGuardsMirrorTheDatabase() {
        ContentDocument document = ContentDocument.forResult(profile(), ResultSource.BRAND_DOCUMENT, T0);
        assertThatIllegalArgumentException().isThrownBy(() -> ContentRevision.composed(document, 0, "t", "b", "result-v1", T0));
        assertThatIllegalArgumentException().isThrownBy(() ->
                ContentRevision.composed(document, 1, "t".repeat(301), "b", "result-v1", T0));
        assertThat(ContentRevision.composed(document, 1, "t".repeat(300), "", "result-v1", T0).getBody()).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> ContentRevision.composed(document, 1, "t", "b", null, T0));
        assertThatIllegalArgumentException().isThrownBy(() -> ContentRevision.composed(document, 1, "t", "b", "", T0));
        assertThatIllegalArgumentException().isThrownBy(() ->
                ContentRevision.composed(document, 1, "t", "b", "v".repeat(31), T0));
        assertThatIllegalArgumentException().isThrownBy(() -> ContentRevision.composed(document, 1, "t", "b", "결과-v1", T0));
        assertThatNullPointerException().isThrownBy(() -> ContentRevision.composed(document, 1, null, "b", "result-v1", T0));
        assertThatNullPointerException().isThrownBy(() -> ContentRevision.composed(document, 1, "t", null, "result-v1", T0));
        assertThatNullPointerException().isThrownBy(() -> ContentRevision.composed(document, 1, "t", "b", "result-v1", null));
        assertThatNullPointerException().isThrownBy(() -> ContentDocument.forResult(profile(), null, T0));
    }

    @Test void productTextDocumentsCannotTakeComposedVersions() {
        ContentDocument productText = new ContentDocument();
        assertThat(productText.isResultDocument()).isFalse();
        assertThatIllegalArgumentException().isThrownBy(() ->
                ContentRevision.composed(productText, 1, "t", "b", "result-v1", T0));
    }
}
