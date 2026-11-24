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
import com.group11.qaryati.common.exception.UnauthorizedException;
import com.group11.qaryati.config.QaryatiProperties;

/**
 * Service managing user session issuance, lookup, and revocation.
 * Decoupled from hardcoded expiration using QaryatiProperties by AliFoq.
 * 
 * @author AliFoq
 */
@Service
public class SessionService {
    private final JdbcTemplate jdbc;
    private final QaryatiProperties properties;
    private final SecureRandom random = new SecureRandom();

    public SessionService(JdbcTemplate jdbc) {
        this(jdbc, new QaryatiProperties(null, null, null));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SessionService(JdbcTemplate jdbc, QaryatiProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties != null ? properties : new QaryatiProperties(null, null, null);
    }

    @org.springframework.transaction.annotation.Transactional
    public AuthDtos.LoginResponse issue(AppUser user) {
        // Serialize login with role/account changes; deactivation cannot leave a new session behind.
        var current = jdbc.queryForList("SELECT role FROM app_users WHERE id=? AND active FOR SHARE",
                String.class, user.getId());
        if (current.isEmpty()) throw new UnauthorizedException("Invalid email or password");
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expires = Instant.now().plus(properties.auth().sessionDurationHours(), ChronoUnit.HOURS);
        jdbc.update("INSERT INTO auth_sessions(token_hash, user_id, expires_at) VALUES (?, ?, ?)",
                hash(token), user.getId(), java.sql.Timestamp.from(expires));
        return new AuthDtos.LoginResponse("Bearer", token, expires, new AuthDtos.UserResponse(
                user.getId(), user.getEmail(), user.getDisplayName(), current.getFirst()));
    }

    public Optional<ApiPrincipal> findUser(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) {
            return Optional.empty();
        }
        return jdbc.query("""
                SELECT u.id, u.email, u.role
                FROM auth_sessions s JOIN app_users u ON u.id = s.user_id
                WHERE s.token_hash = ? AND s.expires_at > CURRENT_TIMESTAMP AND u.active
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
