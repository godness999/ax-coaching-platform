package com.axcoaching.backend.work.service;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.global.web.IdempotencyKeys;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.work.dto.WorkCreateCommand;
import com.axcoaching.backend.work.dto.WorkListQuery;
import com.axcoaching.backend.work.dto.WorkPatchCommand;
import com.axcoaching.backend.work.dto.WorkProjectResponse;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * D-WK-01~04 (API 6.8, ERD 8.11). Work drafts are the artist's preparation input, not AI text or confirmed
 * results, so nothing here touches content documents, AI jobs or onboarding confirmations. Every response
 * leaves only after its transaction committed. Product reads in writes take a shared lock held until commit
 * (D-WK-04: work_project → product; D-WK-02: product → new work row); work writes never take the onboarding
 * root lock, and product writers never lock work rows.
 */
@Service
public class WorkProjectService {
    static final String PATH = "/api/work-projects";
    private static final String CREATION_KEY_UNIQUE = "uq_work_project_creation_idempotency_key";

    private final WorkProjectRepository works;
    private final ProductRepository products;
    private final CreatorProfileRepository profiles;
    private final Clock clock;
    private final TransactionTemplate write;
    private final TransactionTemplate read;

    public WorkProjectService(WorkProjectRepository works, ProductRepository products,
            CreatorProfileRepository profiles, Clock clock, PlatformTransactionManager transactionManager) {
        this.works = works;
        this.products = products;
        this.profiles = profiles;
        this.clock = clock;
        write = new TransactionTemplate(transactionManager);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read = new TransactionTemplate(transactionManager);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
    }

    public record CreationResult(WorkProjectResponse workProject, boolean replayed) {}

    /**
     * D-WK-01. A missing profile row is 503 INITIALIZATION_REQUIRED, never an empty list, so an empty page
     * always means "no drafts yet". Fixed order createdAt DESC, workProjectId DESC; products fetched with the
     * page (no per-row query).
     */
    public PageResponse<WorkProjectResponse> list(long profileId, WorkListQuery query) {
        return read.execute(status -> {
            requireProfile(profileId);
            return PageResponse.from(works.findPageByCreatorProfileId(profileId, query.pageable()),
                    WorkProjectResponse::from);
        });
    }

