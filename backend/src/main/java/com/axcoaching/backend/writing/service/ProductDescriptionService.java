package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.work.service.WorkStepRules;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.writing.dto.ConfirmRevisionCommand;
import com.axcoaching.backend.writing.dto.ContentDocumentResponse;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import com.axcoaching.backend.writing.dto.DocumentRevisionMutationResponse;
import com.axcoaching.backend.writing.dto.RevisionCreateCommand;
import com.axcoaching.backend.writing.dto.RevisionCreateRequest;
import com.axcoaching.backend.writing.dto.RevisionListQuery;
import com.axcoaching.backend.writing.dto.SelectGeneratedRevisionCommand;
import com.axcoaching.backend.writing.dto.WorkDocumentResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W1-1/W1-2/W1-3 (API B13.4, B13.8): the product description of a work draft. EP-WR-12 prepares it (creates the
 * empty document once), EP-WR-13 reads it by work draft, EP-WR-03 by document ID; EP-WR-06/07 list and read its
 * versions, EP-WR-08 saves the author's text as a new {@code MANUAL_EDIT} version, EP-WR-09 makes an AI draft of
 * the history current, EP-WR-10 confirms the current text. Accepting an AI generation (EP-WR-05) is
 * {@link ProductDescriptionGenerationService}, which shares this class's lookup and lock steps
 * ({@link #writeTarget}, {@link #lockForWrite}) and checks; since W1-3-2 every mapped AI version carries its
 * derived {@code sourceChanged} ({@link ProductDescriptionSourceChanges}, computed in the same transaction and
 * snapshot as the rest of the response, never stored). Nothing here writes the work draft, the product,
 * {@code ai_job} or onboarding rows, and the onboarding root is never locked.
 *
 * <p>Transactions are explicit {@link TransactionTemplate}s with {@code REQUIRES_NEW}, like
 * {@code WorkProjectService}: each attempt is its own transaction with its own persistence context and
 * (REPEATABLE READ) snapshot, there is no self-invocation of proxied {@code @Transactional} methods, and a
 * caller's transaction is never joined, so a rolled-back attempt can be followed by a fresh one. Responses
 * are mapped inside the transaction (IDs, final version and pointer versions from the same snapshot) but
 * only returned after {@code execute} committed; a failed commit throws instead of returning.
 */
@Service
public class ProductDescriptionService {
    /** V8 {@code (work_project_id)} UNIQUE: one product description per work draft. */
    static final String WORK_DOCUMENT_UNIQUE = "uq_content_document_work_project";
    /** MySQL {@code ER_DUP_ENTRY}: a UNIQUE/PRIMARY KEY duplicate (FK errors are 1451/1452). */
    static final int MYSQL_DUPLICATE_ENTRY = 1062;

    private final ContentDocumentRepository documents;
    private final ContentRevisionRepository revisions;
    private final WorkProjectRepository works;
    private final ProductRepository products;
    private final ProductDescriptionSourceChanges sourceChanges;
    private final Clock clock;
    private final TransactionTemplate write;
    private final TransactionTemplate read;

    public ProductDescriptionService(ContentDocumentRepository documents, ContentRevisionRepository revisions,
            WorkProjectRepository works, ProductRepository products, ProductDescriptionSourceChanges sourceChanges,
            Clock clock, PlatformTransactionManager transactionManager) {
        this.documents = documents;
        this.revisions = revisions;
        this.works = works;
        this.products = products;
        this.sourceChanges = sourceChanges;
        this.clock = clock;
        write = new TransactionTemplate(transactionManager);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read = new TransactionTemplate(transactionManager);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
    }

    /**
     * EP-WR-12 result: {@code created} true means this call inserted the document (201 + Location), false
     * that the work draft already had it (200). Not an idempotent replay: {@code meta.replayed} stays false.
     */
    public record PreparedDocument(DocumentDetailResponse document, boolean created) {}

    /**
     * EP-WR-12 (API B13.4). One transaction: work draft {@code FOR SHARE} (404) → its document (plain read)
     * → existing: same product (409 WORK_PRODUCT_CHANGED) → 200; missing: the stored draft is checked without
     * merging (work type 422 VALIDATION_FAILED → product {@code FOR SHARE}, 422 PRODUCT_NOT_READY → step and
     * required values, 422 WORK_STEP_INCOMPLETE) → INSERT (pointers NULL, version 0) → 201. Lock order
     * work_project → product → content_document (B13.8), the same prefix as D-WK-04.
     *
     * <p>Concurrent preparations of one work draft both hold the shared work lock, so it does not serialize
     * them; the document's UNIQUE {@code work_project_id} does. The later INSERT waits on the first one's
     * uncommitted key and, once that commits, fails with exactly {@link #WORK_DOCUMENT_UNIQUE} (MySQL 1062).
     * Only that failure is handled: the losing transaction has already rolled back (its persistence context is
     * closed), and the committed document is read in one new transaction with a new snapshot, which also
     * re-checks the product like any existing document (200, or 409). Every other error, including other
     * constraint violations, lock wait timeouts (503 via the global handler) and a missing document after the
     * violation, is rethrown, never reported as success. There is no further retry.
     */
    public PreparedDocument prepare(long profileId, long workProjectId) {
        // AUTH-2-2: 잠금 전 소유 확인(별도 읽기 전용 트랜잭션). 작업 FOR SHARE가 첫 조회이면 소유자가 그 작업을 수정하는 동안
        // 남의 요청이 기다린다. 작업 소유자는 바뀌지 않으며 쓰기 트랜잭션이 같은 조건의 잠금 조회로 다시 확인한다.
        read.executeWithoutResult(status -> works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(workProjectId, profileId)
                .orElseThrow(ProductDescriptionService::notFound));
        try {
            return write.execute(status -> attempt(profileId, workProjectId, null));
        } catch (RuntimeException exception) {
            if (!isWorkDocumentDuplicate(exception)) {
                throw exception;
            }
            return write.execute(status -> attempt(profileId, workProjectId, exception));
        }
    }

    /**
     * EP-WR-13 (API B13.4): the work draft's document, read-only without locks; a missing work draft is 404,
     * a work draft without a document answers {@code document: null} (nothing is created). Allowed when the
     * work's product changed since; {@code productMatchesWork} then reports false.
     */
    public WorkDocumentResponse workDocument(long profileId, long workProjectId) {
        return read.execute(status -> {
            WorkProject work = works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(workProjectId, profileId)
                    .orElseThrow(ProductDescriptionService::notFound);
            DocumentDetailResponse detail = documents.findProductDescriptionByWorkProjectId(profileId, workProjectId)
                    .map(document -> detail(document, work.getProductId()))
                    .orElse(null);
            return new WorkDocumentResponse(DecimalStrings.id(workProjectId), detail);
        });
    }

    /**
     * EP-WR-03 (API B13.4): a W1 document by ID, read-only without locks. Onboarding result documents,
     * documents of no work draft and unknown IDs are all 404. The work draft is read in the same snapshot for
     * {@code productMatchesWork}.
     */
    public DocumentDetailResponse document(long profileId, long documentId) {
        return read.execute(status -> {
            ContentDocument document = documents.findProductDescriptionById(profileId, documentId)
                    .orElseThrow(ProductDescriptionService::notFound);
            WorkProject work = works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(
                    document.getWorkProjectId(), profileId)
                    .orElseThrow(() -> new IllegalStateException("work draft of document " + documentId + " is missing"));
            return detail(document, work.getProductId());
        });
    }

    // ---- W1-2: versions, the author's edits and the confirmation ------------------------------------------

    /**
     * EP-WR-08 result: {@code created} true means this call inserted a {@code MANUAL_EDIT} version and made it
     * current (201), false that the title and body equal the current text and nothing was written (200).
     */
    public record SavedRevision(DocumentRevisionMutationResponse result, boolean created) {}

    /**
     * EP-WR-10 result (always 200): {@code confirmedNow} false is the repeated confirmation, which wrote
     * nothing; true means the confirmed pointer (and, the first time, {@code confirmedAt}) changed now.
     */
    public record Confirmation(DocumentDetailResponse document, boolean confirmedNow) {}

    /**
     * EP-WR-06 (API B13.4): one read-only transaction without locks. The W1 document (404 otherwise), the page
     * and its count are read in one REPEATABLE READ snapshot, so the {@code isCurrent}/{@code isLatestConfirmed}
     * flags, the items and {@code totalElements} describe the same committed state. {@code confirmedOnly=true}
     * is every version that was ever confirmed ({@code confirmedAt} set), not only the confirmed pointer's.
     * Allowed when the work's product changed (reads are, B13.3).
     */
    public PageResponse<ContentRevisionResponse> revisionPage(long profileId, long documentId, RevisionListQuery query) {
        Objects.requireNonNull(query, "query");
        return read.execute(status -> {
            ContentDocument document = documents.findProductDescriptionById(profileId, documentId)
                    .orElseThrow(ProductDescriptionService::notFound);
            Page<ContentRevision> page = query.confirmedOnly()
                    ? revisions.findConfirmedPageByDocumentId(documentId, query.pageable())
                    : revisions.findPageByDocumentId(documentId, query.pageable());
            ProductDescriptionSourceChanges.Changes changes = sourceChanges.of(document, page.getContent());
            return PageResponse.from(page, revision -> ContentRevisionResponse.from(revision, document,
                    changes.of(revision)));
        });
    }

    /**
     * EP-WR-07 (API B13.4): one version of a W1 document, read-only without locks. An unknown document, a
     * non-W1 document, an unknown version and another document's version are all 404. Past confirmed versions
     * are returned as they are; the flags come from the document's pointers.
     */
    public ContentRevisionResponse revisionDetail(long profileId, long documentId, long revisionId) {
        return read.execute(status -> {
            ContentDocument document = documents.findProductDescriptionById(profileId, documentId)
                    .orElseThrow(ProductDescriptionService::notFound);
            ContentRevision revision = revisions.findByIdAndDocumentId(revisionId, documentId)
                    .orElseThrow(ProductDescriptionService::notFound);
            return ContentRevisionResponse.from(revision, document, sourceChanges.of(document, revision));
        });
    }

    /**
     * EP-WR-08 (API B13.4): the author's text as a new current version. Order: W1 document by plain read in its
     * own read-only transaction (404 without any lock) → write transaction: work draft {@code FOR SHARE} →
     * document {@code FOR UPDATE} → {@code expectedVersion} (409 VERSION_CONFLICT) → same product (409
     * WORK_PRODUCT_CHANGED) → title and body both equal to the current version: no-op (200, nothing written)
     * → {@code MANUAL_EDIT} INSERT with {@code MAX(revision_no)+1} → current pointer moves, the confirmed one
     * stays → flush (version +1) → 201. An EMPTY document takes its first version (number 1). See
     * {@link #lockForWrite} for the transaction and lock design.
     */
    public SavedRevision saveRevision(long profileId, long documentId, RevisionCreateCommand command) {
        Objects.requireNonNull(command, "command");
        long workProjectId = writeTarget(profileId, documentId);
        return write.execute(status -> {
            LockedDocument locked = lockForWrite(profileId, documentId, workProjectId);
            ContentDocument document = locked.document();
            requireVersion(document, command.expectedVersion());
            requireSameProduct(document, locked.work());
            Long currentId = document.getCurrentRevisionId();
            if (currentId != null) {
                ContentRevision current = requireRevision(document, currentId);
                if (current.getTitle().equals(command.title()) && current.hasBody(command.body())) {
                    return new SavedRevision(mutation(document, current, locked.work()), false);
                }
            }
            ContentRevision created = appendCurrent(document, (next, now) ->
                    ContentRevision.manualEdit(document, next, command.title(), command.body(), now));
            return new SavedRevision(mutation(document, created, locked.work()), true);
        });
    }

    /**
     * W2 EP-RV-05 12번(API B14.3, B14.8)의 writing 단계: 검토 원문 버전의 제목과 coaching이 만든 반영 뒤 본문으로
     * {@code REVIEW_APPLIED} 버전을 INSERT하고 현재 글로 옮긴다. {@link ProductDescriptionReviewSupport#recordReviewApplied}만
     * 호출하며, 그 메서드가 호출자 쓰기 트랜잭션·잠금 보유를 먼저 확인한다. 자체 트랜잭션을 열지 않는다.
     *
     * <p>순서: 원문 버전이 이 문서 소속이고 현재 글인지, 문서 상품이 작업 상품과 같은지(저장 전제조건, 위반은 호출 흐름의
     * 결함이므로 {@link IllegalStateException}) → 반영 뒤 본문 검사(422 {@code VALIDATION_FAILED}, {@code field=body}) →
     * {@link #appendCurrent}(번호 {@code MAX(revision_no)+1}, INSERT·flush, current 이동, 문서 flush로 version +1) → W1 응답.
     * 공개 업무 오류(409 {@code CURRENT_REVISION_CHANGED}·{@code WORK_PRODUCT_CHANGED} 등)의 판정은 coaching이 앞에서 끝내며,
     * 여기의 전제조건 검사는 그 순서를 대신하지 않는다.
     *
     * <p>본문이 원문과 같아도 새 버전을 만든다(W1 EP-WR-08의 no-op 규칙과 다름). 최초 반영인지 반복 요청인지는 coaching이
     * 판정하고, 이 단계는 호출되면 항상 한 버전을 기록한다. 확정 포인터·각 버전의 {@code confirmedAt}·이전 버전은 그대로다.
     */
    DocumentRevisionMutationResponse recordReviewApplied(LockedDocument locked, long sourceRevisionId, String body) {
        Objects.requireNonNull(locked, "locked");
        Objects.requireNonNull(body, "body");
        ContentDocument document = locked.document();
        ContentRevision source = requireRevision(document, sourceRevisionId);
        if (!Objects.equals(document.getCurrentRevisionId(), sourceRevisionId)) {
            throw new IllegalStateException("review source " + sourceRevisionId + " is not the current version "
                    + document.getCurrentRevisionId() + " of document " + document.getContentDocumentId());
        }
        if (!document.getProductId().equals(locked.work().getProductId())) {
            throw new IllegalStateException("document " + document.getContentDocumentId()
                    + " no longer matches its work draft's product");
        }
        RevisionCreateRequest.requireValidBody(body);
        ContentRevision created = appendCurrent(document, (next, now) ->
                ContentRevision.reviewApplied(document, next, source.getTitle(), body, now));
        return mutation(document, created, locked.work());
    }

    /** 잠금 아래에서 다음 번호와 저장 시각을 받아 새 상품 소개글 버전을 만든다. */
    @FunctionalInterface
    private interface NewRevision {
        ContentRevision create(int revisionNo, Instant createdAt);
    }

    /**
     * EP-WR-08과 EP-RV-05가 공유하는 새 현재 글 기록 단계다. 호출자는 같은 쓰기 트랜잭션에서 문서를 {@code FOR UPDATE}로 잠근
     * 상태여야 한다. 번호는 현재 버전 번호 + 1이 아니라 문서 전체 이력의 {@code MAX(revision_no)+1}이다(현재 글보다 높은 번호가
     * 있어도 됨). 새 버전을 INSERT·flush해 ID를 얻고, current를 옮긴 뒤 문서를 flush해 JPA {@code @Version}이 version을 정확히
     * 1 올리게 한다. flush는 커밋이 아니며, 이후 호출자 트랜잭션이 실패하면 INSERT와 포인터 변경이 함께 롤백된다.
     */
    private ContentRevision appendCurrent(ContentDocument document, NewRevision newRevision) {
        int next = Math.addExact(revisions.findMaxRevisionNo(document.getContentDocumentId()), 1);
        Instant now = clock.instant();
        ContentRevision created = revisions.saveAndFlush(newRevision.create(next, now));
        if (!document.moveCurrent(created, now)) {
            throw new IllegalStateException("new version " + created.getContentRevisionId() + " was already current");
        }
        documents.flush();
        return created;
    }

    /**
     * EP-WR-10 (API B13.4): confirms the current text. Order after the same plain read and locks as
     * {@link #saveRevision}: the version belongs to the document (404) → <b>repeated confirmation</b> (current =
     * confirmed = {@code contentRevisionId} and that version has {@code confirmedAt}): 200 with nothing written,
     * regardless of {@code expectedVersion} → {@code expectedVersion} (409) → no current version (409
     * DOCUMENT_EMPTY) → not the current version (409 CURRENT_REVISION_CHANGED) → same product (409) →
     * {@link ContentDocument#confirmCurrent}: {@code confirmedAt} only if it is still null, the confirmed pointer
     * moves to the current version even when that version already has a {@code confirmedAt} from an earlier
     * confirmation → flush (version +1). The repeat test needs all three conditions; a version that only has
     * {@code confirmedAt} is not a repeat.
     */
    public Confirmation confirm(long profileId, long documentId, ConfirmRevisionCommand command) {
        Objects.requireNonNull(command, "command");
        long workProjectId = writeTarget(profileId, documentId);
        return write.execute(status -> {
            LockedDocument locked = lockForWrite(profileId, documentId, workProjectId);
            ContentDocument document = locked.document();
            long requested = command.contentRevisionId();
            ContentRevision target = revisions.findByIdAndDocumentId(requested, documentId)
                    .orElseThrow(ProductDescriptionService::notFound);
            Long currentId = document.getCurrentRevisionId();
            if (Objects.equals(currentId, requested) && Objects.equals(document.getConfirmedRevisionId(), requested)
                    && target.getConfirmedAt() != null) {
                return new Confirmation(detail(document, locked.work().getProductId()), false);
            }
            requireVersion(document, command.expectedVersion());
            if (currentId == null) {
                throw new ApiException(ErrorCode.DOCUMENT_EMPTY);
            }
            if (currentId != requested) {
                throw new ApiException(ErrorCode.CURRENT_REVISION_CHANGED);
            }
            requireSameProduct(document, locked.work());
            if (!document.confirmCurrent(target, clock.instant())) {
                throw new IllegalStateException("confirmation of " + requested + " changed nothing after the repeat check");
            }
            documents.flush();
            return new Confirmation(detail(document, locked.work().getProductId()), true);
        });
    }

    /**
     * EP-WR-09 (API B13.4): makes an AI draft of the history the current text. Order after the same plain read and
     * locks as {@link #saveRevision}: the version belongs to the document (404) → {@code expectedVersion} (409
     * VERSION_CONFLICT) → same product (409 WORK_PRODUCT_CHANGED) → {@code AI_GENERATED} (422
     * REVISION_NOT_AI_GENERATED; a {@code MANUAL_EDIT} is never "selected", even when it is current) → already
     * current: no-op (200, nothing written, version and {@code updated_at} kept) → current pointer moves, the
     * confirmed pointer and every version (title, body, {@code confirmedAt}) stay → flush (version +1) → 200
     * DocumentDetail. No body is copied and no version is created. A draft whose inputs changed since its job was
     * accepted ({@code sourceChanged=true}) may be chosen too: that is the author's explicit decision.
     */
    public DocumentDetailResponse selectGenerated(long profileId, long documentId, SelectGeneratedRevisionCommand command) {
        Objects.requireNonNull(command, "command");
        long workProjectId = writeTarget(profileId, documentId);
        return write.execute(status -> {
            LockedDocument locked = lockForWrite(profileId, documentId, workProjectId);
            ContentDocument document = locked.document();
            ContentRevision target = revisions.findByIdAndDocumentId(command.contentRevisionId(), documentId)
                    .orElseThrow(ProductDescriptionService::notFound);
            requireVersion(document, command.expectedVersion());
            requireSameProduct(document, locked.work());
            if (target.getSourceType() != RevisionSourceType.AI_GENERATED) {
                throw new ApiException(ErrorCode.REVISION_NOT_AI_GENERATED);
            }
            if (document.moveCurrent(target, clock.instant())) {
                documents.flush();
            }
            return detail(document, locked.work().getProductId());
        });
    }

    /** The locked document and its work draft, both read by locking reads in the current write transaction. */
    record LockedDocument(ContentDocument document, WorkProject work) {}

    /**
     * Step 1 of every W1-2 write, in its own read-only transaction that ends before any lock is taken: the plain
     * W1 lookup (404 for unknown IDs, onboarding result documents and documents of no work draft). A locking
     * read of such IDs would keep a record or gap lock until commit (B13.8), so they are rejected here. Only the
     * document's work draft ID is carried over; it never changes, so it cannot go stale.
     * 검토 접수의 사전 조회도 이 트랜잭션을 사용한다.
     */
    long writeTarget(long profileId, long documentId) {
        return writeTarget(profileId, read, documents, documentId);
    }

    /** {@link #writeTarget(long, long)} for another write path of the same documents (EP-WR-05). */
    static long writeTarget(long profileId, TransactionTemplate read, ContentDocumentRepository documents, long documentId) {
        Long workProjectId = read.execute(status -> documents.findProductDescriptionById(profileId, documentId)
                .map(ContentDocument::getWorkProjectId)
                .orElseThrow(ProductDescriptionService::notFound));
        return Objects.requireNonNull(workProjectId, "work draft of document " + documentId);
    }

    /**
     * Step 2, the first statements of the write transaction: work draft {@code FOR SHARE}, then the document
     * {@code FOR UPDATE} (lock order work_project → content_document, the EP-WR-12 prefix; D-WK-04 takes
     * work_project → product and never the document, so no order is reversed).
     *
     * <ul>
     *   <li>The shared work lock keeps D-WK-04 from changing the work's product between the product check and
     *   the commit (D-WK-04's {@code FOR UPDATE} waits for this commit, or this write waits for D-WK-04's commit
     *   and then reads the new product); two writes of one document both hold it, the document lock
     *   serializes them.</li>
     *   <li>The write transaction is new (REQUIRES_NEW): no entity of step 1 is in its persistence context, so
     *   the locking reads hydrate the committed values (a managed entity would not be refreshed by a later
     *   lock query), and no plain read ran before the locks (all associations are lazy), so the InnoDB
     *   REPEATABLE READ snapshot of the following plain reads ({@code MAX(revision_no)}, the versions) starts
     *   only after the document lock is held and includes every version committed by an earlier writer.</li>
     * </ul>
     * 검토 접수는 같은 잠금 조회 직후 공통 AI 접수 게이트를 획득한다.
     */
    LockedDocument lockForWrite(long profileId, long documentId, long workProjectId) {
        return lockForWrite(profileId, works, documents, documentId, workProjectId);
    }

    /** {@link #lockForWrite(long, long, long)} for another write path of the same documents (EP-WR-05). */
    static LockedDocument lockForWrite(long profileId, WorkProjectRepository works, ContentDocumentRepository documents,
                                       long documentId, long workProjectId) {
        WorkProject work = works.findByIdAndCreatorProfileIdForShare(workProjectId, profileId)
                .orElseThrow(() -> new IllegalStateException("work draft " + workProjectId + " of document "
                        + documentId + " is missing"));
        ContentDocument document = documents.findProductDescriptionByIdForUpdate(profileId, documentId)
                .orElseThrow(ProductDescriptionService::notFound);
        if (document.getWorkProjectId() == null || document.getWorkProjectId() != workProjectId) {
            throw new IllegalStateException("document " + documentId + " moved from work draft " + workProjectId);
        }
        return new LockedDocument(document, work);
    }

    /** API B13.7: the document's {@code expectedVersion} mismatch, with the committed version for re-reading. */
    static void requireVersion(ContentDocument document, long expectedVersion) {
        long currentVersion = document.getVersion();
        if (currentVersion == expectedVersion) {
            return;
        }
        Map<String, String> details = new LinkedHashMap<>();
        details.put("resourceType", "CONTENT_DOCUMENT");
        details.put("resourceId", DecimalStrings.id(document.getContentDocumentId()));
        details.put("currentVersion", DecimalStrings.version(currentVersion));
        throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), details);
    }

    private ContentRevision requireRevision(ContentDocument document, long revisionId) {
        return revisions.findByIdAndDocumentId(revisionId, document.getContentDocumentId())
                .orElseThrow(() -> new IllegalStateException("version " + revisionId + " of document "
                        + document.getContentDocumentId() + " is missing"));
    }

    private DocumentRevisionMutationResponse mutation(ContentDocument document, ContentRevision revision,
                                                      WorkProject work) {
        return new DocumentRevisionMutationResponse(ContentDocumentResponse.from(document, work.getProductId()),
                ContentRevisionResponse.from(revision, document, sourceChanges.of(document, revision)));
    }

    /**
     * One EP-WR-12 transaction. {@code lostInsert} is set for the single re-read after a lost INSERT race: the
     * document must exist then, and nothing is created.
     */
    private PreparedDocument attempt(long profileId, long workProjectId, RuntimeException lostInsert) {
        WorkProject work = works.findByIdAndCreatorProfileIdForShare(workProjectId, profileId)
                .orElseThrow(ProductDescriptionService::notFound);
        Optional<ContentDocument> existing = documents.findProductDescriptionByWorkProjectId(profileId, workProjectId);
        if (existing.isPresent()) {
            ContentDocument document = existing.get();
            requireSameProduct(document, work);
            return new PreparedDocument(detail(document, work.getProductId()), false);
        }
        if (lostInsert != null) {
            throw new IllegalStateException("work draft " + workProjectId
                    + " lost the document INSERT race but has no committed document", lostInsert);
        }
        if (work.getWorkType() != WorkProject.WorkType.DETAIL_PAGE) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, List.of(new ApiError.FieldError("workType",
                    ErrorCode.VALIDATION_FAILED.name(), "상세페이지 작업에서만 상품 소개글을 쓸 수 있어요.")), Map.of());
        }
        Long productId = work.getProductId();
        Product product = productId == null ? null
                : products.findByIdAndCreatorProfileIdForShare(productId, profileId).orElse(null);
        WorkStepRules.requireReadyForProductDescription(work.draft(), product);
        ContentDocument created = documents.saveAndFlush(
                ContentDocument.forProductDescription(work, product, clock.instant()));
        return new PreparedDocument(detail(created, productId), true);
    }

    /**
     * WU-02 default (API B13.3): writes and EP-WR-12's existing-document answer need the work's current product
     * to be the document's product; a work draft without a product never matches.
     */
    static void requireSameProduct(ContentDocument document, WorkProject work) {
        Long workProductId = work.getProductId();
        if (document.getProductId().equals(workProductId)) {
            return;
        }
        Map<String, String> details = new LinkedHashMap<>();
        details.put("documentProductId", DecimalStrings.id(document.getProductId()));
        details.put("workProductId", workProductId == null ? null : DecimalStrings.id(workProductId));
        throw new ApiException(ErrorCode.WORK_PRODUCT_CHANGED, List.of(), details);
    }

    /**
     * {@code DocumentDetail} from the document's own pointers (never "the highest revision number"). Each
     * pointer target is read with the document in the predicate; a pointer whose version cannot be read is a
     * data inconsistency and fails (500) instead of answering an empty or partial document. Equal pointers
     * read the version once and return it twice. Both versions' {@code sourceChanged} are evaluated together, so
     * the current inputs are read at most once.
     */
    private DocumentDetailResponse detail(ContentDocument document, Long workProductId) {
        ContentDocumentResponse mapped = ContentDocumentResponse.from(document, workProductId);
        Long currentId = document.getCurrentRevisionId();
        Long confirmedId = document.getConfirmedRevisionId();
        ContentRevision current = revision(document, currentId);
        ContentRevision confirmed = Objects.equals(currentId, confirmedId) ? current : revision(document, confirmedId);
        List<ContentRevision> mappedVersions = new ArrayList<>(2);
        if (current != null) mappedVersions.add(current);
        if (confirmed != null && confirmed != current) mappedVersions.add(confirmed);
        ProductDescriptionSourceChanges.Changes changes = sourceChanges.of(document, mappedVersions);
        ContentRevisionResponse currentResponse = current == null ? null
                : ContentRevisionResponse.from(current, document, changes.of(current));
        ContentRevisionResponse confirmedResponse = confirmed == null ? null
                : confirmed == current ? currentResponse
                : ContentRevisionResponse.from(confirmed, document, changes.of(confirmed));
        return new DocumentDetailResponse(mapped, currentResponse, confirmedResponse);
    }

    private ContentRevision revision(ContentDocument document, Long revisionId) {
        if (revisionId == null) {
            return null;
        }
        return revisions.findByIdAndDocumentId(revisionId, document.getContentDocumentId())
                .orElseThrow(() -> new IllegalStateException("version " + revisionId + " of document "
                        + document.getContentDocumentId() + " is missing"));
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.RESOURCE_NOT_FOUND);
    }

    /**
     * Exactly the V8 work-draft UNIQUE as a MySQL duplicate entry (1062). Hibernate reports the key as
     * {@code content_document.uq_content_document_work_project} or the bare name. FK violations (1451/1452),
     * other UNIQUE keys and violations without a constraint name are not this.
     */
    static boolean isWorkDocumentDuplicate(Throwable error) {
        return isDuplicate(error, WORK_DOCUMENT_UNIQUE);
    }

    /**
     * {@code error} (or its first Hibernate constraint violation cause) is a MySQL duplicate entry (1062) of exactly
     * the UNIQUE {@code constraint}, reported as {@code table.constraint} or the bare name. FK violations
     * (1451/1452), other keys and violations without a constraint name are not.
     */
    static boolean isDuplicate(Throwable error, String constraint) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return violation.getErrorCode() == MYSQL_DUPLICATE_ENTRY && name != null
                        && (name.equals(constraint) || name.endsWith("." + constraint));
            }
        }
        return false;
    }
}
