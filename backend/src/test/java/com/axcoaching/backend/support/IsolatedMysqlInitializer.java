package com.axcoaching.backend.support;

import java.sql.DriverManager;
import java.util.HashMap;
import java.util.Map;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/** Runs before datasource/Flyway/JPA construction. No schema creation, deletion, or data reset. */
public final class IsolatedMysqlInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    public static final String SCHEMA = "ax_coaching_isolated_test";

    public static void validateTarget(String url, String username, String password) {
        // No alternate hosts, URL parameters, credentials in URL, or alternate catalogs.
        if (url == null || !url.matches("jdbc:mysql://(127\\.0\\.0\\.1|localhost):[0-9]{1,5}/" + SCHEMA)
                || username == null || !username.matches("[a-zA-Z0-9_]+_test")
                || password == null || password.isBlank()) {
            throw new IllegalStateException("Explicit local ax_coaching_isolated_test database and dedicated *_test credentials required");
        }
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        String url = System.getenv("TEST_DB_URL");
        String username = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        validateTarget(url, username, password);
        try (var connection = DriverManager.getConnection(url, username, password);
             var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT DATABASE()")) {
            if (!result.next() || !SCHEMA.equals(result.getString(1))
                    || !SCHEMA.equals(connection.getCatalog())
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
        settings.put("spring.flyway.default-schema", SCHEMA);
        settings.put("spring.flyway.schemas", SCHEMA);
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
