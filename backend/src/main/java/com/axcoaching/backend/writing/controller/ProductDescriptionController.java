package com.axcoaching.backend.writing.controller;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import com.axcoaching.backend.writing.dto.WorkDocumentResponse;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * W1-1 (API B13.4) EP-WR-12, EP-WR-13 and EP-WR-03. Path IDs are decimal strings ({@link DecimalStrings#id}:
 * malformed → 400, unknown → 404), parsed here rather than by Spring's number conversion. One service call
 * per request; every response is built after the service's transaction committed, and errors go to the
 * global handler. Other methods on these paths are not registered (404, API 1).
 */
@RestController
public class ProductDescriptionController {
    static final String WORK_DOCUMENT_PATH = "/api/work-projects/{workProjectId}/document";
    static final String DOCUMENT_PATH = "/api/documents/{documentId}";

    private final ProductDescriptionService service;

    public ProductDescriptionController(ProductDescriptionService service) {
        this.service = service;
    }

    /**
     * EP-WR-12: 201 with {@code Location: /api/documents/{id}} when this request created the document, 200
     * when the work draft already had it; {@code meta.replayed} is false in both (no idempotency key, the
     * work draft's UNIQUE document is the natural key, so an {@code Idempotency-Key} header is not read). The
     * request takes no body: any body byte is 400, like D-AI-02 and D-CP-01.
     */
    @PostMapping(path = WORK_DOCUMENT_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiSuccess<DocumentDetailResponse>> prepare(
            @PathVariable("workProjectId") String workProjectId, HttpServletRequest request) throws IOException {
        long id = DecimalStrings.id(workProjectId);
        if (request.getInputStream().read() != -1) throw new ApiException(ErrorCode.INVALID_REQUEST);
        var prepared = service.prepare(id);
        ApiSuccess<DocumentDetailResponse> body = ApiSuccess.of(prepared.document());
        if (!prepared.created()) {
            return ResponseEntity.ok(body);
        }
        return ResponseEntity.created(URI.create("/api/documents/" + prepared.document().document().contentDocumentId()))
                .body(body);
    }

    /** EP-WR-13: 200 WorkDocument; a work draft without a document is {@code document: null}, not 404/204. */
    @GetMapping(path = WORK_DOCUMENT_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<WorkDocumentResponse> workDocument(@PathVariable("workProjectId") String workProjectId) {
        return ApiSuccess.of(service.workDocument(DecimalStrings.id(workProjectId)));
    }

    /** EP-WR-03: 200 DocumentDetail of a W1 document; any other document (onboarding result included) is 404. */
    @GetMapping(path = DOCUMENT_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<DocumentDetailResponse> document(@PathVariable("documentId") String documentId) {
        return ApiSuccess.of(service.document(DecimalStrings.id(documentId)));
    }
}
