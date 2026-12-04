package com.axcoaching.backend.migration;

import static com.axcoaching.backend.support.ReviewMysqlFixtures.STAMP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** 별도 전용 스키마에서 V8까지 저장한 업무 행과 참조를 V9 전후에 비교한다. */
@Tag("mysql")
class FlywayV9UpgradeMysqlTest {
    private static final String SCHEMA = "ax_coaching_flyway_upgrade_test";
    // 이전 신규 설치 검증으로 V1~V8을 받은 스키마. 신규 설치 테스트의 대상이 바뀌어도 이 이름은 고정한다.
    private static final String V8_INSTALLED_SCHEMA = "ax_coaching_flyway_empty_test";
    private static final List<String> V8_TABLES = List.of("creator_profile", "onboarding_progress", "story_answer",
            "product", "ai_job", "choice_item", "choice_candidate", "product_image", "product_image_original",
            "work_project", "content_document", "content_revision", "onboarding_checkpoint");

    /** 전용 업그레이드 스키마 또는 이전 설치 검증이 끝난 V8 스키마에만 적용한다. */
    @Test
    void v9PreservesExistingV8SchemaAndBusinessRows() throws Exception {
        String url = System.getenv("V8_UPGRADE_TEST_DB_URL");
        assumeTrue(url != null && !url.isBlank(), "V8_UPGRADE_TEST_DB_URL 미설정: 독립 V8 → V9 검증 미실행");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        IsolatedMysqlInitializer.validateTarget(System.getenv("TEST_DB_URL"), user, password);
        if (!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]{1,5}/("
                + SCHEMA + "|" + V8_INSTALLED_SCHEMA + ")")) {
            throw new IllegalStateException("V8_UPGRADE_TEST_DB_URL은 로컬 전용 V9 업그레이드 스키마여야 한다");
        }
        String target = url.substring(url.lastIndexOf('/') + 1);
        try (var connection = DriverManager.getConnection(url, user, password)) {
            verifyTarget(connection, target);
        } catch (SQLException failure) {
            throw new IllegalStateException("독립 업그레이드 스키마에 연결할 수 없어 마이그레이션을 시작하지 않았다");
        }

