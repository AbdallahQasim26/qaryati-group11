package com.group11.qaryati.common;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;

/**
 * Serializes filter-level security errors in the same RFC 7807 Problem Details envelope as {@link ApiErrorHandler},
 * preserving {@code time}, {@code status}, {@code message}, and compatibility alias {@code error}.
 */
public final class SecurityErrors {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SecurityErrors() {
    }

    public static void write(HttpServletResponse response, int status, String message) throws IOException {
        write(null, response, status, message);
    }

    public static void write(HttpServletRequest request, HttpServletResponse response, int status, String message)
            throws IOException {
        HttpStatus resolved = HttpStatus.resolve(status);
        String title = resolved != null ? resolved.getReasonPhrase() : "Error";
        String safeMessage = message != null && !message.isBlank() ? message : title;
        Instant now = Instant.now();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", title);
        body.put("status", status);
        body.put("detail", safeMessage);
        if (request != null && request.getRequestURI() != null && !request.getRequestURI().isBlank()) {
            body.put("instance", request.getRequestURI());
        }
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (correlationId != null && !correlationId.isBlank()) {
            body.put("correlationId", correlationId);
        }
        body.put("time", now.toString());
        body.put("timestamp", now.toString());
        body.put("message", safeMessage);
        body.put("error", safeMessage);

        response.setStatus(status);
        response.setContentType("application/problem+json;charset=UTF-8");
        response.getWriter().write(JSON.writeValueAsString(body));
    }
}
