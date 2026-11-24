package com.group11.qaryati.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import com.group11.qaryati.config.QaryatiProperties;

/**
 * The browser's login: the same server-side session as a bearer token, out of reach of page scripts.
 * Configured via QaryatiProperties by AliFoq.
 * 
 * @author AliFoq
 */
@Component
public class SessionCookies {
    static final String NAME = "qaryati_session";
    private final QaryatiProperties properties;

    public SessionCookies() {
        this(new QaryatiProperties(null, null, null));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SessionCookies(QaryatiProperties properties) {
        this.properties = properties != null ? properties : new QaryatiProperties(null, null, null);
    }

    public Optional<String> read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return Optional.empty();
        for (Cookie cookie : cookies) {
            if (cookie != null && NAME.equals(cookie.getName())) {
                return Optional.ofNullable(cookie.getValue());
            }
        }
        return Optional.empty();
    }

    public void write(HttpServletRequest request, HttpServletResponse response, String token, Instant expires) {
        add(response, build(request, token, Duration.between(Instant.now(), expires)));
    }

    public void clear(HttpServletRequest request, HttpServletResponse response) {
        add(response, build(request, "", Duration.ZERO));
    }

    private ResponseCookie build(HttpServletRequest request, String value, Duration maxAge) {
        // Secure follows the request, so the cookie still works on local HTTP during development.
        return ResponseCookie.from(NAME, value).httpOnly(true).secure(request.isSecure())
                .sameSite(properties.auth().cookieSameSite())
                .path(properties.auth().cookiePath())
                .maxAge(maxAge)
                .build();
    }

    private void add(HttpServletResponse response, ResponseCookie cookie) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
