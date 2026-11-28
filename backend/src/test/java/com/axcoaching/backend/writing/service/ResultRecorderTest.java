package com.axcoaching.backend.writing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Result record decisions with mocked repositories (ERD 8.9, API 8.5): first record creates the document,
 * an equal body reuses the previous confirmed version, a different body inserts MAX+1 and moves both pointers,
 * a UNIQUE violation is a retryable 503. Locking, rollback with the caller and real numbering are verified by
 * the isolated MySQL tests.
 */
class ResultRecorderTest {
    private static final Instant T1 = Instant.parse("2026-11-24T09:00:01Z");
    private static final Instant T2 = Instant.parse("2026-11-24T09:00:02Z");

    private ContentDocumentRepository documents;
    private ContentRevisionRepository revisions;
    private CreatorProfileRepository profiles;
    private ResultRecorder recorder;
    private final AtomicLong ids = new AtomicLong(100);

    private static CreatorProfile profile() {
        try {
            var constructor = CreatorProfile.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @BeforeEach void setUp() {
        documents = mock(ContentDocumentRepository.class);
        revisions = mock(ContentRevisionRepository.class);
        profiles = mock(CreatorProfileRepository.class);
        when(profiles.findById(1L)).thenReturn(Optional.of(profile()));
        when(documents.saveAndFlush(any(ContentDocument.class))).thenAnswer(call -> {
            ContentDocument document = call.getArgument(0);
            ReflectionTestUtils.setField(document, "contentDocumentId", 40L);
            return document;
        });
        when(revisions.saveAndFlush(any(ContentRevision.class))).thenAnswer(call -> {
            ContentRevision revision = call.getArgument(0);
            ReflectionTestUtils.setField(revision, "contentRevisionId", ids.incrementAndGet());
            return revision;
        });
        recorder = new ResultRecorder(documents, revisions, profiles);
    }

    private ContentDocument existing(String confirmedBody, int confirmedNo) {
        ContentDocument document = ContentDocument.forResult(profile(), ResultSource.BRAND_DOCUMENT, T1);
        ReflectionTestUtils.setField(document, "contentDocumentId", 40L);
        ContentRevision confirmed = ContentRevision.composed(document, confirmedNo, "제목", confirmedBody, "result-v1", T1);
        ReflectionTestUtils.setField(confirmed, "contentRevisionId", 11L);
        document.recordComposed(confirmed, T1);
        when(documents.findResultDocumentForUpdate(1L, ResultSource.BRAND_DOCUMENT)).thenReturn(Optional.of(document));
        when(revisions.findByIdAndDocumentId(11L, 40L)).thenReturn(Optional.of(confirmed));
        when(revisions.findMaxRevisionNo(40L)).thenReturn(confirmedNo);
        return document;
    }

    @Test void firstRecordCreatesTheDocumentWithVersionOne() {
        when(documents.findResultDocumentForUpdate(1L, ResultSource.CHECKPOINT_ABOUT)).thenReturn(Optional.empty());
        when(revisions.findMaxRevisionNo(40L)).thenReturn(0);
        RecordedResult result = recorder.recordComposed(1L, ResultSource.CHECKPOINT_ABOUT, "작가님 소개 정리 문서", "본문",
                "result-v1", T1);
        assertThat(result.created()).isTrue();
        assertThat(result.revisionId()).isEqualTo(101L);
        assertThat(result.version().version()).isEqualTo(1);
        assertThat(result.version().resultSource()).isEqualTo("CHECKPOINT_ABOUT");
        assertThat(result.version().documentType()).isEqualTo("STAGE_SUMMARY");
        assertThat(result.version().body()).isEqualTo("본문");
        verify(documents).flush();
    }

    @Test void equalBodyReusesThePreviousConfirmedVersionEvenWithANewTitle() {
        ContentDocument document = existing("A", 3);
        RecordedResult result = recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "새 공방 이름 브랜드 문서", "A",
                "result-v1", T2);
        assertThat(result.created()).isFalse();
        assertThat(result.revisionId()).isEqualTo(11L);
        assertThat(result.version().version()).isEqualTo(3);
        assertThat(result.version().title()).as("the stored version, not the new title").isEqualTo("제목");
        verify(revisions, never()).saveAndFlush(any());
        verify(documents, never()).flush();
        assertThat(document.getConfirmedRevisionId()).isEqualTo(11L);
    }

    /** A → B → A: compared with the previous confirmed version only, so A after B is a new version. */
    @Test void differentBodyAddsTheNextVersionAndMovesBothPointers() {
        ContentDocument document = existing("B", 2);
        RecordedResult result = recorder.recordComposed(1L, ResultSource.BRAND_DOCUMENT, "제목", "A", "result-v1", T2);
        assertThat(result.created()).isTrue();
        assertThat(result.version().version()).isEqualTo(3);
        assertThat(result.version().confirmedAt()).isEqualTo("2026-11-24T09:00:02.000000Z");
        assertThat(document.getCurrentRevisionId()).isEqualTo(result.revisionId());
        assertThat(document.getConfirmedRevisionId()).isEqualTo(result.revisionId());
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void uniqueViolationIsARetryable503() {
        when(documents.findResultDocumentForUpdate(1L, ResultSource.DESIGN_SYSTEM)).thenReturn(Optional.empty());
        when(documents.saveAndFlush(any(ContentDocument.class))).thenThrow(new DataIntegrityViolationException("dup"));
        var thrown = catchThrowable(() -> recorder.recordComposed(1L, ResultSource.DESIGN_SYSTEM, "t", "b", "result-v1", T1));
        assertThat(thrown).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test void brokenDocumentsAndMissingInitializationFailLoudly() {
        ContentDocument empty = ContentDocument.forResult(profile(), ResultSource.BRAND_FIRST_DOCUMENT, T1);
        when(documents.findResultDocumentForUpdate(1L, ResultSource.BRAND_FIRST_DOCUMENT)).thenReturn(Optional.of(empty));
        assertThatIllegalStateException().isThrownBy(() ->
                recorder.recordComposed(1L, ResultSource.BRAND_FIRST_DOCUMENT, "t", "b", "result-v1", T1));

        when(documents.findResultDocumentForUpdate(1L, ResultSource.CHECKPOINT_START)).thenReturn(Optional.empty());
        when(profiles.findById(1L)).thenReturn(Optional.empty());
        var thrown = catchThrowable(() -> recorder.recordComposed(1L, ResultSource.CHECKPOINT_START, "t", "b", "result-v1", T1));
        assertThat(thrown).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED));
    }
}
