package com.group11.qaryati.common;

import java.net.URI;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.regex.Pattern;
import java.time.Instant;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.server.ResponseStatusException;
import com.group11.qaryati.common.exception.BaseDomainException;

/**
 * Global REST controller advice standardizing error responses using RFC 7807 Problem Details
 * while providing correlation ID tracing and full backward compatibility.
 */
@RestControllerAdvice
public class ApiErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);
    private static final Pattern SQL_STATE = Pattern.compile("[0-9A-Z]{5}");
    private static final String GENERIC_SERVER_ERROR = "An unexpected internal error occurred";

    @ExceptionHandler(BaseDomainException.class)
    public ResponseEntity<ProblemDetail> handleDomainException(BaseDomainException ex, HttpServletRequest request) {
        if (ex.getStatusCode().is5xxServerError() && !logDatabaseFailure(ex, ex.getStatusCode().value())) {
            log.warn("Domain error [status={}, correlationId={}]: {}",
                    ex.getStatusCode().value(), MDC.get(CorrelationIdFilter.MDC_KEY), ex.getReason(), ex);
        }
        return buildProblem(ex.getStatusCode(), ex.getTitle(), ex.getReason(), ex.getType(), request);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleStatus(ResponseStatusException ex, HttpServletRequest request) {
        boolean serverError = ex.getStatusCode().is5xxServerError();
        boolean internalServerError = ex.getStatusCode().value() == HttpStatus.INTERNAL_SERVER_ERROR.value();
        if (serverError && !logDatabaseFailure(ex, ex.getStatusCode().value())) {
            log.error("ResponseStatusException produced an HTTP server error [status={}, path={}, correlationId={}]",
                    ex.getStatusCode().value(), request != null ? request.getRequestURI() : "",
                    MDC.get(CorrelationIdFilter.MDC_KEY), ex);
        }
        String detail = internalServerError ? GENERIC_SERVER_ERROR
                : (ex.getReason() == null ? "Request failed" : ex.getReason());
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        String title = status != null ? status.getReasonPhrase() : "Error";
        var problem = buildProblem(ex.getStatusCode(), title, detail, null, request);
        return ResponseEntity.status(problem.getStatusCode()).headers(ex.getHeaders()).body(problem.getBody());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoResource(NoResourceFoundException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.NOT_FOUND, "Resource Not Found", "The requested resource was not found", null, request);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        logDatabaseFailure(ex, 409);
        return buildProblem(HttpStatus.CONFLICT, "Conflict", "The operation conflicts with stored data", null, request);
    }

    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<ProblemDetail> handleConcurrent(ConcurrencyFailureException ex, HttpServletRequest request) {
        logDatabaseFailure(ex, 409);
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

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .orElse("Invalid request");
        return buildProblem(HttpStatus.BAD_REQUEST, "Bad Request", message, null, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
        if (ex instanceof org.springframework.web.ErrorResponse errorResponse) {
            ProblemDetail body = errorResponse.getBody();
            HttpStatusCode statusCode = errorResponse.getStatusCode();
            boolean serverError = statusCode.is5xxServerError();
            boolean internalServerError = statusCode.value() == HttpStatus.INTERNAL_SERVER_ERROR.value();
            if (serverError && !logDatabaseFailure(ex, statusCode.value())) {
                log.error("Server error response [status={}, path={}, correlationId={}]",
                        statusCode.value(), request != null ? request.getRequestURI() : "",
                        MDC.get(CorrelationIdFilter.MDC_KEY), ex);
            }
            HttpStatus resolved = HttpStatus.resolve(statusCode.value());
            String title = body.getTitle() != null ? body.getTitle()
                    : (resolved != null ? resolved.getReasonPhrase() : "Error");
            String detail = internalServerError ? GENERIC_SERVER_ERROR : body.getDetail();
            var problem = buildProblem(statusCode, title, detail, internalServerError ? null : body.getType(), request);
            return ResponseEntity.status(statusCode).headers(errorResponse.getHeaders()).body(problem.getBody());
        }
        if (!logDatabaseFailure(ex, 500)) {
            log.error("Unhandled exception [path={}, correlationId={}]",
                    request != null ? request.getRequestURI() : "",
                    MDC.get(CorrelationIdFilter.MDC_KEY), ex);
        }
        return buildProblem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                GENERIC_SERVER_ERROR, null, request);
    }

    private static boolean logDatabaseFailure(Throwable failure, int status) {
        var pending = new ArrayDeque<Throwable>();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        pending.add(failure);
        Throwable databaseFailure = null;
        String state = null;
        while (!pending.isEmpty()) {
            Throwable current = pending.removeFirst();
            if (!seen.add(current)) continue;
            if (current instanceof SQLException sql) {
                databaseFailure = sql;
                if (sql.getSQLState() != null && SQL_STATE.matcher(sql.getSQLState()).matches()) {
                    state = sql.getSQLState();
                    break;
                }
                if (sql.getNextException() != null) pending.add(sql.getNextException());
            } else if (databaseFailure == null && (current instanceof DataAccessException
                    || current instanceof jakarta.persistence.PersistenceException)) {
                databaseFailure = current;
            }
            if (current.getCause() != null) pending.add(current.getCause());
            Collections.addAll(pending, current.getSuppressed());
        }
        if (databaseFailure == null) return false;
        log.atLevel(status >= 500 ? org.slf4j.event.Level.ERROR : org.slf4j.event.Level.WARN)
                .log("Database failure [status={}, correlationId={}, type={}, sqlState={}]",
                        status, MDC.get(CorrelationIdFilter.MDC_KEY),
                        databaseFailure.getClass().getSimpleName(), state == null ? "unavailable" : state);
        return true;
    }

    private ResponseEntity<ProblemDetail> buildProblem(HttpStatusCode status, String title, String detail, URI type, HttpServletRequest request) {
        return ResponseEntity.status(status).body(createProblem(status, title, detail, type, request));
    }

    static ProblemDetail createProblem(HttpStatusCode status, String title, String detail, URI type,
            HttpServletRequest request) {
        String safeDetail = detail != null ? detail : "Request failed";
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, safeDetail);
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
        problem.setProperty("message", safeDetail);
        // Keep the legacy alias emitted by filter-level security errors on every REST error response.
        problem.setProperty("error", safeDetail);

        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (correlationId != null && !correlationId.isBlank()) {
            problem.setProperty("correlationId", correlationId);
        }

        return problem;
    }
}
