-- ERD 4.6 ai_job, 4.24 choice_item, 4.25 choice_candidate, 6.4 (implementation unit: candidates/AI).
-- APIs: D-CH-02~04, D-AI-01/02 (API.md 4, 6.4, 6.10).
--
-- !! PREREQUISITE: the `product` table (ERD 4.3, teammate's product unit) must already exist.
-- !! ai_job.product_id has a real FK to product.product_id (ERD 4.6/6.1). The version number V4 is
-- !! reserved on the assumption that the product migration is V3 and is merged to develop first.
-- !! Do not apply this file (bootRun / integrationTest / Flyway) before that migration is on
-- !! develop; if the agreed numbering differs, renumber this file before it is applied anywhere.
--
-- Creation order follows ERD 5 unit 4 for the cyclic references:
--   ai_job → choice_item (without selection / pending-job FKs) → choice_candidate
--   → ALTER choice_item ADD the pending-job FK and the selected-candidate composite FK (ERD 6.4).
-- No seed data: server-start initialization adds the 13 missing choice_item rows without
-- overwriting input (API 9.1, ERD 4.24). Read/write APIs never create rows.
-- Codes, keys and SHA-256 values use ASCII binary collation (ERD 6.1). Timestamps are UTC and set
-- by the server (no DB DEFAULT, ERD 2.1). All FKs are ON DELETE/UPDATE RESTRICT (ERD 6.1).

CREATE TABLE ai_job (
    ai_job_id               BIGINT       NOT NULL AUTO_INCREMENT,
    product_id              BIGINT       NULL DEFAULT NULL,
    purpose                 VARCHAR(40)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    idempotency_key         VARCHAR(64)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash            CHAR(64)     CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    input_snapshot          JSON         NOT NULL,
    snapshot_schema_version INT          NOT NULL DEFAULT 1,
    prompt_version          VARCHAR(50)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    provider                VARCHAR(50)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    model_name              VARCHAR(100) NOT NULL,
    status                  VARCHAR(20)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    error_code              VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL,
    error_message           VARCHAR(500) NULL DEFAULT NULL,
    cancel_requested_at     DATETIME(6)  NULL DEFAULT NULL,
    started_at              DATETIME(6)  NULL DEFAULT NULL,
    finished_at             DATETIME(6)  NULL DEFAULT NULL,
    input_tokens            BIGINT       NULL DEFAULT NULL,
    output_tokens           BIGINT       NULL DEFAULT NULL,
    version                 BIGINT       NOT NULL DEFAULT 0,
    created_at              DATETIME(6)  NOT NULL,
    updated_at              DATETIME(6)  NOT NULL,
    PRIMARY KEY (ai_job_id),
    CONSTRAINT uq_ai_job_idempotency_key UNIQUE (idempotency_key),
    INDEX ix_ai_job_status_created (status, created_at, ai_job_id),
    -- Also serves as the FK index for product_id (left prefix, ERD 6.1).
    INDEX ix_ai_job_product_purpose_created (product_id, purpose, created_at, ai_job_id),
    CONSTRAINT fk_ai_job_product FOREIGN KEY (product_id)
        REFERENCES product (product_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_ai_job_purpose CHECK (purpose IN (
        'ONBOARDING_DIRECTION', 'BRAND_LAYER', 'DESIGN_ITEM',
        'PRODUCT_DESCRIPTION', 'FUNDING_STORY', 'DIAGNOSIS', 'CONTENT_REVIEW', 'FUNDING_CHECK',
        'SNS_TOPICS', 'SNS_CAPTION', 'REACTION_CLASSIFICATION')),
    CONSTRAINT ck_ai_job_status CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_ai_job_snapshot_schema_version CHECK (snapshot_schema_version >= 1),
    CONSTRAINT ck_ai_job_input_tokens CHECK (input_tokens IS NULL OR input_tokens >= 0),
    CONSTRAINT ck_ai_job_output_tokens CHECK (output_tokens IS NULL OR output_tokens >= 0),
    CONSTRAINT ck_ai_job_finished CHECK (
        (status IN ('PENDING', 'RUNNING') AND finished_at IS NULL)
        OR (status IN ('SUCCEEDED', 'FAILED', 'CANCELLED') AND finished_at IS NOT NULL)),
    CONSTRAINT ck_ai_job_cancelled CHECK (status <> 'CANCELLED' OR cancel_requested_at IS NOT NULL),
    CONSTRAINT ck_ai_job_version CHECK (version >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- Service invariants (not SQL CHECKs, ERD 4.6): onboarding purposes have product_id NULL, product
-- text/diagnosis/funding/SNS purposes have it NOT NULL; the onboarding target item is identified by
-- input_snapshot.target.choiceItemId and choice_item.pending_ai_job_id; the snapshot is never
-- modified after acceptance; error_code values are the API 4.4 list.

CREATE TABLE choice_item (
    choice_item_id        BIGINT      NOT NULL AUTO_INCREMENT,
    creator_profile_id    BIGINT      NOT NULL,
    item_group            VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    item_key              VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sort_order            TINYINT     NOT NULL,
    current_generation_no INT         NULL DEFAULT NULL,
    basis_hash            CHAR(64)    CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL,
    selected_candidate_id BIGINT      NULL DEFAULT NULL,
    approved_at           DATETIME(6) NULL DEFAULT NULL,
    pending_ai_job_id     BIGINT      NULL DEFAULT NULL,
    version               BIGINT      NOT NULL DEFAULT 0,
    created_at            DATETIME(6) NOT NULL,
    updated_at            DATETIME(6) NOT NULL,
    PRIMARY KEY (choice_item_id),
    -- Left prefix (creator_profile_id) also covers the profile FK index.
    CONSTRAINT uq_choice_item_profile_key UNIQUE (creator_profile_id, item_key),
    CONSTRAINT uq_choice_item_profile_group_order UNIQUE (creator_profile_id, item_group, sort_order),
    -- At most one item waits for a given job; also the FK index for pending_ai_job_id.
    CONSTRAINT uq_choice_item_pending_job UNIQUE (pending_ai_job_id),
    -- Index for the selected-candidate composite FK (ERD 4.24, 6.4).
    INDEX ix_choice_item_selected_candidate (choice_item_id, selected_candidate_id),
    CONSTRAINT fk_choice_item_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_choice_item_group CHECK (item_group IN ('DIRECTION', 'BRAND', 'DESIGN')),
    CONSTRAINT ck_choice_item_key CHECK (item_key IN (
        'DIRECTION',
        'BRAND_MISSION', 'BRAND_ESSENCE', 'BRAND_STORY', 'BRAND_TARGET', 'BRAND_POSITIONING',
        'BRAND_VOICE', 'BRAND_VISUAL',
        'DESIGN_PALETTE', 'DESIGN_TYPOGRAPHY', 'DESIGN_LOGO', 'DESIGN_FORMAT', 'DESIGN_STYLE')),
    CONSTRAINT ck_choice_item_order CHECK (sort_order BETWEEN 0 AND 6),
    CONSTRAINT ck_choice_item_generation CHECK (current_generation_no IS NULL OR current_generation_no >= 1),
    CONSTRAINT ck_choice_item_generation_basis CHECK (
        (current_generation_no IS NULL AND basis_hash IS NULL)
        OR (current_generation_no IS NOT NULL AND basis_hash IS NOT NULL)),
    CONSTRAINT ck_choice_item_version CHECK (version >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- Service invariants (not SQL CHECKs, ERD 4.24): approved_at IS NULL OR selected_candidate_id IS NOT
-- NULL; the selected candidate's generation_no = current_generation_no (current-bundle check under the
-- item lock); item_key ↔ item_group/sort_order fixed mapping. text/approved/candidatesStale are derived.

CREATE TABLE choice_candidate (
    choice_candidate_id BIGINT       NOT NULL AUTO_INCREMENT,
    choice_item_id      BIGINT       NOT NULL,
    generation_no       INT          NOT NULL,
    candidate_no        TINYINT      NOT NULL,
    title               VARCHAR(100) NOT NULL,
    summary             VARCHAR(300) NULL DEFAULT NULL,
    original_text       TEXT         NOT NULL,
    edited_text         TEXT         NULL,
    reason              VARCHAR(300) NULL DEFAULT NULL,
    evidence_text       VARCHAR(500) NULL DEFAULT NULL,
    attributes          JSON         NULL,
    ai_job_id           BIGINT       NOT NULL,
    edited_at           DATETIME(6)  NULL DEFAULT NULL,
    created_at          DATETIME(6)  NOT NULL,
    PRIMARY KEY (choice_candidate_id),
    -- Left prefix (choice_item_id) also covers the item FK index.
    CONSTRAINT uq_choice_candidate_item_generation_no UNIQUE (choice_item_id, generation_no, candidate_no),
    -- Referenced by the selected-candidate composite FK (ERD 6.4).
    CONSTRAINT uq_choice_candidate_item_candidate UNIQUE (choice_item_id, choice_candidate_id),
    INDEX ix_choice_candidate_ai_job (ai_job_id),
    CONSTRAINT fk_choice_candidate_item FOREIGN KEY (choice_item_id)
        REFERENCES choice_item (choice_item_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_choice_candidate_ai_job FOREIGN KEY (ai_job_id)
        REFERENCES ai_job (ai_job_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_choice_candidate_generation CHECK (generation_no >= 1),
    CONSTRAINT ck_choice_candidate_no CHECK (candidate_no BETWEEN 0 AND 2),
    CONSTRAINT ck_choice_candidate_edit CHECK (
        (edited_text IS NULL AND edited_at IS NULL)
        OR (edited_text IS NOT NULL AND edited_at IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- No version: per-candidate edits are guarded by choice_item.version (ERD 4.25). Rows are never deleted.
-- Service invariants (ERD 4.25): a bundle is exactly 3 rows with the same ai_job_id; a job's candidates
-- belong to one item; attributes follow the per-item schema (DESIGN only, otherwise NULL);
-- original_text never changes.

ALTER TABLE choice_item
    ADD CONSTRAINT fk_choice_item_pending_job FOREIGN KEY (pending_ai_job_id)
        REFERENCES ai_job (ai_job_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_choice_item_selected_candidate FOREIGN KEY (choice_item_id, selected_candidate_id)
        REFERENCES choice_candidate (choice_item_id, choice_candidate_id) ON DELETE RESTRICT ON UPDATE RESTRICT;
