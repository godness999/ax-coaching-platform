package com.axcoaching.backend.migration;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.IsolatedMysqlServerConfiguration;
import java.io.File;
import java.io.IOException;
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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.flywaydb.core.api.output.MigrateResult;
import org.flywaydb.core.api.output.ValidateResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 독립된 빈 스키마에 Flyway V1~V12를 적용하고 A부·W1 서버 회귀와 V12 정의를 확인한다.
 *
 * <p>AUTH-2-1: 계정 전환(V10~V12) 뒤로 현행화했다. 구조 비교 기준은 V1~V12를 받은 {@value #REFERENCE}이고(V9 격리
 * 스키마는 변경 여부만 읽는다), 서버 HTTP 흐름은 시작 초기화의 프로필 1에 이 시험 스키마에서만 붙인 시험 계정의 실제
 * 세션·CSRF로 보낸다(기존 자료의 실제 계정 귀속이 아님).
 *
 * <p>Target: a dedicated, separately created schema {@value #SCHEMA} (never the development schema, never the shared
 * isolated schema). It runs only when {@code EMPTY_SCHEMA_TEST_DB_URL} names exactly
 * {@code jdbc:mysql://127.0.0.1:<port>/}{@value #SCHEMA} and is skipped otherwise; the account is the isolated one
 * ({@code TEST_DB_USERNAME}/{@code TEST_DB_PASSWORD}, {@code *_test}), granted on that schema by an administrator. The
 * schema must contain no table at all when the class starts: this test never cleans, drops, truncates or repairs, so
 * a second run needs the schema to be recreated by the administrator.
 *
 * <p>Steps (ordered, sharing one schema): (1) the application started as a separate JVM from the main classes only
 * (test classes off the classpath, isolated configuration only; mock provider, worker on for the existing
 * HTTP flow, BAZE settings blank) applies V1..V9 in order
 * with Hibernate {@code validate}; (2) the fresh schema has exactly the tables, columns, keys, CHECKs and FK rules of
 * the isolated schema that got the same files incrementally; (3) the start-up initializers created the profile ID=1
 * and the onboarding root; (4) a minimal HTTP flow over product, work draft, document, AI job (worker, mock) and the
 * W1 writes; (5) a second start and explicit Flyway calls apply nothing and validate; (6) the isolated schema's
 * migration history and row counts did not change.
 */
@Tag("mysql")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FlywayEmptySchemaServerMysqlTest {
    // 신규 설치 전용 스키마. 이전 신규 설치 스키마(ax_coaching_flyway_empty_test)는 V8 → V9 업그레이드 증거로 보존하고
    // FlywayV9UpgradeMysqlTest만 그 이름을 사용한다.
    static final String SCHEMA = "ax_coaching_flyway_fresh_test";
    private static final String ISOLATED = "ax_coaching_isolated_test";
    /** V1~V12 신규 설치 기준(AUTH-1-2A-R1). 읽기만 한다. */
    private static final String REFERENCE = "ax_coaching_auth_isolated_test";
    private static final String PASSWORD = "fresh-schema-test-password";
    private static final List<String> MIGRATIONS = List.of(
            "V1__create_creator_profile.sql",
            "V2__create_onboarding_progress_and_story_answer.sql",
            "V3__create_product.sql",
            "V4__create_ai_job_and_choice_items.sql",
            "V5__create_product_images.sql",
            "V6__create_work_project.sql",
            "V7__create_content_documents_and_checkpoints.sql",
            "V8__add_work_project_to_content_document.sql",
            "V9__create_content_reviews.sql",
            "V10__create_user_account.sql",
            "V11__backfill_ai_job_creator_profile.sql",
            "V12__enforce_ai_ownership_and_scope_idempotency.sql",
            "V13__create_work_composition_candidate.sql");
    private static final long WAIT_SECONDS = 60;

    private static String url;
    private static String user;
    private static String password;
    private static Path home;
    private static String isolatedConfig;
    private static Process server;
    private static int port;
    private static List<Map<String, Object>> firstHistory;
    private static Map<String, Long> isolatedRowsBefore;
    private static List<Map<String, Object>> isolatedHistoryBefore;
    private static long documentId;
    private static long profileVersionAfterFlow;
    /** 현재 서버 프로세스의 로그인 세션(세션은 프로세스마다 따로라 재기동하면 다시 로그인한다). */
    private static AuthHttpSession session;

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    /** 전용 계정의 로컬 스키마와 실제 catalog가 일치하고 테이블이 전혀 없을 때만 시작한다. */
    @BeforeAll static void requireEmptyDedicatedSchema() throws Exception {
        url = System.getenv("EMPTY_SCHEMA_TEST_DB_URL");
        Assumptions.assumeTrue(url != null && !url.isBlank(),
                "EMPTY_SCHEMA_TEST_DB_URL not set: empty-schema Flyway check skipped");
        user = System.getenv("TEST_DB_USERNAME");
        password = System.getenv("TEST_DB_PASSWORD");
        if (!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]{1,5}/" + SCHEMA)
                || user == null || !user.matches("[a-zA-Z0-9_]+_test") || password == null || password.isBlank()) {
            throw new IllegalStateException("EMPTY_SCHEMA_TEST_DB_URL must be jdbc:mysql://127.0.0.1:<port>/" + SCHEMA
                    + " with the *_test account in TEST_DB_USERNAME/TEST_DB_PASSWORD");
        }
        try (Connection c = connect()) {
            assertThat(single(c, "SELECT DATABASE()")).isEqualTo(SCHEMA);
            assertThat(c.getCatalog()).isEqualTo(SCHEMA);
            assertThat(c.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
            long tables = Long.parseLong(single(c, "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = '"
                    + SCHEMA + "'"));
            if (tables != 0) {
                throw new IllegalStateException(SCHEMA + " is not empty (" + tables + " tables): this test never cleans; "
                        + "ask the administrator to recreate the schema");
            }
            isolatedRowsBefore = rowCounts(c, ISOLATED);
            isolatedHistoryBefore = history(c, ISOLATED);
        }
        home = Files.createTempDirectory(Path.of("build", "tmp").toAbsolutePath(), "empty-schema-server-");
        Files.createDirectory(home.resolve("work"));
        isolatedConfig = IsolatedMysqlServerConfiguration.copyTo(home);
    }

    @AfterAll static void stop() throws Exception {
        stopServer();
        if (home != null) {
            for (int attempt = 0; attempt < 20 && Files.exists(home); attempt++) {
                try (var files = Files.walk(home)) {
                    files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(path -> path.toFile().delete());
                }
                if (Files.exists(home)) TimeUnit.MILLISECONDS.sleep(250);
            }
        }
    }

    /** 새 스키마 최초 시작은 mock·워커 비활성으로 V1~V12와 Hibernate validate를 실행한다. */
    @Test @Order(1) void firstStartAppliesV1ToV12InOrderOnTheEmptySchema() throws Exception {
        startServer(false);
        try (Connection c = connect()) {
            firstHistory = history(c, SCHEMA);
        }
        assertThat(firstHistory).hasSize(MIGRATIONS.size());
        for (int i = 0; i < MIGRATIONS.size(); i++) {
            Map<String, Object> row = firstHistory.get(i);
            assertThat(row.get("version")).as("rank " + (i + 1)).isEqualTo(String.valueOf(i + 1));
            assertThat(row.get("script")).isEqualTo(MIGRATIONS.get(i));
            assertThat(row.get("success")).isEqualTo("1");
            assertThat(row.get("checksum")).isNotNull();
        }
        // 클래스 경로의 12개 파일이 모두 적용되었고 체크섬도 일치해야 한다.
        Flyway flyway = flyway();
        assertThat(Arrays.stream(flyway.info().all()).map(info -> info.getScript()).toList()).containsExactlyElementsOf(MIGRATIONS);
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
    }

    /** 신규 설치와 V12 기준 스키마의 실제 컬럼·제약이 같고 V9·V12의 테이블과 FK도 존재하는지 확인한다. */
    @Test @Order(2) void freshSchemaEqualsTheV12ReferenceSchema() throws Exception {
        try (Connection c = connect()) {
            assertThat(tables(c, SCHEMA)).isEqualTo(tables(c, REFERENCE));
            assertThat(columns(c, SCHEMA)).isEqualTo(columns(c, REFERENCE));
            assertThat(indexes(c, SCHEMA)).isEqualTo(indexes(c, REFERENCE));
            // CHECK 리터럴의 문자 집합 표시는 테이블 재구성 여부에 따라 달라지므로 그 표시만 빼고 비교한다(AUTH-2-1).
            assertThat(FlywayV12UpgradeMysqlTest.normalizedChecks(checks(c, SCHEMA)))
                    .isEqualTo(FlywayV12UpgradeMysqlTest.normalizedChecks(checks(c, REFERENCE)));
            assertThat(foreignKeys(c, SCHEMA)).isEqualTo(foreignKeys(c, REFERENCE));
            assertThat(tables(c, SCHEMA)).contains("user_account", "ai_job_acceptance_gate");
            assertThat(foreignKeys(c, SCHEMA)).containsEntry("ai_job.fk_ai_job_creator_profile", "creator_profile RESTRICT/RESTRICT")
                    .containsEntry("user_account.fk_user_account_creator_profile", "creator_profile RESTRICT/RESTRICT");

            // The W1 tables' keys named in ERD 4.6, 4.9, 4.10 and V8
            Map<String, String> constraints = constraintTypes(c, SCHEMA);
            assertThat(constraints).containsEntry("ai_job.uq_ai_job_idempotency_key", "UNIQUE")
                    .containsEntry("content_document.uq_content_document_work_project", "UNIQUE")
                    .containsEntry("content_document.fk_content_document_work_project", "FOREIGN KEY")
                    .containsEntry("content_revision.uq_content_revision_document_no", "UNIQUE");
            assertThat(constraints.keySet()).anyMatch(name -> name.startsWith("content_revision.") && name.contains("ai_job"));
            assertThat(checks(c, SCHEMA).keySet())
                    .anyMatch(name -> name.startsWith("ai_job."))
                    .anyMatch(name -> name.startsWith("content_document."))
                    .anyMatch(name -> name.startsWith("content_revision."));
            assertThat(foreignKeys(c, SCHEMA).get("content_document.fk_content_document_work_project"))
                    .isEqualTo("work_project RESTRICT/RESTRICT");
            assertThat(tables(c, SCHEMA)).contains("content_review", "content_review_suggestion");
            assertThat(constraints).containsEntry("content_review.uq_content_review_ai_job", "UNIQUE")
                    .containsEntry("content_review_suggestion.uq_content_review_suggestion_review_no", "UNIQUE");
            assertThat(foreignKeys(c, SCHEMA))
                    .containsEntry("content_review.fk_content_review_revision", "content_revision RESTRICT/RESTRICT")
                    .containsEntry("content_review.fk_content_review_ai_job", "ai_job RESTRICT/RESTRICT")
                    .containsEntry("content_review_suggestion.fk_content_review_suggestion_review", "content_review RESTRICT/RESTRICT")
                    .containsEntry("content_review_suggestion.fk_content_review_suggestion_applied_revision", "content_revision RESTRICT/RESTRICT");
        }
    }

    /** 기존 시작 데이터는 복원되고 W1·V9 업무 테이블은 비어 있는 상태로 시작한다. */
    @Test @Order(3) void startUpInitializersCreatedOnlyTheSingletonRows() throws Exception {
        try (Connection c = connect()) {
            assertThat(single(c, "SELECT COUNT(*) FROM creator_profile")).isEqualTo("1");
            assertThat(single(c, "SELECT CONCAT(creator_profile_id, ':', version, ':', COALESCE(workshop_name, 'NULL')) "
                    + "FROM creator_profile")).isEqualTo("1:0:NULL");
            assertThat(single(c, "SELECT COUNT(*) FROM onboarding_progress")).isEqualTo("1");
            assertThat(single(c, "SELECT COUNT(*) FROM user_account")).as("마이그레이션·시작 초기화는 계정을 만들지 않는다")
                    .isEqualTo("0");
            assertThat(single(c, "SELECT GROUP_CONCAT(gate_id) FROM ai_job_acceptance_gate")).isEqualTo("1");
            for (String table : List.of("product", "work_project", "content_document", "content_revision", "ai_job",
                    "product_image", "content_review", "content_review_suggestion")) {
                assertThat(single(c, "SELECT COUNT(*) FROM " + table)).as(table).isEqualTo("0");
            }
        }
    }

    /** 기존 W1 HTTP 회귀 단계에서만 mock 워커를 켜고 생성·편집·확정을 검증한다. */
    @Test @Order(4) void minimalFlowOverHttpOnTheFreshSchema() throws Exception {
        stopServer();
        startServer(true);
        session = loginAsProfileOne(true);
        JsonNode product = data(send("POST", "/api/products", key(),
                "{\"name\":\"빈 스키마 유기 그릇\",\"material\":\"놋쇠\",\"price\":\"38000\",\"productionMethod\":\"방짜\"}", 201));
        String productId = product.get("productId").asString();
        JsonNode work = data(send("POST", "/api/work-projects", key(),
                "{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + productId + "\",\"title\":\"빈 스키마 상세페이지\"}", 201));
        String workId = work.get("workProjectId").asString();
        JsonNode moved = data(send("PATCH", "/api/work-projects/" + workId, null,
                "{\"expectedVersion\":\"" + work.get("version").asString() + "\",\"context\":\"손으로 두드린 결\","
                        + "\"concept\":\"사용 장면 중심\",\"step\":3}", 200));
        assertThat(moved.get("step").asInt()).isEqualTo(3);

        JsonNode prepared = data(send("POST", "/api/work-projects/" + workId + "/document", null, null, 201));
        documentId = Long.parseLong(prepared.get("document").get("contentDocumentId").asString());
        assertThat(prepared.get("document").get("state").asString()).isEqualTo("EMPTY");

        JsonNode accepted = data(send("POST", "/api/documents/" + documentId + "/generations", key(),
                "{\"expectedVersion\":\"0\"}", 202));
        String jobId = accepted.get("aiJobId").asString();
        JsonNode job = awaitJob(jobId);
        assertThat(job.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(job.get("purpose").asString()).isEqualTo("PRODUCT_DESCRIPTION");
        assertThat(job.get("simulated").asBoolean()).isTrue();
        JsonNode link = job.get("result");
        assertThat(link.get("type").asString()).isEqualTo("CONTENT_REVISION");
        String aiRevision = link.get("resourceIds").get("contentRevisionId").asString();

        JsonNode detail = data(send("GET", "/api/documents/" + documentId, null, null, 200));
        assertThat(detail.get("document").get("currentRevisionId").asString()).isEqualTo(aiRevision);
        assertThat(detail.get("currentRevision").get("sourceType").asString()).isEqualTo("AI_GENERATED");
        assertThat(detail.get("currentRevision").get("sourceChanged").asBoolean()).isFalse();
        assertThat(data(send("GET", link.get("url").asString(), null, null, 200)).get("contentRevisionId").asString())
                .isEqualTo(aiRevision);

        String version = detail.get("document").get("version").asString();
        JsonNode saved = data(send("POST", "/api/documents/" + documentId + "/revisions", null,
                "{\"expectedVersion\":\"" + version + "\",\"title\":\"직접 고친 제목\",\"body\":\"직접 고친 본문\"}", 201));
        String manual = saved.get("revision").get("contentRevisionId").asString();
        assertThat(saved.get("revision").get("revisionNo").asInt()).isEqualTo(2);
        JsonNode confirmed = data(send("PUT", "/api/documents/" + documentId + "/confirmation", null,
                "{\"expectedVersion\":\"" + saved.get("document").get("version").asString() + "\",\"contentRevisionId\":\""
                        + manual + "\"}", 200));
        assertThat(confirmed.get("document").get("state").asString()).isEqualTo("CONFIRMED");
        assertThat(confirmed.get("confirmedRevision").get("confirmedAt").isNull()).isFalse();

        // A part reads work on the fresh schema too
        send("GET", "/api/onboarding", null, null, 200);
        send("GET", "/api/results", null, null, 200);
        try (Connection c = connect()) {
            assertThat(single(c, "SELECT COUNT(*) FROM content_revision WHERE content_document_id = " + documentId)).isEqualTo("2");
            assertThat(single(c, "SELECT COUNT(*) FROM ai_job WHERE status = 'SUCCEEDED'")).isEqualTo("1");
            profileVersionAfterFlow = Long.parseLong(single(c, "SELECT version FROM creator_profile"));
        }
    }

    /** 워커를 끈 재시작과 명시적 migrate가 이력과 기존 데이터를 다시 쓰지 않는지 확인한다. */
    @Test @Order(5) void repeatedStartAndMigrateApplyNothingAndValidate() throws Exception {
        stopServer();
        startServer(false);
        session = loginAsProfileOne(false);
        try (Connection c = connect()) {
            assertThat(history(c, SCHEMA)).isEqualTo(firstHistory);
        }
        Flyway flyway = flyway();
        ValidateResult validation = flyway.validateWithResult();
        assertThat(validation.validationSuccessful).as(String.valueOf(validation.invalidMigrations)).isTrue();
        MigrateResult again = flyway.migrate();
        assertThat(again.migrationsExecuted).isZero();
        assertThat(flyway.info().pending()).isEmpty();
        try (Connection c = connect()) {
            assertThat(history(c, SCHEMA)).isEqualTo(firstHistory);
            assertThat(single(c, "SELECT COUNT(*) FROM creator_profile")).isEqualTo("1");
            assertThat(Long.parseLong(single(c, "SELECT version FROM creator_profile"))).isEqualTo(profileVersionAfterFlow);
            assertThat(single(c, "SELECT COUNT(*) FROM onboarding_progress")).isEqualTo("1");
        }
        JsonNode detail = data(send("GET", "/api/documents/" + documentId, null, null, 200));
        assertThat(detail.get("document").get("state").asString()).isEqualTo("CONFIRMED");
    }

    @Test @Order(6) void theIsolatedSchemaWasNotTouched() throws Exception {
        try (Connection c = connect()) {
            assertThat(history(c, ISOLATED)).isEqualTo(isolatedHistoryBefore);
            assertThat(rowCounts(c, ISOLATED)).isEqualTo(isolatedRowsBefore);
        }
    }

    // ---- server ------------------------------------------------------------------------------------------------

    /** 테스트 전용 properties만 사용하며 값은 검증한 스키마를 가리키는 자식 환경으로 전달한다. */
    private static void startServer(boolean mockWorkerEnabled) throws Exception {
        List<String> classpath = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .map(entry -> entry.replace('\\', '/').replaceAll("/+", "/"))
                .filter(entry -> !entry.endsWith("classes/java/test") && !entry.endsWith("resources/test")
                        && !entry.contains("/build/classes/java/test/") && !entry.contains("gradle-worker"))
                .toList();
        assertThat(classpath).anyMatch(entry -> entry.endsWith("classes/java/main"));
        Path argfile = home.resolve("classpath.args");
        Files.writeString(argfile, "-cp \"" + String.join(File.pathSeparator, classpath) + "\"\n", StandardCharsets.UTF_8);
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        ProcessBuilder builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "@" + argfile, "com.axcoaching.backend.BackendApplication",
                "--server.address=127.0.0.1", "--server.port=" + port, "--ai.worker-enabled=" + mockWorkerEnabled,
                isolatedConfig,
                "--spring.main.banner-mode=off")
                .directory(home.resolve("work").toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(home.resolve("server.log").toFile()));
        IsolatedMysqlServerConfiguration.configureEnvironment(builder, SCHEMA, url, user, password);
        server = builder.start();
        HttpClient client = HttpClient.newHttpClient();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
        while (System.nanoTime() < deadline) {
            assertThat(server.isAlive()).as("server exited; see " + home.resolve("server.log")).isTrue();
            try {
                // AUTH-1-2B: 인증 체인이 /actuator/health를 401로 막으므로 공개 CSRF 조회로 준비를 본다(인증 세션으로 쓰지 않음).
                HttpResponse<String> health = client.send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/api/auth/csrf")).timeout(Duration.ofSeconds(2)).build(),
                        HttpResponse.BodyHandlers.ofString());
                if (health.statusCode() == 200) return;
            } catch (IOException notYet) {
                // still starting
            }
            TimeUnit.MILLISECONDS.sleep(250);
        }
        throw new AssertionError("server did not start within 120 s");
    }

    private static void stopServer() throws InterruptedException {
        if (server == null) return;
        server.destroy();
        if (!server.waitFor(20, TimeUnit.SECONDS)) server.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        server = null;
    }

    private HttpResponse<String> send(String method, String path, String idempotencyKey, String json, int expected)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) builder.header("Content-Type", "application/json");
        if (idempotencyKey != null) builder.header("Idempotency-Key", idempotencyKey);
        HttpResponse<String> response = session.send(builder.build());
        assertThat(response.statusCode()).as(method + " " + path + " → " + response.body()).isEqualTo(expected);
        return response;
    }

    /**
     * 시작 초기화의 프로필 1에 시험 계정을 붙이고({@code create}일 때 한 번) 실제 인증 API로 로그인한다. 이 전용 신규 설치
     * 스키마에서만 하는 시험 준비이며 기존 자료의 계정 귀속 정책이 아니다.
     */
    private static AuthHttpSession loginAsProfileOne(boolean create) throws Exception {
        String loginId = "fresh-owner";
        if (create) {
            try (Connection c = connect(); var statement = c.prepareStatement("INSERT INTO user_account (login_id, "
                    + "password_hash, creator_profile_id, created_at, updated_at) VALUES (?, ?, 1, UTC_TIMESTAMP(6), "
                    + "UTC_TIMESTAMP(6))")) {
                statement.setString(1, loginId);
                statement.setString(2, new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2).encode(PASSWORD));
                statement.executeUpdate();
            }
        }
        AuthHttpSession login = AuthHttpSession.login(port, loginId, PASSWORD);
        assertThat(login.profileId()).isEqualTo(1L);
        return login;
    }

    private JsonNode awaitJob(String jobId) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (System.nanoTime() < deadline) {
            JsonNode job = data(send("GET", "/api/ai-jobs/" + jobId, null, null, 200));
            String status = job.get("status").asString();
            if (!status.equals("PENDING") && !status.equals("RUNNING")) return job;
            TimeUnit.MILLISECONDS.sleep(200);
        }
        throw new AssertionError("AI job " + jobId + " did not finish within " + WAIT_SECONDS + " s");
    }

    private static JsonNode data(HttpResponse<String> response) {
        return JSON.readTree(response.body()).get("data");
    }

    private static String key() {
        return "empty-schema-" + UUID.randomUUID();
    }

    // ---- schema reads --------------------------------------------------------------------------------------------

    private static Flyway flyway() {
        return Flyway.configure().dataSource(url, user, password).locations("classpath:db/migration")
                .cleanDisabled(true).baselineOnMigrate(false).createSchemas(false).load();
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    static String single(Connection c, String sql) throws SQLException {
        try (var statement = c.createStatement(); ResultSet rs = statement.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            return rs.getString(1);
        }
    }

    static List<Map<String, Object>> rows(Connection c, String sql) throws SQLException {
        List<Map<String, Object>> rows = new ArrayList<>();
        try (var statement = c.createStatement(); ResultSet rs = statement.executeQuery(sql)) {
            int n = rs.getMetaData().getColumnCount();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= n; i++) row.put(rs.getMetaData().getColumnLabel(i), rs.getString(i));
                rows.add(row);
            }
        }
        return rows;
    }

    static List<Map<String, Object>> history(Connection c, String schema) throws SQLException {
        return rows(c, "SELECT installed_rank, version, script, checksum, success, installed_on FROM " + schema
                + ".flyway_schema_history ORDER BY installed_rank");
    }

    static List<String> tables(Connection c, String schema) throws SQLException {
        return rows(c, "SELECT TABLE_NAME AS t FROM information_schema.TABLES WHERE TABLE_SCHEMA = '" + schema
                + "' ORDER BY TABLE_NAME").stream().map(row -> (String) row.get("t")).toList();
    }

    static Map<String, Long> rowCounts(Connection c, String schema) throws SQLException {
        Map<String, Long> counts = new TreeMap<>();
        for (String table : tables(c, schema)) {
            counts.put(table, Long.parseLong(single(c, "SELECT COUNT(*) FROM " + schema + "." + table)));
        }
        return counts;
    }

    /**
     * Columns of the tables the V files create. Flyway's own {@code flyway_schema_history} is left out: Flyway creates
     * it with the schema's default collation, which is a property of how the schema was created (the isolated schema
     * defaults to {@code utf8mb4_unicode_ci}), not of the migrations; every V-file table names its collation.
     */
    static List<Map<String, Object>> columns(Connection c, String schema) throws SQLException {
        return rows(c, "SELECT TABLE_NAME, COLUMN_NAME, ORDINAL_POSITION, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, "
                + "CHARACTER_SET_NAME, COLLATION_NAME, EXTRA FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = '" + schema
                + "' AND TABLE_NAME <> 'flyway_schema_history' ORDER BY TABLE_NAME, ORDINAL_POSITION");
    }

    static List<Map<String, Object>> indexes(Connection c, String schema) throws SQLException {
        return rows(c, "SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME FROM information_schema.STATISTICS "
                + "WHERE TABLE_SCHEMA = '" + schema + "' ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX");
    }

    static Map<String, String> constraintTypes(Connection c, String schema) throws SQLException {
        Map<String, String> types = new TreeMap<>();
        for (var row : rows(c, "SELECT TABLE_NAME, CONSTRAINT_NAME, CONSTRAINT_TYPE FROM information_schema.TABLE_CONSTRAINTS "
                + "WHERE TABLE_SCHEMA = '" + schema + "'")) {
            types.put(row.get("TABLE_NAME") + "." + row.get("CONSTRAINT_NAME"), (String) row.get("CONSTRAINT_TYPE"));
        }
        return types;
    }

    /** CHECK name → clause, the schema qualifier removed so two schemas compare. */
    static Map<String, String> checks(Connection c, String schema) throws SQLException {
        Map<String, String> checks = new TreeMap<>();
        for (var row : rows(c, "SELECT tc.TABLE_NAME, cc.CONSTRAINT_NAME, cc.CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS cc "
                + "JOIN information_schema.TABLE_CONSTRAINTS tc ON tc.CONSTRAINT_SCHEMA = cc.CONSTRAINT_SCHEMA "
                + "AND tc.CONSTRAINT_NAME = cc.CONSTRAINT_NAME AND tc.CONSTRAINT_TYPE = 'CHECK' "
                + "WHERE cc.CONSTRAINT_SCHEMA = '" + schema + "'")) {
            checks.put(row.get("TABLE_NAME") + "." + row.get("CONSTRAINT_NAME"),
                    ((String) row.get("CHECK_CLAUSE")).replace("`" + schema + "`.", ""));
        }
        return checks;
    }

    static Map<String, String> foreignKeys(Connection c, String schema) throws SQLException {
        Map<String, String> keys = new TreeMap<>();
        for (var row : rows(c, "SELECT TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME, UPDATE_RULE, DELETE_RULE "
                + "FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = '" + schema + "'")) {
            keys.put(row.get("TABLE_NAME") + "." + row.get("CONSTRAINT_NAME"),
                    row.get("REFERENCED_TABLE_NAME") + " " + row.get("UPDATE_RULE") + "/" + row.get("DELETE_RULE"));
        }
        return keys;
    }
}
