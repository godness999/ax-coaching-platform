package com.axcoaching.backend.product.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.product.entity.ProductImage.CutCode;
import com.axcoaching.backend.product.entity.ProductImage.StoredFile;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

class ImageDtoTest {
    private final JsonMapper mapper;

    ImageDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    @Test
    void multipartVersionsAndCutCodeUseExactWireValues() {
        var file = new MockMultipartFile("file", new byte[]{1});
        var upload = new ImageUploadRequest(file, "9223372036854775807", "ANGLE_45").toCommand();
        assertThat(upload.file()).isSameAs(file);
        assertThat(upload.expectedProductVersion()).isEqualTo(Long.MAX_VALUE);
        assertThat(upload.cutCode()).isEqualTo(CutCode.ANGLE_45);
        assertThat(new ImageUploadRequest(file, "0", null).toCommand().cutCode()).isNull();
        assertThat(new ImageReplaceRequest(file, "1", "2").toCommand().expectedVersion()).isEqualTo(1L);
        assertCode(() -> new ImageReplaceRequest(file, "1", null).toCommand(), ErrorCode.VALIDATION_FAILED);
        assertCode(() -> new ImageUploadRequest(file, "01", null).toCommand(), ErrorCode.INVALID_REQUEST);
        assertCode(() -> new ImageUploadRequest(file, "0", "front").toCommand(), ErrorCode.VALIDATION_FAILED);
        assertCode(() -> new ImageUploadRequest(file, "0", "null").toCommand(), ErrorCode.INVALID_REQUEST);
        assertCode(() -> new ImageReplaceRequest(null, "1", "2").toCommand(), ErrorCode.INVALID_REQUEST);
    }

    @Test
    void patchPreservesPresenceAndStrictBooleans() {
        var changes = patch("""
                {"expectedVersion":"0","requestPrompt":"  ","reviewChecks":{"shape":false},"selectedRequestNo":null}
                """);
        assertThat(changes.requestPrompt().present()).isTrue();
        assertThat(changes.requestPrompt().value()).isNull();
        assertThat(changes.selectedRequestNo().present()).isTrue();
        assertThat(changes.selectedRequestNo().value()).isNull();
        assertThat(changes.reviewChecks().shape()).isFalse();
        assertThat(changes.reviewChecks().pattern()).isNull();

        var selection = patch("""
                {"expectedVersion":"1","requestPrompt":" 앞뒤 공백 유지 ","selectedRequestNo":2}
                """);
        assertThat(selection.reviewChecks()).isNull();
        assertThat(selection.requestPrompt().value()).isEqualTo(" 앞뒤 공백 유지 ");
        assertThat(selection.selectedRequestNo().value()).isEqualTo(2);
        assertThat(patch("{\"expectedVersion\":\"1\",\"reviewChecks\":{\"detail\":true}}")
                .requestPrompt().present()).isFalse();
    }

    @Test
    void sharedJsonRejectsBadTypesNullChecksUnknownFieldsAndDuplicateKeys() {
        for (String field : List.of(
                "\"reviewChecks\":null", "\"reviewChecks\":{\"shape\":null}",
                "\"reviewChecks\":{\"shape\":\"true\"}", "\"reviewChecks\":{\"shape\":0}",
                "\"reviewChecks\":{\"shape\":true,\"shape\":false}", "\"reviewChecks\":{\"unknown\":true}",
                "\"selectedRequestNo\":\"1\"", "\"selectedRequestNo\":1.5", "\"storageKey\":\"private\"",
                "\"version\":\"0\"")) {
            assertThatThrownBy(() -> patch("{\"expectedVersion\":\"0\"," + field + "}"))
                    .as(field).isInstanceOf(JacksonException.class);
        }
    }

    @Test
    void patchValidatesBoundariesAfterBlankNormalization() {
        String prefix = "{\"expectedVersion\":\"0\",\"requestPrompt\":\"";
        assertThat(patch(prefix + "가".repeat(1_000) + "\"}").requestPrompt().value()).hasSize(1_000);
        assertThat(patch(prefix + " ".repeat(1_001) + "\"}").requestPrompt().value()).isNull();
        assertCode(() -> patch(prefix + "가".repeat(1_001) + "\"}"), ErrorCode.VALIDATION_FAILED);
        assertCode(() -> patch(prefix + "\\uD800\"}"), ErrorCode.VALIDATION_FAILED);
        assertCode(() -> patch("{\"expectedVersion\":\"0\",\"selectedRequestNo\":3}"), ErrorCode.VALIDATION_FAILED);
        assertCode(() -> patch("{\"expectedVersion\":\"0\",\"reviewChecks\":{}}"), ErrorCode.EMPTY_PATCH);
    }

    @Test
    void versionOnlyRequestUsesDecimalStrings() {
        assertThat(mapper.readValue("{\"expectedVersion\":\"0\"}", ImageVersionRequest.class).toExpectedVersion())
                .isZero();
        assertCode(() -> mapper.readValue("{}", ImageVersionRequest.class).toExpectedVersion(),
                ErrorCode.VALIDATION_FAILED);
        assertCode(() -> new ImageVersionRequest("9223372036854775808").toExpectedVersion(), ErrorCode.INVALID_REQUEST);
        assertThatThrownBy(() -> mapper.readValue("{\"expectedVersion\":0}", ImageVersionRequest.class))
                .isInstanceOf(JacksonException.class);
    }

    @Test
    void responseSerializesCurrentPhotoWithoutStorageKeyOrArchiveData() {
        Instant now = Instant.parse("2026-11-23T08:00:00.123456Z");
        var image = ProductResponse.Image.from(Long.MAX_VALUE, 7L,
                new StoredFile("private", "front.jpg", "image/jpeg", 5_242_880L), 0, CutCode.FRONT, null, now,
                null, null, new ProductResponse.ReviewChecks(false, false, false, false, false),
                null, null, null, 3L, now, now);
        var result = new ImageResult(image, new ProductHead("7", "4", true, null));
        var data = mapper.readTree(mapper.writeValueAsString(ApiSuccess.of(result))).get("data");
        var photo = data.get("image");
        assertThat(photo.get("productImageId").asString()).isEqualTo(Long.toString(Long.MAX_VALUE));
        assertThat(photo.get("byteSize").isString()).isTrue();
        assertThat(photo.get("byteSize").asString()).isEqualTo("5242880");
        assertThat(photo.get("version").asString()).isEqualTo("3");
        assertThat(photo.get("imageUrl").asString()).isEqualTo("/api/products/7/images/" + Long.MAX_VALUE + "/file");
        assertThat(photo.get("cutoutRequestedAt").asString()).isEqualTo(now.toString());
        assertThat(photo.get("cutoutNote").asString()).contains("결과 이미지는 없어요");
        assertThat(photo.get("requestPrompt").isNull()).isTrue();
        assertThat(photo.has("storageKey")).isFalse();
        assertThat(photo.has("originals")).isFalse();
        assertThat(data.get("product").get("version").isString()).isTrue();
        assertThat(data.get("product").get("primaryImageId").isNull()).isTrue();
    }

    private ImagePatchRequest.Command patch(String json) {
        return mapper.readValue(json, ImagePatchRequest.class).toCommand();
    }

    private static void assertCode(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }
}
