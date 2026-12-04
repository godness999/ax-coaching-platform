package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.ChoiceItemGroup;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * choice_item persistence (ERD 4.24). Narrow {@link Repository}: no generic save/delete/findAll (rows
 * are inserted only by server-start initialization and never deleted). Reads and locks never create
 * rows; a missing item means initialization is missing (503), never an empty item.
 *
 * <p>Lock order (API 8.9): every caller must already hold the onboarding root
 * ({@code OnboardingProgressRepository#findByProfileIdForUpdate}). Request writes (D-CH-02~04, D-ST-01)
 * lock root → this item → candidate; D-CH-05 locks root → the item's whole group (sort order) →
 * result document; job result/cancel/failure lock ai_job → root → this item.
 * Because all item locks are taken under the root lock, the gap locks of an empty locking lookup
 * cannot conflict with another item write.
 */
public interface ChoiceItemRepository extends Repository<ChoiceItem, Long> {

    /**
     * D-CH-02/03/04 and D-ST-01 (DIRECTION): {@code SELECT ... FOR UPDATE} through the
     * (creator_profile_id, item_key) unique index. Compare expectedVersion only after this returns.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from ChoiceItem i where i.creatorProfile.creatorProfileId = :profileId and i.itemKey = :itemKey")
    Optional<ChoiceItem> findByProfileAndItemKeyForUpdate(
            @Param("profileId") Long profileId, @Param("itemKey") ChoiceItemKey itemKey);

    /**
     * D-CH-05 (ERD 8.7 step 7): {@code SELECT ... FOR UPDATE} of every item of the approved item's group,
     * in sort order, through the (creator_profile_id, item_group, sort_order) unique index, so the
     * "earlier items approved" check and the "whole group approved" result decision cannot change before
     * commit. Call after the onboarding root lock; the approved item is one of the returned rows.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select i from ChoiceItem i
            where i.creatorProfile.creatorProfileId = :profileId and i.itemGroup = :itemGroup
            order by i.sortOrder asc
            """)
    List<ChoiceItem> findGroupForUpdate(@Param("profileId") Long profileId, @Param("itemGroup") ChoiceItemGroup itemGroup);

    /**
     * Job result apply, non-success end and D-AI-02 cancellation: the item whose pending pointer is
     * still this job, via the pending_ai_job_id unique index. Empty means the pointer was already
     * cleared or replaced by a newer request (the result must not be applied, API 4.2 condition 1).
     * Call after the ai_job row lock and the onboarding root lock.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from ChoiceItem i where i.creatorProfile.creatorProfileId = :profileId and i.pendingAiJobId = :aiJobId")
    Optional<ChoiceItem> findByPendingAiJobIdForUpdate(@Param("profileId") long profileId, @Param("aiJobId") Long aiJobId);

    boolean existsByChoiceItemIdAndCreatorProfile_CreatorProfileId(long choiceItemId, long profileId);

    /**
     * Selection state of every item in a group, in sort order, with the selected candidate's texts in
     * the same query (entity join on the selected ID; no per-item candidate query). Plain read: call
     * under the root lock in a write transaction so the values cannot change before commit.
     */
    @Query("""
            select new com.axcoaching.backend.onboarding.repository.ChoiceSelection(
                i.itemKey, i.sortOrder, i.approvedAt, i.selectedCandidateId,
                c.generationNo, c.originalText, c.editedText, c.candidateNo, c.title)
            from ChoiceItem i left join ChoiceCandidate c on c.choiceCandidateId = i.selectedCandidateId
            where i.creatorProfile.creatorProfileId = :profileId and i.itemGroup = :itemGroup
            order by i.sortOrder asc
            """)
    List<ChoiceSelection> findSelectionsByGroup(
            @Param("profileId") Long profileId, @Param("itemGroup") ChoiceItemGroup itemGroup);

    /**
     * D-ON-01: every item of the profile in API order (DIRECTION, BRAND 0~6, DESIGN 0~4), plain read without
     * locks inside the caller's read-only snapshot. The group order is explicit because the stored codes sort
     * alphabetically (BRAND, DESIGN, DIRECTION). Fewer than 13 rows means initialization is missing; the
     * caller reports 503 and this read never creates rows.
     */
    @Query("""
            select i from ChoiceItem i where i.creatorProfile.creatorProfileId = :profileId
            order by case i.itemGroup
                when com.axcoaching.backend.onboarding.entity.ChoiceItemGroup.DIRECTION then 0
                when com.axcoaching.backend.onboarding.entity.ChoiceItemGroup.BRAND then 1
                else 2 end asc, i.sortOrder asc
            """)
    List<ChoiceItem> findAllByProfileInDisplayOrder(@Param("profileId") Long profileId);

    /** Writes pending changes so the @Version increment is applied before the response is built. */
    void flush();

    /**
     * Server-start initialization only (API 9.1, ERD 4.24): inserts any of the 13 fixed items missing
     * for profile 1 with no bundle, selection, approval or pending job, version 0. Existing rows are left
     * unchanged (a duplicate on any unique key self-assigns), so re-running never overwrites state.
     * Requires creator_profile ID=1 (FK).
     */
    default void insertInitialRowsIfAbsent(Instant now) {
        insertInitialRowsIfAbsentAt(1L, now.truncatedTo(ChronoUnit.MICROS));
    }

    /** Use {@link #insertInitialRowsIfAbsent}; {@code now} must already be microsecond precision. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO choice_item
                (creator_profile_id, item_group, item_key, sort_order, version, created_at, updated_at)
            VALUES (:profileId, 'DIRECTION', 'DIRECTION', 0, 0, :now, :now),
                   (:profileId, 'BRAND', 'BRAND_MISSION', 0, 0, :now, :now),
                   (:profileId, 'BRAND', 'BRAND_ESSENCE', 1, 0, :now, :now),
                   (:profileId, 'BRAND', 'BRAND_STORY', 2, 0, :now, :now),
                   (:profileId, 'BRAND', 'BRAND_TARGET', 3, 0, :now, :now),
                   (:profileId, 'BRAND', 'BRAND_POSITIONING', 4, 0, :now, :now),
                   (:profileId, 'BRAND', 'BRAND_VOICE', 5, 0, :now, :now),
                   (:profileId, 'BRAND', 'BRAND_VISUAL', 6, 0, :now, :now),
                   (:profileId, 'DESIGN', 'DESIGN_PALETTE', 0, 0, :now, :now),
                   (:profileId, 'DESIGN', 'DESIGN_TYPOGRAPHY', 1, 0, :now, :now),
                   (:profileId, 'DESIGN', 'DESIGN_LOGO', 2, 0, :now, :now),
                   (:profileId, 'DESIGN', 'DESIGN_FORMAT', 3, 0, :now, :now),
                   (:profileId, 'DESIGN', 'DESIGN_STYLE', 4, 0, :now, :now)
            ON DUPLICATE KEY UPDATE choice_item_id = choice_item_id
            """)
    int insertInitialRowsIfAbsentAt(@Param("profileId") long profileId, @Param("now") Instant now);

    /** AUTH-2-2: 후보 소유 사전 확인에서 항목이 있는지만 보는 일반 조회(잠금 없음). */
    boolean existsByCreatorProfile_CreatorProfileIdAndItemKey(Long creatorProfileId, ChoiceItemKey itemKey);
}
