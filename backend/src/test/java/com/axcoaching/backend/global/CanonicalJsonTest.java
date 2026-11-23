package com.axcoaching.backend.global;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.web.IdempotencyKeys;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** API 3.6 canonical JSON / SHA-256 and the Idempotency-Key header format (no Spring context). */
class CanonicalJsonTest {

    @Test void keysAreSortedAndWhitespaceFree() {
        var map = new LinkedHashMap<String, Object>();
        map.put("path", "/api/x");
        map.put("body", Map.of("z", 1, "a", List.of(true, false), "m", Arrays.asList(null, "s")));
        map.put("method", "POST");
        assertThat(CanonicalJson.write(map))
                .isEqualTo("{\"body\":{\"a\":[true,false],\"m\":[null,\"s\"],\"z\":1},\"method\":\"POST\",\"path\":\"/api/x\"}");
        assertThat(CanonicalJson.write(Map.of("B", 1, "a", 2, "가", 3, "_", 4)))
                .as("UTF-16 code unit order, like JavaScript").isEqualTo("{\"B\":1,\"_\":4,\"a\":2,\"가\":3}");
        assertThat(CanonicalJson.write(List.of())).isEqualTo("[]");
        assertThat(CanonicalJson.write(Map.of())).isEqualTo("{}");
        assertThat(CanonicalJson.write(Long.MAX_VALUE)).isEqualTo("9223372036854775807");
    }

    @Test void stringsEscapeOnlyQuotesBackslashesAndControls() {
        assertThat(CanonicalJson.write("a\"b\\c\n\r\t\b\f\u0001\u001f"))
                .isEqualTo("\"a\\\"b\\\\c\\n\\r\\t\\b\\f\\u0001\\u001f\"");
        assertThat(CanonicalJson.write("공방 😀 /    ")).as("non-ASCII written as-is")
                .isEqualTo("\"공방 😀 /    \"");
        assertThat(CanonicalJson.write("  앞뒤 공백 ")).as("never trimmed").isEqualTo("\"  앞뒤 공백 \"");
    }

    @Test void sha256IsLowercaseHexOfTheUtf8Text() {
        assertThat(CanonicalJson.sha256Hex(Map.of()))
                .isEqualTo("44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a");
        assertThat(CanonicalJson.sha256Hex(Map.of("a", 1))).matches("[0-9a-f]{64}")
                .isNotEqualTo(CanonicalJson.sha256Hex(Map.of("a", "1")));
    }

    @Test void unsupportedValuesAreRejected() {
        assertThatIllegalArgumentException().isThrownBy(() -> CanonicalJson.write(1.5));
        assertThatIllegalArgumentException().isThrownBy(() -> CanonicalJson.write(Map.of(1, "x")));
        assertThatIllegalArgumentException().isThrownBy(() -> CanonicalJson.write("\ud83d"));
        assertThatIllegalArgumentException().isThrownBy(() -> CanonicalJson.write("\ude00x"));
        assertThatIllegalArgumentException().isThrownBy(() -> CanonicalJson.write(new Object()));
        var nested = new ArrayList<Object>();
        nested.add(java.math.BigDecimal.ONE);
        assertThatIllegalArgumentException().isThrownBy(() -> CanonicalJson.write(nested));
    }

    @Test void idempotencyKeyFormat() {
        for (String ok : new String[]{"a".repeat(16), "Z".repeat(64), "019a52d0-0000-7000-8000-000000000101",
                "AbC_def-0123456789"}) {
            assertThat(IdempotencyKeys.require(ok)).as("kept exactly").isEqualTo(ok);
        }
        for (String bad : new String[]{null, "", "a".repeat(15), "a".repeat(65), " " + "a".repeat(16),
                "a".repeat(16) + " ", "a".repeat(16) + ",b", "가".repeat(16), "a".repeat(15) + "."}) {
            assertThatThrownBy(() -> IdempotencyKeys.require(bad)).as(String.valueOf(bad))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.INVALID_REQUEST));
        }
    }
}
