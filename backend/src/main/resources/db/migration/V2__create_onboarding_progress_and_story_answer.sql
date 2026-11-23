-- ERD 4.22/4.23: only the independent progress/story subset of implementation unit 4.
-- The sole FK prerequisite is creator_profile (V1). No candidate/AI tables or cyclic FKs here.
-- Before first shared application, reconcile migration numbers with units 2/3 and candidate work.
-- No seed data: later server-start initialization inserts missing progress (1) / answer (5) rows
-- without overwriting input. API reads/writes must never initialize missing rows.
-- This file is not the completed unit-4 integration: root-first profile locking and atomic
-- DIRECTION invalidation must be implemented before exposing the corresponding writes.

CREATE TABLE onboarding_progress (
    onboarding_progress_id BIGINT       NOT NULL,
    creator_profile_id     BIGINT       NOT NULL,
    last_question_path     VARCHAR(300) CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL,
    about_position         VARCHAR(100) NULL DEFAULT NULL,
    start_position         VARCHAR(100) NULL DEFAULT NULL,
    brand_position         VARCHAR(100) NULL DEFAULT NULL,
    design_position        VARCHAR(100) NULL DEFAULT NULL,
    brand_intro_seen       BOOLEAN      NOT NULL DEFAULT FALSE,
    position_updated_at    DATETIME(6)  NULL DEFAULT NULL,
    created_at             DATETIME(6)  NOT NULL,
    updated_at             DATETIME(6)  NOT NULL,
    PRIMARY KEY (onboarding_progress_id),
    CONSTRAINT uq_onboarding_progress_profile UNIQUE (creator_profile_id),
    CONSTRAINT fk_onboarding_progress_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_onboarding_progress_singleton CHECK (onboarding_progress_id = 1)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE story_answer (
    story_answer_id    BIGINT       NOT NULL AUTO_INCREMENT,
    creator_profile_id BIGINT       NOT NULL,
    question_key      VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sort_order        TINYINT      NOT NULL,
    answer_text       TEXT         NULL,
    detail_text       TEXT         NULL,
    skipped           BOOLEAN      NOT NULL DEFAULT FALSE,
    summary_text      TEXT         NULL,
    summarized_at     DATETIME(6)  NULL DEFAULT NULL,
    followup_text     VARCHAR(500) NULL DEFAULT NULL,
    version           BIGINT       NOT NULL DEFAULT 0,
    created_at        DATETIME(6)  NOT NULL,
    updated_at        DATETIME(6)  NOT NULL,
    PRIMARY KEY (story_answer_id),
    CONSTRAINT uq_story_answer_profile_question UNIQUE (creator_profile_id, question_key),
    CONSTRAINT uq_story_answer_profile_order UNIQUE (creator_profile_id, sort_order),
    CONSTRAINT fk_story_answer_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_story_answer_question CHECK (
        question_key IN ('ORIGIN', 'PRINCIPLE', 'CUSTOMER', 'IMPRESSION', 'MONTHLY_GOAL')),
    CONSTRAINT ck_story_answer_order CHECK (sort_order BETWEEN 0 AND 4),
    CONSTRAINT ck_story_answer_summary CHECK (
        (summary_text IS NULL AND summarized_at IS NULL)
        OR (summary_text IS NOT NULL AND summarized_at IS NOT NULL)),
    CONSTRAINT ck_story_answer_version CHECK (version >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Both FK indexes are covered by the left prefix of the UNIQUE indexes above.
-- Service invariants (not additional SQL checks): question/order correspondence, monthly goal
-- format, supported followup questions, path/query rules, and preserving text when skipped.