    /** D-WK-03. Unknown ID is 404; this read never creates a draft. */
    public WorkProjectResponse get(long profileId, long workProjectId) {
        return read.execute(status -> works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(workProjectId, profileId)
                .map(WorkProjectResponse::from)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND)));
    }

    /**
     * D-WK-02 (API 3.6). Replay check first (no lock, no re-validation: the committed row's current state);
     * then profile and product checks (product read FOR SHARE, so it cannot be archived or changed before the
     * INSERT commits) and the INSERT in one transaction. A concurrent request with the same
     * key waits on the UNIQUE key lock; if the INSERT loses, its transaction rolls back and the committed row
     * is re-read (replay or 409). Failed requests store nothing, so the same key can be retried.
     */
    /**
     * AUTH-2-2: 요청한 상품이 이 프로필 소유인지 별도 읽기 전용 트랜잭션의 일반 조회로 먼저 확인한다(없거나 남의 상품은 잠금
     * 없이 404). 쓰기 트랜잭션의 {@code FOR SHARE}는 소유자가 상품을 수정 중이면 그 커밋을 기다리므로, 남의 상품 ID가 그
     * 대기에 닿지 않게 한다. 보관 여부 판정은 바뀔 수 있으므로 기존대로 쓰기 트랜잭션의 공유 잠금 뒤에 한다.
     */
    private void requireOwnedProduct(long profileId, Long productId) {
        if (productId == null) return;
        read.executeWithoutResult(status -> products.findByProductIdAndCreatorProfile_CreatorProfileId(productId, profileId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND)));
    }

    public CreationResult create(long profileId, String idempotencyKey, WorkCreateCommand command) {
        String key = IdempotencyKeys.require(idempotencyKey);
        String hash = CanonicalJson.sha256Hex(Map.of("method", "POST", "path", PATH, "body", command.requestHashBody()));
        Optional<CreationResult> existing = findReplay(profileId, key, hash, command.productId());
        if (existing.isPresent()) {
            return existing.get();
        }
        requireOwnedProduct(profileId, command.productId());
        try {
            return write.execute(status -> {
                CreatorProfile profile = requireProfile(profileId);
                // FOR SHARE: the checked existence/archive state cannot change until this INSERT commits.
                Product product = command.productId() == null ? null : availableProduct(
                        products.findByIdAndCreatorProfileIdForShare(command.productId(), profileId));
                WorkProject draft = new WorkProject(profile, command.workType(), product, command.title(), key, hash,
                        clock.instant());
                return new CreationResult(WorkProjectResponse.from(works.saveAndFlush(draft)), false);
            });
        } catch (RuntimeException exception) {
            if (!isCreationKeyViolation(exception)) {
                throw exception;
            }
            return findReplay(profileId, key, hash, command.productId()).orElseThrow(() -> exception);
        }
    }

    /**
     * D-WK-04. Lock the work row, check the version (before any no-op decision), merge, read the merged
     * product with a shared lock, validate an explicitly sent productId (even the stored one; omitted keeps the
     * stored reference, null clears it) and, only when the step advances, every
     * earlier step on the merged state. A rejected request rolls back with nothing stored. Identical state is
     * a no-op: no UPDATE, same version and updatedAt.
     */
    public WorkProjectResponse update(long profileId, long workProjectId, WorkPatchCommand command) {
        // AUTH-2-2: 잠금 전 소유 확인. 작업 FOR UPDATE·요청 상품 FOR SHARE가 첫 조회이면 남의 잠긴 행을 먼저 기다린다.
        read.executeWithoutResult(status -> works.findByWorkProjectIdAndCreatorProfile_CreatorProfileId(workProjectId, profileId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND)));
        requireOwnedProduct(profileId, command.productId().value());
        return write.execute(status -> {
            WorkProject work = works.findByIdAndCreatorProfileIdForUpdate(workProjectId, profileId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
            Long requestedProductId = command.productId().value();
            Product requested = requestedProductId == null ? null : products
                    .findByIdAndCreatorProfileIdForShare(requestedProductId, profileId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
            long currentVersion = work.getVersion();
            if (currentVersion != command.expectedVersion()) {
                throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(), Map.of(
                        "resourceType", "WORK_PROJECT",
                        "resourceId", DecimalStrings.id(workProjectId),
                        "currentVersion", DecimalStrings.version(currentVersion)));
            }
            WorkProject.Draft merged = command.mergeInto(work.draft());
            Product product = null;
            if (merged.productId() != null) {
                // A productId in the request (even the stored one) must exist and not be archived; an omitted
                // productId keeps the stored reference (FK: it exists), which may have been archived since.
                product = requested != null ? availableProduct(Optional.of(requested))
                        : products.findByIdAndCreatorProfileIdForShare(merged.productId(), profileId)
                                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
            }
            if (work.isAdvanceTo(merged.step())) {
                WorkStepRules.requireStepsBefore(merged.step(), merged, product);
            }
            if (work.changeDraft(merged.title(), product, merged.context(), merged.concept(), merged.step(),
                    clock.instant())) {
                works.flush();
            }
            return WorkProjectResponse.from(work);
        });
    }

    private CreatorProfile requireProfile(long profileId) {
        return profiles.findById(profileId).orElseThrow(() -> new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
    }

    /** A newly referenced product must be owned (404) and available (422). */
    private static Product availableProduct(Optional<Product> found) {
        Product product = found.orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        if (product.getArchivedAt() != null) {
            throw invalidProduct("숨긴 상품은 선택할 수 없어요.");
        }
        return product;
    }

    private static ApiException invalidProduct(String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED,
                List.of(new ApiError.FieldError("productId", ErrorCode.VALIDATION_FAILED.name(), message)), Map.of());
    }

    private Optional<CreationResult> findReplay(long profileId, String key, String hash, Long requestedProductId) {
        return read.execute(status -> works.findByCreatorProfile_CreatorProfileIdAndCreationIdempotencyKey(profileId, key).map(work -> {
            if (!hash.equals(work.getCreationRequestHash())) {
                if (requestedProductId != null) {
                    products.findByProductIdAndCreatorProfile_CreatorProfileId(requestedProductId, profileId)
                            .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
                }
                throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            }
            return new CreationResult(WorkProjectResponse.from(work), true);
        }));
    }

    private static boolean isCreationKeyViolation(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return name != null && (name.equals(CREATION_KEY_UNIQUE) || name.endsWith("." + CREATION_KEY_UNIQUE));
            }
        }
        return false;
    }
}
