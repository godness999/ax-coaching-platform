package com.axcoaching.backend.support;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class IsolatedMysqlInitializerTest {
    @Test void acceptsOnlyExplicitLocalTestTarget() {
        assertThatCode(() -> IsolatedMysqlInitializer.validateTarget(
                "jdbc:mysql://127.0.0.1:3306/ax_coaching_isolated_test", "ax_test", "test-only"))
                .doesNotThrowAnyException();
        for (String url : new String[]{"jdbc:mysql://localhost:3306/development",
                "jdbc:mysql://remote:3306/ax_coaching_isolated_test",
                "jdbc:mysql://localhost:3306/ax_coaching_isolated_test?createDatabaseIfNotExist=true", ""}) {
            assertThatThrownBy(() -> IsolatedMysqlInitializer.validateTarget(url, "ax_test", "test-only"))
                    .isInstanceOf(IllegalStateException.class);
        }
        assertThatThrownBy(() -> IsolatedMysqlInitializer.validateTarget(null, null, null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> IsolatedMysqlInitializer.validateTarget(
                "jdbc:mysql://localhost:3306/ax_coaching_isolated_test", "root", "test-only"))
                .isInstanceOf(IllegalStateException.class);
    }

    /** AUTH-1-2A-R1: 허용 목록의 두 스키마는 URL 경로의 이름 그대로 돌려준다. */
    @Test void returnsTheAllowListedSchemaOfTheUrl() {
        assertThat(IsolatedMysqlInitializer.validateTarget("jdbc:mysql://127.0.0.1:3306/ax_coaching_isolated_test",
                "ax_isolated_test", "test-only")).isEqualTo("ax_coaching_isolated_test");
        assertThat(IsolatedMysqlInitializer.validateTarget("jdbc:mysql://localhost:3306/ax_coaching_auth_isolated_test",
                "ax_isolated_test", "test-only")).isEqualTo("ax_coaching_auth_isolated_test");
        assertThat(IsolatedMysqlInitializer.ALLOWED_SCHEMAS)
                .containsExactlyInAnyOrder("ax_coaching_isolated_test", "ax_coaching_auth_isolated_test");
    }

    /** 부분 일치·접두어·접미어·대소문자 변형·개발 스키마·경로 조작·URL 부가 요소는 모두 거절한다. */
    @ParameterizedTest @ValueSource(strings = {
            "jdbc:mysql://127.0.0.1:3306/ax_coaching",
            "jdbc:mysql://127.0.0.1:3306/ax_coaching_auth_isolated_test_copy",
            "jdbc:mysql://127.0.0.1:3306/x_ax_coaching_isolated_test",
            "jdbc:mysql://127.0.0.1:3306/ax_coaching_auth_isolated",
            "jdbc:mysql://127.0.0.1:3306/AX_COACHING_AUTH_ISOLATED_TEST",
            "jdbc:mysql://127.0.0.1:3306/ax_coaching_flyway_empty_test",
            "jdbc:mysql://127.0.0.1:3306/ax_coaching_auth_isolated_test/",
            "jdbc:mysql://127.0.0.1:3306/ax_coaching_auth_isolated_test?useSSL=false",
            "jdbc:mysql://127.0.0.1:3306/ax_coaching_auth_isolated_test;ax_coaching",
            "jdbc:mysql://127.0.0.1:3306/../ax_coaching_auth_isolated_test",
            "jdbc:mysql://user:pw@127.0.0.1:3306/ax_coaching_auth_isolated_test",
            "jdbc:mysql://127.0.0.1:3306,10.0.0.1:3306/ax_coaching_auth_isolated_test",
            "jdbc:mysql://10.0.0.1:3306/ax_coaching_auth_isolated_test",
            "jdbc:mysql://127.0.0.1/ax_coaching_auth_isolated_test",
            " jdbc:mysql://127.0.0.1:3306/ax_coaching_auth_isolated_test"})
    void rejectsEverySchemaOrUrlOutsideTheAllowList(String url) {
        assertThatThrownBy(() -> IsolatedMysqlInitializer.validateTarget(url, "ax_isolated_test", "test-only"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("ax_isolated_test").hasMessageNotContaining("test-only");
    }

    /** 실제 연결의 스키마가 허용 목록 밖이면 행 정리 전에 멈춘다(환경 변수와 무관하게 먼저 거절). */
    @ParameterizedTest @ValueSource(strings = {"ax_coaching", "development", "ax_coaching_flyway_empty_test", ""})
    void connectedSchemaOutsideTheAllowListIsRefused(String connected) {
        assertThatThrownBy(() -> IsolatedMysqlInitializer.requireConnectedSchema(connected))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test void missingConnectedSchemaIsRefused() {
        assertThatThrownBy(() -> IsolatedMysqlInitializer.requireConnectedSchema(null))
                .isInstanceOf(IllegalStateException.class);
    }
}
