package com.axcoaching.backend.onboarding.entity;

import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/**
 * DB-free consistency between the Java codes and the CHECK lists of Flyway V4 (ERD 7). This reads the
 * SQL text only; whether MySQL accepts the DDL and enforces the CHECKs is verified by the isolated
 * MySQL tests after the prerequisite product migration is on develop.
 */
class CandidateMigrationCodesTest {
    private static final String V4 = "/db/migration/V4__create_ai_job_and_choice_items.sql";

    @Test void itemKeysMatchCheckAndFixedGroupOrder() throws IOException {
        assertThat(checkList(sql(), "ck_choice_item_key"))
                .containsExactlyElementsOf(Arrays.stream(ChoiceItemKey.values()).map(Enum::name).toList());
        assertThat(checkList(sql(), "ck_choice_item_group"))
                .containsExactlyElementsOf(Arrays.stream(ChoiceItemGroup.values()).map(Enum::name).toList());
        assertThat(Arrays.stream(ChoiceItemKey.values()).filter(k -> k.getGroup() == ChoiceItemGroup.DIRECTION))
                .extracting(ChoiceItemKey::getSortOrder).containsExactly(0);
        assertThat(Arrays.stream(ChoiceItemKey.values()).filter(k -> k.getGroup() == ChoiceItemGroup.BRAND))
                .extracting(ChoiceItemKey::getSortOrder).containsExactly(0, 1, 2, 3, 4, 5, 6);
        assertThat(Arrays.stream(ChoiceItemKey.values()).filter(k -> k.getGroup() == ChoiceItemGroup.DESIGN))
                .extracting(ChoiceItemKey::getSortOrder).containsExactly(0, 1, 2, 3, 4);
    }

    @Test void aiJobCodesMatchCheck() throws IOException {
        // V13(W3-1)이 목적 CHECK를 다시 만들었다: V4 목록 + WORK_COMPOSITION이 현재 enum과 같아야 한다.
        assertThat(checkList(sql(), "ck_ai_job_purpose"))
                .containsExactlyElementsOf(Arrays.stream(AiJobPurpose.values()).map(Enum::name)
                        .filter(name -> !name.equals("WORK_COMPOSITION")).toList());
        assertThat(checkList(read("/db/migration/V13__create_work_composition_candidate.sql"), "ck_ai_job_purpose"))
                .containsExactlyElementsOf(Arrays.stream(AiJobPurpose.values()).map(Enum::name).toList());
        assertThat(checkList(sql(), "ck_ai_job_status"))
                .containsExactlyElementsOf(Arrays.stream(AiJobStatus.values()).map(Enum::name).toList());
        assertThat(Arrays.stream(AiJobPurpose.values()).filter(AiJobPurpose::onboardingCandidates).map(Enum::name))
                .containsExactly("ONBOARDING_DIRECTION", "BRAND_LAYER", "DESIGN_ITEM");
    }

    @Test void cyclicForeignKeysAreAddedAfterBothTablesExist() throws IOException {
        String sql = sql();
        int item = sql.indexOf("CREATE TABLE choice_item");
        int candidate = sql.indexOf("CREATE TABLE choice_candidate");
        int alter = sql.indexOf("ALTER TABLE choice_item");
        assertThat(sql.indexOf("CREATE TABLE ai_job")).isLessThan(item);
        assertThat(item).isLessThan(candidate);
        assertThat(candidate).isLessThan(alter);
        String itemTable = sql.substring(item, candidate);
        assertThat(itemTable).doesNotContain("REFERENCES ai_job").doesNotContain("REFERENCES choice_candidate");
        assertThat(sql.substring(alter)).contains("fk_choice_item_pending_job", "fk_choice_item_selected_candidate",
                "FOREIGN KEY (choice_item_id, selected_candidate_id)",
                "REFERENCES choice_candidate (choice_item_id, choice_candidate_id)");
        assertThat(sql).as("no seed rows in the migration").doesNotContain("INSERT INTO");
    }

    private static String sql() throws IOException {
        return read(V4);
    }

    private static String read(String path) throws IOException {
        try (InputStream in = CandidateMigrationCodesTest.class.getResourceAsStream(path)) {
            assertThat(in).as(path).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Quoted codes of {@code CONSTRAINT <name> CHECK (... IN (...))}, in order. */
    private static List<String> checkList(String sql, String constraint) {
        Matcher block = Pattern.compile("CONSTRAINT " + constraint + " CHECK \\(\\w+ IN \\(([^)]*)\\)\\)")
                .matcher(sql);
        assertThat(block.find()).as(constraint).isTrue();
        List<String> codes = new ArrayList<>();
        Matcher code = Pattern.compile("'([A-Z_0-9]+)'").matcher(block.group(1));
        while (code.find()) codes.add(code.group(1));
        return codes;
    }
}
