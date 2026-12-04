package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.writing.dto.ContentDocumentResponse;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.dto.DocumentRevisionMutationResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * API B14.8: AI 검토(coaching)가 W1 상품 소개글을 읽고 접수 잠금을 잡을 때 쓰는 writing의 좁은 계약이다. coaching은 writing
 * 저장소를 직접 주입하지 않고 이 클래스만 쓴다. writing은 coaching을 알지 못한다(이 클래스도 coaching 타입을 쓰지 않음).
 *
 * <p>제공하는 것: W1 문서 일반 조회와 자격 확인(문답 결과 문서·작업 없는 문서·없는 ID는 404), 지정 버전의 문서 소속 확인(아니면
 * 404), 버전 ID로 소속 문서 ID 찾기, 한 문서의 여러 버전 일괄 조회, 현재 입력과 해시(B13.5), W1 {@link ContentRevisionResponse}
 * 만들기. 작업 상품이 바뀐 문서도 읽을 수 있다(B13.3). 접수는 W1 쓰기 경로의 사전 조회·잠금·검사를 공유한다.
 *
 * <p>사전 조회는 W1의 별도 읽기 전용 트랜잭션을 사용한다. 나머지 DB 조회는 호출자의 트랜잭션에 참여한다({@code MANDATORY}).
 * 검토 이력·상세는 하나의 REPEATABLE READ 스냅샷에서 문서·버전·입력을 읽는다. 반환하는 엔티티는 읽기 전용으로 사용한다.
 *
 * <p>W2-4-3(API B14.3 EP-RV-05 12번, B14.8): 선택한 제안의 반영 버전 기록도 이 계약으로 한다. coaching은
 * {@link #lockForApplication}으로 얻은 {@link LockedTarget}과 검토 원문 버전 ID, 자기가 검증·치환한 본문만 넘기고,
 * {@link #recordReviewApplied}가 번호 계산·{@code REVIEW_APPLIED} INSERT·current 이동·version 증가·W1 응답을 맡는다.
 * 제안의 선택·판정·치환 규칙은 coaching의 것이며 writing은 알지 못한다. 쓰기 메서드는 호출자의 쓰기 트랜잭션에만
 * 참여하고 따로 커밋하지 않으므로, 이후 제안 상태 변경이 실패하면 버전 INSERT와 포인터 변경도 함께 롤백된다.
 */
@Component
public class ProductDescriptionReviewSupport {
    private final ContentDocumentRepository documents;
    private final ContentRevisionRepository revisions;
    private final ProductDescriptionSourceChanges sourceChanges;
    /** 검토 스냅샷에도 상품 소개글 초안과 같은 저장 출처를 제공한다. */
    private final ProductDescriptionInputReader inputReader;
    /** 접수의 사전 조회와 잠금을 W1 문서 쓰기 경로와 공유한다. */
    private final ProductDescriptionService productDescriptions;

    /** 반영 기록 전에 잠금이 이 트랜잭션의 영속성 컨텍스트에서 잡혔는지 확인한다(공유 프록시, 트랜잭션 범위). */
    private final EntityManager entityManager;

    /** writing 내부 저장소와 W1의 출처·파생값·접수 잠금 조회를 연결한다. */
    public ProductDescriptionReviewSupport(ContentDocumentRepository documents, ContentRevisionRepository revisions,
                                           ProductDescriptionSourceChanges sourceChanges,
                                           ProductDescriptionInputReader inputReader,
                                           ProductDescriptionService productDescriptions,
                                           EntityManager entityManager) {
        this.documents = documents;
        this.revisions = revisions;
        this.sourceChanges = sourceChanges;
        this.inputReader = inputReader;
        this.productDescriptions = productDescriptions;
        this.entityManager = entityManager;
    }

    /** 별도 읽기 전용 트랜잭션에서 {@code profileId} 소유의 W1 자격을 확인한 뒤 불변 작업 ID만 반환한다. */
    public long writeTarget(long profileId, long documentId) {
        return productDescriptions.writeTarget(profileId, documentId);
    }

    /** 접수 트랜잭션의 첫 SQL로 작업 공유 잠금과 문서 쓰기 잠금을 차례로 잡는다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public LockedTarget lockForAcceptance(long profileId, long documentId, long workProjectId) {
        return new LockedTarget(productDescriptions.lockForWrite(profileId, documentId, workProjectId));
    }

    /**
     * EP-RV-05 쓰기 트랜잭션의 첫 SQL로 작업 공유 잠금({@code work_project FOR SHARE})과 문서 쓰기 잠금
     * ({@code content_document FOR UPDATE})을 차례로 잡는다(API B14.7). 잠금 조회는 {@link #lockForAcceptance}와 같은 W1
     * {@code lockForWrite}를 쓰며 접수 경로의 동작은 바꾸지 않는다. {@code workProjectId}는 {@link #writeTarget}의 사전 조회
     * 값이다. 이 뒤에 coaching이 제안 행을 ID 오름차순으로 {@code FOR UPDATE}한다(문서 → 제안 순서).
     *
     * <p>호출 전제조건: 호출자가 새로 시작한 <b>쓰기</b> 트랜잭션(REQUIRES_NEW)이고, 그 트랜잭션에서 이 문서를 일반 조회한 적이
     * 없어야 한다(첫 문장부터 잠금 조회, B13.8). 그래야 잠금 조회가 커밋된 최신 행으로 엔티티를 채운다. 읽기 전용 트랜잭션이면
     * 잠그지 않고 {@link IllegalStateException}이다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public LockedTarget lockForApplication(long profileId, long documentId, long workProjectId) {
        requireWritableTransaction();
        return new LockedTarget(productDescriptions.lockForWrite(profileId, documentId, workProjectId));
    }

    /**
     * EP-RV-05 12번의 writing 단계(API B14.3, B14.9): 검토 원문 버전 {@code sourceRevisionId}의 제목을 그대로 쓰고 본문은
     * {@code body}를 그대로(trim·정규화 없이) 쓴 {@code REVIEW_APPLIED} 버전을 만들어 현재 글로 옮긴다. 새 버전은
     * {@code revisionNo = MAX(revision_no)+1}, {@code aiJobId}·{@code compositionVersion}·{@code confirmedAt} null이며, 문서
     * version은 JPA {@code @Version}으로 정확히 1 오른다. 확정 포인터와 모든 버전의 {@code confirmedAt}·제목·본문, 작업·상품
     * 행은 그대로다. 새 버전을 자동 확정하지 않으므로 문서 상태는 {@code DRAFT} 또는 {@code DRAFT_WITH_CONFIRMED_VERSION}이다.
     *
     * <p>트랜잭션: 호출자의 쓰기 트랜잭션에 참여만 한다({@code MANDATORY}, 없으면 {@code IllegalTransactionStateException}).
     * 읽기 전용 트랜잭션이면 아무것도 쓰지 않고 {@link IllegalStateException}이다. 내부의 flush는 ID와 version을 얻기 위한 것이며
     * 커밋이 아니다. 이후 호출자가 실패하면 INSERT·포인터 변경·version 증가가 모두 롤백된다.
     *
     * <p>호출 전제조건(위반은 호출 흐름의 결함이므로 쓰기 전에 {@link IllegalStateException}): {@code locked}는 <b>지금
     * 트랜잭션</b>에서 {@link #lockForApplication}(또는 {@link #lockForAcceptance})으로 얻은 것이고(문서 {@code PESSIMISTIC_WRITE}·
     * 작업 {@code PESSIMISTIC_READ}가 이 영속성 컨텍스트에 기록돼 있어야 함), 원문 버전은 이 문서 소속이며 현재 글이고, 문서
     * 상품이 작업 상품과 같다. {@code body}가 null이면 {@link NullPointerException}이다. coaching은 반복 요청·문서/제안
     * version·상품·원문·근거·범위 판정(B14.3 4~10번)을 먼저 끝내고 치환한 본문으로 호출한다.
     *
     * <p>본문 규칙 위반(trim 기준 빈 값, UTF-16 50,000 초과, UTF-8 200,000바이트 초과, 짝 없는 서로게이트)은 아무것도 쓰지 않고
     * 422 {@code VALIDATION_FAILED}({@code field=body})다. 본문이 원문과 같아도 새 버전을 만든다(W1 직접 수정의 no-op과 다름).
     *
     * @return 새 버전이 현재 글인 W1 {@code DocumentRevisionMutation}. {@code document.version}은 flush 뒤 값이고
     *         {@code revision}은 {@code isCurrent=true}·{@code isLatestConfirmed=false}·{@code sourceChanged=null}이다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public DocumentRevisionMutationResponse recordReviewApplied(LockedTarget locked, long sourceRevisionId, String body) {
        Objects.requireNonNull(locked, "locked");
        requireWritableTransaction();
        locked.requireHeldIn(entityManager);
        return productDescriptions.recordReviewApplied(locked.target, sourceRevisionId, body);
    }

    /**
     * 반복 반영(B14.3 4번 반복 200)에 쓰는 과거 반영 버전 {@code appliedRevisionId}의 W1 응답이다. 버전을 다시 current로 옮기지
     * 않으며, {@code isCurrent}·{@code isLatestConfirmed}는 잠금 조회한 문서의 <b>지금</b> 포인터로 계산한다(그 뒤 다른 저장이
     * 있었으면 {@code isCurrent=false}). {@code sourceChanged}는 W1 규칙대로 null이다. 아무것도 쓰지 않는다.
     *
     * <p>전제조건: {@code locked}는 지금 트랜잭션의 잠금이고, 버전은 이 문서의 {@code REVIEW_APPLIED}다(제안의
     * {@code applied_revision_id}가 가리키는 행이므로 아니면 데이터 불일치, {@link IllegalStateException}).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ContentRevisionResponse appliedRevisionResponse(LockedTarget locked, long appliedRevisionId) {
        Objects.requireNonNull(locked, "locked");
        locked.requireHeldIn(entityManager);
        ContentDocument document = locked.document();
        ContentRevision applied = revisions.findByIdAndDocumentId(appliedRevisionId, documentId(document))
                .orElseThrow(() -> new IllegalStateException("applied version " + appliedRevisionId + " of document "
                        + document.getContentDocumentId() + " is missing"));
        if (applied.getSourceType() != RevisionSourceType.REVIEW_APPLIED) {
            throw new IllegalStateException("version " + appliedRevisionId + " is " + applied.getSourceType()
                    + ", not REVIEW_APPLIED");
        }
        return ContentRevisionResponse.from(applied, document, sourceChanges.of(document, applied));
    }

    /**
     * 잠금 조회한 문서와 W1 검사를 접수·반영에 제공한다. 검사 시 잠금 조회한 값만 사용한다. 생성자는 이 클래스에만 있으므로
     * 이 값은 {@link #lockForAcceptance}·{@link #lockForApplication}의 잠금 조회 결과로만 만들어진다. 다른 트랜잭션으로
     * 넘긴 값은 쓰기에 사용할 수 없다({@link #recordReviewApplied}가 잠금 기록을 확인).
     */
    public static final class LockedTarget {
        private final ProductDescriptionService.LockedDocument target;

        /** 작업 엔티티는 writing 내부에 보관한다. */
        private LockedTarget(ProductDescriptionService.LockedDocument target) {
            this.target = target;
        }

        /** 원문 조회와 스냅샷 생성에 사용할 잠금 조회 문서를 제공한다. */
        public ContentDocument document() {
            return target.document();
        }

        /** W1과 같은 상세정보로 문서 version 충돌을 알린다. */
        public void requireVersion(long expectedVersion) {
            ProductDescriptionService.requireVersion(target.document(), expectedVersion);
        }

        /** 문서의 상품과 잠금 조회한 작업의 현재 상품이 일치하는지 확인한다. */
        public void requireSameProduct() {
            ProductDescriptionService.requireSameProduct(target.document(), target.work());
        }

        /**
         * 잠금 조회한 문서의 <b>지금</b> 상태로 만든 W1 문서 응답이다({@code productMatchesWork}는 잠금 조회한 작업 상품 기준).
         * 반영을 기록한 뒤 부르면 flush된 version·포인터를 담는다. 반복 반영 응답의 {@code document}에도 쓴다.
         */
        public ContentDocumentResponse documentResponse() {
            return ContentDocumentResponse.from(target.document(), target.work().getProductId());
        }

        /**
         * 문서({@code PESSIMISTIC_WRITE})와 작업({@code PESSIMISTIC_READ} 이상)이 지금 트랜잭션의 영속성 컨텍스트에서 잠금
         * 조회됐는지 확인한다. 이전 트랜잭션에서 얻은 값(분리된 엔티티)이나 잠금 없이 읽힌 엔티티면 {@link IllegalStateException}이다.
         * 잠금 모드는 Hibernate가 잠금 조회로 엔티티를 채울 때 기록한 값이다.
         */
        private void requireHeldIn(EntityManager entityManager) {
            requireLock(entityManager, target.document(), "document", Set.of(LockModeType.PESSIMISTIC_WRITE));
            requireLock(entityManager, target.work(), "work draft",
                    Set.of(LockModeType.PESSIMISTIC_READ, LockModeType.PESSIMISTIC_WRITE));
        }

        private static void requireLock(EntityManager entityManager, Object entity, String what,
                                        Set<LockModeType> accepted) {
            LockModeType mode;
            try {
                mode = entityManager.getLockMode(entity);
            } catch (IllegalArgumentException detached) {
                throw new IllegalStateException(what + " was not locked in the current transaction", detached);
            }
            if (!accepted.contains(mode)) {
                throw new IllegalStateException(what + " is held with " + mode + ", expected one of " + accepted);
            }
        }
    }

    /**
     * 쓰기 메서드의 트랜잭션 전제조건: 실제 트랜잭션이 있고 읽기 전용이 아니어야 한다. {@code MANDATORY}는 트랜잭션 존재만
     * 보장하고 읽기 전용 트랜잭션에도 합류하므로 읽기 전용 여부를 따로 확인한다.
     */
    private static void requireWritableTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalTransactionStateException("review application needs the caller's write transaction");
        }
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("review application cannot run in a read-only transaction");
        }
    }

    /**
     * {@code profileId} 소유 W1 문서 일반 조회(EP-WR-03과 같은 자격 조건). 다른 프로필의 문서, W1 문서가 아니거나 없는 문서는
     * 빈 값이다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ContentDocument> findDocument(long profileId, long documentId) {
        return documents.findProductDescriptionById(profileId, documentId);
    }

    /** {@link #findDocument}와 같되 없으면 404 {@code RESOURCE_NOT_FOUND}다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public ContentDocument requireDocument(long profileId, long documentId) {
        return findDocument(profileId, documentId).orElseThrow(ProductDescriptionReviewSupport::notFound);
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
