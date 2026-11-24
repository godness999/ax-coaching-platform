package com.axcoaching.backend.writing.entity;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * DB-free consistency between the Java codes and Flyway V7 (ERD 4.9, 4.10, 4.26, 6.2, 7). Reads the SQL
 * text only; whether MySQL accepts the DDL, enforces the CHECKs/composite FKs and passes
 * {@code ddl-auto=validate} is verified by the isolated MySQL tests (later layer, not run here).
 */
class ResultMigrationCodesTest {
    private static final String V7 = "/db/migration/V7__create_content_documents_and_checkpoints.sql";

    @Test void documentCodesMatchChecks() throws IOException {
        String sql = sql();
        assertThat(codes(constraint(sql, "ck_content_document_type")))
                .containsExactlyElementsOf(names(DocumentType.values()));
        assertThat(codes(constraint(sql, "ck_content_document_result_source")))
                .containsExactlyElementsOf(names(ResultSource.values()));
        assertThat(codes(constraint(sql, "ck_content_revision_source_type")))
                .containsExactlyElementsOf(names(RevisionSourceType.values()));
        assertThat(codes(constraint(sql, "ck_onboarding_checkpoint_stage")))
                .containsExactlyElementsOf(names(CheckpointStage.values()));
    }

    /** Each result source appears in exactly one branch of the mapping CHECK, paired with its own type. */
    @Test void sourceTypeMappingCheckMatchesTheEnum() throws IOException {
        String body = constraint(sql(), "ck_content_document_source_type");
        String[] branches = body.split("\\n\\s+OR \\(");
        assertThat(branches).hasSize(4);
        assertThat(branches[0]).contains("result_source IS NULL")
                .contains("'PRODUCT_DESCRIPTION'", "'FUNDING_STORY'");
        for (ResultSource source : ResultSource.values()) {
            List<String> matching = Arrays.stream(branches).skip(1)
                    .filter(b -> sources(b).contains(source.name())).toList();
            assertThat(matching).as(source.name()).hasSize(1);
            assertThat(types(matching.getFirst())).as(source.name())
                    .containsExactly(source.getDocumentType().name());
        }
        // A NULL source must not satisfy a result branch: MySQL passes a CHECK that evaluates to NULL.
        for (int i = 1; i < branches.length; i++) {
            assertThat(branches[i]).as("branch " + i).contains("result_source IS NOT NULL AND");
        }
    }

    @Test void cyclicForeignKeysFollowTheErdCreationOrder() throws IOException {
        String sql = sql();
        int document = sql.indexOf("CREATE TABLE content_document");
        int revision = sql.indexOf("CREATE TABLE content_revision");
        int alter = sql.indexOf("ALTER TABLE content_document");
        int checkpoint = sql.indexOf("CREATE TABLE onboarding_checkpoint");
        assertThat(document).isNotNegative().isLessThan(revision);
        assertThat(revision).isLessThan(alter);
        assertThat(alter).isLessThan(checkpoint);
        assertThat(sql.substring(document, revision)).as("document pointers have no FK before revisions exist")
                .doesNotContain("REFERENCES content_revision").doesNotContain("REFERENCES funding_plan");
        assertThat(sql.substring(alter, checkpoint)).contains(
                "FOREIGN KEY (content_document_id, current_revision_id)",
                "FOREIGN KEY (content_document_id, confirmed_revision_id)",
                "REFERENCES content_revision (content_document_id, content_revision_id)");
        assertThat(sql.substring(revision, alter)).contains(
                "CONSTRAINT uq_content_revision_document_revision UNIQUE (content_document_id, content_revision_id)",
                "CONSTRAINT uq_content_revision_document_no UNIQUE (content_document_id, revision_no)");
        assertThat(sql.substring(document, revision)).contains(
                "CONSTRAINT uq_content_document_profile_source UNIQUE (creator_profile_id, result_source)");
        assertThat(sql.substring(checkpoint)).contains("REFERENCES content_revision (content_revision_id)");
        assertThat(sql).as("no seed rows in the migration").doesNotContain("INSERT INTO");
        assertThat(sql).as("every FK restricts").doesNotContain("CASCADE").doesNotContain("SET NULL");
    }

    @Test void stageOrderAndResultSourcesAreFixed() {
        assertThat(Arrays.stream(CheckpointStage.values()).map(CheckpointStage::getSortOrder))
                .containsExactly(0, 1, 2, 3, 4);
        assertThat(Arrays.stream(CheckpointStage.values()).map(s -> s.getResultSource().name()))
                .containsExactly("CHECKPOINT_ABOUT", "CHECKPOINT_START", "CHECKPOINT_BRAND", "CHECKPOINT_PRODUCTS",
                        "CHECKPOINT_DESIGN");
        assertThat(Arrays.stream(CheckpointStage.values()).map(s -> s.getResultSource().getDocumentType()).distinct())
                .containsExactly(DocumentType.STAGE_SUMMARY);
    }

    private static String sql() throws IOException {
        try (InputStream in = ResultMigrationCodesTest.class.getResourceAsStream(V7)) {
            assertThat(in).as(V7).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Text of {@code CONSTRAINT <name> CHECK (...)} up to the next table element or the table end. */
    private static String constraint(String sql, String name) {
        int start = sql.indexOf("CONSTRAINT " + name + " CHECK");
        assertThat(start).as(name).isNotNegative();
        int next = sql.indexOf("\n    CONSTRAINT ", start + 1);
        int end = sql.indexOf("\n) ENGINE", start);
        return sql.substring(start, next < 0 || next > end ? end : next);
    }

    private static List<String> codes(String text) {
        List<String> codes = new ArrayList<>();
        Matcher code = Pattern.compile("'([A-Z_0-9]+)'").matcher(text);
        while (code.find()) codes.add(code.group(1));
        return codes;
    }

    private static List<String> sources(String branch) {
        return column(branch, "result_source");
    }

    private static List<String> types(String branch) {
        return column(branch, "document_type");
    }

    /** Codes compared with {@code column} by {@code = '...'} or {@code IN (...)} in one branch. */
    private static List<String> column(String branch, String column) {
        List<String> found = new ArrayList<>();
        Matcher eq = Pattern.compile(column + " = '([A-Z_]+)'").matcher(branch);
        while (eq.find()) found.add(eq.group(1));
        Matcher in = Pattern.compile(column + " IN \\(([^)]*)\\)").matcher(branch);
        while (in.find()) found.addAll(codes(in.group(1)));
        return found;
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }
}
