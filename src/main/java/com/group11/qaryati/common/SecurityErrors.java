package com.group11.qaryati.common;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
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

        ProblemDetail body = ApiErrorHandler.createProblem(HttpStatusCode.valueOf(status), title, safeMessage, null, request);
        Map<String, Object> flattened = new LinkedHashMap<>();
        flattened.put("type", body.getType().toString());
        flattened.put("title", body.getTitle());
        flattened.put("status", body.getStatus());
        flattened.put("detail", body.getDetail());
        if (body.getInstance() != null) flattened.put("instance", body.getInstance().toString());
        if (body.getProperties() != null) flattened.putAll(body.getProperties());

        response.setStatus(status);
        response.setContentType("application/problem+json;charset=UTF-8");
        response.getWriter().write(JSON.writeValueAsString(flattened));
    }
}
