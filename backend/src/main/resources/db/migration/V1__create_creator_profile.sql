-- ERD 4.1 creator_profile (DEPTH 1st connection, unit 1: D-PF-01, D-PF-02).
-- Single creator/workshop profile, not a user account. No FK, extra UNIQUE or INDEX (ERD 4.1, 6.1).
-- The ID=1 row is NOT inserted here: the re-runnable server-start initializer adds it only when
-- missing and never overwrites existing input (API 9.1, ERD 4.1). Read/write APIs never create it.
-- region_code: the DB CHECK is the ERD range A-Z; the narrower API allow-list (map tiles A-Q)
-- is a service rule (API 6.2 "A~Z 중 서버 목록") and is intentionally not encoded here.
-- Timestamps are UTC, set by the server (no DB DEFAULT, ERD 2.1).
CREATE TABLE creator_profile (
    creator_profile_id   BIGINT       NOT NULL,
    creator_name         VARCHAR(100) NULL DEFAULT NULL,
    work_field           VARCHAR(200) NULL DEFAULT NULL,
    representative_works TEXT         NULL,
    production_method    TEXT         NULL,
    workshop_name        VARCHAR(150) NULL DEFAULT NULL,
    activity_years       SMALLINT     NULL DEFAULT NULL,
    region               VARCHAR(150) NULL DEFAULT NULL,
    region_code          CHAR(1) CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL,
    reference_link       VARCHAR(500) NULL DEFAULT NULL,
    career_description   TEXT         NULL,
    introduction         TEXT         NULL,
    version              BIGINT       NOT NULL DEFAULT 0,
    created_at           DATETIME(6)  NOT NULL,
    updated_at           DATETIME(6)  NOT NULL,
    PRIMARY KEY (creator_profile_id),
    CONSTRAINT ck_creator_profile_singleton CHECK (creator_profile_id = 1),
    CONSTRAINT ck_creator_profile_activity_years
        CHECK (activity_years IS NULL OR activity_years BETWEEN 1 AND 99),
    CONSTRAINT ck_creator_profile_region_code
        CHECK (region_code IS NULL OR region_code BETWEEN 'A' AND 'Z'),
    CONSTRAINT ck_creator_profile_version CHECK (version >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
