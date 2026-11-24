package com.axcoaching.backend.writing.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.writing.entity.DocumentType;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.repository.ResultHeadRow;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** API 7.1 {@code ResultHead} mapping and serialization (D-ON-01 {@code resultHeads}). No Spring context or DB. */
class ResultHeadResponseTest {
    private static final Instant AT = Instant.parse("2026-11-24T08:00:00.123456789Z");

    @Test void mapsTheConfirmedVersionWithDecimalIdIntegerVersionAndMicroseconds() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        JsonMapper mapper = builder.build();

        var head = ResultHeadResponse.from(new ResultHeadRow(ResultSource.BRAND_FIRST_DOCUMENT,
                DocumentType.BRAND_DOCUMENT, Long.MAX_VALUE, 3, AT));
        assertThat(head).isEqualTo(new ResultHeadResponse("BRAND_FIRST_DOCUMENT", "BRAND_DOCUMENT",
                "9223372036854775807", 3, "2026-11-24T08:00:00.123456Z"));

        JsonNode json = mapper.readTree(mapper.writeValueAsString(head));
        assertThat(json.get("latestResultId").isString()).isTrue();
        assertThat(json.get("latestVersion").isInt()).isTrue();
        assertThat(json.propertyNames()).containsExactly("resultSource", "documentType", "latestResultId",
                "latestVersion", "confirmedAt");
    }

    @Test void everySourceMapsToItsOwnCategory() {
        for (ResultSource source : ResultSource.values()) {
            assertThat(ResultHeadResponse.from(new ResultHeadRow(source, source.getDocumentType(), 1L, 1, AT))
                    .documentType()).isEqualTo(source.getDocumentType().name());
        }
    }

    @Test void rowsThatAreNotConfirmedResultsFailLoudly() {
        assertThatIllegalStateException().as("not an onboarding result").isThrownBy(() -> ResultHeadResponse.from(
                new ResultHeadRow(null, DocumentType.PRODUCT_DESCRIPTION, 1L, 1, AT)));
        assertThatIllegalStateException().as("wrong category").isThrownBy(() -> ResultHeadResponse.from(
                new ResultHeadRow(ResultSource.DESIGN_SYSTEM, DocumentType.BRAND_DOCUMENT, 1L, 1, AT)));
        assertThatIllegalStateException().as("not confirmed").isThrownBy(() -> ResultHeadResponse.from(
                new ResultHeadRow(ResultSource.CHECKPOINT_ABOUT, DocumentType.STAGE_SUMMARY, 1L, 1, null)));
        assertThatIllegalStateException().as("no version").isThrownBy(() -> ResultHeadResponse.from(
                new ResultHeadRow(ResultSource.CHECKPOINT_ABOUT, DocumentType.STAGE_SUMMARY, null, 1, AT)));
        assertThatIllegalStateException().as("version 0").isThrownBy(() -> ResultHeadResponse.from(
                new ResultHeadRow(ResultSource.CHECKPOINT_ABOUT, DocumentType.STAGE_SUMMARY, 1L, 0, AT)));
    }
}
