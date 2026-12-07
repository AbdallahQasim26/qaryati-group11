package com.group11.qaryati.common;

import java.net.URI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import com.group11.qaryati.common.exception.*;
import static org.assertj.core.api.Assertions.*;

/**
 * Unit test suite verifying RFC 7807 Problem Details and domain exception handling.
 * 
 * @author AliFoq
 */
class ApiErrorHandlerTests {

    private ApiErrorHandler handler;
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        handler = new ApiErrorHandler();
        request = new MockHttpServletRequest("GET", "/api/v1/test-endpoint");
        MDC.put(CorrelationIdFilter.MDC_KEY, "test-corr-12345");
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void logsSqlStateAndCorrelationWithoutDriverMessagesOrStackTraces() {
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(ApiErrorHandler.class);
        var capture = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        capture.start();
        logger.addAppender(capture);
        try {
            String privateValue = "synthetic-private-row-value";
            var driver = new java.sql.SQLException("Driver detail: " + privateValue, "23505");
            var translated = new DataIntegrityViolationException("SQL detail: " + privateValue, driver);
            var conflict = handler.handleIntegrity(translated, request);
            var wrapped = handler.handleStatus(new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    privateValue, translated), request);
            var unexpected = handler.handleUnexpected(new IllegalStateException(privateValue, translated), request);

            assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(wrapped.getBody().getDetail()).doesNotContain(privateValue);
            assertThat(unexpected.getBody().getDetail()).doesNotContain(privateValue);
            assertThat(capture.list).hasSize(3).allSatisfy(event -> {
                assertThat(event.getFormattedMessage()).contains("23505", "test-corr-12345", "SQLException")
                        .doesNotContain(privateValue);
                assertThat(event.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(capture);
            capture.stop();
        }
    }

    @Test
    @DisplayName("ResourceNotFoundException generates RFC 7807 ProblemDetail with 404")
    void testResourceNotFoundException() {
        ResourceNotFoundException ex = new ResourceNotFoundException("Village not found");
        ResponseEntity<ProblemDetail> response = handler.handleDomainException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(404);
        assertThat(body.getTitle()).isEqualTo("Resource Not Found");
        assertThat(body.getDetail()).isEqualTo("Village not found");
        assertThat(body.getType()).isEqualTo(URI.create("about:blank"));
        assertThat(body.getInstance()).isEqualTo(URI.create("/api/v1/test-endpoint"));
        assertThat(body.getProperties()).containsEntry("message", "Village not found");
        assertThat(body.getProperties()).containsEntry("error", "Village not found");
        assertThat(body.getProperties()).containsEntry("correlationId", "test-corr-12345");
        assertThat(body.getProperties()).containsKey("time");
        assertThat(body.getProperties()).containsKey("timestamp");
    }

    @Test
    @DisplayName("ConflictException generates RFC 7807 ProblemDetail with 409")
    void testConflictException() {
        ConflictException ex = new ConflictException("An identical contribution is already pending");
        ResponseEntity<ProblemDetail> response = handler.handleDomainException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(409);
        assertThat(body.getTitle()).isEqualTo("Conflict");
        assertThat(body.getDetail()).isEqualTo("An identical contribution is already pending");
        assertThat(body.getProperties()).containsEntry("message", "An identical contribution is already pending");
        assertThat(body.getProperties()).containsEntry("correlationId", "test-corr-12345");
    }

    @Test
    @DisplayName("ValidationException generates RFC 7807 ProblemDetail with 400")
    void testValidationException() {
        ValidationException ex = new ValidationException("Invalid page or size (1-100)");
        ResponseEntity<ProblemDetail> response = handler.handleDomainException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(400);
        assertThat(body.getTitle()).isEqualTo("Bad Request");
        assertThat(body.getDetail()).isEqualTo("Invalid page or size (1-100)");
        assertThat(body.getProperties()).containsEntry("message", "Invalid page or size (1-100)");
        assertThat(body.getProperties()).containsEntry("error", "Invalid page or size (1-100)");
    }

    @Test
    @DisplayName("UnauthorizedException generates RFC 7807 ProblemDetail with 401")
    void testUnauthorizedException() {
        UnauthorizedException ex = new UnauthorizedException("Invalid email or password");
        ResponseEntity<ProblemDetail> response = handler.handleDomainException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(401);
        assertThat(body.getTitle()).isEqualTo("Unauthorized");
        assertThat(body.getDetail()).isEqualTo("Invalid email or password");
        assertThat(body.getProperties()).containsEntry("message", "Invalid email or password");
    }

    @Test
    @DisplayName("ForbiddenOperationException generates RFC 7807 ProblemDetail with 403")
    void testForbiddenOperationException() {
        ForbiddenOperationException ex = new ForbiddenOperationException("Access denied");
        ResponseEntity<ProblemDetail> response = handler.handleDomainException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(403);
        assertThat(body.getTitle()).isEqualTo("Forbidden");
        assertThat(body.getDetail()).isEqualTo("Access denied");
        assertThat(body.getProperties()).containsEntry("message", "Access denied");
    }

    @Test
    @DisplayName("ExternalServiceException generates RFC 7807 ProblemDetail with 502/504")
    void testExternalServiceException() {
        ExternalServiceException ex = new ExternalServiceException("External evidence source timed out");
        ResponseEntity<ProblemDetail> response = handler.handleDomainException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(502);
        assertThat(body.getTitle()).isEqualTo("Bad Gateway");
        assertThat(body.getDetail()).isEqualTo("External evidence source timed out");
        assertThat(body.getProperties()).containsEntry("message", "External evidence source timed out");
    }

    @Test
    @DisplayName("Legacy ResponseStatusException generates RFC 7807 ProblemDetail seamlessly")
    void testLegacyResponseStatusException() {
        ResponseStatusException ex = new ResponseStatusException(HttpStatus.NOT_FOUND, "Target not found");
        ResponseEntity<ProblemDetail> response = handler.handleStatus(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(404);
        assertThat(body.getDetail()).isEqualTo("Target not found");
        assertThat(body.getProperties()).containsEntry("message", "Target not found");
    }

    @Test
    @DisplayName("Unexpected Exception returns generic 500 ProblemDetail without leaking internals")
    void testUnexpectedExceptionFallback() {
        RuntimeException ex = new RuntimeException("SQL state 23505 secret column detail");
        ResponseEntity<ProblemDetail> response = handler.handleUnexpected(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(500);
        assertThat(body.getTitle()).isEqualTo("Internal Server Error");
        assertThat(body.getDetail()).isEqualTo("An unexpected internal error occurred");
        assertThat(body.getDetail()).doesNotContain("SQL");
        assertThat(body.getInstance()).isEqualTo(URI.create("/api/v1/test-endpoint"));
        assertThat(body.getProperties()).containsEntry("correlationId", "test-corr-12345");
    }

    @Test
    void serverResponseStatusExceptionsDoNotExposeTheirReason() {
        String privateDiagnostic = "SQL password_hash column is unavailable";

        ResponseEntity<ProblemDetail> response = handler.handleStatus(
                new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, privateDiagnostic), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().getDetail()).isEqualTo("An unexpected internal error occurred");
        assertThat(response.getBody().getProperties()).containsEntry("error", "An unexpected internal error occurred");
        assertThat(response.getBody().toString()).doesNotContain(privateDiagnostic, "password_hash");
    }

    @Test
    void frameworkErrorResponsesWithServerStatusDoNotExposeTheirDetail() {
        String privateDiagnostic = "jdbc:postgresql://private-host/internal_schema";

        ResponseEntity<ProblemDetail> response = handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, privateDiagnostic), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().getStatus()).isEqualTo(500);
        assertThat(response.getBody().getDetail()).isEqualTo("An unexpected internal error occurred");
        assertThat(response.getBody().toString()).doesNotContain(privateDiagnostic, "private-host", "internal_schema");
    }

    @Test
    void persistenceFailuresHaveActionableErrorsWithoutLeakingInternalDetails() {
        String privateDiagnostic = "internal fixture table and constraint";
        var concurrent = handler.handleConcurrent(new ConcurrencyFailureException(privateDiagnostic), request);
        var integrity = handler.handleIntegrity(new DataIntegrityViolationException(privateDiagnostic), request);
        assertThat(concurrent.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(concurrent.getBody().getDetail()).isEqualTo("Concurrent change detected; reload and retry");
        assertThat(integrity.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(integrity.getBody().getDetail()).isEqualTo("The operation conflicts with stored data");
        assertThat(integrity.getBody().getProperties()).containsEntry("correlationId", "test-corr-12345");
        assertThat(integrity.getBody().toString()).doesNotContain(privateDiagnostic);
    }

    @Test
    void missingErrorReasonAndCorrelationIdProduceASafeFallback() {
        MDC.remove(CorrelationIdFilter.MDC_KEY);
        var response = handler.handleStatus(new ResponseStatusException(HttpStatusCode.valueOf(599)), request);
        assertThat(response.getStatusCode().value()).isEqualTo(599);
        assertThat(response.getBody().getTitle()).isEqualTo("Error");
        assertThat(response.getBody().getDetail()).isEqualTo("Request failed");
        assertThat(response.getBody().getProperties()).doesNotContainKey("correlationId");
    }
}
