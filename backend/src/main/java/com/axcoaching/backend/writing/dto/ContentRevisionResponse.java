package com.axcoaching.backend.writing.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;

/**
 * API B13.7 {@code ContentRevision(W1)}: one version of a product description, an AI draft or the author's
 * own edit. Every field is written, nulls included. {@code title} and {@code body} are returned exactly as
 * stored (whitespace and line breaks kept). {@code revisionNo} is a JSON integer, IDs are decimal strings,
 * timestamps UTC with six fractional digits. {@code confirmedAt} is set once a version has been confirmed and
 * stays on older versions after the confirmed pointer moved on.
 *
 * <p>{@code isCurrent} and {@code isLatestConfirmed} compare this version's ID with the document's pointers
 * ({@code isLatestConfirmed} means "is the confirmed pointer", not "has {@code confirmedAt}").
 * {@code sourceChanged} is computed by the service (it compares the job's input hash with the current input,
 * API B13.6) and only exists for {@code AI_GENERATED} versions, which require a boolean; every other version
 * has {@code null}. This is a separate type from the onboarding {@link ResultVersionResponse}, whose contract
 * it does not touch.
 *
 * <p>W2-2-1(API B14.9): 상품 소개글 버전 유형은 {@code AI_GENERATED}·{@code MANUAL_EDIT}·{@code REVIEW_APPLIED}
 * 세 가지다. {@code REVIEW_APPLIED}(AI 검토 제안을 반영한 버전)는 {@code MANUAL_EDIT}와 같이 {@code aiJobId}와
 * {@code sourceChanged}가 모두 null이다. 검토 작업 ID는 {@code content_revision.ai_job_id}에 두지 않고 검토 제안의
 * {@code applied_revision_id}로 추적하며, 반영 버전에는 자기 생성 스냅샷이 없어 비교할 근거가 없기 때문이다.
 * 응답 필드는 W1과 같고 더하지 않는다. 문답 결과용 {@code COMPOSED}는 계속 거절한다.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ContentRevisionResponse(
        String contentRevisionId, String contentDocumentId, int revisionNo, String title, String body,
        String sourceType, String aiJobId, String confirmedAt, String createdAt, boolean isCurrent,
        boolean isLatestConfirmed, Boolean sourceChanged) {

    /**
     * @param document      the document that owns the version (the service has it; its pointers decide the flags)
     * @param sourceChanged for {@code AI_GENERATED} the computed boolean, for {@code MANUAL_EDIT} and
     *                      {@code REVIEW_APPLIED} null
     * @throws IllegalStateException for a version of another document, a source type that is not product
     *                               description text ({@code COMPOSED}), an {@code aiJobId} /
     *                               {@code sourceChanged} that does not fit the source type, or the document's
     *                               confirmed version without {@code confirmedAt} (a version that has
     *                               {@code confirmedAt} but is no longer the confirmed one is normal)
     */
    public static ContentRevisionResponse from(ContentRevision revision, ContentDocument document,
                                               Boolean sourceChanged) {
        Objects.requireNonNull(revision, "revision");
        Objects.requireNonNull(document, "document");
        Long revisionId = revision.getContentRevisionId();
        ContentDocument owner = Objects.requireNonNull(revision.getContentDocument(), "revision document");
        if (document.getContentDocumentId() == null
                || !document.getContentDocumentId().equals(owner.getContentDocumentId())) {
            throw new IllegalStateException("revision " + revisionId + " belongs to another document");
        }
        RevisionSourceType type = revision.getSourceType();
        // 상품 소개글 버전 유형만 허용한다. REVIEW_APPLIED도 정상 버전이며 COMPOSED(문답 결과)는 데이터 불일치로 500이다.
        if (type != RevisionSourceType.AI_GENERATED && type != RevisionSourceType.MANUAL_EDIT
                && type != RevisionSourceType.REVIEW_APPLIED) {
            throw new IllegalStateException("revision " + revisionId + " has source type " + type
                    + ", not product description text");
        }
        // 생성 작업과 sourceChanged는 AI_GENERATED에만 있다. MANUAL_EDIT·REVIEW_APPLIED는 둘 다 null이어야 하므로
        // 아래 두 검사로 '반영 버전에 작업 ID가 저장된 행'이나 '반영 버전에 계산된 sourceChanged'를 숨기지 않고 거절한다.
        boolean ai = type == RevisionSourceType.AI_GENERATED;
        if (ai != (revision.getAiJobId() != null)) {
            throw new IllegalStateException("revision " + revisionId + ": AI job ID does not fit " + type);
        }
        if (ai != (sourceChanged != null)) {
            throw new IllegalStateException("revision " + revisionId + ": sourceChanged does not fit " + type);
        }
        boolean latestConfirmed = revisionId.equals(document.getConfirmedRevisionId());
        if (latestConfirmed && revision.getConfirmedAt() == null) {
            // The confirmed pointer only ever names a version whose confirmation time is set (confirmCurrent).
            throw new IllegalStateException("revision " + revisionId + " is the confirmed version without confirmedAt");
        }
        return new ContentRevisionResponse(
                DecimalStrings.id(revisionId),
                DecimalStrings.id(owner.getContentDocumentId()),
                revision.getRevisionNo(),
                revision.getTitle(),
                revision.getBody(),
                type.name(),
                ai ? DecimalStrings.id(revision.getAiJobId()) : null,
                UtcTimestamps.formatNullable(revision.getConfirmedAt()),
                UtcTimestamps.format(revision.getCreatedAt()),
                revisionId.equals(document.getCurrentRevisionId()),
                latestConfirmed,
                sourceChanged);
    }
}
