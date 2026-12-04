package com.axcoaching.backend.global.error;

import com.axcoaching.backend.global.web.RequestBodyLimitFilter.RequestBodyTooLargeException;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Maps every failure to the API.md 3.4 envelope and its fixed code table only (no extra codes).
 * The Content-Type is preset to JSON so the error body is written even when the request's
 * Accept header excluded JSON.
 */
@RestControllerAdvice
public class ApiExceptionHandler {
    /** API 3.4: 429 AI_RATE_LIMITED also carries {@code Retry-After} (seconds) from {@code details.retryAfterSeconds}. */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> business(ApiException exception) {
        ResponseEntity<ApiError> response = response(exception.code(), exception.fieldErrors(), exception.details());
        // details 값은 문자열·null·문자열 배열이다. 헤더에는 문자열 값만 쓰고, 배열 등은 문자열로 바꿔 넣지 않는다.
        if ((exception.code() == ErrorCode.AI_RATE_LIMITED || exception.code() == ErrorCode.AUTH_RATE_LIMITED)
                && exception.details().get("retryAfterSeconds") instanceof String retryAfter
                && retryAfter.matches("[1-9][0-9]{0,8}")) {
            return ResponseEntity.status(response.getStatusCode()).headers(response.getHeaders())
                    .header(HttpHeaders.RETRY_AFTER, retryAfter).body(response.getBody());
        }
        return response;
    }

    /** Unreadable JSON is 400, except a body over the 1 MiB limit (API 3.2), which is 413. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof RequestBodyTooLargeException) {
                return response(ErrorCode.REQUEST_TOO_LARGE, List.of(), Map.of());
            }
        }
        return response(ErrorCode.INVALID_REQUEST, List.of(), Map.of());
    }

    /**
     * API 3.2 413 also when a controller reads the body itself: the body-less routes (D-AI-02, D-CP-01,
     * EP-WR-12) check for any body byte, and that read fails with this exception before any message
     * converter is involved. Without this mapping it fell through to 500.
     */
    @ExceptionHandler(RequestBodyTooLargeException.class)
    public ResponseEntity<ApiError> tooLarge(RequestBodyTooLargeException exception) {
        return response(ErrorCode.REQUEST_TOO_LARGE, List.of(), Map.of());
    }

    /**
     * 400: wrong path/query type, and an Accept header that excludes JSON (the API only produces JSON,
     * API 3.1; 406 is not in the contract table).
     */
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, HttpMediaTypeNotAcceptableException.class})
    public ResponseEntity<ApiError> invalid(Exception exception) {
        return response(ErrorCode.INVALID_REQUEST, List.of(), Map.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> validation(MethodArgumentNotValidException exception) {
        var fields = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new ApiError.FieldError(error.getField(), "VALIDATION_FAILED",
                        "입력값을 확인해 주세요.")).toList();
        return response(ErrorCode.VALIDATION_FAILED, fields, Map.of());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> media(Exception exception) {
        return response(ErrorCode.UNSUPPORTED_MEDIA_TYPE, List.of(), Map.of());
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiError> multipart(MultipartException exception) {
        // Preserve the two limits when the Servlet resolver wraps Tomcat's parser exception.
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            switch (cause.getClass().getName()) {
                case "org.apache.tomcat.util.http.fileupload.impl.FileSizeLimitExceededException":
                    return response(ErrorCode.FILE_TOO_LARGE, List.of(), Map.of());
                case "org.apache.tomcat.util.http.fileupload.impl.SizeLimitExceededException":
                    return response(ErrorCode.REQUEST_TOO_LARGE, List.of(), Map.of());
                default:
                    break;
            }
        }
        var code = exception instanceof MaxUploadSizeExceededException
                ? ErrorCode.REQUEST_TOO_LARGE : ErrorCode.INVALID_REQUEST;
        return response(code, List.of(), Map.of());
    }

    /**
     * 404 for unknown paths and for methods a path does not implement: API 1 "구현하지 않은 라우트는
     * 등록하지 않고 404" (405 is not in the contract table).
     */
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class,
            HttpRequestMethodNotSupportedException.class})
    public ResponseEntity<ApiError> missing(Exception exception) {
        return response(ErrorCode.RESOURCE_NOT_FOUND, List.of(), Map.of());
    }

    @ExceptionHandler({DataAccessResourceFailureException.class, TransientDataAccessException.class,
            CannotCreateTransactionException.class})
    public ResponseEntity<ApiError> unavailable(Exception exception) {
        return response(ErrorCode.SERVICE_UNAVAILABLE, List.of(), Map.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception exception) {
        return response(ErrorCode.INTERNAL_ERROR, List.of(), Map.of());
    }

    private ResponseEntity<ApiError> response(ErrorCode code, List<ApiError.FieldError> fields,
                                               Map<String, Object> details) {
        return ResponseEntity.status(code.status).contentType(MediaType.APPLICATION_JSON).body(new ApiError(
                new ApiError.Error(code.name(), code.message, fields, details),
                ApiError.Meta.fresh()));
    }
}
