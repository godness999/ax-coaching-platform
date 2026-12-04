package com.axcoaching.backend.support;

import java.sql.DriverManager;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/**
 * Runs before datasource/Flyway/JPA construction. No schema creation, deletion, or data reset.
 *
 * <p>대상 스키마는 {@code TEST_DB_URL}의 경로에서 읽고 {@link #ALLOWED_SCHEMAS}와 정확히 같을 때만 쓴다(AUTH-1-2A-R1).
 * 기존 V9 격리 스키마와 인증 통합용 V12 격리 스키마를 모두 지원하며, 어느 쪽을 쓸지는 실행 환경의 URL이 정한다.
 * 공용 설정 파일에는 스키마 이름을 두지 않는다.
 */
public final class IsolatedMysqlInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    /** 테스트 전용 스키마의 명시적 허용 목록. 부분 일치·접두어 판정을 하지 않는다. */
    public static final Set<String> ALLOWED_SCHEMAS = Set.of("ax_coaching_isolated_test", "ax_coaching_auth_isolated_test");

    /** 로컬 호스트·포트·스키마 경로만 허용한다(질의 문자열·자격 증명·다른 카탈로그 금지). */
    private static final Pattern LOCAL_URL = Pattern.compile("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}/([a-z_]+)");

    /**
     * {@code url}의 스키마가 허용 목록에 있고 계정이 {@code *_test}이며 비밀번호가 있을 때 그 스키마 이름을 돌려준다.
     * 그 밖에는 연결 정보를 담지 않은 메시지로 실패한다.
     */
    public static String validateTarget(String url, String username, String password) {
        String schema = url == null ? null : schemaOf(url);
        if (schema == null || username == null || !username.matches("[a-zA-Z0-9_]+_test")
                || password == null || password.isBlank()) {
            throw new IllegalStateException("Explicit local allow-listed isolated test database and dedicated *_test "
                    + "credentials required");
        }
        return schema;
    }

    /** {@code TEST_DB_*} 환경 변수로 정한 대상 스키마(검증 포함). */
    public static String schema() {
        return validateTarget(System.getenv("TEST_DB_URL"), System.getenv("TEST_DB_USERNAME"),
                System.getenv("TEST_DB_PASSWORD"));
    }

    /**
     * 실제 연결의 {@code DATABASE()} 값이 허용 목록에 있고 {@code TEST_DB_URL}의 스키마와 같은지 확인한다. 행 정리·초기화
     * 전에 호출한다.
     */
    public static void requireConnectedSchema(String connected) {
        if (connected == null || !ALLOWED_SCHEMAS.contains(connected) || !connected.equals(schema())) {
            throw new IllegalStateException("Refusing to touch rows outside the configured isolated test schema");
        }
    }

    private static String schemaOf(String url) {
        Matcher matcher = LOCAL_URL.matcher(url);
        if (!matcher.matches()) return null;
        String schema = matcher.group(1);
        return ALLOWED_SCHEMAS.contains(schema) ? schema : null;
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        String url = System.getenv("TEST_DB_URL");
        String username = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        String schema = validateTarget(url, username, password);
        try (var connection = DriverManager.getConnection(url, username, password);
             var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT DATABASE()")) {
            if (!result.next() || !schema.equals(result.getString(1))
                    || !schema.equals(connection.getCatalog())
                    || !"MySQL".equals(connection.getMetaData().getDatabaseProductName())) {
                throw new IllegalStateException("Test database identity mismatch");
            }
        } catch (Exception exception) {
            // Do not echo driver diagnostics (which may include connection information).
            throw new IllegalStateException("Isolated MySQL preflight failed; no migrations were started");
        }
        Map<String, Object> settings = new HashMap<>();
        settings.put("spring.datasource.url", url);
        settings.put("spring.datasource.username", username);
        settings.put("spring.datasource.password", password);
        settings.put("spring.flyway.url", url);
        settings.put("spring.flyway.user", username);
        settings.put("spring.flyway.password", password);
        settings.put("spring.flyway.default-schema", schema);
        settings.put("spring.flyway.schemas", schema);
        settings.put("spring.flyway.create-schemas", false);
        settings.put("spring.flyway.clean-disabled", true);
        settings.put("spring.flyway.baseline-on-migrate", false);
        settings.put("spring.flyway.enabled", true);
        settings.put("spring.flyway.locations", "classpath:db/migration");
        settings.put("spring.jpa.hibernate.ddl-auto", "validate");
        settings.put("spring.sql.init.mode", "never");
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("verifiedTestDatabase", settings));
    }
}