        var v8 = flyway(url, user, password, target).target("8").load();
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        if (SCHEMA.equals(target)) {
            assertThat(v8.migrate().migrationsExecuted).isEqualTo(8);
            seedV8Data(jdbc);
        }
        assertThat(v8.info().current().getVersion().getVersion()).isEqualTo("8");
        assertThat(v8.info().applied()).extracting(migration -> migration.getVersion().getVersion())
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8");
        if (V8_INSTALLED_SCHEMA.equals(target)) {
            supplementMissingImageFixture(jdbc);
        }
        var before = snapshotRows(jdbc);
        var definitions = snapshotDefinitions(jdbc);
        var previousHistory = history(jdbc);
        assertThat(previousHistory).hasSize(8);
        assertThat(previousHistory).allSatisfy(row -> assertThat(row).containsEntry("success", "1"));
        for (String table : List.of("creator_profile", "onboarding_progress", "story_answer", "product",
                "product_image", "product_image_original", "ai_job", "work_project", "content_document", "content_revision")) {
            assertThat(before.get(table)).as(table).isNotEmpty();
        }
        assertThat(jdbc.queryForList("SELECT DISTINCT source_type FROM content_revision", String.class))
                .contains("AI_GENERATED", "MANUAL_EDIT");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM content_document d
                  JOIN content_revision current_text ON current_text.content_revision_id = d.current_revision_id
                  JOIN content_revision confirmed_text ON confirmed_text.content_revision_id = d.confirmed_revision_id
                WHERE d.work_project_id IS NOT NULL AND d.version > 0 AND confirmed_text.confirmed_at IS NOT NULL
                """, Long.class)).isPositive();

        var v9 = flyway(url, user, password, target).load();
        assertThat(v9.migrate().migrationsExecuted).isOne();
        assertThat(v9.validateWithResult().validationSuccessful).isTrue();
        assertThat(v9.info().pending()).isEmpty();
        var upgradedHistory = history(jdbc);
        assertThat(upgradedHistory).hasSize(9);
        assertThat(upgradedHistory.subList(0, 8)).isEqualTo(previousHistory);
        assertThat(upgradedHistory.get(8)).containsEntry("version", "9").containsEntry("success", "1");
        assertThat(snapshotRows(jdbc)).isEqualTo(before);
        assertThat(snapshotDefinitions(jdbc)).isEqualTo(definitions);
        assertThat(jdbc.queryForList("""
                SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME IN ('content_review', 'content_review_suggestion')
                """, String.class)).containsExactlyInAnyOrder("content_review", "content_review_suggestion");
    }

    /** 연결 정보를 확인하고, 대상에 맞는 빈 스키마 또는 기존 V8 테이블만 받는다. */
    private static void verifyTarget(Connection connection, String target) throws SQLException {
        assertThat(connection.getCatalog()).isEqualTo(target);
        assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
        try (var statement = connection.createStatement();
             var rs = statement.executeQuery("""
                     SELECT DATABASE(), @@SESSION.foreign_key_checks,
                         (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE())
                     """)) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo(target);
            assertThat(rs.getInt(2)).isOne();
            assertThat(rs.getLong(3)).isEqualTo(SCHEMA.equals(target) ? 0 : V8_TABLES.size() + 1);
        }
    }

    /** 기본 이력 기능만 사용하며 스키마 생성·clean·baseline은 끈다. */
    private static FluentConfiguration flyway(String url, String user, String password, String target) {
        return Flyway.configure().dataSource(url, user, password).locations("classpath:db/migration")
                .defaultSchema(target).schemas(target).cleanDisabled(true).baselineOnMigrate(false).createSchemas(false);
    }

    /** 현재 글은 MANUAL_EDIT, 확정본은 AI_GENERATED인 V8 문서와 기존 업무 자료를 마련한다. */
    private static void seedV8Data(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO creator_profile (creator_profile_id, creator_name, workshop_name, version, created_at, updated_at)
                VALUES (1, '테스트 작가', '격리 공방', 3, ?, ?)
                """, STAMP, STAMP);
        jdbc.update("""
                INSERT INTO onboarding_progress (onboarding_progress_id, creator_profile_id, last_question_path,
                    brand_intro_seen, created_at, updated_at)
                VALUES (1, 1, '/questions/story', TRUE, ?, ?)
                """, STAMP, STAMP);
        jdbc.update("""
                INSERT INTO story_answer (creator_profile_id, question_key, sort_order, answer_text, version,
                    created_at, updated_at)
                VALUES (1, 'ORIGIN', 0, '유기 제작 이야기', 2, ?, ?)
                """, STAMP, STAMP);
        var fixtures = new ReviewMysqlFixtures(jdbc);
        var writing = fixtures.document();
        addPhotoFixture(jdbc, writing.productId());
        long job = fixtures.legacyJob(writing.productId(), "PRODUCT_DESCRIPTION");   // V8: 소유자 컬럼 없음
        long first = fixtures.insert("""
                INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type,
                    ai_job_id, confirmed_at, created_at)
                VALUES (?, 1, '확정 제목', '확정 본문', 'AI_GENERATED', ?, ?, ?)
                """, writing.documentId(), job, "2026-11-30 04:00:01.234567", STAMP);
        long current = fixtures.revision(writing.documentId(), 2, "MANUAL_EDIT");
        jdbc.update("""
                UPDATE content_document SET current_revision_id = ?, confirmed_revision_id = ?, version = 3
                WHERE content_document_id = ?
                """, current, first, writing.documentId());
    }

    /** 기존 W1 설치 회귀에 사진 기록이 없으면 사진이 없는 상품에만 합성 메타데이터를 추가한다. */
    private static void supplementMissingImageFixture(JdbcTemplate jdbc) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM product_image_original", Long.class) > 0) return;
        long product = jdbc.queryForObject("""
                SELECT d.product_id FROM content_document d WHERE d.work_project_id IS NOT NULL
                  AND NOT EXISTS (SELECT 1 FROM product_image i WHERE i.product_id = d.product_id)
                ORDER BY d.content_document_id LIMIT 1
                """, Long.class);
        addPhotoFixture(jdbc, product);
    }

    /** 대표 사진과 대체 전 원본을 DB에만 저장한다. */
    private static void addPhotoFixture(JdbcTemplate jdbc, long product) {
        long image = new ReviewMysqlFixtures(jdbc).insert("""
                INSERT INTO product_image (product_id, storage_key, original_filename, content_type, byte_size,
                    sort_order, cut_code, created_at, updated_at)
                VALUES (?, 'w2-upgrade/current.png', 'current.png', 'image/png', 123, 0, 'FRONT', ?, ?)
                """, product, STAMP, STAMP);
        jdbc.update("""
                INSERT INTO product_image_original (product_image_id, storage_key, original_filename, content_type,
                    byte_size, uploaded_at, created_at)
                VALUES (?, 'w2-upgrade/previous.png', 'previous.png', 'image/png', 231, ?, ?)
                """, image, STAMP, STAMP);
    }

    /** PK 순서로 모든 컬럼을 읽어 값뿐 아니라 FK·포인터·시각·버전도 비교한다. */
    private static Map<String, List<Map<String, Object>>> snapshotRows(JdbcTemplate jdbc) {
        var rows = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (String table : V8_TABLES) {
            rows.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1"));
        }
        return rows;
    }

    /** 기존 테이블의 컬럼·CHECK·인덱스·FK 정의를 SHOW CREATE TABLE로 함께 비교한다. */
    private static Map<String, String> snapshotDefinitions(JdbcTemplate jdbc) {
        var ddl = new LinkedHashMap<String, String>();
        for (String table : V8_TABLES) {
            ddl.put(table, jdbc.queryForObject("SHOW CREATE TABLE " + table, (rs, row) -> rs.getString(2)));
        }
        return ddl;
    }

    /** V8 이력의 순서, 원본 스크립트, 체크섬과 성공 값을 보존하는지 읽는다. */
    private static List<Map<String, Object>> history(JdbcTemplate jdbc) {
        return jdbc.queryForList("""
                SELECT installed_rank, version, script, checksum, CAST(success AS CHAR) AS success
                FROM flyway_schema_history ORDER BY installed_rank
                """);
    }
}
