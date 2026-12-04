-- Apply after the team's V9, with application writers stopped. MySQL commits each
-- DDL statement separately, so the foreign keys are absent until restored below.
-- MySQL rejects adding AUTO_INCREMENT while these child foreign keys reference the column.
ALTER TABLE onboarding_progress DROP FOREIGN KEY fk_onboarding_progress_profile;
ALTER TABLE story_answer DROP FOREIGN KEY fk_story_answer_profile;
ALTER TABLE product DROP FOREIGN KEY fk_product_creator_profile;
ALTER TABLE choice_item DROP FOREIGN KEY fk_choice_item_profile;
ALTER TABLE work_project DROP FOREIGN KEY fk_work_project_creator_profile;
ALTER TABLE content_document DROP FOREIGN KEY fk_content_document_profile;
ALTER TABLE onboarding_checkpoint DROP FOREIGN KEY fk_onboarding_checkpoint_profile;

ALTER TABLE creator_profile
    DROP CHECK ck_creator_profile_singleton,
    MODIFY COLUMN creator_profile_id BIGINT NOT NULL AUTO_INCREMENT;

-- Re-add with foreign_key_checks enabled so MySQL validates the existing rows.
ALTER TABLE onboarding_progress
    ADD CONSTRAINT fk_onboarding_progress_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT;
ALTER TABLE story_answer
    ADD CONSTRAINT fk_story_answer_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT;
ALTER TABLE product
    ADD CONSTRAINT fk_product_creator_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT;
ALTER TABLE choice_item
    ADD CONSTRAINT fk_choice_item_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT;
ALTER TABLE work_project
    ADD CONSTRAINT fk_work_project_creator_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT;
ALTER TABLE content_document
    ADD CONSTRAINT fk_content_document_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT;
ALTER TABLE onboarding_checkpoint
    ADD CONSTRAINT fk_onboarding_checkpoint_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE onboarding_progress
    DROP CHECK ck_onboarding_progress_singleton,
    MODIFY COLUMN onboarding_progress_id BIGINT NOT NULL AUTO_INCREMENT;

CREATE TABLE user_account (
    user_account_id BIGINT NOT NULL AUTO_INCREMENT,
    login_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    password_hash VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    creator_profile_id BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_account_id),
    CONSTRAINT uq_user_account_login_id UNIQUE (login_id),
    CONSTRAINT uq_user_account_creator_profile UNIQUE (creator_profile_id),
    CONSTRAINT fk_user_account_creator_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_user_account_login_id CHECK (REGEXP_LIKE(login_id, '^[a-z0-9_-]{4,32}$', 'c'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
