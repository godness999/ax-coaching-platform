-- ERD 4.9 content_document.work_project_id (B-part Writing 1st unit W1, API.md B13.3, ERD-49/50/52).
-- Links a product description document to the work draft (work_project, V6) it belongs to: at most one
-- document per work draft (UNIQUE), so two drafts of the same product never share a text.
--
-- Prerequisites already on develop: work_project (V6), content_document (V7). V1~V7 are not modified.
-- Existing rows (onboarding result documents, result_source NOT NULL) keep their values and get NULL:
-- no work ID is assigned, no row is deleted or updated, and their version is unchanged.
-- One ALTER statement, so MySQL applies the column, the unique index and the FK atomically (a failure
-- leaves the V7 table as it was). The UNIQUE index (NULLs repeat) also serves as the FK index (ERD 6.1).
-- RESTRICT like every FK (ERD 6.1, 6.4): a work draft that has a document cannot be deleted (there is no
-- delete feature; ERD-52).
--
-- No CHECK is added. The rules that involve this FK column are service invariants (ERD 2.2, 4.9):
-- work_project_id NOT NULL ⇒ document_type = PRODUCT_DESCRIPTION, result_source NULL, product_id NOT NULL
-- (the work draft's product at creation), funding_plan_id NULL; result_source NOT NULL ⇒ work_project_id NULL.
ALTER TABLE content_document
    ADD COLUMN work_project_id BIGINT NULL DEFAULT NULL AFTER funding_plan_id,
    ADD CONSTRAINT uq_content_document_work_project UNIQUE (work_project_id),
    ADD CONSTRAINT fk_content_document_work_project FOREIGN KEY (work_project_id)
        REFERENCES work_project (work_project_id) ON DELETE RESTRICT ON UPDATE RESTRICT;
