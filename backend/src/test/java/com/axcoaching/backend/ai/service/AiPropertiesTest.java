package com.axcoaching.backend.ai.service;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Which provider settings count as configured (API 4.1): explicit choice only, BAZE needs key + model. */
class AiPropertiesTest {

    private static AiProperties baze() {
        var properties = new AiProperties();
        properties.setProvider("baze");
        properties.getBaze().setApiKey("key-value");
        properties.getBaze().setModel("some-model");
        return properties;
    }

    @Test void onlyExplicitKnownProvidersAreConfigured() {
        var properties = new AiProperties();
        assertThat(properties.providerConfigured()).isFalse();
        properties.setProvider("");
        assertThat(properties.providerConfigured()).isFalse();
        properties.setProvider("openai");
        assertThat(properties.providerConfigured()).isFalse();
        properties.setProvider("mock");
        assertThat(properties.providerConfigured()).isTrue();
        assertThat(baze().providerConfigured()).isTrue();
        assertThat(baze().getBaze().getBaseUrl()).isEqualTo("https://api.baze.co/v1/gateway");
    }

    @Test void bazeWithoutKeyOrModelIsNotConfigured() {
        var properties = baze();
        properties.getBaze().setApiKey("  ");
        assertThat(properties.providerConfigured()).isFalse();
        assertThat(properties.bazeProblems()).singleElement().asString().contains("BAZE_API_KEY").doesNotContain("key-value");

        properties = baze();
        properties.getBaze().setModel(null);
        assertThat(properties.providerConfigured()).isFalse();
        properties.getBaze().setModel("bad model id");
        assertThat(properties.providerConfigured()).isFalse();
        properties.getBaze().setModel("google/gemma-4-31B-it");
        assertThat(properties.providerConfigured()).isTrue();
    }

    @Test void bazeUrlMustBeHttpsExceptLoopback() {
        var properties = baze();
        properties.getBaze().setBaseUrl("http://factchat-cloud.mindlogic.ai/v1/gateway");
        assertThat(properties.providerConfigured()).isFalse();
        properties.getBaze().setBaseUrl("https://user:pw@factchat-cloud.mindlogic.ai/v1/gateway");
        assertThat(properties.providerConfigured()).isFalse();
        properties.getBaze().setBaseUrl("http://127.0.0.1:9999/v1/gateway");
        assertThat(properties.providerConfigured()).isTrue();
        properties.getBaze().setBaseUrl("not a url");
        assertThat(properties.providerConfigured()).isFalse();
    }

    @Test void callTimeoutMustStayBelowTheRunningTimeout() {
        var properties = baze();
        properties.getBaze().setRequestTimeout(Duration.ofSeconds(180));
        assertThat(properties.providerConfigured()).as("recovery would close a job whose call may still run").isFalse();
        properties.getBaze().setRequestTimeout(Duration.ofSeconds(179));
        assertThat(properties.providerConfigured()).isTrue();
        properties.getBaze().setConnectTimeout(Duration.ofSeconds(200));
        assertThat(properties.providerConfigured()).isFalse();
        assertThatIllegalArgumentException().isThrownBy(() -> properties.getBaze().setRequestTimeout(Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> properties.getBaze().setMaxTokens(0));
    }

    @Test void toStringNeverShowsTheKey() {
        assertThat(baze().getBaze().toString()).doesNotContain("key-value").contains("<set>");
    }
}
