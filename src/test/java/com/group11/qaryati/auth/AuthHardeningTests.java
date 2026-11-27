package com.group11.qaryati.auth;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.group11.qaryati.common.validation.NoControlChars;
import com.group11.qaryati.common.validation.NoControlCharsValidator;
import com.group11.qaryati.config.QaryatiProperties;
import static org.assertj.core.api.Assertions.*;

class AuthHardeningTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void rateLimitingDisabledPassesRequestsThrough() throws Exception {
        QaryatiProperties props = new QaryatiProperties(null, null, null, null,
                new QaryatiProperties.RateLimitProperties(false, 1, 1, 1));
        RateLimitingFilter filter = new RateLimitingFilter(props);

        for (int i = 0; i < 5; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(200);
        }
    }

    @Test
    void rateLimitingEnforcesTieredQuotasWithRetryAfterAndResetsNextMinute() throws Exception {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-06-01T12:00:15Z"));
        Clock clock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };
        QaryatiProperties props = new QaryatiProperties(null, null, null, null,
                new QaryatiProperties.RateLimitProperties(true, 2, 5, 1));
        RateLimitingFilter filter = new RateLimitingFilter(props, clock);

        for (int i = 0; i < 2; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("POST", "/api/v1/auth/login"), res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(200);
        }

        MockHttpServletResponse blocked = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("POST", "/api/v1/auth/login"), blocked, new MockFilterChain());
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader("Retry-After")).isEqualTo("45");
        JsonNode body = JSON.readTree(blocked.getContentAsString());
        assertThat(body.get("status").asInt()).isEqualTo(429);
        assertThat(body.get("message").asText()).contains("Rate limit");

        // Advancing into the next minute resets the fixed window cleanly.
        now.set(Instant.parse("2026-06-01T12:01:02Z"));
        MockHttpServletResponse recovered = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("POST", "/api/v1/auth/login"), recovered, new MockFilterChain());
        assertThat(recovered.getStatus()).isEqualTo(200);
    }

    @Test
    void bearerTokenFilterValidatesRefererWhenOriginAbsent() throws Exception {
        SessionService sessions = Mockito.mock(SessionService.class);
        SessionCookies cookies = new SessionCookies();
        String validToken = "a".repeat(43);
        Mockito.when(sessions.findUser(validToken))
                .thenReturn(Optional.of(new ApiPrincipal(1L, "editor@example.test", "EDITOR")));

        BearerTokenFilter filter = new BearerTokenFilter(sessions, cookies);
        try {
            MockHttpServletRequest evilReferer = new MockHttpServletRequest("POST", "/api/v1/edit-requests");
            evilReferer.setCookies(new jakarta.servlet.http.Cookie(SessionCookies.NAME, validToken));
            evilReferer.addHeader(BearerTokenFilter.CSRF_HEADER, "1");
            evilReferer.addHeader("Referer", "https://attacker.example/exploit.html");
            MockHttpServletResponse evilRes = new MockHttpServletResponse();
            filter.doFilter(evilReferer, evilRes, new MockFilterChain());
            assertThat(evilRes.getStatus()).isEqualTo(403);

            SecurityContextHolder.clearContext();
            MockHttpServletRequest sameSiteReferer = new MockHttpServletRequest("POST", "/api/v1/edit-requests");
            sameSiteReferer.setServerName("localhost");
            sameSiteReferer.setServerPort(80);
            sameSiteReferer.setCookies(new jakarta.servlet.http.Cookie(SessionCookies.NAME, validToken));
            sameSiteReferer.addHeader(BearerTokenFilter.CSRF_HEADER, "1");
            sameSiteReferer.addHeader("Referer", "http://localhost/review.html");
            MockHttpServletResponse okRes = new MockHttpServletResponse();
            filter.doFilter(sameSiteReferer, okRes, new MockFilterChain());
            assertThat(okRes.getStatus()).isEqualTo(200);
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void controlCharacterValidatorRejectsIsoControlCharsExceptWhitespace() {
        NoControlCharsValidator validator = new NoControlCharsValidator();
        validator.initialize(new NoControlChars() {
            @Override public Class<? extends java.lang.annotation.Annotation> annotationType() { return NoControlChars.class; }
            @Override public String message() { return "invalid"; }
            @Override public boolean allowWhitespaceControls() { return true; }
            @Override public Class<?>[] groups() { return new Class<?>[0]; }
            @Override public Class<? extends jakarta.validation.Payload>[] payload() { return new Class[0]; }
        });

        assertThat(validator.isValid(null, null)).isTrue();
        assertThat(validator.isValid("قرية بيتا\nسطر ثاني\tملاحظة", null)).isTrue();
        assertThat(validator.isValid("bad\u0000name", null)).isFalse();
        assertThat(validator.isValid("ansi\u001B[31m", null)).isFalse();
    }
}
