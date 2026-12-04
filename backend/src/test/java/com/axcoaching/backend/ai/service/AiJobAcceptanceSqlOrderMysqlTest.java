package com.axcoaching.backend.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationRequest;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.onboarding.service.ChoiceGenerationService;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.RecordingStatementInspector;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationCommand;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationRequest;
import com.axcoaching.backend.writing.service.ProductDescriptionGenerationService;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * W1-3-6A: the SQL Hibernate actually sends for D-CH-02 and EP-WR-05 acceptances (isolated schema, mock provider). In
 * each write transaction every statement before the gate ({@code ai_job_acceptance_gate ... for update}, V12; the
 * executor's claim takes the same row) is a locking read, and
 * the first plain read (which fixes the InnoDB REPEATABLE READ snapshot) is the idempotency-key lookup right after the
 * gate, before the limit counts and the INSERT. The W1 document check is a separate read-only transaction before them.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.axcoaching.backend.support.RecordingStatementInspector")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class AiJobAcceptanceSqlOrderMysqlTest {
    private static final String TS = "2026-11-27 00:00:00.000000";

    @Autowired JdbcTemplate jdbc;
    @Autowired ChoiceGenerationService choices;
    @Autowired ProductDescriptionGenerationService generation;
    @Autowired ProductDescriptionService documents;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach @AfterEach void resetRows() {
        RecordingStatementInspector.stop();
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void onboardingAcceptanceLocksRootThenGateBeforeItsFirstPlainRead() {
        jdbc.update("UPDATE creator_profile SET creator_name = '작가', work_field = '도자', workshop_name = '새벽공방' "
                + "WHERE creator_profile_id = 1");
        jdbc.update("UPDATE story_answer SET answer_text = '처음 배운 날의 기억이에요', version = version + 1 "
                + "WHERE question_key = 'ORIGIN'");
        long version = jdbc.queryForObject("SELECT version FROM choice_item WHERE item_key = 'DIRECTION'", Long.class);
        String key = "sql-order-key-00000001";

        RecordingStatementInspector.start();
        AiJobAcceptedResponse accepted = choices.accept(1L, new ChoiceGenerationCommand(ChoiceItemKey.DIRECTION, version, key,
                ChoiceGenerationRequest.requestHash(ChoiceItemKey.DIRECTION, version)));
        List<String> sql = RecordingStatementInspector.stop();

        assertThat(accepted.replayed()).isFalse();
        int root = index(sql, "from onboarding_progress", "for update");
        int gate = index(sql, "from ai_job_acceptance_gate", "for update");
        int firstPlain = firstPlainRead(sql);
        assertThat(root).as(String.join("\n", sql)).isZero();
        assertThat(gate).isEqualTo(1);
        assertThat(firstPlain).as("snapshot starts after the gate").isEqualTo(2);
        assertThat(sql.get(firstPlain)).contains("from ai_job").contains("idempotency_key");
        assertThat(index(sql, "count(", "from ai_job")).isGreaterThan(firstPlain);
        assertThat(index(sql, "insert into ai_job", "")).isGreaterThan(index(sql, "count(", "from ai_job"));
        assertThat(sql).noneMatch(s -> s.startsWith("update creator_profile"));
    }

    @Test void productDescriptionAcceptanceLocksWorkDocumentThenGateBeforeItsFirstPlainRead() {
        long doc = document();
        String key = "sql-order-key-00000002";

        RecordingStatementInspector.start();
        AiJobAcceptedResponse accepted = generation.accept(1L, new ProductDescriptionGenerationCommand(doc, 0, key,
                ProductDescriptionGenerationRequest.requestHash(doc, 0)));
        List<String> sql = RecordingStatementInspector.stop();

        assertThat(accepted.replayed()).isFalse();
        // statement 0 is the read-only W1 lookup (its own transaction); the write transaction starts at the work lock
        assertThat(isLocking(sql.getFirst())).as(String.join("\n", sql)).isFalse();
        assertThat(sql.getFirst()).contains("from content_document");
        int work = index(sql, "from work_project", "for share");
        int document = index(sql, "from content_document", "for update");
        int gate = index(sql, "from ai_job_acceptance_gate", "for update");
        assertThat(List.of(work, document, gate)).containsExactly(1, 2, 3);
        int firstPlain = firstPlainRead(sql.subList(1, sql.size())) + 1;
        assertThat(firstPlain).as("snapshot starts after the gate").isEqualTo(4);
        assertThat(sql.get(firstPlain)).contains("from ai_job").contains("idempotency_key");
        int count = index(sql, "count(", "from ai_job");
        assertThat(count).isGreaterThan(firstPlain);
        assertThat(index(sql, "insert into ai_job", "")).isGreaterThan(count);
        assertThat(sql).noneMatch(s -> s.startsWith("update creator_profile") || s.startsWith("update content_document"));
    }

    private long document() {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', '놋쇠', 1000, 'sql-order-product-01', "
                + "REPEAT('a', 64), ?, ?)", TS, TS);
        long product = jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = 'sql-order-product-01'",
                Long.class);
        jdbc.update("INSERT INTO work_project (creator_profile_id, work_type, title, product_id, context, concept, step, "
                + "creation_idempotency_key, creation_request_hash, created_at, updated_at) VALUES (1, 'DETAIL_PAGE', "
                + "'유기 그릇 상세페이지', ?, '손으로 두드린 결', '사용 장면 중심', 3, 'sql-order-work-0001', REPEAT('b', 64), ?, ?)",
                product, TS, TS);
        long work = jdbc.queryForObject("SELECT work_project_id FROM work_project WHERE creation_idempotency_key = 'sql-order-work-0001'",
                Long.class);
        return Long.parseLong(documents.prepare(1L, work).document().document().contentDocumentId());
    }

    private static boolean isLocking(String sql) {
        return sql.contains("for update") || sql.contains("for share");
    }

    private static int firstPlainRead(List<String> sql) {
        for (int i = 0; i < sql.size(); i++) {
            if (sql.get(i).startsWith("select") && !isLocking(sql.get(i))) return i;
        }
        throw new AssertionError("no plain read in " + sql);
    }

    private static int index(List<String> sql, String a, String b) {
        for (int i = 0; i < sql.size(); i++) {
            if (sql.get(i).contains(a) && sql.get(i).contains(b)) return i;
        }
        throw new AssertionError("no statement with " + a + " / " + b + " in\n" + String.join("\n", sql));
    }
}
