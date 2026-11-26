package com.group11.qaryati;

import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.AppUserRepository;
import com.group11.qaryati.auth.SessionService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class AuthCookieTests {
    private static final String COOKIE = "qaryati_session";
    private static final String CSRF = "X-Qaryati-Request";
    private static final String SESSION = "/api/v1/auth/session";
    private static final String DRAFT = """
            {"changeType":"CREATE","villageId":null,"baseHash":null,"draft":{"nameAr":"قرية اختبار","governorate":"Test"}}
            """;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired SessionService sessions;
    @Autowired PasswordEncoder passwords;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    @Test
    void repeatedLoginFailuresLimitTheNormalizedIdentityAndExposeRetryAfter() throws Exception {
        String body = """
                {"email":"unregistered-limit@example.test","password":"wrong-password"}
                """;
        for (int attempt = 0; attempt < 8; attempt++) {
            mvc.perform(post("/api/v1/auth/login").with(request -> {
                request.setRemoteAddr("192.0.2.21");
                return request;
            }).contentType(APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/v1/auth/login").with(request -> {
            request.setRemoteAddr("192.0.2.21");
            return request;
        }).header("X-Forwarded-For", "192.0.2.22").contentType(APPLICATION_JSON)
                .content(body.replace("unregistered-limit", "UNREGISTERED-LIMIT")))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429)).andExpect(cookie().doesNotExist(COOKIE));
        mvc.perform(post("/api/v1/auth/login").with(request -> {
            request.setRemoteAddr("192.0.2.22");
            return request;
        }).contentType(APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
    }

    private AppUser user(String name, String role) {
        return users.saveAndFlush(new AppUser(name + "@example.test", "Synthetic " + name,
                passwords.encode("correct-horse-battery"), role));
    }

    private Cookie cookieFor(AppUser user) {
        return new Cookie(COOKIE, sessions.issue(user).accessToken());
    }

    @Test void loginSetsAnHttpOnlyStrictCookieScopedToTheApi() throws Exception {
        user("login", "VISITOR");
        String header = mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON)
                        .content("{\"email\":\"login@example.test\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("VISITOR"))
                .andReturn().getResponse().getHeader("Set-Cookie");
        assertThat(header).startsWith(COOKIE + "=").contains("HttpOnly", "SameSite=Strict", "Path=/api", "Max-Age=");
        // Local HTTP must keep working; Secure follows the request.
        assertThat(header).doesNotContain("Secure");
    }

    @Test void cookieIsMarkedSecureOnHttps() throws Exception {
        user("secure", "VISITOR");
        String header = mvc.perform(post("/api/v1/auth/login").secure(true).contentType(APPLICATION_JSON)
                        .content("{\"email\":\"secure@example.test\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getHeader("Set-Cookie");
        assertThat(header).contains("Secure");
    }

    @Test void failedLoginSetsNoCookie() throws Exception {
        user("wrong", "VISITOR");
        assertThat(mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON)
                        .content("{\"email\":\"wrong@example.test\",\"password\":\"not-the-right-password\"}"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getHeader("Set-Cookie")).isNull();
    }

    @Test void disabledAccountAndOverlongUtf8PasswordCannotCreateASession() throws Exception {
        AppUser disabled = user("disabled-credentials", "VISITOR");
        user("utf8-credentials", "VISITOR");
        jdbc.update("UPDATE app_users SET active=false WHERE id=?", disabled.getId());

        for (String credentials : java.util.List.of(
                "{\"email\":\"disabled-credentials@example.test\",\"password\":\"correct-horse-battery\"}",
                "{\"email\":\"utf8-credentials@example.test\",\"password\":\"" + "\u0639".repeat(37) + "\"}")) {
            mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON).content(credentials))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("Invalid email or password"))
                    .andExpect(cookie().doesNotExist(COOKIE));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_sessions", Integer.class)).isZero();

        mvc.perform(post("/api/v1/auth/register").contentType(APPLICATION_JSON).content(
                "{\"email\":\"overlong-registration@example.test\",\"displayName\":\"UTF-8 Test\","
                + "\"password\":\"" + "\u0639".repeat(37) + "\"}"))
                .andExpect(status().isBadRequest());
        assertThat(users.findByEmailIgnoreCase("overlong-registration@example.test")).isEmpty();
    }

    @Test void sessionEndpointIsPublicAndNeverAnErrorForAnonymousVisitors() throws Exception {
        mvc.perform(get(SESSION)).andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false)).andExpect(jsonPath("$.user").isEmpty());
    }

    @Test void cookieAuthenticatesAndSessionEndpointNamesTheUserWithoutSecrets() throws Exception {
        AppUser user = user("session", "EDITOR");
        String body = mvc.perform(get(SESSION).cookie(cookieFor(user))).andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.user.role").value("EDITOR"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("passwordHash", "accessToken", "password");
        mvc.perform(get("/api/v1/auth/me").cookie(cookieFor(user))).andExpect(status().isOk());
    }

    @Test void invalidOrExpiredCookieIsAnonymousOnPublicRoutesAndIsCleared() throws Exception {
        for (Cookie bad : new Cookie[] {new Cookie(COOKIE, "forged"), new Cookie(COOKIE, "A".repeat(43))}) {
            String header = mvc.perform(get(SESSION).cookie(bad)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.authenticated").value(false))
                    .andReturn().getResponse().getHeader("Set-Cookie");
            assertThat(header).contains("Max-Age=0");
            mvc.perform(get("/api/v1/villages").cookie(bad)).andExpect(status().isOk());
            mvc.perform(get("/api/v1/auth/me").cookie(bad)).andExpect(status().isUnauthorized());
        }
        Cookie expired = cookieFor(user("expired", "VISITOR"));
        jdbc.update("UPDATE auth_sessions SET expires_at = CURRENT_TIMESTAMP - INTERVAL '1 minute'");
        mvc.perform(get(SESSION).cookie(expired)).andExpect(jsonPath("$.authenticated").value(false));
        mvc.perform(get("/api/v1/auth/me").cookie(expired)).andExpect(status().isUnauthorized());
    }

    @Test void cookieRequestsThatChangeDataNeedTheSameSiteHeader() throws Exception {
        Cookie cookie = cookieFor(user("csrf", "EDITOR"));
        mvc.perform(post("/api/v1/edit-requests").cookie(cookie).contentType(APPLICATION_JSON).content(DRAFT))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/edit-requests").cookie(cookie).header(CSRF, "1").header("Origin", "https://attacker.example")
                .contentType(APPLICATION_JSON).content(DRAFT)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/edit-requests").cookie(cookie).header(CSRF, "1").header("Origin", "not a url")
                .contentType(APPLICATION_JSON).content(DRAFT)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_requests", Integer.class)).isZero();
        mvc.perform(post("/api/v1/edit-requests").cookie(cookie).header(CSRF, "1").header("Origin", "http://localhost")
                .contentType(APPLICATION_JSON).content(DRAFT)).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/edit-requests").cookie(cookie).header(CSRF, "1")
                .contentType(APPLICATION_JSON).content(DRAFT.replace("Test", "Another synthetic governorate"))).andExpect(status().isCreated());
    }

    @Test void bearerClientsAreUnchangedAndABadBearerNeverFallsBackToTheCookie() throws Exception {
        AppUser user = user("bearer", "EDITOR");
        String token = sessions.issue(user).accessToken();
        mvc.perform(post("/api/v1/edit-requests").header("Authorization", "Bearer " + token)
                .contentType(APPLICATION_JSON).content(DRAFT)).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/auth/me").cookie(cookieFor(user)).header("Authorization", "Bearer forged"))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost", "https://other.example.test", "https://localhost:444",
            "https://localhost/path", "https://localhost?region=test", "https://localhost#test"})
    void aCookieWriteRequiresAnExactHttpsOrigin(String origin) throws Exception {
        Cookie cookie = cookieFor(user("exact-origin", "EDITOR"));
        RequestPostProcessor https = request -> {
            request.setScheme("https");
            request.setSecure(true);
            request.setServerPort(443);
            return request;
        };
        String path = "/api/v1/edit-requests";
        mvc.perform(post(path).with(https).cookie(cookie).header(CSRF, "1").header("Origin", origin)
                .contentType(APPLICATION_JSON).content(DRAFT))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value("Cross-site request refused"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_requests", Integer.class)).isZero();
        mvc.perform(post(path).with(https).cookie(cookie).header(CSRF, "1").header("Origin", "https://localhost:443")
                .contentType(APPLICATION_JSON).content(DRAFT)).andExpect(status().isCreated());
    }

    @Test void rolesAreEnforcedTheSameThroughTheCookie() throws Exception {
        Cookie visitor = cookieFor(user("visitor", "VISITOR"));
        mvc.perform(post("/api/v1/edit-requests").cookie(visitor).header(CSRF, "1")
                .contentType(APPLICATION_JSON).content(DRAFT)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/edit-requests/pending").cookie(visitor)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/users").cookie(visitor)).andExpect(status().isForbidden());
        Cookie verifier = cookieFor(user("verifier", "VERIFIER"));
        mvc.perform(get("/api/v1/edit-requests/pending").cookie(verifier)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/users").cookie(verifier)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/users").cookie(cookieFor(user("admin", "ADMIN")))).andExpect(status().isOk());
    }

    @Test void logoutRevokesTheSessionOnTheServerAndClearsTheCookie() throws Exception {
        Cookie cookie = cookieFor(user("logout", "VISITOR"));
        mvc.perform(post("/api/v1/auth/logout").cookie(cookie)).andExpect(status().isForbidden());
        String header = mvc.perform(post("/api/v1/auth/logout").cookie(cookie).header(CSRF, "1"))
                .andExpect(status().isNoContent()).andReturn().getResponse().getHeader("Set-Cookie");
        assertThat(header).contains("Max-Age=0");
        // Replaying the old cookie must fail even though a browser would have dropped it.
        mvc.perform(get("/api/v1/auth/me").cookie(cookie)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_sessions", Integer.class)).isZero();
    }

    @Test void loggingInAgainEndsThePreviousBrowserSession() throws Exception {
        AppUser user = user("again", "VISITOR");
        Cookie old = cookieFor(user);
        mvc.perform(post("/api/v1/auth/login").cookie(old).header(CSRF, "1").contentType(APPLICATION_JSON)
                .content("{\"email\":\"again@example.test\",\"password\":\"correct-horse-battery\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/auth/me").cookie(old)).andExpect(status().isUnauthorized());
    }
}
