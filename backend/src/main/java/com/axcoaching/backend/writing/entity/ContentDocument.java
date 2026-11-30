package com.axcoaching.backend.writing.entity;

import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 본문 문서와 그 문서의 현재 글·확정본 포인터다(ERD 4.9, Flyway V7·V8). 문서 유형은 생성 시 고정한다.
 * <ul>
 *   <li><b>문답 결과 문서</b>({@link #forResult})는 상품·펀딩 계획·제작 작업에 연결하지 않으며,
 *   {@code (creator_profile_id, result_source)}마다 하나다.</li>
 *   <li><b>제작 작업의 상품 소개글</b>({@link #forProductDescription})은 {@code PRODUCT_DESCRIPTION}과
 *   {@code result_source} NULL로 작업당 하나를 만들고, 생성 시 작업에 연결된 상품을 참조한다.
 *   빈 문서로 시작해 직접 수정·AI 초안 선택·검토 제안 반영 시 {@link #moveCurrent}로 현재 글을 옮긴다.
 *   확정본은 작가가 현재 글을 확인하고 {@link #confirmCurrent}를 호출하는 흐름에서 갱신한다.</li>
 * </ul>
 * 외래 키가 관여하는 문서 유형과 상품·작업·출처의 조합은 엔티티 팩터리와 서비스에서 검사한다(ERD 2.2·4.9).
 *
 * <p>포인터는 버전 ID로 매핑한다(ERD 6.2). 현재·확정 포인터의 복합 외래 키가 각 버전의 문서 소속을
 * 보장한다. {@code funding_plan_id}의 외래 키는 펀딩 구현 단계에 추가한다.
 *
 * <p>문답 결과 문서는 한 트랜잭션에서 빈 포인터로 생성하고 첫 버전을 저장한 뒤 {@link #recordComposed}로
 * 두 포인터를 함께 옮긴다. 이후 기록에서도 두 포인터가 함께 움직이며, 확정 포인터는 본문 동일 여부를
 * 비교할 직전 확정본을 가리킨다. 문답 결과 문서는 숨김 처리하지 않는다. Hibernate가 포인터 변경을
 * 저장할 때 낙관적 잠금용 {@code version}을 증가시킨다(첫 문답 결과 기록은 version 1).
 */
@Entity
@Table(name = "content_document", uniqueConstraints = {
        @UniqueConstraint(name = "uq_content_document_profile_source", columnNames = {"creator_profile_id", "result_source"}),
        @UniqueConstraint(name = "uq_content_document_work_project", columnNames = "work_project_id")
})
public class ContentDocument {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "content_document_id", nullable = false, updatable = false)
    private Long contentDocumentId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_profile_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_content_document_profile"))
    private CreatorProfile creatorProfile;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", updatable = false, foreignKey = @ForeignKey(name = "fk_content_document_product"))
    private Product product;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "document_type", nullable = false, updatable = false, length = 30)
    private DocumentType documentType;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "result_source", updatable = false, length = 40)
    private ResultSource resultSource;

    @Column(name = "funding_plan_id", updatable = false)
    private Long fundingPlanId;

    /** V8: the work draft a product description belongs to; NULL for result documents. Never changed. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "work_project_id", updatable = false,
            foreignKey = @ForeignKey(name = "fk_content_document_work_project"))
    private WorkProject workProject;

    @Column(name = "current_revision_id")
    private Long currentRevisionId;

    @Column(name = "confirmed_revision_id")
    private Long confirmedRevisionId;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "archived_at", columnDefinition = "DATETIME(6)")
    private Instant archivedAt;

    @Version
    @ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private Long version;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "DATETIME(6)")
    private Instant createdAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "updated_at", nullable = false, columnDefinition = "DATETIME(6)")
    private Instant updatedAt;

    protected ContentDocument() {
        // JPA only
    }

    /**
     * The not-yet-recorded onboarding result document of {@code source} (pointers NULL). The caller inserts
     * it only inside the transaction that also inserts its first version and calls {@link #recordComposed},
     * so a committed result document is never empty. The list category follows the source.
     */
    public static ContentDocument forResult(CreatorProfile profile, ResultSource source, Instant createdAt) {
        ContentDocument document = new ContentDocument();
        document.creatorProfile = Objects.requireNonNull(profile, "profile");
        document.resultSource = Objects.requireNonNull(source, "source");
        document.documentType = source.getDocumentType();
        Instant at = stamp(createdAt);
        document.createdAt = at;
        document.updatedAt = at;
        return document;
    }

    /**
     * W1 (API B13.3, EP-WR-12): the empty product description of a work draft. {@code PRODUCT_DESCRIPTION}
     * with no result source, no funding plan and no pointers (EMPTY); the owning profile is the work
     * draft's, the product is fixed to the work draft's product and neither link changes later.
     *
     * <p>Entity-level guards only: both rows must already exist (IDs assigned), {@code product} must be the
     * product the work draft points to, and both must belong to the same creator profile. Whether the
     * product is ready (not archived, material, positive price), the work draft's type and step, and the
     * "one document per work draft" lookup are service rules (EP-WR-12); the UNIQUE index is the last
     * defence against a second document.
     *
     * @throws IllegalStateException    when the work draft or product has no ID yet
     * @throws IllegalArgumentException when the product is not the work draft's product or the profiles differ
     */
    public static ContentDocument forProductDescription(WorkProject workProject, Product product, Instant createdAt) {
        Objects.requireNonNull(workProject, "workProject");
        Objects.requireNonNull(product, "product");
        if (workProject.getWorkProjectId() == null) throw new IllegalStateException("work draft must be persisted first");
        Long productId = product.getProductId();
        if (productId == null) throw new IllegalStateException("product must be persisted first");
        if (!productId.equals(workProject.getProductId())) {
            throw new IllegalArgumentException("product " + productId + " is not the work draft's product");
        }
        CreatorProfile profile = Objects.requireNonNull(workProject.getCreatorProfile(), "work draft profile");
        CreatorProfile productProfile = product.getCreatorProfile();
        Long profileId = profile.getCreatorProfileId();
        if (profileId == null || productProfile == null || !profileId.equals(productProfile.getCreatorProfileId())) {
            throw new IllegalArgumentException("work draft and product belong to different creator profiles");
        }
        ContentDocument document = new ContentDocument();
        document.creatorProfile = profile;
        document.product = product;
        document.workProject = workProject;
        document.documentType = DocumentType.PRODUCT_DESCRIPTION;
        Instant at = stamp(createdAt);
        document.createdAt = at;
        document.updatedAt = at;
        return document;
    }

    /**
     * Records a new confirmed version (ERD 8.9): moves the current and confirmed pointers together to
     * {@code revision}, which must be a persisted (ID assigned) COMPOSED version of this document. Earlier
     * versions are not touched. Reusing an existing version for an equal body is the caller's decision and
     * does not call this method.
     */
    public void recordComposed(ContentRevision revision, Instant recordedAt) {
        if (!isResultDocument()) throw new IllegalStateException("not an onboarding result document");
        Objects.requireNonNull(revision, "revision");
        if (!belongsHere(revision)) throw new IllegalArgumentException("revision belongs to another document");
        if (revision.getSourceType() != RevisionSourceType.COMPOSED || revision.getConfirmedAt() == null) {
            throw new IllegalArgumentException("only confirmed COMPOSED versions are recorded");
        }
        Long revisionId = revision.getContentRevisionId();
        if (revisionId == null) throw new IllegalStateException("revision must be inserted (flushed) first");
        if (revisionId.equals(confirmedRevisionId)) {
            throw new IllegalStateException("revision " + revisionId + " is already the confirmed version");
        }
        currentRevisionId = revisionId;
        confirmedRevisionId = revisionId;
        updatedAt = stamp(recordedAt);
    }

    /**
     * 이 상품 소개글 문서에 저장된 버전을 현재 글로 지정한다(EP-WR-08·09, EP-RV-05).
     * 검토 제안을 반영한 글은 작가가 다시 확인한 뒤 별도로 확정하므로, 여기서는 확정 포인터와 각 버전의
     * 확정 시각을 보존한다. 이미 현재 글이면 {@code false}를 반환하고 현재 포인터와 {@code updatedAt}을
     * 유지한다. 실제로 이동하면 {@code updatedAt}을 기록하며, Hibernate가 저장 시 {@code version}을
     * 증가시킨다. 작업 상품 일치, 요청 버전 검사, 문서 잠금과 사용자가 선택할 수 있는 유형은 서비스가 판단한다.
     *
     * @throws IllegalStateException    상품 소개글 문서가 아니거나 버전에 ID가 없는 경우
     * @throws IllegalArgumentException 다른 문서 소속 버전이거나 상품 소개글에 허용되지 않는 출처인 경우
     */
    public boolean moveCurrent(ContentRevision revision, Instant movedAt) {
        Long revisionId = requireOwnProductTextVersion(revision);
        if (revisionId.equals(currentRevisionId)) {
            return false;
        }
        currentRevisionId = revisionId;
        updatedAt = stamp(movedAt);
        return true;
    }

    /**
     * 현재 포인터가 가리키는 글을 확정한다(EP-WR-10). 검토 제안 반영 버전에도 같은 규칙을 적용한다.
     * {@link ContentRevision#confirmOnce}로 최초 확정 시각을 기록하고 확정 포인터를 옮긴다. 이전에
     * 확정된 각 버전은 최초 시각을 보존한다. 현재 글이 이미 확정 포인터의 대상이고 확정 시각도 있으면
     * {@code false}를 반환하고 {@code updatedAt}을 유지한다. 서비스가 {@code expectedVersion}, 오류 코드,
     * 반복 요청 판정 순서를 처리하며, Hibernate가 실제 변경 저장 시 {@code version}을 증가시킨다.
     *
     * @throws IllegalStateException    상품 소개글 문서가 아니거나 현재 글이 없거나 버전에 ID가 없는 경우
     * @throws IllegalArgumentException 다른 문서 소속, 현재 글이 아닌 버전 또는 허용되지 않는 출처인 경우
     */
    public boolean confirmCurrent(ContentRevision revision, Instant confirmedNow) {
        requireProductDescription();
        if (currentRevisionId == null) throw new IllegalStateException("document has no current version");
        Long revisionId = requireOwnProductTextVersion(revision);
        if (!revisionId.equals(currentRevisionId)) {
            throw new IllegalArgumentException("revision " + revisionId + " is not the current version " + currentRevisionId);
        }
        boolean stamped = revision.confirmOnce(confirmedNow);
        if (!stamped && revisionId.equals(confirmedRevisionId)) {
            return false;
        }
        confirmedRevisionId = revisionId;
        updatedAt = stamp(confirmedNow);
        return true;
    }

    private void requireProductDescription() {
        if (!isWorkProductDescription() || isResultDocument()) {
            throw new IllegalStateException("not a work draft product description");
        }
    }

    /** 현재·확정 포인터에 지정할 버전의 문서 소속, 출처 유형과 저장 여부를 검사한다. */
    private Long requireOwnProductTextVersion(ContentRevision revision) {
        requireProductDescription();
        Objects.requireNonNull(revision, "revision");
        if (!belongsHere(revision)) throw new IllegalArgumentException("revision belongs to another document");
        RevisionSourceType type = revision.getSourceType();
        if (type != RevisionSourceType.MANUAL_EDIT && type != RevisionSourceType.AI_GENERATED
                && type != RevisionSourceType.REVIEW_APPLIED) {
            throw new IllegalArgumentException(type + " versions are not product description text");
        }
        Long revisionId = revision.getContentRevisionId();
        if (revisionId == null) throw new IllegalStateException("revision must be inserted (flushed) first");
        return revisionId;
    }

    /** An onboarding result document ({@code result_source} not null, API 8.5). */
    public boolean isResultDocument() {
        return resultSource != null;
    }

    /** A work draft's product description (W1, API B13.3): linked to a work draft, never a result document. */
    public boolean isWorkProductDescription() {
        return workProject != null;
    }

    /** Same instance, or (for a loaded LAZY proxy) the same assigned document ID. */
    private boolean belongsHere(ContentRevision revision) {
        ContentDocument owner = revision.getContentDocument();
        if (owner == this) return true;
        return owner != null && contentDocumentId != null && contentDocumentId.equals(owner.getContentDocumentId());
    }

    private static Instant stamp(Instant instant) {
        return Objects.requireNonNull(instant, "time").truncatedTo(ChronoUnit.MICROS);
    }

    public Long getContentDocumentId() { return contentDocumentId; }
    public CreatorProfile getCreatorProfile() { return creatorProfile; }
    public Product getProduct() { return product; }
    public DocumentType getDocumentType() { return documentType; }
    public ResultSource getResultSource() { return resultSource; }
    public Long getFundingPlanId() { return fundingPlanId; }
    /** Lazy work draft reference (null for result documents). */
    public WorkProject getWorkProject() { return workProject; }
    /** Work draft ID without loading the work draft (identifier getter on the lazy proxy). */
    public Long getWorkProjectId() { return workProject == null ? null : workProject.getWorkProjectId(); }
    /** Product ID without loading the product (identifier getter on the lazy proxy). */
    public Long getProductId() { return product == null ? null : product.getProductId(); }
    public Long getCurrentRevisionId() { return currentRevisionId; }
    public Long getConfirmedRevisionId() { return confirmedRevisionId; }
    public Instant getArchivedAt() { return archivedAt; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
