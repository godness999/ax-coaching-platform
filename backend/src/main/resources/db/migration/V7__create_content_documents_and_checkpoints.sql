-- ERD 4.9 content_document, 4.10 content_revision, 4.26 onboarding_checkpoint, 6.2 (implementation unit 5:
-- approvals, stage summaries and result versions). APIs: D-CH-05, D-CP-01/02, D-RS-01 (API.md 6.4, 6.5, 6.9).
--
-- Prerequisites already on develop: creator_profile (V1), product (V3), ai_job (V4).
-- funding_plan does not exist yet: content_document.funding_plan_id is created without its FK, which is
-- added by the later funding migration (ERD 4.9, 5 unit 5).
--
-- Creation order follows ERD 5 unit 5 / 6.2 for the cyclic references:
--   content_document (pointer columns nullable, without pointer FKs) → content_revision
--   → ALTER content_document ADD the current/confirmed composite FKs (same-document versions only)
--   → onboarding_checkpoint (accepted_revision_id references content_revision).
-- No seed data: server-start initialization adds the 5 missing onboarding_checkpoint rows without
-- overwriting input (API 9.1, ERD 4.26). Result documents are created on their source's first record,
-- never by initialization. Read/write APIs never create initial rows.
-- Codes, hashes and template versions use ASCII binary collation (ERD 6.1). Timestamps are UTC and set
-- by the server (no DB DEFAULT, ERD 2.1). All FKs are ON DELETE/UPDATE RESTRICT (ERD 6.1).

