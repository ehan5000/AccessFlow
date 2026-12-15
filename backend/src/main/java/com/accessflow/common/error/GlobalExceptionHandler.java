package com.accessflow.common.error;

import com.accessflow.common.web.RequestIdFilter;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Translates every failure into an RFC 9457 {@code application/problem+json} response.
 *
 * <p>Clients receive a stable {@code code}, a safe human-readable {@code detail} and the
 * {@code requestId} that correlates with server logs. Stack traces, SQL and constraint
 * internals are logged but never returned.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Database constraint names mapped to the business error they represent. */
    private static final Map<String, ErrorCode> CONSTRAINT_CODES = Map.of(
            "ux_access_grant_one_active", ErrorCode.DUPLICATE_GRANT,
            "ux_access_request_one_pending", ErrorCode.DUPLICATE_PENDING_REQUEST,
            "ux_app_user_email", ErrorCode.EMAIL_TAKEN,
            "ux_protected_resource_name", ErrorCode.RESOURCE_NAME_TAKEN,
            "ck_request_no_self_review", ErrorCode.SELF_APPROVAL_FORBIDDEN);

    private static final Map<ErrorCode, String> CONSTRAINT_MESSAGES = Map.of(
            ErrorCode.DUPLICATE_GRANT, "The user already holds active access to this resource.",
            ErrorCode.DUPLICATE_PENDING_REQUEST, "A pending request for this resource already exists.",
            ErrorCode.EMAIL_TAKEN, "That email address is already registered.",
            ErrorCode.RESOURCE_NAME_TAKEN, "A resource with that name already exists.",
            ErrorCode.SELF_APPROVAL_FORBIDDEN, "You cannot review your own access request.");

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> handleApiException(ApiException ex) {
        if (ex.code().status().is5xxServerError()) {
            log.error("Request failed: {}", ex.getMessage(), ex);
        } else {
            log.debug("Request rejected: {} {}", ex.code(), ex.getMessage());
        }
        return problem(ex.code(), ex.getMessage());
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> handleOptimisticLock(OptimisticLockingFailureException ex) {
        log.info("Optimistic lock conflict: {}", ex.getMessage());
        return problem(ErrorCode.CONCURRENT_MODIFICATION,
                "This record was changed by someone else. Reload and try again.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> handleIntegrity(DataIntegrityViolationException ex) {
        ErrorCode code = constraintCode(ex);
        if (code == null) {
            log.warn("Unmapped data integrity violation", ex);
            return problem(ErrorCode.BAD_REQUEST, "The request conflicts with existing data.");
        }
        log.info("Constraint violation mapped to {}", code);
        return problem(code, CONSTRAINT_MESSAGES.get(code));
    }

    @ExceptionHandler({AccessDeniedException.class, AuthorizationDeniedException.class})
    ResponseEntity<ProblemDetail> handleAccessDenied(RuntimeException ex) {
        return problem(ErrorCode.ACCESS_DENIED, "You do not have permission to perform this action.");
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex) {
        List<Map<String, String>> errors = ex.getConstraintViolations().stream()
                .map(v -> Map.of("field", String.valueOf(v.getPropertyPath()), "message", v.getMessage()))
                .toList();
        ResponseEntity<ProblemDetail> response = problem(ErrorCode.VALIDATION_FAILED, "One or more fields are invalid.");
        response.getBody().setProperty("errors", errors);
        return response;
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return problem(ErrorCode.BAD_REQUEST, "Invalid value for parameter '" + ex.getName() + "'.");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return problem(ErrorCode.INTERNAL_ERROR, "An unexpected error occurred. Reference: " + requestId());
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> Map.of("field", fe.getField(),
                        "message", fe.getDefaultMessage() == null ? "is invalid" : fe.getDefaultMessage()))
                .toList();
        ProblemDetail body = build(ErrorCode.VALIDATION_FAILED, "One or more fields are invalid.");
        body.setProperty("errors", errors);
        return ResponseEntity.status(ErrorCode.VALIDATION_FAILED.status()).body(body);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
                                                                            HttpHeaders headers, HttpStatusCode status,
                                                                            WebRequest request) {
        List<Map<String, String>> errors = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream().map(error -> Map.of(
                        "field", String.valueOf(result.getMethodParameter().getParameterName()),
                        "message", error.getDefaultMessage() == null ? "is invalid" : error.getDefaultMessage())))
                .toList();
        ProblemDetail body = build(ErrorCode.VALIDATION_FAILED, "One or more parameters are invalid.");
        body.setProperty("errors", errors);
        return ResponseEntity.status(ErrorCode.VALIDATION_FAILED.status()).body(body);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        ProblemDetail body = build(ErrorCode.BAD_REQUEST, "The request body is missing or malformed.");
        return ResponseEntity.status(ErrorCode.BAD_REQUEST.status()).body(body);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode statusCode,
                                                          WebRequest request) {
        // Framework-level errors (405, 415, 404 for unknown routes...) get the same envelope.
        if (body instanceof ProblemDetail problemDetail) {
            problemDetail.setProperty("code", statusCode.value() == 404 ? ErrorCode.NOT_FOUND.name() : ErrorCode.BAD_REQUEST.name());
            problemDetail.setProperty("requestId", requestId());
            problemDetail.setProperty("timestamp", Instant.now().toString());
        }
        return super.createResponseEntity(body, headers, statusCode, request);
    }

    public static ProblemDetail build(ErrorCode code, String detail) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(code.status(), detail);
        problemDetail.setTitle(code.title());
        problemDetail.setType(URI.create("https://accessflow.dev/problems/" + code.name().toLowerCase(Locale.ROOT).replace('_', '-')));
        problemDetail.setProperty("code", code.name());
        problemDetail.setProperty("requestId", requestId());
        problemDetail.setProperty("timestamp", Instant.now().toString());
        return problemDetail;
    }

    private static ResponseEntity<ProblemDetail> problem(ErrorCode code, String detail) {
        return ResponseEntity.status(code.status()).body(build(code, detail));
    }

    private static String requestId() {
        String id = MDC.get(RequestIdFilter.MDC_KEY);
        return id == null ? "n/a" : id;
    }

    static ErrorCode constraintCode(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message == null) {
                continue;
            }
            for (Map.Entry<String, ErrorCode> entry : CONSTRAINT_CODES.entrySet()) {
                if (message.contains(entry.getKey())) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }
}
