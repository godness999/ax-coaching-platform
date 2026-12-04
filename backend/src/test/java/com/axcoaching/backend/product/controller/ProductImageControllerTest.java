package com.axcoaching.backend.product.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.product.dto.ImagePatchRequest;
import com.axcoaching.backend.product.dto.ImageReplaceRequest;
import com.axcoaching.backend.product.dto.ImageResult;
import com.axcoaching.backend.product.dto.ImageUploadRequest;
import com.axcoaching.backend.product.dto.ProductHead;
import com.axcoaching.backend.product.dto.ProductResponse;
import com.axcoaching.backend.product.entity.ProductImage.CutCode;
import com.axcoaching.backend.product.service.ProductImageService;
import com.axcoaching.backend.product.service.ProductService;
import java.util.List;
import java.util.Map;
import org.apache.tomcat.util.http.fileupload.impl.FileSizeLimitExceededException;
import org.apache.tomcat.util.http.fileupload.impl.SizeLimitExceededException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockPart;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.web.multipart.MultipartException;
import tools.jackson.databind.json.JsonMapper;

class ProductImageControllerTest {
    private static final long PRODUCT_ID = 9007199254740993L;
    private static final long IMAGE_ID = 7L;
    private static final String IMAGES = "/api/products/" + PRODUCT_ID + "/images";
    private static final String IMAGE = IMAGES + "/" + IMAGE_ID;
    private static final String FILE = IMAGE + "/file";
    private static final String KEY = "photo_upload_001";
    private static final String KEY_HEADER = "Idempotency-Key";
    private static final String VERSION = "{\"expectedVersion\":\"2\"}";
    private static final String TIME = "2026-11-23T08:00:00.000000Z";
    private static final List<ProductResponse.CompositionRequest> PREVIEWS = List.of(
            new ProductResponse.CompositionRequest("정면", "정면 요청안", "형태"),
            new ProductResponse.CompositionRequest("색감", "색감 요청안", "색"),
            new ProductResponse.CompositionRequest("세부", "세부 요청안", "문양"));

