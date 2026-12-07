-- W3-1: 제작 3단계 AI 구성 제안(API B15장). 공통 AI 작업(ai_job)에 목적 WORK_COMPOSITION을 더하고,
-- 성공한 작업 한 건이 만든 구성 후보 3개를 제작 작업에 연결해 보관한다.
-- 후보는 생성 뒤 바뀌지 않는다(UPDATE·DELETE 없음). 선택은 work_project.concept에 후보 본문을 옮기는 것이며
-- 선택 여부는 저장하지 않고 조회 때 concept와 비교해 계산한다(파생값을 컬럼으로 두지 않음).
-- FK 선행 테이블: work_project(V6), ai_job(V4). 모든 FK는 RESTRICT(ERD 6.1). 시각은 서버가 넣는 UTC.

ALTER TABLE ai_job DROP CHECK ck_ai_job_purpose;
ALTER TABLE ai_job ADD CONSTRAINT ck_ai_job_purpose CHECK (purpose IN (
    'ONBOARDING_DIRECTION', 'BRAND_LAYER', 'DESIGN_ITEM',
    'PRODUCT_DESCRIPTION', 'FUNDING_STORY', 'DIAGNOSIS', 'CONTENT_REVIEW', 'FUNDING_CHECK',
    'SNS_TOPICS', 'SNS_CAPTION', 'REACTION_CLASSIFICATION', 'WORK_COMPOSITION'));

CREATE TABLE work_composition_candidate (
    work_composition_candidate_id BIGINT       NOT NULL AUTO_INCREMENT,
    work_project_id               BIGINT       NOT NULL,
    ai_job_id                     BIGINT       NOT NULL,
    candidate_no                  TINYINT      NOT NULL,
    title                         VARCHAR(100) NOT NULL,
    body                          TEXT         NOT NULL,
    reason                        VARCHAR(300) NULL DEFAULT NULL,
    created_at                    DATETIME(6)  NOT NULL,
    PRIMARY KEY (work_composition_candidate_id),
    -- 작업 한 건의 후보 묶음은 정확히 3행이며 번호가 겹치지 않는다. ai_job FK 인덱스를 겸한다.
    CONSTRAINT uq_work_composition_candidate_job_no UNIQUE (ai_job_id, candidate_no),
    -- 최신 묶음 조회(work_project_id, MAX(ai_job_id))와 work_project FK 인덱스를 겸한다.
    INDEX ix_work_composition_candidate_work_job (work_project_id, ai_job_id),
    CONSTRAINT fk_work_composition_candidate_work FOREIGN KEY (work_project_id)
        REFERENCES work_project (work_project_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_work_composition_candidate_ai_job FOREIGN KEY (ai_job_id)
        REFERENCES ai_job (ai_job_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_work_composition_candidate_no CHECK (candidate_no BETWEEN 0 AND 2)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- 서비스 불변조건(SQL CHECK 아님): 한 작업의 후보 3행은 모두 같은 work_project에 속하고, 그 작업은 목적이
-- WORK_COMPOSITION이며 소유 프로필이 work_project의 소유 프로필과 같다. 제목·본문은 앞뒤 공백 제거 뒤 비어 있지 않다.
