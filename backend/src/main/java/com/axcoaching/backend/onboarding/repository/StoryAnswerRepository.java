package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Profile-scoped lookups using the existing profile/question and profile/order unique indexes.
 * These queries preserve skipped answers and do not initialize rows or mutate DIRECTION.
 * No generic save/delete/findAll and no per-answer eager profile loading.
 */
public interface StoryAnswerRepository extends Repository<StoryAnswer, Long> {
    @Query("""
            select a from StoryAnswer a
            where a.creatorProfile.creatorProfileId = :profileId and a.questionKey = :questionKey
            """)
    Optional<StoryAnswer> findByProfileAndQuestionKey(
            @Param("profileId") Long profileId, @Param("questionKey") StoryQuestionKey questionKey);

    /**
     * Call after the root (and any required profile lock), within the same write transaction.
     * Compare expectedVersion after this returns, before no-op detection. Missing means absent,
     * never an empty answer. Multiple single-row locks must be acquired in sortOrder order.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select a from StoryAnswer a
            where a.creatorProfile.creatorProfileId = :profileId and a.questionKey = :questionKey
            """)
    Optional<StoryAnswer> findByProfileAndQuestionKeyForUpdate(
            @Param("profileId") Long profileId, @Param("questionKey") StoryQuestionKey questionKey);

    /**
     * Five answers in fixed order for DIRECTION evidence/staleness in D-ST-01's response.
     * Read under the already-held root lock when composing a write response. A missing row
     * remains missing; the service must validate completeness rather than fabricate defaults.
     * The lazy profile must not be traversed in a mapping loop; read the profile once separately.
     */
    @Query("""
            select a from StoryAnswer a where a.creatorProfile.creatorProfileId = :profileId
            order by a.sortOrder asc
            """)
    List<StoryAnswer> findByProfileOrderBySortOrder(@Param("profileId") Long profileId);

    /** Flushes dirty entities so @Version is available; commit remains the service's responsibility. */
    void flush();
}
