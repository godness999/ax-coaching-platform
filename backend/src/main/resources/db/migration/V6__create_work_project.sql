-- ERD 4.27 work_project (DEPTH 1st connection, D-WK-01~04, ERD 5 unit 3).
-- FK prerequisites: creator_profile (V1) and product (V3). No cyclic FK. No seed rows: work drafts are
-- created only by D-WK-02 (Idempotency-Key required, so the key/hash columns are NOT NULL).
-- step stores 0~7 (the original 8-step flow); the API currently accepts 0~3 (API.md 6.8, DTO rule).
-- Codes and the key/hash use ASCII binary collation (ERD 6.1: case-sensitive comparison).
CREATE TABLE work_project (
    work_project_id          BIGINT      NOT NULL AUTO_INCREMENT,
    creator_profile_id       BIGINT      NOT NULL,
    work_type                VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title                    VARCHAR(200) NULL DEFAULT NULL,
    product_id               BIGINT      NULL DEFAULT NULL,
    context                  TEXT        NULL,
    concept                  TEXT        NULL,
    status                   VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'DRAFT',
    step                     TINYINT     NOT NULL DEFAULT 0,
    creation_idempotency_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    creation_request_hash    CHAR(64)    CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    version                  BIGINT      NOT NULL DEFAULT 0,
    created_at               DATETIME(6) NOT NULL,
    updated_at               DATETIME(6) NOT NULL,
    PRIMARY KEY (work_project_id),
    CONSTRAINT fk_work_project_creator_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_work_project_product FOREIGN KEY (product_id)
        REFERENCES product (product_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT uq_work_project_creation_idempotency_key UNIQUE (creation_idempotency_key),
    -- List order created_at DESC, work_project_id DESC; also the FK index for creator_profile_id.
    INDEX ix_work_project_profile_created (creator_profile_id, created_at, work_project_id),
    INDEX ix_work_project_product (product_id),
    CONSTRAINT ck_work_project_work_type CHECK (work_type IN ('DETAIL_PAGE', 'SNS_IMAGE', 'WEB_LAYOUT', 'PRINT')),
    CONSTRAINT ck_work_project_status CHECK (status IN ('DRAFT')),
    CONSTRAINT ck_work_project_step CHECK (step BETWEEN 0 AND 7),
    CONSTRAINT ck_work_project_version CHECK (version >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
