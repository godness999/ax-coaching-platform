-- ERD 4.4 product_image and 4.28 product_image_original (DEPTH 1st connection, D-IM-02~08).
-- Requires V3 product. product_image is created first because product_image_original references it.
-- The two selected_request_no CHECKs of ERD 4.4 are combined into ck_product_image_selection
-- (same condition); ck_product_image_review_flags keeps the BOOLEAN (TINYINT) columns to 0/1.
CREATE TABLE product_image (
    product_image_id         BIGINT       NOT NULL AUTO_INCREMENT,
    product_id               BIGINT       NOT NULL,
    storage_key              VARCHAR(512) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    original_filename        VARCHAR(255) NOT NULL,
    content_type             VARCHAR(100) NOT NULL,
    byte_size                BIGINT       NOT NULL,
    sort_order               INT          NOT NULL,
    cut_code                 VARCHAR(20)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    alt_text                 VARCHAR(500) NULL DEFAULT NULL,
    request_prompt           TEXT         NULL,
    cutout_requested_at      DATETIME(6)  NULL DEFAULT NULL,
    composition_requests     JSON         NULL,
    selected_request_no      TINYINT      NULL DEFAULT NULL,
    check_shape              BOOLEAN      NOT NULL DEFAULT FALSE,
    check_pattern            BOOLEAN      NOT NULL DEFAULT FALSE,
    check_color              BOOLEAN      NOT NULL DEFAULT FALSE,
    check_detail             BOOLEAN      NOT NULL DEFAULT FALSE,
    check_lighting           BOOLEAN      NOT NULL DEFAULT FALSE,
    review_approved_at       DATETIME(6)  NULL DEFAULT NULL,
    file_replaced_at         DATETIME(6)  NULL DEFAULT NULL,
    creation_idempotency_key VARCHAR(64)  CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL,
    creation_request_hash    CHAR(64)     CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL,
    version                  BIGINT       NOT NULL DEFAULT 0,
    created_at               DATETIME(6)  NOT NULL,
    updated_at               DATETIME(6)  NOT NULL,
    PRIMARY KEY (product_image_id),
    CONSTRAINT fk_product_image_product FOREIGN KEY (product_id) REFERENCES product (product_id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT uq_product_image_storage_key UNIQUE (storage_key),
    CONSTRAINT uq_product_image_product_sort_order UNIQUE (product_id, sort_order),
    CONSTRAINT uq_product_image_creation_idempotency_key UNIQUE (creation_idempotency_key),
    CONSTRAINT ck_product_image_byte_size CHECK (byte_size > 0),
    CONSTRAINT ck_product_image_sort_order CHECK (sort_order >= 0),
    CONSTRAINT ck_product_image_cut_code CHECK (cut_code IN ('FRONT', 'TOP', 'SIDE', 'ANGLE_45', 'DETAIL')),
    CONSTRAINT ck_product_image_selection CHECK (
        selected_request_no IS NULL OR (selected_request_no BETWEEN 0 AND 2 AND composition_requests IS NOT NULL)
    ),
    CONSTRAINT ck_product_image_review_flags CHECK (
        check_shape IN (0, 1) AND check_pattern IN (0, 1) AND check_color IN (0, 1)
        AND check_detail IN (0, 1) AND check_lighting IN (0, 1)
    ),
    CONSTRAINT ck_product_image_review_approval CHECK (
        review_approved_at IS NULL OR (check_shape AND check_pattern AND check_color AND check_detail AND check_lighting)
    ),
    CONSTRAINT ck_product_image_creation_key_hash CHECK (
        (creation_idempotency_key IS NULL AND creation_request_hash IS NULL)
        OR (creation_idempotency_key IS NOT NULL AND creation_request_hash IS NOT NULL)
    ),
    CONSTRAINT ck_product_image_version CHECK (version >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE product_image_original (
    product_image_original_id BIGINT       NOT NULL AUTO_INCREMENT,
    product_image_id          BIGINT       NOT NULL,
    storage_key               VARCHAR(512) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    original_filename         VARCHAR(255) NOT NULL,
    content_type              VARCHAR(100) NOT NULL,
    byte_size                 BIGINT       NOT NULL,
    uploaded_at               DATETIME(6)  NOT NULL,
    created_at                DATETIME(6)  NOT NULL,
    PRIMARY KEY (product_image_original_id),
    CONSTRAINT fk_product_image_original_image FOREIGN KEY (product_image_id)
        REFERENCES product_image (product_image_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT uq_product_image_original_storage_key UNIQUE (storage_key),
    INDEX ix_product_image_original_image_created (product_image_id, created_at, product_image_original_id),
    CONSTRAINT ck_product_image_original_byte_size CHECK (byte_size > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
