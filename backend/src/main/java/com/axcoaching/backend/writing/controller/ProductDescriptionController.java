package com.axcoaching.backend.writing.controller;

import com.axcoaching.backend.auth.security.AuthPrincipal;
import java.security.Principal;
import com.axcoaching.backend.ai.dto.AiJobAcceptedResponse;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.global.web.IdempotencyKeys;
import com.axcoaching.backend.writing.dto.ConfirmRevisionRequest;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.dto.DocumentDetailResponse;
import com.axcoaching.backend.writing.dto.DocumentRevisionMutationResponse;
import com.axcoaching.backend.writing.dto.ProductDescriptionGenerationRequest;
import com.axcoaching.backend.writing.dto.RevisionCreateRequest;
import com.axcoaching.backend.writing.dto.RevisionListQuery;
import com.axcoaching.backend.writing.dto.SelectGeneratedRevisionRequest;
import com.axcoaching.backend.writing.dto.WorkDocumentResponse;
import com.axcoaching.backend.writing.service.ProductDescriptionGenerationService;
import com.axcoaching.backend.writing.service.ProductDescriptionService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * W1-1/W1-2/W1-3 (API B13.4) EP-WR-12, EP-WR-13, EP-WR-03, EP-WR-05 and EP-WR-06/07/08/09/10. Path IDs are decimal strings ({@link DecimalStrings#id}:
 * malformed → 400, unknown → 404), parsed here rather than by Spring's number conversion. One service call
 * per request; every response is built after the service's transaction committed, and errors go to the
 * global handler. Other methods on these paths are not registered (404, API 1).
 */
@RestController
public class ProductDescriptionController {
    static final String WORK_DOCUMENT_PATH = "/api/work-projects/{workProjectId}/document";
    static final String DOCUMENT_PATH = "/api/documents/{documentId}";
    static final String REVISIONS_PATH = DOCUMENT_PATH + "/revisions";
    static final String REVISION_PATH = REVISIONS_PATH + "/{revisionId}";
    static final String CONFIRMATION_PATH = DOCUMENT_PATH + "/confirmation";
    static final String GENERATIONS_PATH = DOCUMENT_PATH + "/generations";
    static final String CURRENT_REVISION_PATH = DOCUMENT_PATH + "/current-revision";

    private final ProductDescriptionService service;
    private final ProductDescriptionGenerationService generation;

    public ProductDescriptionController(ProductDescriptionService service, ProductDescriptionGenerationService generation) {
        this.service = service;
        this.generation = generation;
    }

    /**
     * EP-WR-12: 201 with {@code Location: /api/documents/{id}} when this request created the document, 200
     * when the work draft already had it; {@code meta.replayed} is false in both (no idempotency key, the
     * work draft's UNIQUE document is the natural key, so an {@code Idempotency-Key} header is not read). The
     * request takes no body: any body byte is 400, like D-AI-02 and D-CP-01.
     */
    @PostMapping(path = WORK_DOCUMENT_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiSuccess<DocumentDetailResponse>> prepare(
            Principal principal,
            @PathVariable("workProjectId") String workProjectId, HttpServletRequest request) throws IOException {
        long id = DecimalStrings.id(workProjectId);
        if (request.getInputStream().read() != -1) throw new ApiException(ErrorCode.INVALID_REQUEST);
        var prepared = service.prepare(AuthPrincipal.requireProfileId(principal), id);
        ApiSuccess<DocumentDetailResponse> body = ApiSuccess.of(prepared.document());
        if (!prepared.created()) {
            return ResponseEntity.ok(body);
        }
        return ResponseEntity.created(URI.create("/api/documents/" + prepared.document().document().contentDocumentId()))
                .body(body);
    }

    /** EP-WR-13: 200 WorkDocument; a work draft without a document is {@code document: null}, not 404/204. */
    @GetMapping(path = WORK_DOCUMENT_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<WorkDocumentResponse> workDocument(Principal principal, @PathVariable("workProjectId") String workProjectId) {
        return ApiSuccess.of(service.workDocument(AuthPrincipal.requireProfileId(principal), DecimalStrings.id(workProjectId)));
    }

    /** EP-WR-03: 200 DocumentDetail of a W1 document; any other document (onboarding result included) is 404. */
    @GetMapping(path = DOCUMENT_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<DocumentDetailResponse> document(Principal principal, @PathVariable("documentId") String documentId) {
        return ApiSuccess.of(service.document(AuthPrincipal.requireProfileId(principal), DecimalStrings.id(documentId)));
    }

    // ---- W1-2 (API B13.4): versions, the author's edits and the confirmation --------------------------------

    /**
     * EP-WR-06: 200 {@code Page<ContentRevision>}. The query is parsed from the raw parameter map by
     * {@link RevisionListQuery#parse} (unknown/repeated parameters, non-integer page/size and anything but
     * {@code true}/{@code false} for {@code confirmedOnly} are 400, out-of-range page/size 422), not by Spring's
     * conversion. Empty documents, an empty confirmation history and pages past the last are 200 with
     * {@code items: []} and the totals of the filter.
     */
    @GetMapping(path = REVISIONS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<PageResponse<ContentRevisionResponse>> revisions(Principal principal, @PathVariable("documentId") String documentId,
                                                                       HttpServletRequest request) {
        long id = DecimalStrings.id(documentId);
        return ApiSuccess.of(service.revisionPage(AuthPrincipal.requireProfileId(principal), id, RevisionListQuery.parse(request.getParameterMap())));
    }

    /** EP-WR-07: 200 ContentRevision; another document's version, like an unknown one, is 404. */
    @GetMapping(path = REVISION_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<ContentRevisionResponse> revision(Principal principal, @PathVariable("documentId") String documentId,
                                                        @PathVariable("revisionId") String revisionId) {
        long document = DecimalStrings.id(documentId);
        long revision = DecimalStrings.id(revisionId);
        return ApiSuccess.of(service.revisionDetail(AuthPrincipal.requireProfileId(principal), document, revision));
    }

    /**
     * EP-WR-08: 201 {@code DocumentRevisionMutation} with {@code Location: /api/documents/{id}/revisions/{revisionId}}
     * (the new version, API 3.3) when the service created a version; 200 without {@code Location} when the title
     * and body equal the current text (no-op, nothing written). {@code meta.replayed} is false in both: there is
     * no idempotency key (a resend of a lost response gets 409, B13.4). Path ID (400) before the body (400/422).
     */
    @PostMapping(path = REVISIONS_PATH, consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiSuccess<DocumentRevisionMutationResponse>> saveRevision(
            Principal principal,
            @PathVariable("documentId") String documentId, @RequestBody RevisionCreateRequest request) {
        long id = DecimalStrings.id(documentId);
        var saved = service.saveRevision(AuthPrincipal.requireProfileId(principal), id, request.toCommand());
        ApiSuccess<DocumentRevisionMutationResponse> body = ApiSuccess.of(saved.result());
        if (!saved.created()) {
            return ResponseEntity.ok(body);
        }
        return ResponseEntity.created(URI.create("/api/documents/" + saved.result().document().contentDocumentId()
                + "/revisions/" + saved.result().revision().contentRevisionId())).body(body);
    }

    /**
     * EP-WR-10: 200 DocumentDetail for the first confirmation and for the repeated one alike (the service decides
     * which, before the version and product checks); {@code meta.replayed} stays false (not an idempotent replay).
     */
    @PutMapping(path = CONFIRMATION_PATH, consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<DocumentDetailResponse> confirm(Principal principal, @PathVariable("documentId") String documentId,
                                                      @RequestBody ConfirmRevisionRequest request) {
        long id = DecimalStrings.id(documentId);
        return ApiSuccess.of(service.confirm(AuthPrincipal.requireProfileId(principal), id, request.toCommand()).document());
    }

    // ---- W1-3 (API B13.4): AI drafts --------------------------------------------------------------------

    /**
     * EP-WR-05: <b>202</b> {@code AiJobAccepted} with {@code Location: /api/ai-jobs/{id}} for a new acceptance and for
     * a same-key replay alike; only {@code data.replayed}/{@code meta.replayed} tell them apart. Acceptance is not
     * generation: the worker runs the job after commit, and the client polls D-AI-01. Order: JSON parsing 400
     * (converter, strict: unknown fields such as {@code provider}/{@code modelName}/{@code promptVersion} are 400) →
     * path ID 400 → {@code Idempotency-Key} 400 → {@code expectedVersion} 400/422 → service (404, 409, 422, 429 with
     * {@code Retry-After}, 503).
     */
    @PostMapping(path = GENERATIONS_PATH, consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiSuccess<AiJobAcceptedResponse>> generate(
            Principal principal,
            @PathVariable("documentId") String documentId,
            @RequestHeader(value = IdempotencyKeys.HEADER, required = false) String idempotencyKey,
            @RequestBody ProductDescriptionGenerationRequest request) {
        long id = DecimalStrings.id(documentId);
        AiJobAcceptedResponse accepted = generation.accept(AuthPrincipal.requireProfileId(principal), request.toCommand(id, idempotencyKey));
        return ResponseEntity.accepted().location(URI.create(accepted.statusUrl()))
                .body(ApiSuccess.of(accepted, accepted.replayed()));
    }

    /**
     * EP-WR-09: 200 DocumentDetail, both when the AI draft became current and when it already was (no-op);
     * {@code meta.replayed} stays false. Path ID (400) before the body (400/422).
     */
    @PutMapping(path = CURRENT_REVISION_PATH, consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<DocumentDetailResponse> selectGenerated(Principal principal, @PathVariable("documentId") String documentId,
                                                              @RequestBody SelectGeneratedRevisionRequest request) {
        long id = DecimalStrings.id(documentId);
        return ApiSuccess.of(service.selectGenerated(AuthPrincipal.requireProfileId(principal), id, request.toCommand()));
    }
}
