package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * W2-2-3(API B14.8): AI 검토(coaching)가 W1 상품 소개글을 읽을 때 쓰는 writing의 좁은 <b>읽기</b> 계약이다. coaching은 writing
 * 저장소를 직접 주입하지 않고 이 클래스만 쓴다. writing은 coaching을 알지 못한다(이 클래스도 coaching 타입을 쓰지 않음).
 *
 * <p>제공하는 것: W1 문서 일반 조회와 자격 확인(문답 결과 문서·작업 없는 문서·없는 ID는 404), 지정 버전의 문서 소속 확인(아니면
 * 404), 버전 ID로 소속 문서 ID 찾기, 한 문서의 여러 버전 일괄 조회, 현재 입력과 해시(B13.5), W1 {@link ContentRevisionResponse}
 * 만들기. 작업의 상품이 바뀐 문서도 읽을 수 있다(읽기는 상품 일치를 따지지 않음, B13.3). 잠금 조회와 버전 기록·current 이동
 * 같은 쓰기 계약은 W2-4에서 더한다.
 *
 * <p>모든 메서드는 호출자의 트랜잭션에 참여한다({@code MANDATORY}). 별도 트랜잭션을 열지 않으므로 검토 이력·상세가 한
 * REPEATABLE READ 스냅샷에서 문서·버전·입력을 읽는다. 반환하는 엔티티는 읽기 전용으로만 써야 하며 이 계약은 아무것도 쓰지 않는다.
 */
@Component
public class ProductDescriptionReviewSupport {
    private static final long PROFILE = CreatorProfile.SINGLETON_ID;

    private final ContentDocumentRepository documents;
    private final ContentRevisionRepository revisions;
    private final ProductDescriptionSourceChanges sourceChanges;
    /** 검토 스냅샷에도 상품 소개글 초안과 같은 저장 출처를 제공한다. */
    private final ProductDescriptionInputReader inputReader;

    /** writing 내부 저장소와 W1 출처 조회 및 파생값 계산기를 연결한다. */
    public ProductDescriptionReviewSupport(ContentDocumentRepository documents, ContentRevisionRepository revisions,
                                           ProductDescriptionSourceChanges sourceChanges,
                                           ProductDescriptionInputReader inputReader) {
        this.documents = documents;
        this.revisions = revisions;
        this.sourceChanges = sourceChanges;
        this.inputReader = inputReader;
    }

    /** W1 문서 일반 조회(EP-WR-03과 같은 자격 조건). W1 문서가 아니거나 없으면 빈 값이다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ContentDocument> findDocument(long documentId) {
        return documents.findProductDescriptionById(PROFILE, documentId);
    }

    /** {@link #findDocument}와 같되 없으면 404 {@code RESOURCE_NOT_FOUND}다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public ContentDocument requireDocument(long documentId) {
        return findDocument(documentId).orElseThrow(ProductDescriptionReviewSupport::notFound);
    }

    /** {@code document}의 버전 {@code revisionId}. 없거나 다른 문서의 버전이면 404다(EP-RV-02 필터 등, B14.4). */
    @Transactional(propagation = Propagation.MANDATORY)
    public ContentRevision requireRevision(ContentDocument document, long revisionId) {
        return revisions.findByIdAndDocumentId(revisionId, documentId(document))
                .orElseThrow(ProductDescriptionReviewSupport::notFound);
    }

    /** 버전이 속한 문서의 ID. 버전이 없으면 빈 값이다(그 문서가 W1 문서인지는 {@link #findDocument}로 따로 본다). */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Long> documentIdOfRevision(long revisionId) {
        return revisions.findDocumentIdById(revisionId);
    }

    /**
     * {@code document}에 속한 버전들을 한 번의 조회로 읽어 ID별로 돌려준다. 다른 문서의 ID·없는 ID는 맵에 없으며, 그것을
     * 오류로 볼지는 호출자가 정한다. 빈 목록이면 조회하지 않는다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<Long, ContentRevision> revisionsOf(ContentDocument document, Collection<Long> revisionIds) {
        Objects.requireNonNull(revisionIds, "revisionIds");
        Long documentId = documentId(document);
        if (revisionIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, ContentRevision> byId = new LinkedHashMap<>();
        for (ContentRevision revision : revisions.findAllByIdInAndDocumentId(List.copyOf(revisionIds), documentId)) {
            byId.put(revision.getContentRevisionId(), revision);
        }
        return byId;
    }

    /**
     * 지금 문서의 입력(상품·프로필·작업·최신 확정 브랜드 결과)으로 계산한 {@code inputHash}(B13.5). AI 검토 스냅샷의 해시와
     * 비교하는 기준이며 상품 소개글 초안의 {@code sourceChanged}와 같은 계산이다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String currentInputHash(ContentDocument document) {
        return sourceChanges.currentInputHash(document);
    }

    /** 호출자의 트랜잭션에서 W1과 같은 출처를 읽는다. 상품명 등 생성용 최소 입력 조건은 적용하지 않는다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public ProductDescriptionInputs currentInputs(ContentDocument document) {
        return inputReader.read(document);
    }

    /**
     * W1 형태의 버전 응답(EP-RV-03의 {@code sourceRevision}). {@code isCurrent}·{@code isLatestConfirmed}는 문서 포인터로,
     * AI 초안의 {@code sourceChanged}는 그 생성 작업 스냅샷과 {@code currentInputHash}를 비교해 정한다(검토 작업의 값과 별개).
     * {@code currentInputHash}는 같은 트랜잭션에서 {@link #currentInputHash}로 얻은 값이며 다시 계산하지 않는다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ContentRevisionResponse revisionResponse(ContentDocument document, ContentRevision revision,
                                                    String currentInputHash) {
        Objects.requireNonNull(revision, "revision");
        Boolean changed = sourceChanges.of(document, List.of(revision), currentInputHash).of(revision);
        return ContentRevisionResponse.from(revision, document, changed);
    }

    private static Long documentId(ContentDocument document) {
        Objects.requireNonNull(document, "document");
        return Objects.requireNonNull(document.getContentDocumentId(), "document must be persisted");
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.RESOURCE_NOT_FOUND);
    }
}
