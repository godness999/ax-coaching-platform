-- Preserve constraint names used to classify duplicate-key exceptions.
ALTER TABLE ai_job
    MODIFY COLUMN creator_profile_id BIGINT NOT NULL,
    DROP INDEX uq_ai_job_idempotency_key,
    ADD CONSTRAINT uq_ai_job_idempotency_key UNIQUE (creator_profile_id, idempotency_key),
    ADD CONSTRAINT fk_ai_job_creator_profile FOREIGN KEY (creator_profile_id)
        REFERENCES creator_profile (creator_profile_id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE product
    DROP INDEX uq_product_creation_idempotency_key,
    ADD CONSTRAINT uq_product_creation_idempotency_key UNIQUE (creator_profile_id, creation_idempotency_key);

ALTER TABLE work_project
    DROP INDEX uq_work_project_creation_idempotency_key,
    ADD CONSTRAINT uq_work_project_creation_idempotency_key UNIQUE (creator_profile_id, creation_idempotency_key);

ALTER TABLE product_image
    DROP INDEX uq_product_image_creation_idempotency_key,
    ADD CONSTRAINT uq_product_image_creation_idempotency_key UNIQUE (product_id, creation_idempotency_key);

-- Reserved for the transaction-level lock shared by all AI acceptance paths.
CREATE TABLE ai_job_acceptance_gate (
    gate_id BIGINT NOT NULL,
    PRIMARY KEY (gate_id),
    CONSTRAINT ck_ai_job_acceptance_gate_singleton CHECK (gate_id = 1)
) ENGINE = InnoDB;

INSERT INTO ai_job_acceptance_gate (gate_id) VALUES (1);