CREATE TABLE content_document (
    content_document_id   BIGINT      NOT NULL AUTO_INCREMENT,
    creator_profile_id    BIGINT      NOT NULL,
    product_id            BIGINT      NULL DEFAULT NULL,
    document_type         VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    result_source         VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL,
    funding_plan_id       BIGINT      NULL DEFAULT NULL,
    current_revision_id   BIGINT      NULL DEFAULT NULL,
    confirmed_revision_id BIGINT      NULL DEFAULT NULL,
    archived_at           DATETIME(6) NULL DEFAULT NULL,
    version               BIGINT      NOT NULL DEFAULT 0,
    created_at            DATETIME(6) NOT NULL,
    updated_at            DATETIME(6) NOT NULL,
    PRIMARY KEY (content_document_id),
    -- One onboarding result document per profile and source; product texts (NULL source) may repeat.
    -- Left prefix (creator_profile_id) also covers the profile FK index.
    CONSTRAINT uq_content_document_profile_source UNIQUE (creator_profile_id, result_source),
    -- Product text list (later); left prefix (product_id) also covers the product FK index.
    INDEX ix_content_document_product_list (product_id, document_type, archived_at, updated_at, content_document_id),
    -- Indexes for the two composite version-pointer FKs added below (ERD 6.2).
    INDEX ix_content_document_current_revision (content_document_id, current_revision_id),
    INDEX ix_content_document_confirmed_revision (content_document_id, confirmed_revision_id),
    CONSTRAINT fk_content_document_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_content_document_product FOREIGN KEY (product_id)
        REFERENCES product (product_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_content_document_type CHECK (document_type IN (
        'PRODUCT_DESCRIPTION', 'FUNDING_STORY', 'BRAND_DOCUMENT', 'DESIGN_ASSET', 'STAGE_SUMMARY')),
    CONSTRAINT ck_content_document_result_source CHECK (result_source IS NULL OR result_source IN (
        'BRAND_FIRST_DOCUMENT', 'BRAND_DOCUMENT', 'DESIGN_SYSTEM',
        'CHECKPOINT_ABOUT', 'CHECKPOINT_START', 'CHECKPOINT_BRAND', 'CHECKPOINT_PRODUCTS', 'CHECKPOINT_DESIGN')),
    -- Fixed source → list type mapping (ERD 4.9). Neither column is an FK. Each source branch repeats
    -- `result_source IS NOT NULL`: a CHECK whose result is NULL passes in MySQL, and `NULL IN (...)` is
    -- NULL, so without the guard a NULL source with a result type (e.g. BRAND_DOCUMENT) would be accepted.
    CONSTRAINT ck_content_document_source_type CHECK (
        (result_source IS NULL AND document_type IN ('PRODUCT_DESCRIPTION', 'FUNDING_STORY'))
        OR (result_source IS NOT NULL AND result_source IN ('BRAND_FIRST_DOCUMENT', 'BRAND_DOCUMENT')
            AND document_type = 'BRAND_DOCUMENT')
        OR (result_source IS NOT NULL AND result_source = 'DESIGN_SYSTEM' AND document_type = 'DESIGN_ASSET')
        OR (result_source IS NOT NULL AND result_source IN ('CHECKPOINT_ABOUT', 'CHECKPOINT_START',
                'CHECKPOINT_BRAND', 'CHECKPOINT_PRODUCTS', 'CHECKPOINT_DESIGN') AND document_type = 'STAGE_SUMMARY')),
    CONSTRAINT ck_content_document_version CHECK (version >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- Service invariants (not SQL CHECKs, they involve FK columns, ERD 4.9): PRODUCT_DESCRIPTION has
-- product_id and no funding_plan_id; FUNDING_STORY has both; an onboarding result document
-- (result_source NOT NULL) has neither, is never archived, and after its creating transaction always has
-- current = confirmed = its latest record (never EMPTY). A product text's creator_profile_id equals the
-- product's. The confirmed pointer's revision has confirmed_at.

CREATE TABLE content_revision (
    content_revision_id BIGINT       NOT NULL AUTO_INCREMENT,
    content_document_id BIGINT       NOT NULL,
    revision_no         INT          NOT NULL,
    title               VARCHAR(300) NOT NULL,
    body                MEDIUMTEXT   NOT NULL,
    source_type         VARCHAR(30)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    composition_version VARCHAR(30)  CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL,
    ai_job_id           BIGINT       NULL DEFAULT NULL,
    confirmed_at        DATETIME(6)  NULL DEFAULT NULL,
    created_at          DATETIME(6)  NOT NULL,
    PRIMARY KEY (content_revision_id),
    -- Per-document version number; left prefix (content_document_id) also covers the document FK index.
    CONSTRAINT uq_content_revision_document_no UNIQUE (content_document_id, revision_no),
    -- Referenced by the document's composite version-pointer FKs (ERD 6.2).
    CONSTRAINT uq_content_revision_document_revision UNIQUE (content_document_id, content_revision_id),
    -- One result version per AI job (NULLs repeat); also the ai_job FK index.
    CONSTRAINT uq_content_revision_ai_job UNIQUE (ai_job_id),
    INDEX ix_content_revision_document_confirmed (content_document_id, confirmed_at, content_revision_id),
    CONSTRAINT fk_content_revision_document FOREIGN KEY (content_document_id)
        REFERENCES content_document (content_document_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_content_revision_ai_job FOREIGN KEY (ai_job_id)
        REFERENCES ai_job (ai_job_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_content_revision_no CHECK (revision_no >= 1),
    CONSTRAINT ck_content_revision_source_type CHECK (source_type IN (
        'AI_GENERATED', 'MANUAL_EDIT', 'REVIEW_APPLIED', 'COMPOSED')),
    CONSTRAINT ck_content_revision_composed CHECK (
        (source_type = 'COMPOSED' AND composition_version IS NOT NULL AND confirmed_at IS NOT NULL)
        OR (source_type <> 'COMPOSED' AND composition_version IS NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- No version column: a revision is immutable (title/body/source never UPDATEd; a change is a new row).
-- Service invariants (ERD 4.10): AI_GENERATED has ai_job_id, the other types have none; COMPOSED rows
-- belong to onboarding result documents only, the other types to product texts only; revision_no is
-- MAX+1 computed under the document row lock; confirmed_at never changes once set.

ALTER TABLE content_document
    ADD CONSTRAINT fk_content_document_current_revision FOREIGN KEY (content_document_id, current_revision_id)
        REFERENCES content_revision (content_document_id, content_revision_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_content_document_confirmed_revision FOREIGN KEY (content_document_id, confirmed_revision_id)
        REFERENCES content_revision (content_document_id, content_revision_id) ON DELETE RESTRICT ON UPDATE RESTRICT;

CREATE TABLE onboarding_checkpoint (
    onboarding_checkpoint_id BIGINT      NOT NULL AUTO_INCREMENT,
    creator_profile_id       BIGINT      NOT NULL,
    stage_key                VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sort_order               TINYINT     NOT NULL,
    sections                 JSON        NULL,
    input_hash               CHAR(64)    CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL,
    signature_version        INT         NOT NULL DEFAULT 1,
    built_at                 DATETIME(6) NULL DEFAULT NULL,
    accepted_at              DATETIME(6) NULL DEFAULT NULL,
    accepted_revision_id     BIGINT      NULL DEFAULT NULL,
    version                  BIGINT      NOT NULL DEFAULT 0,
    created_at               DATETIME(6) NOT NULL,
    updated_at               DATETIME(6) NOT NULL,
    PRIMARY KEY (onboarding_checkpoint_id),
    -- Left prefix (creator_profile_id) also covers the profile FK index.
    CONSTRAINT uq_onboarding_checkpoint_profile_stage UNIQUE (creator_profile_id, stage_key),
    CONSTRAINT uq_onboarding_checkpoint_profile_order UNIQUE (creator_profile_id, sort_order),
    INDEX ix_onboarding_checkpoint_accepted_revision (accepted_revision_id),
    CONSTRAINT fk_onboarding_checkpoint_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_onboarding_checkpoint_accepted_revision FOREIGN KEY (accepted_revision_id)
        REFERENCES content_revision (content_revision_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_onboarding_checkpoint_stage CHECK (stage_key IN ('ABOUT', 'START', 'BRAND', 'PRODUCTS', 'DESIGN')),
    CONSTRAINT ck_onboarding_checkpoint_order CHECK (sort_order BETWEEN 0 AND 4),
    CONSTRAINT ck_onboarding_checkpoint_signature_version CHECK (signature_version >= 1),
    CONSTRAINT ck_onboarding_checkpoint_built CHECK (
        (sections IS NULL AND input_hash IS NULL AND built_at IS NULL)
        OR (sections IS NOT NULL AND input_hash IS NOT NULL AND built_at IS NOT NULL)),
    CONSTRAINT ck_onboarding_checkpoint_accepted CHECK (accepted_at IS NULL OR built_at IS NOT NULL),
    CONSTRAINT ck_onboarding_checkpoint_version CHECK (version >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- Service invariants (not SQL CHECKs, ERD 4.26): accepted_at IS NOT NULL ⇔ accepted_revision_id IS NOT
-- NULL; the accepted revision belongs to this stage's CHECKPOINT_* document; stage_key ↔ sort_order fixed
-- mapping (ABOUT 0 … DESIGN 4); sections is the checkpoint-v1 JSON array validated by the service.
-- NOT_BUILT/STALE/READY/ACCEPTED/NEEDS_RECHECK and completion are derived, never stored.
