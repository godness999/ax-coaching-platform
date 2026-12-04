package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * W1-3 (API B13.6, B13.7): {@code ContentRevision.sourceChanged}, derived and never stored. {@code MANUAL_EDIT}
 * versions answer null. An {@code AI_GENERATED} version answers whether the {@code inputHash} recorded in its
 * job's fixed snapshot differs from the hash of the document's current inputs ({@link ProductDescriptionInputs}).
 * Neither the snapshot nor any source row is changed.
 *
 * <p>Per call ({@link #of}) the current inputs are read at most once, and only when an AI version is among the
 * given versions; the jobs are loaded in one query. A job that is missing, of another purpose, has an unreadable
 * or inconsistent snapshot, or targets another document fails with {@link IllegalStateException} (500 with the
 * generic message): a guessed {@code false} would hide that the draft's origin is unknown.
 *
 * <p>Runs in the caller's transaction ({@code MANDATORY}) so the versions, the jobs and the current inputs come
 * from one snapshot (see {@link ProductDescriptionInputReader}).
 *
 * <p>W2-2-1(API B14.9): {@code REVIEW_APPLIED}(AI 검토 제안 반영 버전)도 {@code MANUAL_EDIT}처럼 null이다. 반영 버전은
 * 자기 생성 작업 스냅샷이 없으므로 비교 대상이 없고, 반영 당시 근거 일치는 검토 반영 API가 따로 보장한다. 그래서
 * {@code MANUAL_EDIT}·{@code REVIEW_APPLIED}만 있는 호출은 작업 조회와 현재 입력 해시 계산을 하지 않는다.
 * {@code AI_GENERATED}가 섞이면 그 초안들의 작업만 한 번에 읽고 현재 입력도 한 번만 계산한다(기존 규칙 그대로).
 * 문답 결과용 {@code COMPOSED}는 계속 오류다.
 */
@Component
public class ProductDescriptionSourceChanges {
    private final ProductDescriptionInputReader reader;
    private final AiJobRepository jobs;

    public ProductDescriptionSourceChanges(ProductDescriptionInputReader reader, AiJobRepository jobs) {
        this.reader = reader;
        this.jobs = jobs;
    }

    /** {@code sourceChanged} per version of one document. */
    public interface Changes {
        /**
         * Null for {@code MANUAL_EDIT} and {@code REVIEW_APPLIED}, the computed value for {@code AI_GENERATED}.
         *
         * @throws IllegalStateException for an AI version that was not evaluated by this call, or a source type
         *                               W1 does not use
         */
        Boolean of(ContentRevision revision);
    }

    /**
     * Evaluates every given version of {@code document} (versions of other documents are rejected). Without AI
     * versions nothing is read.
     *
     * <p>작업 ID는 {@code AI_GENERATED}에서만 모은다. {@code REVIEW_APPLIED}는 작업이 없는 버전이므로 조회 대상에 넣지 않으며,
     * 잘못 저장된 작업 ID가 있더라도 응답 변환({@code ContentRevisionResponse})이 유형과 맞지 않는 값으로 거절한다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Changes of(ContentDocument document, Collection<ContentRevision> revisions) {
        return of(document, revisions, () -> currentInputHash(document));
    }

    /**
     * W2-2-3: {@link #of(ContentDocument, Collection)}와 같은 계산이되, 같은 요청에서 이미 계산한 현재 입력 해시를 다시
     * 계산하지 않고 쓴다(EP-RV-03 상세는 검토의 {@code sourceChanged}와 원문 AI 초안의 {@code sourceChanged}가 같은 현재 입력
     * 해시를 비교 기준으로 쓴다). 값은 호출자 트랜잭션에서 {@link #currentInputHash}로 얻은 것이어야 한다. AI 초안이 없으면
     * 이 값도 쓰지 않는다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Changes of(ContentDocument document, Collection<ContentRevision> revisions, String currentInputHash) {
        Objects.requireNonNull(currentInputHash, "currentInputHash");
        return of(document, revisions, () -> currentInputHash);
    }

    /** 두 공개 형태가 공유하는 본체다. 현재 입력 해시는 AI 초안이 있고 모든 작업 스냅샷을 검증한 뒤에만 한 번 얻는다. */
    private Changes of(ContentDocument document, Collection<ContentRevision> revisions, Supplier<String> currentHash) {
        Objects.requireNonNull(document, "document");
        Long documentId = Objects.requireNonNull(document.getContentDocumentId(), "document must be persisted");
        Set<Long> jobIds = new LinkedHashSet<>();
        for (ContentRevision revision : revisions) {
            if (revision == null) continue;
            if (!documentId.equals(revision.getContentDocument().getContentDocumentId())) {
                throw new IllegalArgumentException("version " + revision.getContentRevisionId()
                        + " belongs to another document");
            }
            if (revision.getSourceType() == RevisionSourceType.AI_GENERATED) {
                jobIds.add(Objects.requireNonNull(revision.getAiJobId(),
                        "AI version " + revision.getContentRevisionId() + " has no job"));
            }
        }
        if (jobIds.isEmpty()) {
            return ProductDescriptionSourceChanges::withoutGenerationJob;
        }
        Map<Long, String> snapshotHashes = new HashMap<>();
        for (AiJob job : jobs.findAllByProfileAndAiJobIdIn(document.getCreatorProfile().getCreatorProfileId(), jobIds)) {
            snapshotHashes.put(job.getAiJobId(), snapshotHash(job, documentId));
        }
        for (Long jobId : jobIds) {
            if (!snapshotHashes.containsKey(jobId)) {
                throw new IllegalStateException("AI job " + jobId + " of document " + documentId + " is missing");
            }
        }
        String current = currentHash.get();   // once, after every job snapshot was validated
        Map<Long, Boolean> changedByJob = new HashMap<>();
        for (Long jobId : jobIds) {
            changedByJob.put(jobId, !snapshotHashes.get(jobId).equals(current));
        }
        return revision -> {
            if (revision.getSourceType() != RevisionSourceType.AI_GENERATED) {
                return withoutGenerationJob(revision);
            }
            Boolean changed = changedByJob.get(revision.getAiJobId());
            if (changed == null) {
                throw new IllegalStateException("AI version " + revision.getContentRevisionId() + " was not evaluated");
            }
            return changed;
        };
    }

    /** Single-version form of {@link #of}. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Boolean of(ContentDocument document, ContentRevision revision) {
        return of(document, List.of(revision)).of(revision);
    }

    /**
     * The hash of {@code document}'s current inputs (B13.5), the value a job snapshot's {@code inputHash} is
     * compared with. Also the base for W1-3's {@code AiJob.sourceChanged} and result-apply check.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String currentInputHash(ContentDocument document) {
        return reader.read(document).inputHash();
    }

    /** The validated snapshot {@code inputHash} of a {@code PRODUCT_DESCRIPTION} job targeting this document. */
    private static String snapshotHash(AiJob job, long documentId) {
        if (job.getPurpose() != AiJobPurpose.PRODUCT_DESCRIPTION) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " is not a product description job");
        }
        ProductDescriptionSnapshot snapshot;
        try {
            snapshot = ProductDescriptionSnapshot.parse(job.getInputSnapshot());
        } catch (IllegalStateException e) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + ": " + e.getMessage());
        }
        if (snapshot.target().contentDocumentId() != documentId) {
            throw new IllegalStateException("AI job " + job.getAiJobId() + " targets another document");
        }
        return snapshot.inputHash();
    }

    /**
     * 생성 작업이 없는 상품 소개글 버전({@code MANUAL_EDIT}·{@code REVIEW_APPLIED})의 {@code sourceChanged}를 null로 돌려준다.
     * 이 호출에서 평가하지 않은 {@code AI_GENERATED}와 상품 소개글이 아닌 유형({@code COMPOSED})은 추측하지 않고 오류로 알린다.
     */
    private static Boolean withoutGenerationJob(ContentRevision revision) {
        RevisionSourceType type = revision.getSourceType();
        if (type == RevisionSourceType.MANUAL_EDIT || type == RevisionSourceType.REVIEW_APPLIED) return null;
        if (type == RevisionSourceType.AI_GENERATED) {
            throw new IllegalStateException("AI version " + revision.getContentRevisionId() + " was not evaluated");
        }
        throw new IllegalStateException(type + " version " + revision.getContentRevisionId()
                + " is not product description text");
    }
}
