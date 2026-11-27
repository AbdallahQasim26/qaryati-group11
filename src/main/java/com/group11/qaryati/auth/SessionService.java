package com.group11.qaryati.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.group11.qaryati.common.exception.UnauthorizedException;
import com.group11.qaryati.config.QaryatiProperties;

/**
 * Manages hashed server-side authentication sessions with a short-TTL bounded in-memory lookup cache
 * and scheduled expired-session cleanup.
 */
@Service
public class SessionService {

    static final int MAX_CACHE_ENTRIES = 4096;
    static final Duration CACHE_TTL = Duration.ofSeconds(30);

    private record CachedSession(ApiPrincipal principal, Instant sessionExpiresAt, Instant cachedUntil) {
        boolean isValidAt(Instant now) {
            return now.isBefore(sessionExpiresAt) && now.isBefore(cachedUntil);
        }
    }

    private final JdbcTemplate jdbc;
    private final QaryatiProperties properties;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, CachedSession> cache = new ConcurrentHashMap<>();

    public SessionService(JdbcTemplate jdbc) {
        this(jdbc, QaryatiProperties.defaults());
    }

    @Autowired
    public SessionService(JdbcTemplate jdbc, QaryatiProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties != null ? properties : QaryatiProperties.defaults();
    }

    @Transactional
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
        String tokenHash = hash(token);
        Instant now = Instant.now();
        CachedSession cached = cache.get(tokenHash);
        if (cached != null) {
            if (cached.isValidAt(now)) {
                return Optional.of(cached.principal());
            }
            cache.remove(tokenHash, cached);
        }

        Optional<CachedSession> loaded = jdbc.query("""
                SELECT u.id, u.email, u.role, s.expires_at
                FROM auth_sessions s JOIN app_users u ON u.id = s.user_id
                WHERE s.token_hash = ? AND s.expires_at > CURRENT_TIMESTAMP AND u.active
<<<<<<< HEAD
                """, (rs, index) -> {
            OffsetDateTime expiresAt = rs.getObject("expires_at", OffsetDateTime.class);
            Instant sessionExpires = expiresAt != null ? expiresAt.toInstant() : now.plus(CACHE_TTL);
            Instant cachedUntil = now.plus(CACHE_TTL);
            if (sessionExpires.isBefore(cachedUntil)) {
                cachedUntil = sessionExpires;
            }
            return new CachedSession(
                    new ApiPrincipal(rs.getLong("id"), rs.getString("email"), rs.getString("role")),
                    sessionExpires,
                    cachedUntil);
        }, tokenHash).stream().findFirst();

        if (loaded.isPresent()) {
            putBounded(tokenHash, loaded.get(), now);
            return Optional.of(loaded.get().principal());
        }
        return Optional.empty();
=======
                """, (rs, _) -> new ApiPrincipal(rs.getLong("id"),
                rs.getString("email"), rs.getString("role")), hash(token))
                .stream().findFirst();
>>>>>>> refs/remotes/origin/main
    }

    public void revoke(String token) {
        if (token != null && token.matches("[A-Za-z0-9_-]{43}")) {
            String tokenHash = hash(token);
            cache.remove(tokenHash);
            jdbc.update("DELETE FROM auth_sessions WHERE token_hash = ?", tokenHash);
        }
    }

    public void revokeAllForUser(long userId) {
        cache.entrySet().removeIf(entry -> entry.getValue().principal().id().equals(userId));
        jdbc.update("DELETE FROM auth_sessions WHERE user_id = ?", userId);
    }

    @Scheduled(fixedDelayString = "PT15M")
    @Transactional
    public int purgeExpiredSessions() {
        Instant now = Instant.now();
        cache.entrySet().removeIf(entry -> !entry.getValue().isValidAt(now));
        return jdbc.update("DELETE FROM auth_sessions WHERE expires_at <= CURRENT_TIMESTAMP");
    }

    int cachedSessionCount() {
        return cache.size();
    }

    void clearCache() {
        cache.clear();
    }

    private void putBounded(String tokenHash, CachedSession entry, Instant now) {
        if (cache.size() >= MAX_CACHE_ENTRIES && !cache.containsKey(tokenHash)) {
            Iterator<Map.Entry<String, CachedSession>> it = cache.entrySet().iterator();
            while (it.hasNext() && cache.size() >= MAX_CACHE_ENTRIES) {
                if (!it.next().getValue().isValidAt(now)) {
                    it.remove();
                }
            }
            if (cache.size() >= MAX_CACHE_ENTRIES) {
                cache.clear();
            }
        }
        cache.put(tokenHash, entry);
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
