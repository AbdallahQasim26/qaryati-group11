package com.group11.qaryati.common;

import java.io.IOException;
import java.time.Instant;
import jakarta.servlet.http.HttpServletResponse;

/** Same time/status/message envelope as controller errors; error is a compatibility alias. */
public final class SecurityErrors {
    private SecurityErrors() { }
    public static void write(HttpServletResponse response,int status,String message) throws IOException {
        // Callers supply fixed server-owned messages, never request values or exception text.
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"time\":\""+Instant.now()+"\",\"status\":"+status
            +",\"message\":\""+message+"\",\"error\":\""+message+"\"}");
    }
}
