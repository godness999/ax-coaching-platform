-- ERD 4.3 product (DEPTH 1st connection, D-PD-02 and D-PD-04).
CREATE TABLE product (
    product_id               BIGINT         NOT NULL AUTO_INCREMENT,
    creator_profile_id       BIGINT         NOT NULL,
    name                     VARCHAR(200)   NULL DEFAULT NULL,
    material                 VARCHAR(500)   NULL DEFAULT NULL,
    size_description         VARCHAR(500)   NULL DEFAULT NULL,
    price                    DECIMAL(12,0)  NULL DEFAULT NULL,
    production_method        TEXT           NULL,
    description              TEXT           NULL,
    features                 TEXT           NULL,
    care_instructions        TEXT           NULL,
    verification_status      VARCHAR(20)    NOT NULL DEFAULT 'UNCONFIRMED',
    verified_at              DATETIME(6)    NULL DEFAULT NULL,
    archived_at              DATETIME(6)    NULL DEFAULT NULL,
    creation_idempotency_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL,
    creation_request_hash    CHAR(64)       NULL DEFAULT NULL,
    version                  BIGINT         NOT NULL DEFAULT 0,
    created_at               DATETIME(6)    NOT NULL,
    updated_at               DATETIME(6)    NOT NULL,
    PRIMARY KEY (product_id),
    CONSTRAINT fk_product_creator_profile
        FOREIGN KEY (creator_profile_id) REFERENCES creator_profile (creator_profile_id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT uq_product_creation_idempotency_key UNIQUE (creation_idempotency_key),
    INDEX ix_product_profile_archive_created (creator_profile_id, archived_at, created_at, product_id),
    CONSTRAINT ck_product_price CHECK (price IS NULL OR price >= 0),
    CONSTRAINT ck_product_verification CHECK (
        (CAST(verification_status AS BINARY) = 'CONFIRMED' AND verified_at IS NOT NULL)
        OR (CAST(verification_status AS BINARY) = 'UNCONFIRMED' AND verified_at IS NULL)
    ),
    CONSTRAINT ck_product_creation_key_hash CHECK (
        (creation_idempotency_key IS NULL AND creation_request_hash IS NULL)
        OR (creation_idempotency_key IS NOT NULL AND creation_request_hash IS NOT NULL)
    ),
    CONSTRAINT ck_product_version CHECK (version >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
