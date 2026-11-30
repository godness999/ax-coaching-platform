package com.axcoaching.backend.support;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** 별도 JVM 서버 회귀도 격리 프로필 파일만 사용하게 하는 테스트 시작 설정이다. */
public final class IsolatedMysqlServerConfiguration {
    private IsolatedMysqlServerConfiguration() {}

    /** 테스트 클래스 경로를 제외한 자식 JVM에서 읽을 격리 설정을 복사한다. */
    public static String copyTo(Path directory) throws IOException {
        Path config = directory.resolve("application-isolated.properties");
        try (var source = IsolatedMysqlServerConfiguration.class.getResourceAsStream("/application-isolated.properties")) {
            Files.copy(Objects.requireNonNull(source), config);
        }
        return "--spring.config.location=" + config.toUri();
    }

    /** 호출부에서 확인한 대상만 데이터소스로 넘기고 개발 설정과 실제 AI 자격 증명의 상속을 차단한다. */
    public static void configureEnvironment(ProcessBuilder builder, String schema, String url, String user, String password) {
        var env = builder.environment();
        env.keySet().removeIf(name -> name.startsWith("BAZE_") || name.startsWith("AI_") || name.startsWith("DB_")
                || name.startsWith("SPRING_") || name.startsWith("TEST_DB_") || name.startsWith("EMPTY_SCHEMA_")
                || name.equals("PRODUCT_IMAGE_STORAGE_ROOT"));
        env.put("SPRING_DATASOURCE_URL", url);
        env.put("SPRING_DATASOURCE_USERNAME", user);
        env.put("SPRING_DATASOURCE_PASSWORD", password);
        env.put("SPRING_FLYWAY_DEFAULTSCHEMA", schema);
        env.put("SPRING_FLYWAY_SCHEMAS", schema);
    }
}
