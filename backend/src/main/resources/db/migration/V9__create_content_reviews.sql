-- 검토는 실행 당시의 원문 버전을 참조한다. 작업당 결과 하나를 보장하고 원문별 이력을 조회한다.
CREATE TABLE content_review (
    content_review_id    BIGINT      NOT NULL AUTO_INCREMENT,
    content_revision_id  BIGINT      NOT NULL,
    ai_job_id            BIGINT      NOT NULL,
    summary              TEXT        NOT NULL,
    missing_information  TEXT        NULL,
    facts_to_verify      TEXT        NULL,
    created_at           DATETIME(6) NOT NULL,

    PRIMARY KEY (content_review_id),
    UNIQUE KEY uq_content_review_ai_job (ai_job_id),
    KEY ix_content_review_revision_created (content_revision_id, created_at, content_review_id),
    -- 검토 이력이 참조하는 원문 버전과 작업의 삭제 및 ID 변경을 막는다.
    CONSTRAINT fk_content_review_revision FOREIGN KEY (content_revision_id)
        REFERENCES content_revision (content_revision_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_content_review_ai_job FOREIGN KEY (ai_job_id)
        REFERENCES ai_job (ai_job_id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 제안은 원문 위치와 변경 문구를 보존하고 사용자가 보류하거나 반영한 결정을 기록한다.
CREATE TABLE content_review_suggestion (
    content_review_suggestion_id  BIGINT      NOT NULL AUTO_INCREMENT,
    content_review_id             BIGINT      NOT NULL,
    sequence_no                   INT         NOT NULL,
    original_text                 TEXT        NOT NULL,
    reason                        TEXT        NOT NULL,
    replacement_text              TEXT        NOT NULL,
    start_offset                  INT         NOT NULL,
    end_offset                    INT         NOT NULL,
    decision                      VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    applied_revision_id           BIGINT      NULL,
    decided_at                    DATETIME(6) NULL,
    version                       BIGINT      NOT NULL DEFAULT 0,
    created_at                    DATETIME(6) NOT NULL,
    updated_at                    DATETIME(6) NOT NULL,

    PRIMARY KEY (content_review_suggestion_id),
    UNIQUE KEY uq_content_review_suggestion_review_no (content_review_id, sequence_no),
    KEY ix_content_review_suggestion_applied (applied_revision_id),
    CONSTRAINT fk_content_review_suggestion_review FOREIGN KEY (content_review_id)
        REFERENCES content_review (content_review_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_content_review_suggestion_applied_revision FOREIGN KEY (applied_revision_id)
        REFERENCES content_revision (content_revision_id) ON DELETE RESTRICT ON UPDATE RESTRICT,

    -- 순번 범위와 UNIQUE를 함께 적용해 검토당 최대 세 제안을 허용한다.
    CONSTRAINT ck_content_review_suggestion_sequence CHECK (sequence_no BETWEEN 1 AND 3),
    -- 행 안에서 검사 가능한 UTF-16 범위의 기본 형태만 보장한다.
    CONSTRAINT ck_content_review_suggestion_offsets CHECK (start_offset >= 0 AND end_offset > start_offset),
    CONSTRAINT ck_content_review_suggestion_decision CHECK (decision IN ('PENDING', 'APPLIED', 'DEFERRED')),
    CONSTRAINT ck_content_review_suggestion_version CHECK (version >= 0),
    -- MySQL의 FK 참조 동작과 CHECK 조합 제한 때문에 반영 버전 ID의 상태별 조건은 Entity와 서비스가 검사한다.
    CONSTRAINT ck_content_review_suggestion_decided_at CHECK (
        (decision = 'PENDING' AND decided_at IS NULL)
        OR (decision IN ('APPLIED', 'DEFERRED') AND decided_at IS NOT NULL)
    )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
