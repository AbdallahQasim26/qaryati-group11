package com.group11.qaryati.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class SessionService {
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    public SessionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public AuthDtos.LoginResponse issue(AppUser user) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expires = Instant.now().plus(12, ChronoUnit.HOURS);
        jdbc.update("INSERT INTO auth_sessions(token_hash, user_id, expires_at) VALUES (?, ?, ?)",
                hash(token), user.getId(), java.sql.Timestamp.from(expires));
        return new AuthDtos.LoginResponse("Bearer", token, expires, AuthDtos.UserResponse.of(user));
    }

    public Optional<ApiPrincipal> findUser(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) {
            return Optional.empty();
        }
        return jdbc.query("""
                SELECT u.id, u.email, u.role
                FROM auth_sessions s JOIN app_users u ON u.id = s.user_id
                WHERE s.token_hash = ? AND s.expires_at > CURRENT_TIMESTAMP
                """, (rs, index) -> new ApiPrincipal(rs.getLong("id"),
                rs.getString("email"), rs.getString("role")), hash(token))
                .stream().findFirst();
    }

    public void revoke(String token) {
        if (token != null && token.matches("[A-Za-z0-9_-]{43}")) {
            jdbc.update("DELETE FROM auth_sessions WHERE token_hash = ?", hash(token));
        }
    }

    private String hash(String token) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