    private final ProductImageService service = mock(ProductImageService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var json = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(json);
        mvc = MockMvcBuilders.standaloneSetup(new ProductImageController(service)
 ,
                        new ProductController(mock(ProductService.class)))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/").principal(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(new com.axcoaching.backend.auth.security.AuthPrincipal(1L, "fixture", 1L, "fixture-context"), null, java.util.List.of())))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new ByteArrayHttpMessageConverter(), new JacksonJsonHttpMessageConverter(json.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    @Test
    void uploadCreates201AndReplayReturns200WithoutLocation() throws Exception {
        when(service.upload(org.mockito.ArgumentMatchers.eq(1L), eq(PRODUCT_ID), eq(KEY), any()))
                .thenReturn(new ProductImageService.UploadResult(result("2", "5", null, null, null), false))
                .thenReturn(new ProductImageService.UploadResult(result("3", "5", TIME, null, null), true));

        upload().andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, IMAGE))
                .andExpect(jsonPath("$.data.image.byteSize").isString())
                .andExpect(jsonPath("$.data.image.productImageId").value("7"))
                .andExpect(jsonPath("$.data.image.imageUrl").value(FILE))
                .andExpect(jsonPath("$.data.product.productId").value(Long.toString(PRODUCT_ID)))
                .andExpect(jsonPath("$.data.product.version").value("5"))
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false));

        upload().andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.data.image.version").value("3"))
                .andExpect(jsonPath("$.meta.replayed").value(true));

        var command = ArgumentCaptor.forClass(ImageUploadRequest.Command.class);
        verify(service, org.mockito.Mockito.times(2)).upload(org.mockito.ArgumentMatchers.eq(1L), eq(PRODUCT_ID), eq(KEY), command.capture());
        assertThat(command.getValue().expectedProductVersion()).isEqualTo(4L);
        assertThat(command.getValue().cutCode()).isEqualTo(CutCode.ANGLE_45);
        assertThat(command.getValue().file().getOriginalFilename()).isEqualTo("photo.webp");
    }

    @Test
    void fileReadReturnsRawBytesAndUpdatedCacheValidator() throws Exception {
        byte[] original = {1, 2, 3};
        byte[] replacement = {4, 5};
        when(service.readFile(1L, PRODUCT_ID, IMAGE_ID))
                .thenReturn(new ProductImageService.FileResult(original, "image/webp", "\"original\""))
                .thenReturn(new ProductImageService.FileResult(replacement, "image/png", "\"replacement\""));
        mvc.perform(get(FILE).accept("image/*")).andExpect(status().isOk())
                .andExpect(content().contentType("image/webp"))
                .andExpect(content().bytes(original))
                .andExpect(header().string(HttpHeaders.ETAG, "\"original\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        mvc.perform(get(FILE).accept("image/png").header(HttpHeaders.IF_NONE_MATCH, "\"original\""))
                .andExpect(status().isOk())
                .andExpect(content().bytes(replacement))
                .andExpect(header().string(HttpHeaders.ETAG, "\"replacement\""));
    }

    @Test
    void replacePassesBothVersionsAndReturns200() throws Exception {
        when(service.replace(org.mockito.ArgumentMatchers.eq(1L), eq(PRODUCT_ID), eq(IMAGE_ID), any())).thenReturn(result("3", "5", null, null, null));
        replace().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.image.version").value("3"))
                .andExpect(jsonPath("$.data.product.version").value("5"))
                .andExpect(jsonPath("$.meta.replayed").value(false));
        var command = ArgumentCaptor.forClass(ImageReplaceRequest.Command.class);
        verify(service).replace(org.mockito.ArgumentMatchers.eq(1L), eq(PRODUCT_ID), eq(IMAGE_ID), command.capture());
        assertThat(command.getValue().expectedProductVersion()).isEqualTo(4L);
        assertThat(command.getValue().expectedVersion()).isEqualTo(2L);
    }

    @Test
    void patchPassesPartialChecksAndExplicitNull() throws Exception {
        when(service.patch(org.mockito.ArgumentMatchers.eq(1L), eq(PRODUCT_ID), eq(IMAGE_ID), any())).thenReturn(result("3", "4", null, null, null));
        patchJson("""
                {"expectedVersion":"2","requestPrompt":"   ","reviewChecks":{"color":false},"selectedRequestNo":null}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.product.version").value("4"));
        var captor = ArgumentCaptor.forClass(ImagePatchRequest.Command.class);
        verify(service).patch(org.mockito.ArgumentMatchers.eq(1L), eq(PRODUCT_ID), eq(IMAGE_ID), captor.capture());
        assertThat(captor.getValue().requestPrompt().present()).isTrue();
        assertThat(captor.getValue().requestPrompt().value()).isNull();
        assertThat(captor.getValue().selectedRequestNo().present()).isTrue();
        assertThat(captor.getValue().selectedRequestNo().value()).isNull();
        assertThat(captor.getValue().reviewChecks().color()).isFalse();
        assertThat(captor.getValue().reviewChecks().pattern()).isNull();
    }

    @Test
    void previewsAndApprovalReturn200AndTheDocumentedData() throws Exception {
        when(service.requestCutout(1L, PRODUCT_ID, IMAGE_ID, 2)).thenReturn(result("3", "4", TIME, null, null));
        when(service.requestComposition(1L, PRODUCT_ID, IMAGE_ID, 2)).thenReturn(result("3", "4", null, PREVIEWS, null));
        when(service.approveReview(1L, PRODUCT_ID, IMAGE_ID, 2)).thenReturn(result("3", "4", null, null, TIME));
        action("cutout-request").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.image.cutoutRequestedAt").value(TIME))
                .andExpect(jsonPath("$.data.image.cutoutNote").value("실제 이미지 AI는 연결 전이라 결과 이미지는 없어요"))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
        action("composition-requests").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.image.compositionRequests.length()").value(3))
                .andExpect(jsonPath("$.data.jobId").doesNotExist());
        for (int i = 0; i < 2; i++) {
            action("review-approval").andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.image.reviewApprovedAt").value(TIME))
                    .andExpect(jsonPath("$.meta.replayed").value(false));
        }
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {
            "IDEMPOTENCY_KEY_REUSED", "FILE_TOO_LARGE", "UNSUPPORTED_MEDIA_TYPE",
            "INVALID_IMAGE", "IMAGE_LIMIT_EXCEEDED", "SERVICE_UNAVAILABLE"
    })
    void uploadMapsServiceErrors(ErrorCode code) throws Exception {
        when(service.upload(org.mockito.ArgumentMatchers.eq(1L), eq(PRODUCT_ID), eq(KEY), any())).thenThrow(new ApiException(code));
        error(upload(), code).andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @Test
    void readRelationshipAndReviewFailuresUseJsonErrorEnvelope() throws Exception {
        when(service.readFile(1L, PRODUCT_ID, IMAGE_ID)).thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
        when(service.approveReview(1L, PRODUCT_ID, IMAGE_ID, 2))
                .thenThrow(new ApiException(ErrorCode.PHOTO_REVIEW_INCOMPLETE));
        error(mvc.perform(get(FILE).accept("image/png")), ErrorCode.RESOURCE_NOT_FOUND)
                .andExpect(header().doesNotExist(HttpHeaders.ETAG));
        error(action("review-approval"), ErrorCode.PHOTO_REVIEW_INCOMPLETE);
    }

    @Test
    void conflictsAndCommitFailuresNeverReturnSuccess() throws Exception {
        when(service.replace(org.mockito.ArgumentMatchers.eq(1L), eq(PRODUCT_ID), eq(IMAGE_ID), any())).thenThrow(
                new ApiException(ErrorCode.VERSION_CONFLICT, List.of(),
                        Map.of("resourceType", "PRODUCT_IMAGE", "resourceId", "7", "currentVersion", "3")),
                new TransactionSystemException("private commit detail"));
        error(replace(), ErrorCode.VERSION_CONFLICT)
                .andExpect(jsonPath("$.error.details.currentVersion").value("3"));
        error(replace(), ErrorCode.INTERNAL_ERROR).andExpect(content().string(not(containsString("private"))));

        when(service.upload(org.mockito.ArgumentMatchers.eq(1L), eq(PRODUCT_ID), eq(KEY), any()))
                .thenThrow(new TransactionSystemException("private commit detail"));
        error(upload(), ErrorCode.INTERNAL_ERROR).andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @Test
    void rejectsMissingDuplicateUnknownAndMisplacedMultipartParts() throws Exception {
        error(mvc.perform(multipart(IMAGES).file(photo()).part(part("expectedProductVersion", "4"))),
                ErrorCode.INVALID_REQUEST);
        error(mvc.perform(multipart(IMAGES).file(photo()).part(part("expectedProductVersion", "4"))
                .header(KEY_HEADER, KEY, KEY)), ErrorCode.INVALID_REQUEST);
        error(mvc.perform(multipart(IMAGES).file(photo()).file(photo()).header(KEY_HEADER, KEY)),
                ErrorCode.INVALID_REQUEST);
        error(mvc.perform(multipart(IMAGES).part(part("expectedProductVersion", "4")).header(KEY_HEADER, KEY)),
                ErrorCode.INVALID_REQUEST);
        error(mvc.perform(multipart(IMAGES).file(photo()).part(part("expectedProductVersion", "4"),
                part("expectedProductVersion", "5")).header(KEY_HEADER, KEY)), ErrorCode.INVALID_REQUEST);
        error(mvc.perform(multipart(IMAGES).file(photo()).part(part("version", "4")).header(KEY_HEADER, KEY)),
                ErrorCode.INVALID_REQUEST);
        error(mvc.perform(multipart(IMAGES).file(photo()).queryParam("expectedProductVersion", "4")
                .header(KEY_HEADER, KEY)), ErrorCode.INVALID_REQUEST);
        error(mvc.perform(multipart(HttpMethod.PUT, FILE).file(photo()).header(KEY_HEADER, KEY)),
                ErrorCode.INVALID_REQUEST);
        error(mvc.perform(multipart(IMAGES).file(photo()).header(KEY_HEADER, KEY)), ErrorCode.VALIDATION_FAILED);
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @CsvSource({"true, FILE_TOO_LARGE", "false, REQUEST_TOO_LARGE"})
    void wrappedServletSizeErrorsKeepTheir413Code(boolean file, ErrorCode code) throws Exception {
        Throwable cause = file ? new FileSizeLimitExceededException("file limit", 6, 5)
                : new SizeLimitExceededException("request limit", 7, 6);
        when(service.upload(org.mockito.ArgumentMatchers.eq(1L), eq(PRODUCT_ID), eq(KEY), any()))
                .thenThrow(new MultipartException("wrapper", new IllegalStateException(cause)));
        error(upload(), code);
    }

    @Test
    void rejectsInvalidPathsMediaAndJsonBeforeService() throws Exception {
        error(mvc.perform(get(IMAGES + "/07/file")), ErrorCode.INVALID_REQUEST);
        error(mvc.perform(post(IMAGES).contentType(MediaType.APPLICATION_JSON).content("{}")),
                ErrorCode.UNSUPPORTED_MEDIA_TYPE);
        error(mvc.perform(get(IMAGE)), ErrorCode.RESOURCE_NOT_FOUND);
        error(patchJson("{\"expectedVersion\":\"2\",\"storageKey\":\"private\"}"), ErrorCode.INVALID_REQUEST);
        error(patchJson("{\"expectedVersion\":\"2\",\"reviewChecks\":{\"shape\":true,\"shape\":false}}"),
                ErrorCode.INVALID_REQUEST);
        error(patchJson(VERSION), ErrorCode.EMPTY_PATCH);
        error(mvc.perform(post(IMAGE + "/cutout-request").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":2}")), ErrorCode.INVALID_REQUEST);
        verifyNoInteractions(service);
    }

    private ResultActions upload() throws Exception {
        return mvc.perform(multipart(IMAGES).file(photo())
                .part(part("expectedProductVersion", "4"), part("cutCode", "ANGLE_45")).header(KEY_HEADER, KEY));
    }

    private ResultActions replace() throws Exception {
        return mvc.perform(multipart(HttpMethod.PUT, FILE).file(photo())
                .part(part("expectedVersion", "2"), part("expectedProductVersion", "4")));
    }

    private ResultActions patchJson(String body) throws Exception {
        return mvc.perform(patch(IMAGE).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions action(String name) throws Exception {
        return mvc.perform(post(IMAGE + "/" + name).contentType(MediaType.APPLICATION_JSON).content(VERSION));
    }

    private static MockMultipartFile photo() {
        return new MockMultipartFile("file", "photo.webp", "image/webp", new byte[]{1, 2, 3});
    }

    private static MockPart part(String name, String value) {
        return new MockPart(name, value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static ResultActions error(ResultActions response, ErrorCode code) throws Exception {
        return response.andExpect(status().is(code.status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code.name()))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }

    private static ImageResult result(String imageVersion, String productVersion, String cutout,
            List<ProductResponse.CompositionRequest> previews, String approved) {
        var image = new ProductResponse.Image("7", Long.toString(PRODUCT_ID), "photo.webp", "image/webp", "3",
                0, "ANGLE_45", FILE, null, cutout, cutout == null ? null : "실제 이미지 AI는 연결 전이라 결과 이미지는 없어요",
                previews, null, new ProductResponse.ReviewChecks(false, false, false, false, false),
                approved, null, null, imageVersion, TIME, TIME);
        return new ImageResult(image, new ProductHead(Long.toString(PRODUCT_ID), productVersion, false, "7"));
    }
}
