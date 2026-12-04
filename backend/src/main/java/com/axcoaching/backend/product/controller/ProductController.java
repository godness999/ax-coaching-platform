package com.axcoaching.backend.product.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.product.dto.ProductCreateRequest;
import com.axcoaching.backend.product.dto.ProductPatchRequest;
import com.axcoaching.backend.product.dto.ProductResponse;
import com.axcoaching.backend.product.service.ProductService;
import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP bindings for D-PD-02 and D-PD-04 (API.md 6.6). */
@RestController
@RequestMapping(path = ProductController.PATH, produces = MediaType.APPLICATION_JSON_VALUE)
public class ProductController {
    static final String PATH = "/api/products";
    private final ProductService service;

    public ProductController(ProductService service) {
        this.service = service;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiSuccess<ProductResponse>> create(
            Principal principal,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestBody ProductCreateRequest request) {
        if (key == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        var result = service.create(AuthPrincipal.requireProfileId(principal), key, request);
        if (result.replayed()) {
            var replayMeta = new ApiError.Meta(ApiError.Meta.fresh().requestId(), true);
            return ResponseEntity.ok(new ApiSuccess<>(result.product(), replayMeta));
        }
        return ResponseEntity.created(URI.create(PATH + "/" + result.product().productId()))
                .body(ApiSuccess.of(result.product()));
    }

    @PatchMapping(path = "/{productId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<ProductResponse> update(Principal principal, @PathVariable("productId") String productId,
            @RequestBody ProductPatchRequest request) {
        return ApiSuccess.of(service.update(AuthPrincipal.requireProfileId(principal), DecimalStrings.id(productId), request.toCommand()));
    }
}
