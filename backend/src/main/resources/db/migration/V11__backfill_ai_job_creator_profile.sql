-- Inspect the unresolved/conflicting job IDs with the preflight SELECT below.
-- Do not infer ownership from creator_profile ID 1 or from unverified V9 structures.
CREATE TEMPORARY TABLE auth_ai_job_owner_preflight AS
WITH owner_evidence AS (
    SELECT j.ai_job_id, p.creator_profile_id
    FROM ai_job j LEFT JOIN product p ON p.product_id = j.product_id
    WHERE j.product_id IS NOT NULL

    UNION ALL
    SELECT j.ai_job_id, i.creator_profile_id
    FROM ai_job j LEFT JOIN choice_item i
        ON CAST(i.choice_item_id AS CHAR) = JSON_UNQUOTE(JSON_EXTRACT(j.input_snapshot, '$.target.choiceItemId'))
    WHERE j.purpose IN ('ONBOARDING_DIRECTION', 'BRAND_LAYER', 'DESIGN_ITEM')
      AND JSON_CONTAINS_PATH(j.input_snapshot, 'one', '$.target.choiceItemId')

    UNION ALL
    SELECT pending_ai_job_id, creator_profile_id
    FROM choice_item WHERE pending_ai_job_id IS NOT NULL

    UNION ALL
    SELECT c.ai_job_id, i.creator_profile_id
    FROM choice_candidate c JOIN choice_item i ON i.choice_item_id = c.choice_item_id
    WHERE c.ai_job_id IS NOT NULL

    UNION ALL
    SELECT r.ai_job_id, d.creator_profile_id
    FROM content_revision r JOIN content_document d ON d.content_document_id = r.content_document_id
    WHERE r.ai_job_id IS NOT NULL

    UNION ALL
    SELECT j.ai_job_id, d.creator_profile_id
    FROM ai_job j LEFT JOIN content_document d
        ON CAST(d.content_document_id AS CHAR) = JSON_UNQUOTE(JSON_EXTRACT(j.input_snapshot, '$.target.contentDocumentId'))
    WHERE j.purpose = 'PRODUCT_DESCRIPTION'
      AND JSON_CONTAINS_PATH(j.input_snapshot, 'one', '$.target.contentDocumentId')

    UNION ALL
    SELECT j.ai_job_id, w.creator_profile_id
    FROM ai_job j LEFT JOIN work_project w
        ON CAST(w.work_project_id AS CHAR) = JSON_UNQUOTE(JSON_EXTRACT(j.input_snapshot, '$.target.workProjectId'))
    WHERE j.purpose = 'PRODUCT_DESCRIPTION'
      AND JSON_CONTAINS_PATH(j.input_snapshot, 'one', '$.target.workProjectId')

    UNION ALL
    SELECT j.ai_job_id, p.creator_profile_id
    FROM ai_job j LEFT JOIN product p
        ON CAST(p.product_id AS CHAR) = JSON_UNQUOTE(JSON_EXTRACT(j.input_snapshot, '$.target.productId'))
    WHERE j.purpose = 'PRODUCT_DESCRIPTION'
      AND JSON_CONTAINS_PATH(j.input_snapshot, 'one', '$.target.productId')
)
SELECT j.ai_job_id, MIN(e.creator_profile_id) AS creator_profile_id,
       COUNT(DISTINCT e.creator_profile_id) AS owner_count,
       COUNT(*) - COUNT(e.creator_profile_id) AS unresolved_count
FROM ai_job j LEFT JOIN owner_evidence e ON e.ai_job_id = j.ai_job_id
GROUP BY j.ai_job_id;

-- The diagnostic SELECT is also usable on its own after running the temporary-table query
-- in a separate verification session. Report IDs and counts only, never snapshot contents.
SELECT ai_job_id, owner_count, unresolved_count
FROM auth_ai_job_owner_preflight
WHERE owner_count <> 1 OR unresolved_count <> 0
ORDER BY ai_job_id;

-- Fail before permanent DDL or backfill when any job has no owner, a dangling target,
-- or evidence for more than one profile.
CREATE TEMPORARY TABLE auth_ai_job_owner_guard (
    invalid_count BIGINT NOT NULL,
    CONSTRAINT ck_auth_ai_job_owner_unresolved_or_conflicting CHECK (invalid_count = 0)
);

INSERT INTO auth_ai_job_owner_guard (invalid_count)
SELECT COUNT(*) FROM auth_ai_job_owner_preflight
WHERE owner_count <> 1 OR unresolved_count <> 0;

ALTER TABLE ai_job ADD COLUMN creator_profile_id BIGINT NULL AFTER ai_job_id;

UPDATE ai_job j JOIN auth_ai_job_owner_preflight owner ON owner.ai_job_id = j.ai_job_id
SET j.creator_profile_id = owner.creator_profile_id;

DROP TEMPORARY TABLE auth_ai_job_owner_guard, auth_ai_job_owner_preflight;
