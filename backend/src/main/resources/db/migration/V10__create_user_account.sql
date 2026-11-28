-- Apply after the team's V9. Keep every existing primary key and foreign key.
ALTER TABLE creator_profile
    DROP CHECK ck_creator_profile_singleton,
    MODIFY COLUMN creator_profile_id BIGINT NOT NULL AUTO_INCREMENT;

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
