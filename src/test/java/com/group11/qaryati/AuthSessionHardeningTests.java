package com.group11.qaryati;

import com.group11.qaryati.auth.AdminService;
import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.AppUserRepository;
import com.group11.qaryati.auth.AuthDtos;
import com.group11.qaryati.auth.SessionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class AuthSessionHardeningTests {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired SessionService sessions;
    @Autowired AdminService adminService;
    @Autowired PasswordEncoder passwords;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    private AppUser user(String prefix, String role) {
        return users.saveAndFlush(new AppUser(prefix + "@example.test", "Test " + prefix,
                passwords.encode("correct-horse-battery"), role));
    }

    @Test
    void browserLoginRedactsAccessTokenWhileBearerClientReceivesIt() throws Exception {
        user("browser-redact", "VISITOR");
        mvc.perform(post("/api/v1/auth/login")
                        .header("X-Qaryati-Request", "1")
                        .contentType(APPLICATION_JSON)
                        .content("{\"email\":\"browser-redact@example.test\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk())
                .andExpect(header().exists("Set-Cookie"))
                .andExpect(jsonPath("$.accessToken").isEmpty())
                .andExpect(jsonPath("$.user.role").value("VISITOR"));

        mvc.perform(post("/api/v1/auth/login")
                        .contentType(APPLICATION_JSON)
                        .content("{\"email\":\"browser-redact@example.test\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    void corsAllowsConfiguredOriginAndRejectsForeignOrigin() throws Exception {
        mvc.perform(options("/api/v1/villages")
                        .header("Origin", "http://localhost:8081")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:8081"));

        mvc.perform(options("/api/v1/villages")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void roleChangeImmediatelyInvalidatesCachedSessionAndPurgeRemovesExpiredRows() {
        AppUser admin = user("sec-admin", "ADMIN");
        AppUser editor = user("sec-editor", "EDITOR");
        String token = sessions.issue(editor).accessToken();

        // Populate session cache
        assertThat(sessions.findUser(token)).isPresent();
        // Calling again reads from cache
        assertThat(sessions.findUser(token)).get().extracting(ApiPrincipal::role).isEqualTo("EDITOR");

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new ApiPrincipal(admin.getId(), admin.getEmail(), "ADMIN"),
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        try {
            adminService.changeRole(editor.getId(), new AuthDtos.ChangeRoleRequest("VISITOR", "Demote", 0L),
                    new ApiPrincipal(admin.getId(), admin.getEmail(), "ADMIN"));
        } finally {
            SecurityContextHolder.clearContext();
        }

        // Cached session must already be invalidated without waiting for TTL
        assertThat(sessions.findUser(token)).isEmpty();

        // Expired cleanup removes expired rows cleanly
        String expiredToken = sessions.issue(editor).accessToken();
        assertThat(expiredToken).isNotBlank();
        jdbc.update("UPDATE auth_sessions SET expires_at = CURRENT_TIMESTAMP - INTERVAL '5 minutes'");
        assertThat(sessions.purgeExpiredSessions()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_sessions", Integer.class)).isZero();
    }

    @Test
    void controlCharsInEditRequestAreRejectedAtValidationBoundary() throws Exception {
        AppUser editor = user("ctrl-editor", "EDITOR");
        String token = sessions.issue(editor).accessToken();
        mvc.perform(post("/api/v1/edit-requests")
                        .header("Authorization", "Bearer " + token)
                        .contentType(APPLICATION_JSON)
                        .content("{\"changeType\":\"CREATE\",\"draft\":{\"nameAr\":\"قرية\\u0007سيئة\",\"governorate\":\"Test\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }
}
