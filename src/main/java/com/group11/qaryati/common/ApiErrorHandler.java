package com.group11.qaryati.common;

import java.net.URI;
import java.time.Instant;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import com.group11.qaryati.common.exception.BaseDomainException;

/**
 * Global REST controller advice standardizing error responses using RFC 7807 Problem Details
 * while providing correlation ID tracing and full backward compatibility.
 */
@RestControllerAdvice
public class ApiErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);

    @ExceptionHandler(BaseDomainException.class)
    public ResponseEntity<ProblemDetail> handleDomainException(BaseDomainException ex, HttpServletRequest request) {
        if (ex.getStatusCode().is5xxServerError()) {
            log.warn("Domain error [status={}, correlationId={}]: {}",
                    ex.getStatusCode().value(), MDC.get(CorrelationIdFilter.MDC_KEY), ex.getReason(), ex);
        }
        return buildProblem(ex.getStatusCode(), ex.getTitle(), ex.getReason(), ex.getType(), request);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleStatus(ResponseStatusException ex, HttpServletRequest request) {
        String detail = ex.getReason() == null ? "Request failed" : ex.getReason();
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        String title = status != null ? status.getReasonPhrase() : "Error";
        var problem = buildProblem(ex.getStatusCode(), title, detail, null, request);
        return ResponseEntity.status(problem.getStatusCode()).headers(ex.getHeaders()).body(problem.getBody());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        log.warn("Data integrity conflict [correlationId={}]: {}",
                MDC.get(CorrelationIdFilter.MDC_KEY), ex.getMostSpecificCause().getMessage());
        return buildProblem(HttpStatus.CONFLICT, "Conflict", "The operation conflicts with stored data", null, request);
    }

    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<ProblemDetail> handleConcurrent(ConcurrencyFailureException ex, HttpServletRequest request) {
        log.warn("Concurrency failure [correlationId={}]: {}",
                MDC.get(CorrelationIdFilter.MDC_KEY), ex.getMessage());
        return buildProblem(HttpStatus.CONFLICT, "Conflict", "Concurrent change detected; reload and retry", null, request);
    }

    @ExceptionHandler({
            org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.bind.MissingRequestHeaderException.class
    })
    public ResponseEntity<ProblemDetail> handleMalformed(Exception ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.BAD_REQUEST, "Bad Request", "Invalid request format or parameter", null, request);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleForbidden(AccessDeniedException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.FORBIDDEN, "Forbidden", "Access denied", null, request);
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<ProblemDetail> handleValidation(BindException ex, HttpServletRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .sorted(java.util.Comparator.comparing(org.springframework.validation.FieldError::getField)
                        .thenComparing(error -> error.getDefaultMessage() == null ? "" : error.getDefaultMessage()))
                .findFirst()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .orElse("Invalid request");
        return buildProblem(HttpStatus.BAD_REQUEST, "Bad Request", message, null, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
        if (ex instanceof org.springframework.web.ErrorResponse errorResponse) {
            HttpStatus resolved = HttpStatus.resolve(errorResponse.getStatusCode().value());
            String title = resolved != null ? resolved.getReasonPhrase() : "Error";
            // Framework ErrorResponse details can contain parser, binding, or server diagnostics.
            // Keep the status contract while returning the same safe generic detail as other unknown failures.
            if (errorResponse.getStatusCode().is5xxServerError()) {
                log.error("Unhandled framework exception [path={}, correlationId={}]",
                        request != null ? request.getRequestURI() : "",
                        MDC.get(CorrelationIdFilter.MDC_KEY), ex);
            }
            return buildProblem(errorResponse.getStatusCode(), title, "Request failed", null, request);
        }
        log.error("Unhandled exception [path={}, correlationId={}]",
                request != null ? request.getRequestURI() : "",
                MDC.get(CorrelationIdFilter.MDC_KEY), ex);
        return buildProblem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                "An unexpected internal error occurred", null, request);
    }

    private ResponseEntity<ProblemDetail> buildProblem(HttpStatusCode status, String title, String detail, URI type, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail != null ? detail : "Request failed");
        problem.setTitle(title != null ? title : "Error");
        problem.setType(type != null ? type : URI.create("about:blank"));
        if (request != null) {
            try {
                problem.setInstance(URI.create(request.getRequestURI()));
            } catch (Exception ignored) { }
        }

        Instant now = Instant.now();
        // RFC 7807 extension properties (flattened at root by Jackson via @JsonAnyGetter)
        problem.setProperty("time", now.toString());
        problem.setProperty("timestamp", now.toString());
        problem.setProperty("message", detail != null ? detail : "Request failed");

        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (correlationId != null && !correlationId.isBlank()) {
            problem.setProperty("correlationId", correlationId);
        }

        return ResponseEntity.status(status).body(problem);
    }
}
