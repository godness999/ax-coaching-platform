package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.entity.StoryQuestionKey;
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
 * Profile-scoped lookups using the existing profile/question and profile/order unique indexes.
 * These queries preserve skipped answers and never mutate DIRECTION; reads/locks never initialize
 * rows (only the server-start insert below does).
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

    /**
     * Server-start initialization only: inserts any of the five fixed answers (question_key ↔
     * sort_order, ERD 4.23) that are missing for profile 1, empty, not skipped, version 0. Existing
     * rows are left unchanged (duplicate on the profile/question unique key self-assigns), so
     * re-running never overwrites answers, skips, summaries, versions or timestamps.
     */
    default void insertInitialRowsIfAbsent(Instant now) {
        insertInitialRowsIfAbsentAt(1L, now.truncatedTo(ChronoUnit.MICROS));
    }

    /** Use {@link #insertInitialRowsIfAbsent}; {@code now} must already be microsecond precision. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO story_answer
                (creator_profile_id, question_key, sort_order, skipped, version, created_at, updated_at)
            VALUES (:profileId, 'ORIGIN', 0, FALSE, 0, :now, :now),
                   (:profileId, 'PRINCIPLE', 1, FALSE, 0, :now, :now),
                   (:profileId, 'CUSTOMER', 2, FALSE, 0, :now, :now),
                   (:profileId, 'IMPRESSION', 3, FALSE, 0, :now, :now),
                   (:profileId, 'MONTHLY_GOAL', 4, FALSE, 0, :now, :now)
            ON DUPLICATE KEY UPDATE story_answer_id = story_answer_id
            """)
    int insertInitialRowsIfAbsentAt(@Param("profileId") long profileId, @Param("now") Instant now);
}
