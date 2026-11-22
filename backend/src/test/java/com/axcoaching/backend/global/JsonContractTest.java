package com.axcoaching.backend.global;

import com.axcoaching.backend.global.json.*;
import com.axcoaching.backend.global.error.ApiException;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

class JsonContractTest {
    private final JsonMapper mapper;
    JsonContractTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }
    public static class PatchFixture {
        private PatchValue<String> name = PatchValue.absent();
        public String expectedVersion;
        public Integer activityYears;
        public Boolean enabled;
        @JsonProperty(access = JsonProperty.Access.READ_ONLY) public String createdAt;
        @JsonSetter("name") public void setName(String value) { name = PatchValue.supplied(value); }
        public PatchValue<String> name() { return name; }
    }
    @Test void preservesOmittedNullAndValue() {
        assertThat(mapper.readValue("{}", PatchFixture.class).name().orExisting("old")).isEqualTo("old");
        var cleared = mapper.readValue("{\"name\":null}", PatchFixture.class).name();
        assertThat(cleared.present()).isTrue();
        assertThat(cleared.orExisting("old")).isNull();
        assertThat(mapper.readValue("{\"name\":\"new\"}", PatchFixture.class).name().value()).isEqualTo("new");
    }
    @Test void rejectsUnknownReadOnlyDuplicateAndCoercedValues() {
        for (String json : new String[]{"{\"unknown\":1}", "{\"createdAt\":null}",
                "{\"name\":null,\"name\":\"second\"}", "{\"expectedVersion\":1}",
                "{\"activityYears\":\"2\"}", "{\"activityYears\":2.5}",
                "{\"activityYears\":\"\"}", "{\"enabled\":\"\"}",
                "{\"enabled\":1}", "{\"enabled\":\"true\"}", "{} {}"}) {
            assertThatThrownBy(() -> mapper.readValue(json, PatchFixture.class)).as(json).isInstanceOf(RuntimeException.class);
        }
    }
    @Test void bootAutoConfigurationUsesTheCustomizerWithoutDatabase() {
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withConfiguration(org.springframework.boot.autoconfigure.AutoConfigurations.of(
                        org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration.class))
                .withUserConfiguration(ApiJsonConfiguration.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var configured = context.getBean(JsonMapper.class);
                    assertThatThrownBy(() -> configured.readValue("{\"expectedVersion\":1}", PatchFixture.class))
                            .isInstanceOf(RuntimeException.class);
                    assertThatThrownBy(() -> configured.readValue("{\"name\":null,\"name\":null}", PatchFixture.class))
                            .isInstanceOf(RuntimeException.class);
                });
    }
    @Test void decimalBoundariesAndOutputTypes() {
        assertThat(DecimalStrings.id("9223372036854775807")).isEqualTo(Long.MAX_VALUE);
        assertThat(DecimalStrings.version("0")).isZero();
        assertThat(DecimalStrings.money("999999999999")).isEqualByComparingTo("999999999999");
        for (String value : new String[]{"01", "-1", "+1", "1.0", "1e2", " 1", "9223372036854775808"})
            assertThatThrownBy(() -> DecimalStrings.version(value)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> DecimalStrings.id("0")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> DecimalStrings.money("1000000000000")).isInstanceOf(ApiException.class);
        assertThat(DecimalStrings.money((String) null)).isNull();
        record Output(String id, String version, String money, long count, String nullable) {}
        var json = mapper.readTree(mapper.writeValueAsString(new Output(DecimalStrings.id(Long.MAX_VALUE),
                DecimalStrings.version(0), DecimalStrings.money(new BigDecimal("1200")), 2, null)));
        assertThat(json.get("id").isString()).isTrue();
        assertThat(json.get("version").asString()).isEqualTo("0");
        assertThat(json.get("money").asString()).isEqualTo("1200");
        assertThat(json.get("count").isIntegralNumber()).isTrue();
        assertThat(json.get("nullable").isNull()).isTrue();
    }
}
