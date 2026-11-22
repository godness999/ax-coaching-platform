package com.axcoaching.backend.global;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.global.text.BlankText;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

class WireFormatTest {
    private final JsonMapper mapper;
    WireFormatTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    @Test void timestampsAreUtcWithSixDigitsAndTruncated() {
        assertThat(UtcTimestamps.format(Instant.parse("2026-11-22T05:10:00Z"))).isEqualTo("2026-11-22T05:10:00.000000Z");
        assertThat(UtcTimestamps.format(Instant.parse("2026-11-22T05:10:00.1234569Z"))).isEqualTo("2026-11-22T05:10:00.123456Z");
        assertThat(UtcTimestamps.formatNullable(null)).isNull();
        assertThatThrownBy(() -> UtcTimestamps.format(null)).isInstanceOf(NullPointerException.class);
    }

    @Test void blankFollowsJavaScriptTrim() {
        for (String blank : new String[]{null, "", " ", "\t\n\r", "\u000B\f", " ", "﻿", "　",
                "  ", "     "}) {
            assertThat(BlankText.blankToNull(blank)).as("[%s]", blank).isNull();
        }
        // Not whitespace in ECMAScript trim: zero-width space (Cf) and NUL; kept as content.
        assertThat(BlankText.blankToNull("​")).isEqualTo("​");
        assertThat(BlankText.blankToNull("\u0000")).isEqualTo("\u0000");
        assertThat(BlankText.blankToNull("  유기\n")).as("non-blank kept verbatim").isEqualTo("  유기\n");
    }

    @Test void successEnvelopeHasDataAndMeta() {
        var json = mapper.readTree(mapper.writeValueAsString(ApiSuccess.of(java.util.Map.of("v", "1"))));
        assertThat(json.get("data").get("v").asString()).isEqualTo("1");
        assertThat(json.get("meta").get("requestId").asString()).startsWith("req_");
        assertThat(json.get("meta").get("replayed").asBoolean()).isFalse();
        assertThat(ApiError.Meta.fresh().requestId()).isNotEqualTo(ApiError.Meta.fresh().requestId());
    }
}
