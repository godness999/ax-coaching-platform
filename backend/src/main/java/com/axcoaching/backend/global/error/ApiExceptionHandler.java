package com.axcoaching.backend.global.error;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> business(ApiException exception) {
        return response(exception.code(), exception.fieldErrors(), exception.details());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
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

    @ExceptionHandler(NoResourceFoundException.class)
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
                                               Map<String, String> details) {
        return ResponseEntity.status(code.status).body(new ApiError(
                new ApiError.Error(code.name(), code.message, fields, details),
                new ApiError.Meta("req_" + UUID.randomUUID(), false)));
    }
}
