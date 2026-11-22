package com.axcoaching.backend.support;

import org.junit.jupiter.api.Test;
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
}
