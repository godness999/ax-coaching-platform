package com.axcoaching.backend.migration;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.coaching.service.ContentReviewSnapshot;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.IsolatedMysqlServerConfiguration;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import com.axcoaching.backend.writing.service.ProductDescriptionInputs;
import com.axcoaching.backend.writing.service.ProductDescriptionSnapshot;
import java.io.File;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTH-2-1: 기존 V9 업무 자료가 있는 전용 스키마에서 Flyway V10~V12(계정 전환)를 적용하고 자료 보존·소유권·서버 호환을
 * 확인한다. 실제 개발 DB의 마이그레이션이나 기존 자료의 계정 귀속을 뜻하지 않는다.
 *
 * <p>대상: {@code AUTH_UPGRADE_TEST_DB_URL}이 정확히 {@code jdbc:mysql://127.0.0.1:<port>/}{@value #SCHEMA}일 때만 실행한다(없으면
 * 건너뜀). 계정은 격리 시험 계정({@code TEST_DB_USERNAME}/{@code TEST_DB_PASSWORD}, {@code *_test})이며 일반 격리 시험의
 * 허용 목록({@code IsolatedMysqlInitializer})은 넓히지 않는다. 이 시험은 지우거나 초기화하지 않는다(clean·repair·DROP 없음).
 *
 * <p>스키마는 한 번만 쓸 수 있으므로 상태를 보고 이어 간다: (A) 빈 스키마 → V1~V9 → (B) V9·업무 행 없음 → 시드·사전 검사·
 * 이상 자료 탐지를 롤백되는 트랜잭션에서 먼저 확인한 뒤 시드를 커밋하고 사전 검사를 다시 실행, 마이그레이션 전 스냅샷을
 * {@code build/auth-upgrade}에 저장 → (C) V10~V12 → (D) 보존·제약·신규 설치 비교 → (E) 별도 JVM 서버(워커 끔, mock)로 기동·
 * 신규 가입·분리·재기동 검증. (B)·(C)를 이미 지난 스키마에서는 저장한 스냅샷으로 (D)·(E)만 다시 실행한다(V10~V12를 다시
 * 적용하지 않는다). 각 실행이 어느 단계부터 시작했는지 출력한다.
 */
@Tag("mysql")
class FlywayV12UpgradeMysqlTest {
    static final String SCHEMA = "ax_coaching_auth_upgrade_test";
    /** AUTH-1-2A-R1에서 V1~V12를 신규 설치한 기준 스키마(읽기 전용 비교). */
    private static final String REFERENCE = "ax_coaching_auth_isolated_test";
    private static final List<String> V9_TABLES = List.of("creator_profile", "onboarding_progress", "story_answer",
            "product", "ai_job", "choice_item", "choice_candidate", "product_image", "product_image_original",
            "work_project", "content_document", "content_revision", "onboarding_checkpoint", "content_review",
            "content_review_suggestion");
    private static final Path PREFLIGHT = Path.of("..", "docs", "verification", "auth-upgrade", "v9-to-v12-preflight.sql");
    private static final String T0 = "2026-11-20 01:00:00.123456";
    private static final String T1 = "2026-11-21 02:00:00.234567";
    private static final String T2 = "2026-11-22 03:00:00.345678";
    private static final String BODY = "첫 문장. 두 번째 문장. 세 번째 문장.";
    private static final String APPLIED_BODY = "고친 첫 문장. 두 번째 문장. 세 번째 문장.";
    private static final String PASSWORD = "upgrade-test-password";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private String url;
    private String user;
    private String password;
    private final List<String> phases = new ArrayList<>();

    @Test
    void v10ToV12KeepV9RowsOwnershipAndServerCompatibility() throws Exception {
        url = System.getenv("AUTH_UPGRADE_TEST_DB_URL");
        Assumptions.assumeTrue(url != null && !url.isBlank(), "AUTH_UPGRADE_TEST_DB_URL 미설정: V9 → V12 업그레이드 검증 미실행");
        user = System.getenv("TEST_DB_USERNAME");
        password = System.getenv("TEST_DB_PASSWORD");
        if (!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]{1,5}/" + SCHEMA)
                || user == null || !user.matches("[a-zA-Z0-9_]+_test") || password == null || password.isBlank()) {
            throw new IllegalStateException("AUTH_UPGRADE_TEST_DB_URL must be jdbc:mysql://127.0.0.1:<port>/" + SCHEMA
                    + " with the *_test account in TEST_DB_USERNAME/TEST_DB_PASSWORD");
        }
        try (Connection c = connect()) {
            assertThat(single(c, "SELECT DATABASE()")).isEqualTo(SCHEMA);
            assertThat(c.getCatalog()).isEqualTo(SCHEMA);
            assertThat(c.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
        }
        Path saved = Path.of("build", "auth-upgrade", SCHEMA + "-before.ser").toAbsolutePath();
        JdbcTemplate jdbc = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(url, user, password));

        // (A) 빈 스키마 → V1~V9
        if (tableCount(jdbc) == 0) {
            phases.add("A");
            MigrateResult v9 = flyway().target("9").load().migrate();
            assertThat(v9.migrationsExecuted).isEqualTo(9);
        }
        String version = flyway().load().info().current().getVersion().getVersion();

        // (B) V9 업무 행 없음 → 롤백 시험 실행 → 시드 커밋 → 사전 검사 → 스냅샷 저장
        if (version.equals("9") && businessRowCount(jdbc) == 0) {
            phases.add("B");
            Files.deleteIfExists(saved);
            dryRunSeedPreflightAndAnomalies();
            if ("true".equals(System.getenv("AUTH_UPGRADE_DRY_RUN_ONLY"))) {
                System.out.println("AUTH-2-1 dry run only: phases " + phases + "; schema left at V9 without business rows");
                return;
            }
            Seed seed = seedV9(jdbc);
            assertThat(preflight(jdbc)).as("사전 검사(커밋된 대표 자료)").isEmpty();
            Before before = capture(jdbc, seed);
            Files.createDirectories(saved.getParent());
            try (var out = new ObjectOutputStream(Files.newOutputStream(saved))) {
                out.writeObject(before);
            }
        }
        Before before;
        try (var in = new ObjectInputStream(Files.newInputStream(saved))) {
            before = (Before) in.readObject();
        }

        // (C) V10~V12
        if (flyway().load().info().current().getVersion().getVersion().equals("9")) {
            phases.add("C");
            assertThat(preflight(jdbc)).as("사전 검사(V10 직전)").isEmpty();
            // W3-1: V13 이후가 생겨도 이 시험은 V9 → V12 업그레이드만 본다.
            MigrateResult upgrade = flyway().target("12").load().migrate();
            assertThat(upgrade.migrationsExecuted).isEqualTo(3);
            assertThat(upgrade.migrations).extracting(m -> m.version).containsExactly("10", "11", "12");
        }
        assertThat(flyway().load().info().current().getVersion().getVersion()).isEqualTo("12");

