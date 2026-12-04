-- AUTH-2-1: Flyway V9 → V12(계정 전환) 업그레이드 전 읽기 전용 사전 검사.
--
-- 사용: 애플리케이션 쓰기를 멈추고 DB 백업을 받은 뒤, V9 상태의 대상 스키마에 접속해 아래 SELECT를 차례로 실행한다.
-- 모든 문장은 문제 행만 돌려준다. 하나라도 행이 나오면 V10을 적용하지 않는다(V10은 DDL이라 MySQL이 문장마다
-- 커밋하므로, V11이 실패하면 V10까지만 적용된 상태로 멈춘다: 복구는 백업 복원이며 Flyway repair·clean·이력 수정이 아니다).
-- 이 파일은 쓰기·임시 테이블을 쓰지 않는다. 결과의 소유자를 임의로 정하지 않는다(문제는 원인 자료를 고친 뒤 다시 검사).
-- FlywayV12UpgradeMysqlTest가 같은 파일을 실행한다.

-- [P0] Flyway 이력: 성공한 마지막 버전이 정확히 9이고 실패 이력이 없어야 한다.
SELECT 'P0' AS check_id, CAST(installed_rank AS CHAR) AS item, CONCAT('version=', COALESCE(version, '-'), ' success=', success) AS detail
FROM flyway_schema_history
WHERE success = 0 OR (version IS NOT NULL AND CAST(version AS UNSIGNED) > 9)
UNION ALL
SELECT 'P0', 'max', CONCAT('max success version=', COALESCE(CAST(h.v AS CHAR), 'none'))
FROM (SELECT MAX(CAST(version AS UNSIGNED)) AS v FROM flyway_schema_history WHERE success = 1) h
WHERE h.v IS NULL OR h.v <> 9;

-- [P1] V11과 같은 근거로 AI 작업 소유자를 찾는다. 소유자가 0개·2개 이상이거나 매달린 참조가 있으면 V11의 guard가
-- 실패한다(V11은 그 경우 영구 DDL 전에 멈추지만 V10은 이미 적용된 뒤다). 근거 정의는 V11 파일과 같아야 한다.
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
SELECT 'P1' AS check_id, CAST(j.ai_job_id AS CHAR) AS item,
       CONCAT(j.purpose, ' owners=', COUNT(DISTINCT e.creator_profile_id), ' unresolved=',
              COUNT(*) - COUNT(e.creator_profile_id)) AS detail
FROM ai_job j LEFT JOIN owner_evidence e ON e.ai_job_id = j.ai_job_id
GROUP BY j.ai_job_id, j.purpose
HAVING COUNT(DISTINCT e.creator_profile_id) <> 1 OR COUNT(*) - COUNT(e.creator_profile_id) <> 0;

-- [P2] CONTENT_REVIEW 교차 확인. V11은 검토 작업의 소유자를 상품(ai_job.product_id) 근거로만 정한다. 스냅샷 대상
-- 문서·작업·원문 버전, 저장된 검토의 원문 버전(content_review → content_revision → content_document)이 같은 상품·같은
-- 소유자를 가리키는지 확인한다. 결과가 아직 없는 작업(PENDING 등)은 스냅샷 대상과 그 자원으로만 확인한다.
SELECT 'P2' AS check_id, CAST(j.ai_job_id AS CHAR) AS item, CONCAT('status=', j.status) AS detail
FROM ai_job j
LEFT JOIN product p ON p.product_id = j.product_id
LEFT JOIN content_document d
    ON CAST(d.content_document_id AS CHAR) = JSON_UNQUOTE(JSON_EXTRACT(j.input_snapshot, '$.target.contentDocumentId'))
LEFT JOIN work_project w
    ON CAST(w.work_project_id AS CHAR) = JSON_UNQUOTE(JSON_EXTRACT(j.input_snapshot, '$.target.workProjectId'))
LEFT JOIN content_revision sr
    ON CAST(sr.content_revision_id AS CHAR) = JSON_UNQUOTE(JSON_EXTRACT(j.input_snapshot, '$.target.contentRevisionId'))
LEFT JOIN content_review r ON r.ai_job_id = j.ai_job_id
LEFT JOIN content_revision rr ON rr.content_revision_id = r.content_revision_id
LEFT JOIN content_document rd ON rd.content_document_id = rr.content_document_id
WHERE j.purpose = 'CONTENT_REVIEW'
  AND (p.product_id IS NULL OR d.content_document_id IS NULL OR w.work_project_id IS NULL OR sr.content_revision_id IS NULL
       OR NOT (JSON_UNQUOTE(JSON_EXTRACT(j.input_snapshot, '$.target.productId')) <=> CAST(j.product_id AS CHAR))
       OR NOT (d.product_id <=> j.product_id) OR NOT (d.work_project_id <=> w.work_project_id)
       OR NOT (sr.content_document_id <=> d.content_document_id)
       OR NOT (d.creator_profile_id <=> p.creator_profile_id) OR NOT (w.creator_profile_id <=> p.creator_profile_id)
       OR (r.content_review_id IS NOT NULL AND (NOT (rr.content_revision_id <=> sr.content_revision_id)
           OR NOT (rd.creator_profile_id <=> p.creator_profile_id))));

-- [P3] W1 상품 소개글의 문서·제작 작업·상품 소유자가 같아야 한다(작업 소유자 판정의 전제).
SELECT 'P3' AS check_id, CAST(d.content_document_id AS CHAR) AS item, 'document/work/product owner mismatch' AS detail
FROM content_document d
JOIN work_project w ON w.work_project_id = d.work_project_id
JOIN product p ON p.product_id = d.product_id
WHERE d.creator_profile_id <> w.creator_profile_id OR d.creator_profile_id <> p.creator_profile_id;

-- [P4] 검토 제안: APPLIED이면 반영 버전이 있고, 반영 버전은 그 검토 원문과 같은 문서의 REVIEW_APPLIED 버전이다.
SELECT 'P4' AS check_id, CAST(s.content_review_suggestion_id AS CHAR) AS item, CONCAT('decision=', s.decision) AS detail
FROM content_review_suggestion s
JOIN content_review r ON r.content_review_id = s.content_review_id
JOIN content_revision src ON src.content_revision_id = r.content_revision_id
LEFT JOIN content_revision a ON a.content_revision_id = s.applied_revision_id
WHERE (s.decision = 'APPLIED') <> (s.applied_revision_id IS NOT NULL)
   OR (a.content_revision_id IS NOT NULL
       AND (a.content_document_id <> src.content_document_id OR a.source_type <> 'REVIEW_APPLIED'));

-- [P5] V9 프로필은 싱글턴(ID 1)이다. 다른 ID가 있으면 이 스키마는 V9 계약 밖의 상태다.
SELECT 'P5' AS check_id, CAST(creator_profile_id AS CHAR) AS item, 'unexpected profile' AS detail
FROM creator_profile WHERE creator_profile_id <> 1;

-- [P6] V10~V12 산출물이 아직 없어야 한다(부분 적용 흔적 포함).
SELECT 'P6' AS check_id, TABLE_NAME AS item, 'already present' AS detail
FROM information_schema.TABLES
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('user_account', 'ai_job_acceptance_gate')
UNION ALL
SELECT 'P6', 'ai_job.creator_profile_id', 'already present'
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_job' AND COLUMN_NAME = 'creator_profile_id';
