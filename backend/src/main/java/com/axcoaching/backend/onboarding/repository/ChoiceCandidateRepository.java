package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * choice_candidate persistence (ERD 4.25). Narrow {@link Repository}: insert through {@link #save}
 * only (rows are never deleted; earlier bundles and their edits are kept). No list of all bundles and
 * no restore query: earlier bundles are preserved, not served (API 5).
 *
 * <p>Every query is scoped by {@code choice_item_id} and uses the item FK column directly, so the
 * lazy {@code choiceItem} association is never loaded. Callers hold the onboarding root and the item
 * lock first (root → choice_item → choice_candidate, API 8.9).
 */
public interface ChoiceCandidateRepository extends Repository<ChoiceCandidate, Long> {

    /**
     * D-CH-03/04: the candidate only if it belongs to the path's item (relation check). Empty — other
     * item's candidate or unknown ID — is 404; a found candidate of an earlier bundle
     * ({@code generationNo != item.currentGenerationNo}) is 409 CANDIDATE_NOT_CURRENT, decided by the
     * service under the item lock. Locks the candidate row last in the lock order.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select c from ChoiceCandidate c
            where c.choiceItem.choiceItemId = :itemId and c.choiceCandidateId = :candidateId
            """)
    Optional<ChoiceCandidate> findByItemAndIdForUpdate(
            @Param("itemId") Long itemId, @Param("candidateId") Long candidateId);

    /**
     * One bundle of an item in candidate order (the current bundle for ChoiceItem responses). Uses the
     * (choice_item_id, generation_no, candidate_no) unique index; an item without bundle returns [].
     */
    @Query("""
            select c from ChoiceCandidate c
            where c.choiceItem.choiceItemId = :itemId and c.generationNo = :generationNo
            order by c.candidateNo asc
            """)
    List<ChoiceCandidate> findBundle(@Param("itemId") Long itemId, @Param("generationNo") Integer generationNo);

    /**
     * Highest bundle number of an item, 0 when it has none. Result apply uses MAX+1 inside the item lock,
     * so failed/cancelled jobs never consume a number (ERD 4.25).
     */
    @Query("select coalesce(max(c.generationNo), 0) from ChoiceCandidate c where c.choiceItem.choiceItemId = :itemId")
    int findMaxGenerationNo(@Param("itemId") Long itemId);

    /**
     * D-AI-01 result link of a SUCCEEDED job: the (item, bundle) its candidates were stored in, via the
     * ai_job_id index. One element for a succeeded job (one job = one bundle of one item), [] otherwise.
     */
    @Query("""
            select distinct new com.axcoaching.backend.onboarding.repository.JobBundle(
                c.choiceItem.choiceItemId, c.generationNo)
            from ChoiceCandidate c where c.aiJobId = :aiJobId
            """)
    List<JobBundle> findBundlesByAiJobId(@Param("aiJobId") Long aiJobId);

    /** Inserts a new candidate (IDENTITY ID); generated fields are never updated afterwards. */
    <S extends ChoiceCandidate> S save(S candidate);

    /** Flushes inserts/edits so constraint violations surface inside the caller's transaction. */
    void flush();
}