        // (D) 보존·소유권·제약·신규 설치 비교
        phases.add("D");
        verifyHistory(jdbc, before);
        verifyRowsPreserved(jdbc, before, "after V10~V12");
        verifyOwnershipAndConstraints(jdbc, before);
        verifySameSchemaAsFreshInstall();

        // (E) 서버 기동·신규 가입·분리·재기동
        phases.add("E");
        verifyServer(jdbc, before);
        System.out.println("AUTH-2-1 upgrade phases run: " + phases + " (A=V1~V9, B=seed/preflight, C=V10~V12, D=verify, "
                + "E=server)");
    }

    // ==== (B) 시드 ===================================================================================================

    /** 시드 ID와 마이그레이션 전 기대값(직렬화해 재개 실행에서도 쓴다). */
    record Seed(long direction, long brandMission, long designPalette, long product, long otherProduct, long image,
                long work, long document, long r1, long r2, long r3, long review, long s1, long s2, long s3,
                long generated, long reviewJob, long pendingReview, long failedGeneration, long directionJob,
                long pendingBrandJob, long failedDesignJob, long cancelledJob, long brandResult, long designResult,
                long aboutSummary, String productKey, String workKey, String generatedKey) implements java.io.Serializable {}

    record Before(Seed seed, Map<String, List<Map<String, String>>> rows, Map<String, String> definitions,
                  List<Map<String, String>> history) implements java.io.Serializable {}

    /**
     * V9 계약 안의 대표 자료(프로필 1만 존재: V9 {@code ck_creator_profile_singleton}). 작업 입력 스냅샷은 운영 스냅샷 클래스로
     * 시드 행과 같은 값에서 만든다(형식·{@code inputHash}가 운영과 같음). 문답 작업 스냅샷은 V11이 읽는
     * {@code target.choiceItemId}를 담은 최소 형태이며 이 시험의 서버 단계는 그 스냅샷을 읽지 않는다.
     */
    private static Seed seedV9(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO creator_profile (creator_profile_id, workshop_name, creator_name, work_field, activity_years,
                    version, created_at, updated_at)
                VALUES (1, '격리 공방', '테스트 작가', '유기', 12, 3, ?, ?)""", T0, T1);
        jdbc.update("""
                INSERT INTO onboarding_progress (onboarding_progress_id, creator_profile_id, last_question_path,
                    brand_intro_seen, created_at, updated_at)
                VALUES (1, 1, '/questions/products', TRUE, ?, ?)""", T0, T1);
        String[] questions = {"ORIGIN", "PRINCIPLE", "CUSTOMER", "IMPRESSION", "MONTHLY_GOAL"};
        for (int i = 0; i < questions.length; i++) {
            if (i == 0) {
                jdbc.update("""
                        INSERT INTO story_answer (creator_profile_id, question_key, sort_order, answer_text, summary_text,
                            summarized_at, version, created_at, updated_at)
                        VALUES (1, ?, ?, '처음 두드린 날의 기억이에요', '두드림의 기억', ?, 2, ?, ?)""", questions[i], i, T1, T0, T1);
            } else {
                jdbc.update("""
                        INSERT INTO story_answer (creator_profile_id, question_key, sort_order, version, created_at, updated_at)
                        VALUES (1, ?, ?, 0, ?, ?)""", questions[i], i, T0, T0);
            }
        }
        Map<String, Long> items = new HashMap<>();
        String[][] groups = {{"DIRECTION", "DIRECTION"},
                {"BRAND", "BRAND_MISSION", "BRAND_ESSENCE", "BRAND_STORY", "BRAND_TARGET", "BRAND_POSITIONING", "BRAND_VOICE",
                        "BRAND_VISUAL"},
                {"DESIGN", "DESIGN_PALETTE", "DESIGN_TYPOGRAPHY", "DESIGN_LOGO", "DESIGN_FORMAT", "DESIGN_STYLE"}};
        for (String[] group : groups) {
            for (int i = 1; i < group.length; i++) {
                items.put(group[i], insert(jdbc, """
                        INSERT INTO choice_item (creator_profile_id, item_group, item_key, sort_order, version, created_at,
                            updated_at)
                        VALUES (1, ?, ?, ?, 0, ?, ?)""", group[0], group[i], i - 1, T0, T0));
            }
        }
        long direction = items.get("DIRECTION");
        long directionJob = job(jdbc, null, "ONBOARDING_DIRECTION", "SUCCEEDED", choiceSnapshot("ONBOARDING_DIRECTION",
                direction, "DIRECTION"), null);
        long[] candidates = new long[3];
        for (int i = 0; i < 3; i++) {
            candidates[i] = insert(jdbc, """
                    INSERT INTO choice_candidate (choice_item_id, generation_no, candidate_no, title, summary, original_text,
                        ai_job_id, created_at)
                    VALUES (?, 1, ?, ?, '요약', ?, ?, ?)""", direction, i, "방향 " + (i + 1), "방향 원문 " + (i + 1), directionJob, T1);
        }
        jdbc.update("""
                UPDATE choice_item SET current_generation_no = 1, basis_hash = REPEAT('f', 64), selected_candidate_id = ?,
                    approved_at = ?, version = 4, updated_at = ? WHERE choice_item_id = ?""", candidates[1], T2, T2, direction);
        long brandMission = items.get("BRAND_MISSION");
        long pendingBrandJob = job(jdbc, null, "BRAND_LAYER", "PENDING", choiceSnapshot("BRAND_LAYER", brandMission,
                "BRAND_MISSION"), null);
        jdbc.update("UPDATE choice_item SET pending_ai_job_id = ?, version = 1, updated_at = ? WHERE choice_item_id = ?",
                pendingBrandJob, T2, brandMission);
        long designPalette = items.get("DESIGN_PALETTE");
        long failedDesignJob = job(jdbc, null, "DESIGN_ITEM", "FAILED", choiceSnapshot("DESIGN_ITEM", designPalette,
                "DESIGN_PALETTE"), null);
        long cancelledJob = job(jdbc, null, "ONBOARDING_DIRECTION", "CANCELLED", choiceSnapshot("ONBOARDING_DIRECTION",
                direction, "DIRECTION"), null);

        // 확정 결과물: 브랜드 문서·디자인 시스템·정리 확인(ABOUT)
        long brandDoc = resultDocument(jdbc, "BRAND_DOCUMENT", "BRAND_DOCUMENT");
        long brandResult = composed(jdbc, brandDoc, "브랜드 문서", "손으로 두드려 오래 쓰는 그릇을 만듭니다.");
        long designDoc = resultDocument(jdbc, "DESIGN_ASSET", "DESIGN_SYSTEM");
        long designResult = composed(jdbc, designDoc, "디자인 시스템", "{\"palette\":[\"#8a6d3b\"]}");
        long aboutDoc = resultDocument(jdbc, "STAGE_SUMMARY", "CHECKPOINT_ABOUT");
        long aboutSummary = composed(jdbc, aboutDoc, "작가 소개 정리", "격리 공방의 테스트 작가");
        String[] stages = {"ABOUT", "START", "BRAND", "PRODUCTS", "DESIGN"};
        for (int i = 0; i < stages.length; i++) {
            if (i == 0) {
                jdbc.update("""
                        INSERT INTO onboarding_checkpoint (creator_profile_id, stage_key, sort_order, sections, input_hash,
                            built_at, accepted_at, accepted_revision_id, version, created_at, updated_at)
                        VALUES (1, ?, ?, '{"items":[]}', REPEAT('a', 64), ?, ?, ?, 2, ?, ?)""",
                        stages[i], i, T1, T2, aboutSummary, T0, T2);
            } else {
                jdbc.update("""
                        INSERT INTO onboarding_checkpoint (creator_profile_id, stage_key, sort_order, version, created_at,
                            updated_at)
                        VALUES (1, ?, ?, 0, ?, ?)""", stages[i], i, T0, T0);
            }
        }

        // 상품·사진·제작 작업
        String productKey = UUID.randomUUID().toString();
        long product = insert(jdbc, """
                INSERT INTO product (creator_profile_id, name, material, price, production_method, creation_idempotency_key,
                    creation_request_hash, created_at, updated_at)
                VALUES (1, '유기 그릇', '놋쇠', 38000, '방짜', ?, REPEAT('a', 64), ?, ?)""", productKey, T0, T0);
        long otherProduct = insert(jdbc, """
                INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, creation_request_hash,
                    created_at, updated_at)
                VALUES (1, '유기 수저', '놋쇠', 21000, ?, REPEAT('b', 64), ?, ?)""", UUID.randomUUID().toString(), T0, T0);
        long image = insert(jdbc, """
                INSERT INTO product_image (product_id, storage_key, original_filename, content_type, byte_size, sort_order,
                    cut_code, creation_idempotency_key, creation_request_hash, created_at, updated_at)
                VALUES (?, 'upgrade/current.png', 'current.png', 'image/png', 123, 0, 'FRONT', ?, REPEAT('c', 64), ?, ?)""",
                product, UUID.randomUUID().toString(), T1, T1);
        jdbc.update("""
                INSERT INTO product_image_original (product_image_id, storage_key, original_filename, content_type, byte_size,
                    uploaded_at, created_at)
                VALUES (?, 'upgrade/previous.png', 'previous.png', 'image/png', 231, ?, ?)""", image, T0, T1);
        String workKey = UUID.randomUUID().toString();
        long work = insert(jdbc, """
                INSERT INTO work_project (creator_profile_id, work_type, title, product_id, context, concept, step,
                    creation_idempotency_key, creation_request_hash, version, created_at, updated_at)
                VALUES (1, 'DETAIL_PAGE', '유기 그릇 상세페이지', ?, '손으로 두드린 결', '사용 장면 중심', 5, ?, REPEAT('d', 64),
                    2, ?, ?)""", product, workKey, T0, T1);

        // W1 상품 소개글: AI 초안 r1 → 직접 수정 r2(확정) → 검토 제안 반영 r3(현재)
        long document = insert(jdbc, """
                INSERT INTO content_document (creator_profile_id, product_id, work_project_id, document_type, created_at,
                    updated_at)
                VALUES (1, ?, ?, 'PRODUCT_DESCRIPTION', ?, ?)""", product, work, T0, T0);
        ProductDescriptionInputs inputs = inputs(product, work, brandResult);
        String generatedKey = UUID.randomUUID().toString();
        long generated = job(jdbc, product, "PRODUCT_DESCRIPTION", "SUCCEEDED", generationSnapshot(document, work, product,
                0, null, inputs), generatedKey);
        long r1 = insert(jdbc, """
                INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, ai_job_id, created_at)
                VALUES (?, 1, '유기 그릇', 'AI가 쓴 초안입니다.', 'AI_GENERATED', ?, ?)""", document, generated, T1);
        long r2 = insert(jdbc, """
                INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, confirmed_at,
                    created_at)
                VALUES (?, 2, '유기 그릇', ?, 'MANUAL_EDIT', ?, ?)""", document, BODY, T2, T1);
        long failedGeneration = job(jdbc, product, "PRODUCT_DESCRIPTION", "FAILED", generationSnapshot(document, work, product,
                2, r2, inputs), null);
        long reviewJob = job(jdbc, product, "CONTENT_REVIEW", "SUCCEEDED", reviewSnapshot(document, work, product, 3, r2,
                inputs), null);
        long pendingReview = job(jdbc, product, "CONTENT_REVIEW", "PENDING", reviewSnapshot(document, work, product, 3, r2,
                inputs), null);
        long review = insert(jdbc, """
                INSERT INTO content_review (content_revision_id, ai_job_id, summary, missing_information, facts_to_verify,
                    created_at)
                VALUES (?, ?, '공백과 문장을 다듬을 수 있어요.', '크기 정보', '수상 이력', ?)""", r2, reviewJob, T2);
        long r3 = insert(jdbc, """
                INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, created_at)
                VALUES (?, 3, '유기 그릇', ?, 'REVIEW_APPLIED', ?)""", document, APPLIED_BODY, T2);
        long s1 = suggestion(jdbc, review, 1, "첫 문장.", "고친 첫 문장.", 0, "APPLIED", r3, 1);
        long s2 = suggestion(jdbc, review, 2, "두 번째 문장.", "고친 두 번째 문장.", 6, "DEFERRED", null, 1);
        long s3 = suggestion(jdbc, review, 3, "세 번째 문장.", "고친 세 번째 문장.", 15, "PENDING", null, 0);
        jdbc.update("""
                UPDATE content_document SET current_revision_id = ?, confirmed_revision_id = ?, version = 4, updated_at = ?
                WHERE content_document_id = ?""", r3, r2, T2, document);
        return new Seed(direction, brandMission, designPalette, product, otherProduct, image, work, document, r1, r2, r3,
                review, s1, s2, s3, generated, reviewJob, pendingReview, failedGeneration, directionJob, pendingBrandJob,
                failedDesignJob, cancelledJob, brandResult, designResult, aboutSummary, productKey, workKey, generatedKey);
    }

    private static long resultDocument(JdbcTemplate jdbc, String type, String source) {
        return insert(jdbc, """
                INSERT INTO content_document (creator_profile_id, document_type, result_source, created_at, updated_at)
                VALUES (1, ?, ?, ?, ?)""", type, source, T0, T0);
    }

    /** 확정된 결합 결과 버전 1을 넣고 문서 포인터를 그 버전으로 옮긴다. */
    private static long composed(JdbcTemplate jdbc, long document, String title, String body) {
        long revision = insert(jdbc, """
                INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, composition_version,
                    confirmed_at, created_at)
                VALUES (?, 1, ?, ?, 'COMPOSED', 'composition-v1', ?, ?)""", document, title, body, T1, T1);
        jdbc.update("""
                UPDATE content_document SET current_revision_id = ?, confirmed_revision_id = ?, version = 1, updated_at = ?
                WHERE content_document_id = ?""", revision, revision, T1, document);
        return revision;
    }

    private static long suggestion(JdbcTemplate jdbc, long review, int sequence, String original, String replacement,
                                   int start, String decision, Long applied, long version) {
        return insert(jdbc, """
                INSERT INTO content_review_suggestion (content_review_id, sequence_no, original_text, reason, replacement_text,
                    start_offset, end_offset, decision, applied_revision_id, decided_at, version, created_at, updated_at)
                VALUES (?, ?, ?, '문장을 다듬어 주세요.', ?, ?, ?, ?, ?, ?, ?, ?, ?)""", review, sequence, original, replacement,
                start, start + original.length(), decision, applied, decision.equals("PENDING") ? null : T2, version, T2, T2);
    }

    /** V9 {@code ai_job}(소유자 컬럼 없음). 상태별 CHECK(종료 시각·취소 요청 시각)를 지킨다. */
    private static long job(JdbcTemplate jdbc, Long product, String purpose, String status, String snapshot, String key) {
        boolean terminal = !status.equals("PENDING") && !status.equals("RUNNING");
        return insert(jdbc, """
                INSERT INTO ai_job (product_id, purpose, idempotency_key, request_hash, input_snapshot, prompt_version, provider,
                    model_name, status, started_at, finished_at, cancel_requested_at, error_code, input_tokens, output_tokens,
                    version, created_at, updated_at)
                VALUES (?, ?, ?, REPEAT('e', 64), ?, 'template-v1', 'mock', 'depth-template-v1', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                product, purpose, key == null ? UUID.randomUUID().toString() : key, snapshot, status,
                status.equals("PENDING") ? null : T1, terminal ? T2 : null, status.equals("CANCELLED") ? T2 : null,
                status.equals("FAILED") ? "PROVIDER_TIMEOUT" : null, status.equals("SUCCEEDED") ? 29 : null,
                status.equals("SUCCEEDED") ? 31 : null, terminal ? 2 : 0, T1, terminal ? T2 : T1);
    }

    private static String choiceSnapshot(String purpose, long item, String key) {
        return "{\"schemaVersion\":1,\"purpose\":\"" + purpose + "\",\"target\":{\"choiceItemId\":\"" + item
                + "\",\"itemKey\":\"" + key + "\",\"expectedItemVersion\":\"0\"}}";
    }

    /** 시드 행과 같은 값의 출처(상품 v0·프로필 v3·작업 v2·확정 브랜드 문서). */
    private static ProductDescriptionInputs inputs(long product, long work, long brandResult) {
        Map<String, Object> productValues = new LinkedHashMap<>();
        productValues.put("name", "유기 그릇");
        productValues.put("material", "놋쇠");
        productValues.put("sizeDescription", null);
        productValues.put("price", "38000");
        productValues.put("productionMethod", "방짜");
        productValues.put("description", null);
        Map<String, Object> profileValues = new LinkedHashMap<>();
        profileValues.put("workshopName", "격리 공방");
        profileValues.put("creatorName", "테스트 작가");
        profileValues.put("workField", "유기");
        profileValues.put("representativeWorks", null);
        profileValues.put("productionMethod", null);
        profileValues.put("region", null);
        profileValues.put("activityYears", 12);
        Map<String, Object> workValues = new LinkedHashMap<>();
        workValues.put("workType", "DETAIL_PAGE");
        workValues.put("title", "유기 그릇 상세페이지");
        workValues.put("context", "손으로 두드린 결");
        workValues.put("concept", "사용 장면 중심");
        return new ProductDescriptionInputs(new ProductDescriptionInputs.Source(product, 0, productValues),
                new ProductDescriptionInputs.Source(1, 3, profileValues), new ProductDescriptionInputs.Source(work, 2, workValues),
                new ProductDescriptionInputs.BrandResult(brandResult, 1, "손으로 두드려 오래 쓰는 그릇을 만듭니다."));
    }

    private static String generationSnapshot(long document, long work, long product, long version, Long current,
                                             ProductDescriptionInputs inputs) {
        String json = new ProductDescriptionSnapshot(new ProductDescriptionSnapshot.Target(document, work, product, version,
                current), inputs, inputs.inputHash()).write();
        ProductDescriptionSnapshot.parse(json);   // 운영 파서로 형식·해시 확인
        return json;
    }

    private static String reviewSnapshot(long document, long work, long product, long version, long revision,
                                         ProductDescriptionInputs inputs) {
        String json = new ContentReviewSnapshot(new ContentReviewSnapshot.Target(document, work, product, version, revision),
                new ContentReviewSnapshot.Text(revision, 2, RevisionSourceType.MANUAL_EDIT, "유기 그릇", BODY), inputs,
                inputs.inputHash()).canonicalJson();
        ContentReviewSnapshot.parse(json);
        return json;
    }

    // ==== (B) 롤백 시험 실행·사전 검사 ===================================================================================

    /**
     * 같은 연결의 트랜잭션 하나에서 시드 → 사전 검사(문제 0행) → 이상 자료 세 가지를 심어 사전 검사가 찾는지 확인 → 롤백.
     * 커밋되는 것은 없다. 이상 자료: (1) 없는 선택 항목을 가리키는 문답 작업(P1, V11 guard도 실패시킬 자료), (2) 상품은
     * 다른데 스냅샷은 같은 문서를 가리키는 검토 작업(P2, V11은 상품 근거만 보므로 못 찾는 자료), (3) AI 초안을 반영 버전으로
     * 가리키는 APPLIED 제안(P4).
     */
    private void dryRunSeedPreflightAndAnomalies() throws Exception {
        try (Connection raw = connect()) {
            var single = new SingleConnectionDataSource(raw, true);
            var jdbc = new JdbcTemplate(single);
            var tx = new TransactionTemplate(new DataSourceTransactionManager(single));
            tx.executeWithoutResult(status -> {
                try {
                    Seed seed = seedV9(jdbc);
                    assertThat(preflight(jdbc)).as("사전 검사(롤백 시험)").isEmpty();
                    long orphan = job(jdbc, null, "ONBOARDING_DIRECTION", "FAILED",
                            choiceSnapshot("ONBOARDING_DIRECTION", 987_654_321L, "DIRECTION"), null);
                    long mismatched = job(jdbc, seed.otherProduct(), "CONTENT_REVIEW", "PENDING",
                            reviewSnapshot(seed.document(), seed.work(), seed.product(), 3, seed.r2(),
                                    inputs(seed.product(), seed.work(), seed.brandResult())), null);
                    jdbc.update("UPDATE content_review_suggestion SET applied_revision_id = ? WHERE content_review_suggestion_id = ?",
                            seed.r1(), seed.s1());
                    Map<String, List<String>> found = preflight(jdbc);
                    assertThat(found.get("P1")).as("P1: 근거 없는 작업").anyMatch(item -> item.startsWith(orphan + " "));
                    assertThat(found.get("P1")).as("V11 근거로는 상품 불일치 검토 작업을 못 찾는다")
                            .noneMatch(item -> item.startsWith(mismatched + " "));
                    assertThat(found.get("P2")).as("P2: CONTENT_REVIEW 교차 확인").anyMatch(item -> item.startsWith(mismatched + " "));
                    assertThat(found.get("P4")).as("P4: 반영 버전 불일치").anyMatch(item -> item.startsWith(seed.s1() + " "));
                    assertThat(found.keySet()).as("심은 이상 자료만 잡는다").containsExactly("P1", "P2", "P4");
                    System.out.println("AUTH-2-1 preflight detected planted anomalies (rolled back): " + found);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                } finally {
                    status.setRollbackOnly();
                }
            });
        }
        try (Connection c = connect()) {
            assertThat(businessRowCount(new JdbcTemplate(new SingleConnectionDataSource(c, true)))).as("롤백 뒤 업무 행").isZero();
        }
    }

    /** 사전 검사 파일의 문장을 차례로 실행해 검사 ID → "항목 ID + 공백 + 설명" 목록을 돌려준다(문제 없으면 빈 맵). */
    private static Map<String, List<String>> preflight(JdbcTemplate jdbc) {
        Map<String, List<String>> found = new TreeMap<>();
        for (String statement : preflightStatements()) {
            for (Map<String, Object> row : jdbc.queryForList(statement)) {
                found.computeIfAbsent(String.valueOf(row.get("check_id")), k -> new ArrayList<>())
                        .add(row.get("item") + " " + row.get("detail"));
            }
        }
        return found;
    }

    static List<String> preflightStatements() {
        try {
            String text = Files.readAllLines(PREFLIGHT, StandardCharsets.UTF_8).stream()
                    .filter(line -> !line.strip().startsWith("--")).collect(Collectors.joining("\n"));
            List<String> statements = Arrays.stream(text.split(";")).map(String::strip).filter(s -> !s.isEmpty()).toList();
            assertThat(statements).allMatch(s -> s.regionMatches(true, 0, "SELECT", 0, 6) || s.regionMatches(true, 0, "WITH", 0, 4))
                    .as("사전 검사는 SELECT만").hasSize(7);
            return statements;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ==== (B)·(D) 스냅샷 =================================================================================================

    private static Before capture(JdbcTemplate jdbc, Seed seed) {
        Map<String, String> definitions = new LinkedHashMap<>();
        for (String table : V9_TABLES) {
            definitions.put(table, jdbc.queryForObject("SHOW CREATE TABLE " + table, (rs, n) -> rs.getString(2)));
        }
        return new Before(seed, rows(jdbc), definitions, history(jdbc));
    }

    /** 모든 V9 테이블의 모든 행·컬럼(문자열, PK 순). */
    private static Map<String, List<Map<String, String>>> rows(JdbcTemplate jdbc) {
        Map<String, List<Map<String, String>>> rows = new LinkedHashMap<>();
        for (String table : V9_TABLES) {
            rows.put(table, jdbc.query("SELECT * FROM " + table + " ORDER BY 1", (rs, n) -> {
                Map<String, String> row = new LinkedHashMap<>();
                for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) {
                    row.put(rs.getMetaData().getColumnLabel(i), rs.getString(i));
                }
                return row;
            }));
        }
        return rows;
    }

    private static List<Map<String, String>> history(JdbcTemplate jdbc) {
        return jdbc.query("SELECT installed_rank, version, script, checksum, CAST(success AS CHAR) AS success "
                + "FROM flyway_schema_history ORDER BY installed_rank", (rs, n) -> {
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 1; i <= 5; i++) row.put(rs.getMetaData().getColumnLabel(i), rs.getString(i));
            return row;
        });
    }

    // ==== (D) 검증 ======================================================================================================

    private void verifyHistory(JdbcTemplate jdbc, Before before) {
        List<Map<String, String>> history = history(jdbc);
        assertThat(before.history()).hasSize(9);
        assertThat(history).hasSize(12);
        assertThat(history.subList(0, 9)).as("V1~V9 이력·체크섬 보존").isEqualTo(before.history());
        assertThat(history.subList(9, 12)).extracting(row -> row.get("version") + ":" + row.get("success"))
                .containsExactly("10:1", "11:1", "12:1");
        Flyway flyway = flyway().load();
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
        assertThat(flyway.info().pending()).isEmpty();
    }

    /**
     * 원래 행(PK 기준)이 모두 그대로인지 본다. 의도한 차이는 V11이 더한 {@code ai_job.creator_profile_id} 한 컬럼뿐이다.
     * 서버 단계에서 새 계정이 만든 행은 원래 PK 밖이라 비교 대상이 아니다(별도로 확인).
     */
    private static void verifyRowsPreserved(JdbcTemplate jdbc, Before before, String when) {
        Map<String, List<Map<String, String>>> now = rows(jdbc);
        for (String table : V9_TABLES) {
            List<Map<String, String>> expected = before.rows().get(table);
            Map<String, Map<String, String>> byKey = new LinkedHashMap<>();
            for (Map<String, String> row : now.get(table)) {
                Map<String, String> copy = new LinkedHashMap<>(row);
                if (table.equals("ai_job")) copy.remove("creator_profile_id");
                byKey.put(copy.values().iterator().next(), copy);
            }
            for (Map<String, String> row : expected) {
                String key = row.values().iterator().next();
                assertThat(byKey.get(key)).as(when + ": " + table + " " + key).isEqualTo(row);
            }
        }
        assertThat(before.rows().values().stream().mapToInt(List::size).sum()).as("비교한 원래 행 수").isGreaterThan(40);
    }

    private static void verifyOwnershipAndConstraints(JdbcTemplate jdbc, Before before) {
        Seed s = before.seed();
        // V11: 정상 작업 모두 근거로 찾은 소유자(V9에서는 프로필 1뿐)를 받는다.
        String originalJobs = before.rows().get("ai_job").stream().map(row -> row.get("ai_job_id"))
                .collect(Collectors.joining(","));
        assertThat(jdbc.queryForList("SELECT CONCAT(ai_job_id, ':', COALESCE(creator_profile_id, 'NULL')) FROM ai_job "
                + "WHERE ai_job_id IN (" + originalJobs + ") ORDER BY ai_job_id", String.class))
                .as("원래 작업(재개 실행이면 새 계정 작업은 제외)").hasSize(before.rows().get("ai_job").size())
                .allMatch(row -> row.endsWith(":1"));
        // CONTENT_REVIEW 교차 확인: 상품·스냅샷 문서·저장된 검토의 원문 문서 소유자가 작업 소유자와 같다.
        assertThat(jdbc.queryForList("""
                SELECT j.ai_job_id FROM ai_job j
                JOIN product p ON p.product_id = j.product_id
                JOIN content_document d
                    ON CAST(d.content_document_id AS CHAR) = JSON_UNQUOTE(JSON_EXTRACT(j.input_snapshot, '$.target.contentDocumentId'))
                LEFT JOIN content_review r ON r.ai_job_id = j.ai_job_id
                LEFT JOIN content_revision rr ON rr.content_revision_id = r.content_revision_id
                LEFT JOIN content_document rd ON rd.content_document_id = rr.content_document_id
                WHERE j.purpose = 'CONTENT_REVIEW' AND j.creator_profile_id = p.creator_profile_id
                  AND j.creator_profile_id = d.creator_profile_id
                  AND (r.content_review_id IS NULL OR rd.creator_profile_id = j.creator_profile_id)
                ORDER BY j.ai_job_id""", Long.class)).containsExactly(s.reviewJob(), s.pendingReview());
        // V10: 계정은 자동으로 생기지 않고, 기존 프로필 ID와 AUTO_INCREMENT·싱글턴 CHECK 제거
        // 마이그레이션은 계정을 만들지 않는다. 있다면 이 시험의 서버 단계가 만든 시험 계정(upgrade- 접두어)뿐이다(재개 실행).
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_account WHERE login_id NOT LIKE 'upgrade-%'", Long.class))
                .as("기존 프로필에 자동 계정 없음").isZero();
        assertThat(jdbc.queryForList("SELECT creator_profile_id FROM creator_profile WHERE creator_profile_id = 1", Long.class))
                .containsExactly(1L);
        assertThat(jdbc.queryForObject("SELECT EXTRA FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = 'creator_profile' AND COLUMN_NAME = 'creator_profile_id'", String.class)).contains("auto_increment");
        // V12
        assertThat(jdbc.queryForObject("SELECT IS_NULLABLE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = 'ai_job' AND COLUMN_NAME = 'creator_profile_id'", String.class)).isEqualTo("NO");
        assertThat(uniqueColumns(jdbc, "ai_job", "uq_ai_job_idempotency_key")).isEqualTo("creator_profile_id,idempotency_key");
        assertThat(uniqueColumns(jdbc, "product", "uq_product_creation_idempotency_key"))
                .isEqualTo("creator_profile_id,creation_idempotency_key");
        assertThat(uniqueColumns(jdbc, "work_project", "uq_work_project_creation_idempotency_key"))
                .isEqualTo("creator_profile_id,creation_idempotency_key");
        assertThat(uniqueColumns(jdbc, "product_image", "uq_product_image_creation_idempotency_key"))
                .isEqualTo("product_id,creation_idempotency_key");
        assertThat(jdbc.queryForObject("SELECT CONCAT(REFERENCED_TABLE_NAME, ' ', UPDATE_RULE, '/', DELETE_RULE) FROM "
                + "information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() "
                + "AND CONSTRAINT_NAME = 'fk_ai_job_creator_profile'", String.class)).isEqualTo("creator_profile RESTRICT/RESTRICT");
        assertThat(jdbc.queryForList("SELECT gate_id FROM ai_job_acceptance_gate", Long.class)).containsExactly(1L);
        // 기존 FK·CHECK: V10이 지운 싱글턴 CHECK 두 개 외에는 모두 남아 있다.
        List<String> checks = jdbc.queryForList("SELECT CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND CONSTRAINT_TYPE = 'CHECK'", String.class);
        for (String definition : before.definitions().values()) {
            for (String line : definition.split("\n")) {
                String name = constraintName(line, "CHECK");
                if (name != null && !name.equals("ck_creator_profile_singleton") && !name.equals("ck_onboarding_progress_singleton")) {
                    assertThat(checks).as("CHECK " + name).contains(name);
                }
                String fk = constraintName(line, "FOREIGN KEY");
                if (fk != null) {
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS "
                            + "WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME = ?", Long.class, fk)).as("FK " + fk).isOne();
                }
            }
        }
        assertThat(checks).doesNotContain("ck_creator_profile_singleton", "ck_onboarding_progress_singleton");
    }

    private static String constraintName(String line, String kind) {
        String trimmed = line.strip();
        if (!trimmed.startsWith("CONSTRAINT `") || !trimmed.contains(" " + kind)) return null;
        return trimmed.substring("CONSTRAINT `".length(), trimmed.indexOf('`', "CONSTRAINT `".length()));
    }

    private static String uniqueColumns(JdbcTemplate jdbc, String table, String index) {
        return String.join(",", jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.STATISTICS WHERE "
                + "TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ? AND NON_UNIQUE = 0 ORDER BY SEQ_IN_INDEX",
                String.class, table, index));
    }

    /** 신규 설치(V1~V12, 기준 스키마)와 업그레이드의 테이블·컬럼·인덱스·CHECK·FK가 같다(읽기 전용). */
    private void verifySameSchemaAsFreshInstall() throws SQLException {
        try (Connection c = connect()) {
            assertThat(FlywayEmptySchemaServerMysqlTest.tables(c, SCHEMA)).isEqualTo(FlywayEmptySchemaServerMysqlTest.tables(c, REFERENCE));
            assertThat(FlywayEmptySchemaServerMysqlTest.columns(c, SCHEMA)).isEqualTo(FlywayEmptySchemaServerMysqlTest.columns(c, REFERENCE));
            assertThat(FlywayEmptySchemaServerMysqlTest.indexes(c, SCHEMA)).isEqualTo(FlywayEmptySchemaServerMysqlTest.indexes(c, REFERENCE));
            Map<String, String> upgradedChecks = FlywayEmptySchemaServerMysqlTest.checks(c, SCHEMA);
            Map<String, String> freshChecks = FlywayEmptySchemaServerMysqlTest.checks(c, REFERENCE);
            assertThat(upgradedChecks.keySet()).isEqualTo(freshChecks.keySet());
            // MySQL은 CHECK의 문자열 리터럴을 처음 CREATE 때 연결 문자 집합(_utf8mb4)으로, 테이블을 다시 만든 뒤(ALTER TABLE)에는
            // 열 문자 집합(_ascii)으로 적는다. 같은 V 파일이라도 그 테이블이 재구성됐는지에 따라 표시만 다르므로(기준 스키마의
            // content_review_suggestion은 W2 반영 시험의 CHECK 재추가로 재구성됨), 리터럴 문자 집합 표시만 지우고 비교한다.
            assertThat(normalizedChecks(upgradedChecks)).as("CHECK 의미(리터럴 문자 집합 표시 제외)")
                    .isEqualTo(normalizedChecks(freshChecks));
            List<String> introducerOnly = new ArrayList<>();
            upgradedChecks.forEach((name, clause) -> {
                if (!clause.equals(freshChecks.get(name))) introducerOnly.add(name);
            });
            System.out.println("AUTH-2-1 CHECK clauses differing only by literal charset introducer: " + introducerOnly);
            assertThat(FlywayEmptySchemaServerMysqlTest.foreignKeys(c, SCHEMA))
                    .isEqualTo(FlywayEmptySchemaServerMysqlTest.foreignKeys(c, REFERENCE));
            assertThat(FlywayEmptySchemaServerMysqlTest.constraintTypes(c, SCHEMA))
                    .isEqualTo(FlywayEmptySchemaServerMysqlTest.constraintTypes(c, REFERENCE));
        }
    }

    static Map<String, String> normalizedChecks(Map<String, String> checks) {
        Map<String, String> normalized = new TreeMap<>();
        checks.forEach((name, clause) -> normalized.put(name, clause.replaceAll("_(?:utf8mb4|ascii)(?=\\\\?')", "")));
        return normalized;
    }

    // ==== (E) 서버 ======================================================================================================

    private void verifyServer(JdbcTemplate jdbc, Before before) throws Exception {
        Seed s = before.seed();
        Path home = Files.createTempDirectory(Path.of("build", "tmp").toAbsolutePath(), "auth-upgrade-server-");
        Files.createDirectory(home.resolve("work"));
        String config = IsolatedMysqlServerConfiguration.copyTo(home);
        List<Map<String, String>> historyBefore = history(jdbc);
        Process server = null;
        try {
            int port = freePort();
            server = start(home, config, port);
            assertThat(history(jdbc)).as("기동은 마이그레이션을 더 적용하지 않는다").isEqualTo(historyBefore);
            verifyRowsPreserved(jdbc, before, "after first server start");

            // 기존 프로필 1의 자료: 이 시험 스키마에서만 명시적으로 붙인 시험 계정으로 읽는다(실제 귀속 정책이 아님).
            List<String> existingOwner = jdbc.queryForList("SELECT login_id FROM user_account WHERE creator_profile_id = 1",
                    String.class);
            String ownerLogin;
            if (existingOwner.isEmpty()) {
                ownerLogin = "upgrade-owner-" + Long.toString(System.nanoTime() % 1_000_000L, 36);
                jdbc.update("INSERT INTO user_account (login_id, password_hash, creator_profile_id, created_at, updated_at) "
                        + "VALUES (?, ?, 1, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", ownerLogin,
                        new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2).encode(PASSWORD));
            } else {
                ownerLogin = existingOwner.getFirst();   // 재개 실행: 앞선 서버 단계가 붙인 시험 계정
                assertThat(ownerLogin).startsWith("upgrade-owner-");
            }
            AuthHttpSession owner = AuthHttpSession.login(port, ownerLogin, PASSWORD);
            assertThat(owner.profileId()).isEqualTo(1L);
            JsonNode document = ok(owner.send(get(port, "/api/documents/" + s.document())));
            assertThat(document.at("/document/currentRevisionId").asString()).isEqualTo(Long.toString(s.r3()));
            assertThat(document.at("/document/confirmedRevisionId").asString()).isEqualTo(Long.toString(s.r2()));
            assertThat(document.at("/currentRevision/sourceType").asString()).isEqualTo("REVIEW_APPLIED");
            assertThat(document.at("/currentRevision/body").asString()).isEqualTo(APPLIED_BODY);
            assertThat(document.at("/confirmedRevision/body").asString()).isEqualTo(BODY);
            JsonNode revisions = ok(owner.send(get(port, "/api/documents/" + s.document() + "/revisions")));
            assertThat(revisions.path("items")).hasSize(3);
            JsonNode review = ok(owner.send(get(port, "/api/reviews/" + s.review())));
            assertThat(review.at("/review/summary").asString()).isEqualTo("공백과 문장을 다듬을 수 있어요.");
            assertThat(review.path("suggestions")).extracting(node -> node.path("decision").asString())
                    .containsExactly("APPLIED", "DEFERRED", "PENDING");
            assertThat(review.at("/suggestions/0/appliedRevisionId").asString()).isEqualTo(Long.toString(s.r3()));
            JsonNode reviewJob = ok(owner.send(get(port, "/api/ai-jobs/" + s.reviewJob())));
            assertThat(reviewJob.path("status").asString()).isEqualTo("SUCCEEDED");
            assertThat(reviewJob.at("/result/resourceIds/contentReviewId").asString()).isEqualTo(Long.toString(s.review()));
            assertThat(owner.send(get(port, "/api/results")).statusCode()).isEqualTo(200);

            // 신규 가입: 별도 프로필·문답 기본 행, 기존 자료는 보이지 않고 멱등 키 범위는 프로필별
            String newLogin = "upgrade-new-" + Long.toString(System.nanoTime() % 1_000_000L, 36);
            long maxProfileBefore = jdbc.queryForObject("SELECT MAX(creator_profile_id) FROM creator_profile", Long.class);
            AuthHttpSession anonymous = AuthHttpSession.anonymous(port);
            HttpResponse<String> signup = anonymous.send(json(port, "POST", "/api/auth/signup", null,
                    "{\"loginId\":\"" + newLogin + "\",\"password\":\"" + PASSWORD + "\",\"passwordConfirmation\":\""
                            + PASSWORD + "\"}"));
            assertThat(signup.statusCode()).as(signup.body()).isEqualTo(201);
            AuthHttpSession member = AuthHttpSession.login(port, newLogin, PASSWORD);
            long newProfile = member.profileId();
            assertThat(newProfile).as("AUTO_INCREMENT: 기존 최대 ID 다음").isEqualTo(maxProfileBefore + 1);
            for (String table : List.of("onboarding_progress", "story_answer", "choice_item", "onboarding_checkpoint")) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE creator_profile_id = ?", Long.class,
                        newProfile)).as(table + " of the new profile")
                        .isEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE creator_profile_id = 1", Long.class));
            }
            assertThat(member.send(get(port, "/api/onboarding")).statusCode()).isEqualTo(200);
            assertThat(ok(member.send(get(port, "/api/work-projects"))).toString())
                    .doesNotContain("\"workProjectId\":\"" + s.work() + "\"").doesNotContain("유기 그릇 상세페이지");
            for (String path : List.of("/api/documents/" + s.document(), "/api/documents/" + s.document() + "/reviews",
                    "/api/reviews/" + s.review(), "/api/ai-jobs/" + s.reviewJob(), "/api/ai-jobs/" + s.generated())) {
                assertThat(member.send(get(port, path)).statusCode()).as(path).isEqualTo(404);
            }
            JsonNode results = ok(member.send(get(port, "/api/results")));
            assertThat(results.toString()).doesNotContain(Long.toString(s.brandResult()) + "\"")
                    .doesNotContain("손으로 두드려 오래 쓰는 그릇을 만듭니다.");

            JsonNode product = ok(member.send(json(port, "POST", "/api/products", s.productKey(),
                    "{\"name\":\"새 계정 그릇\",\"material\":\"놋쇠\",\"price\":\"10000\"}")));
            long newProductId = Long.parseLong(product.path("productId").asString());
            JsonNode work = ok(member.send(json(port, "POST", "/api/work-projects", s.workKey(),
                    "{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + newProductId + "\",\"title\":\"새 계정 상세페이지\"}")));
            String workId = work.path("workProjectId").asString();
            ok(member.send(json(port, "PATCH", "/api/work-projects/" + workId, null, "{\"expectedVersion\":\""
                    + work.path("version").asString() + "\",\"context\":\"새 결\",\"concept\":\"새 장면\",\"step\":3}")));
            String newDocument = ok(member.send(json(port, "POST", "/api/work-projects/" + workId + "/document", null, null)))
                    .at("/document/contentDocumentId").asString();
            JsonNode accepted = ok(member.send(json(port, "POST", "/api/documents/" + newDocument + "/generations",
                    s.generatedKey(), "{\"expectedVersion\":\"0\"}")));
            assertThat(accepted.path("replayed").asBoolean()).as("다른 프로필의 같은 키는 재생이 아니다").isFalse();
            long newJob = Long.parseLong(accepted.path("aiJobId").asString());
            assertThat(newJob).isNotEqualTo(s.generated());
            assertThat(jdbc.queryForList("SELECT CONCAT(creator_profile_id, ':', ai_job_id) FROM ai_job WHERE idempotency_key = ? "
                    + "ORDER BY creator_profile_id", String.class, s.generatedKey()))
                    .contains("1:" + s.generated(), newProfile + ":" + newJob);
            for (String[] keyed : List.of(new String[] {"ai_job", "idempotency_key", s.generatedKey()},
                    new String[] {"product", "creation_idempotency_key", s.productKey()},
                    new String[] {"work_project", "creation_idempotency_key", s.workKey()})) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) = COUNT(DISTINCT creator_profile_id) AND SUM(creator_profile_id = 1) = 1 "
                        + "AND SUM(creator_profile_id = ?) = 1 FROM " + keyed[0] + " WHERE " + keyed[1] + " = ?", Long.class,
                        newProfile, keyed[2])).as(keyed[0] + ": 같은 키가 프로필마다 한 행").isOne();
            }
            assertThat(newProductId).isGreaterThan(s.otherProduct());
            verifyRowsPreserved(jdbc, before, "after signup and new-account writes");

            // 재기동: 이력·원래 행 불변, 명시적 Flyway validate·migrate 0건
            stop(server);
            server = start(home, config, freePort());
            assertThat(history(jdbc)).isEqualTo(historyBefore);
            Flyway flyway = flyway().load();
            assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            verifyRowsPreserved(jdbc, before, "after restart");
            System.out.printf("AUTH-2-1 server: owner profile 1 read W1/W2 rows; new profile %d separated; product/work/job "
                    + "keys reused across profiles; restart applied 0 migrations%n", newProfile);
        } finally {
            if (server != null) stop(server);
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    /** 운영 main 클래스만으로 별도 JVM을 띄운다(격리 설정, mock, 워커·복구 끔: 오래된 PENDING 작업을 닫지 않는다). */
    private Process start(Path home, String config, int port) throws Exception {
        List<String> classpath = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .map(entry -> entry.replace('\\', '/').replaceAll("/+", "/"))
                .filter(entry -> !entry.endsWith("classes/java/test") && !entry.endsWith("resources/test")
                        && !entry.contains("/build/classes/java/test/") && !entry.contains("gradle-worker"))
                .toList();
        Path argfile = home.resolve("classpath.args");
        Files.writeString(argfile, "-cp \"" + String.join(File.pathSeparator, classpath) + "\"\n", StandardCharsets.UTF_8);
        ProcessBuilder builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "@" + argfile, "com.axcoaching.backend.BackendApplication", "--server.address=127.0.0.1",
                "--server.port=" + port, "--ai.provider=mock", "--ai.worker-enabled=false", config,
                "--spring.main.banner-mode=off")
                .directory(home.resolve("work").toFile()).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(home.resolve("server.log").toFile()));
        IsolatedMysqlServerConfiguration.configureEnvironment(builder, SCHEMA, url, user, password);
        Process process = builder.start();
        HttpClient client = HttpClient.newHttpClient();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
        while (System.nanoTime() < deadline) {
            assertThat(process.isAlive()).as("server exited; see " + home.resolve("server.log")).isTrue();
            try {
                // 인증 체인이 /actuator/health를 401로 막으므로 공개 CSRF 조회로 준비를 본다(인증 세션으로 쓰지 않음).
                if (client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/csrf"))
                        .timeout(Duration.ofSeconds(2)).build(), HttpResponse.BodyHandlers.ofString()).statusCode() == 200) {
                    return process;
                }
            } catch (IOException notYet) {
                // still starting
            }
            TimeUnit.MILLISECONDS.sleep(250);
        }
        throw new AssertionError("server did not start within 120 s; see " + home.resolve("server.log"));
    }

    private static void stop(Process server) throws InterruptedException {
        server.destroy();
        if (!server.waitFor(20, TimeUnit.SECONDS)) server.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
    }

    private static HttpRequest get(int port, String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(30)).GET().build();
    }

    private static HttpRequest json(int port, String method, String path, String key, String body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) builder.header("Content-Type", "application/json");
        if (key != null) builder.header("Idempotency-Key", key);
        return builder.build();
    }

    private static JsonNode ok(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.request().method() + " " + response.request().uri() + " → "
                + response.body()).isBetween(200, 299);
        return JSON.readTree(response.body()).path("data");
    }

    // ==== 공통 ======================================================================================================

    private org.flywaydb.core.api.configuration.FluentConfiguration flyway() {
        return Flyway.configure().dataSource(url, user, password).locations("classpath:db/migration")
                .defaultSchema(SCHEMA).schemas(SCHEMA).cleanDisabled(true).baselineOnMigrate(false).createSchemas(false);
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    private static String single(Connection c, String sql) throws SQLException {
        try (Statement statement = c.createStatement(); var rs = statement.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            return rs.getString(1);
        }
    }

    private static long tableCount(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()", Long.class);
    }

    /** V9 업무 테이블의 행 합계(재개 판단용). */
    private static long businessRowCount(JdbcTemplate jdbc) {
        long total = 0;
        for (String table : V9_TABLES) total += jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return total;
    }

    private static long insert(JdbcTemplate jdbc, String sql, Object... values) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }
}
