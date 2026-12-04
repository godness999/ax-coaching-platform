package com.axcoaching.backend.product.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.product.dto.ImagePatchRequest;
import com.axcoaching.backend.product.dto.ImageReplaceRequest;
import com.axcoaching.backend.product.dto.ImageResult;
import com.axcoaching.backend.product.dto.ImageUploadRequest;
import com.axcoaching.backend.product.dto.ImageVersionRequest;
import com.axcoaching.backend.product.service.ProductImageService;
import java.net.URI;
import java.util.Collections;
import java.util.Set;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

/** HTTP bindings for D-IM-02 through D-IM-08 (API.md 6.7). */
@RestController
@RequestMapping(ProductController.PATH + "/{productId}/images")
public class ProductImageController {
    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String MULTIPART = MediaType.MULTIPART_FORM_DATA_VALUE;
    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final String EXPECTED_VERSION = "expectedVersion";
    private static final String EXPECTED_PRODUCT_VERSION = "expectedProductVersion";
    private static final String CUT_CODE = "cutCode";
    private static final String FILE = "file";

    private final ProductImageService service;

    public ProductImageController(ProductImageService service) {
        this.service = service;
    }

    @PostMapping(consumes = MULTIPART, produces = JSON)
    public ResponseEntity<ApiSuccess<ImageResult>> upload(Principal principal, @PathVariable("productId") String productId,
            MultipartHttpServletRequest request) {
        var keys = Collections.list(request.getHeaders(IDEMPOTENCY_KEY));
        if (keys.size() != 1 || keys.getFirst().isBlank()) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        long id = DecimalStrings.id(productId);
        var upload = new ImageUploadRequest(singleFile(request, Set.of(EXPECTED_PRODUCT_VERSION, CUT_CODE)),
                request.getParameter(EXPECTED_PRODUCT_VERSION), request.getParameter(CUT_CODE));
        var outcome = service.upload(AuthPrincipal.requireProfileId(principal), id, keys.getFirst(), upload.toCommand());
        if (outcome.replayed()) {
            var meta = new ApiError.Meta(ApiError.Meta.fresh().requestId(), true);
            return ResponseEntity.ok(new ApiSuccess<>(outcome.result(), meta));
        }
        String location = ProductController.PATH + "/" + productId + "/images/" + outcome.result().image().productImageId();
        return ResponseEntity.created(URI.create(location)).body(ApiSuccess.of(outcome.result()));
    }

    @GetMapping(path = "/{imageId}/file", produces = {"image/jpeg", "image/png", "image/webp"})
    public ResponseEntity<byte[]> readFile(Principal principal, @PathVariable("productId") String productId,
            @PathVariable("imageId") String imageId) {
        var file = service.readFile(AuthPrincipal.requireProfileId(principal), DecimalStrings.id(productId), DecimalStrings.id(imageId));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .cacheControl(CacheControl.noStore())
                .eTag(file.etag()).body(file.bytes());
    }

    @PutMapping(path = "/{imageId}/file", consumes = MULTIPART, produces = JSON)
    public ApiSuccess<ImageResult> replace(Principal principal, @PathVariable("productId") String productId,
            @PathVariable("imageId") String imageId, MultipartHttpServletRequest request) {
        if (request.getHeader(IDEMPOTENCY_KEY) != null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        long id = DecimalStrings.id(productId);
        long photoId = DecimalStrings.id(imageId);
        var replace = new ImageReplaceRequest(singleFile(request, Set.of(EXPECTED_VERSION, EXPECTED_PRODUCT_VERSION)),
                request.getParameter(EXPECTED_VERSION), request.getParameter(EXPECTED_PRODUCT_VERSION));
        return ApiSuccess.of(service.replace(AuthPrincipal.requireProfileId(principal), id, photoId, replace.toCommand()));
    }

    @PatchMapping(path = "/{imageId}", consumes = JSON, produces = JSON)
    public ApiSuccess<ImageResult> patch(Principal principal, @PathVariable("productId") String productId,
            @PathVariable("imageId") String imageId, @RequestBody ImagePatchRequest request) {
        return ApiSuccess.of(service.patch(AuthPrincipal.requireProfileId(principal), DecimalStrings.id(productId), DecimalStrings.id(imageId),
                request.toCommand()));
    }

    @PostMapping(path = "/{imageId}/cutout-request", consumes = JSON, produces = JSON)
    public ApiSuccess<ImageResult> requestCutout(Principal principal, @PathVariable("productId") String productId,
            @PathVariable("imageId") String imageId, @RequestBody ImageVersionRequest request) {
        return ApiSuccess.of(service.requestCutout(AuthPrincipal.requireProfileId(principal), DecimalStrings.id(productId), DecimalStrings.id(imageId),
                request.toExpectedVersion()));
    }

    @PostMapping(path = "/{imageId}/composition-requests", consumes = JSON, produces = JSON)
    public ApiSuccess<ImageResult> requestComposition(Principal principal, @PathVariable("productId") String productId,
            @PathVariable("imageId") String imageId, @RequestBody ImageVersionRequest request) {
        return ApiSuccess.of(service.requestComposition(AuthPrincipal.requireProfileId(principal), DecimalStrings.id(productId), DecimalStrings.id(imageId),
                request.toExpectedVersion()));
    }

    @PostMapping(path = "/{imageId}/review-approval", consumes = JSON, produces = JSON)
    public ApiSuccess<ImageResult> approveReview(Principal principal, @PathVariable("productId") String productId,
            @PathVariable("imageId") String imageId, @RequestBody ImageVersionRequest request) {
        return ApiSuccess.of(service.approveReview(AuthPrincipal.requireProfileId(principal), DecimalStrings.id(productId), DecimalStrings.id(imageId),
                request.toExpectedVersion()));
    }

    private static MultipartFile singleFile(MultipartHttpServletRequest request, Set<String> allowedParts) {
        var files = request.getMultiFileMap();
        if (files.size() != 1 || request.getFiles(FILE).size() != 1
                || (request.getQueryString() != null && !request.getQueryString().isEmpty())
                || request.getParameterMap().entrySet().stream()
                        .anyMatch(part -> !allowedParts.contains(part.getKey()) || part.getValue().length != 1)) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        return request.getFile(FILE);
    }
}
