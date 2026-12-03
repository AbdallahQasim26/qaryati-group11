package com.group11.qaryati.auth;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.group11.qaryati.common.exception.ConflictException;
import com.group11.qaryati.common.exception.UnauthorizedException;

/**
 * Application service encapsulating user registration, per-identity brute-force throttling,
 * credential verification, session lifecycle, and current-identity lookup.
 */
@Service
public class AuthService {

    private final AppUserRepository users;
    private final PasswordEncoder passwords;
    private final SessionService sessions;
    private final AuthAttemptLimiter limits;
    private final String unmatchedPasswordHash;

    public AuthService(AppUserRepository users, PasswordEncoder passwords, SessionService sessions) {
        this(users, passwords, sessions, new AuthAttemptLimiter());
    }

    @Autowired
    AuthService(AppUserRepository users, PasswordEncoder passwords, SessionService sessions,
            AuthAttemptLimiter limits) {
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.limits = limits != null ? limits : new AuthAttemptLimiter();
        this.unmatchedPasswordHash = passwords.encode(UUID.randomUUID().toString());
    }

    public AuthDtos.UserResponse register(AuthDtos.RegisterRequest body) {
        return register(body, "unknown");
    }

    public AuthDtos.UserResponse register(AuthDtos.RegisterRequest body, String address) {
        limits.registration(address);
        PasswordPolicy.validate(body.password());
        String email = emailKey(body.email());
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            throw new ConflictException("Email already registered");
        }
        try {
            AppUser user = new AppUser(email, body.displayName().trim(),
                    passwords.encode(body.password()), "VISITOR");
            return AuthDtos.UserResponse.of(users.saveAndFlush(user));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Email already registered");
        }
    }

    public AuthDtos.LoginResponse login(AuthDtos.LoginRequest body, Optional<String> existingCookieToken) {
        return login(body, existingCookieToken, "unknown");
    }

    public AuthDtos.LoginResponse login(AuthDtos.LoginRequest body, Optional<String> existingCookieToken, String address) {
        String email = emailKey(body.email());
        limits.login(address, email);
        if (body.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new UnauthorizedException("Invalid email or password");
        }
        AppUser user = users.findByEmailIgnoreCase(email).orElse(null);
        // Unknown accounts still perform the BCrypt check to avoid a fast
        // existence oracle. The random dummy value is not an application account.
        boolean matches = passwords.matches(body.password(),
                user == null ? unmatchedPasswordHash : user.getPasswordHash());
        if (!matches || user == null || !user.isActive()) {
            throw new UnauthorizedException("Invalid email or password");
        }
        limits.clearFailedLogins(address, email);
        existingCookieToken.ifPresent(sessions::revoke);
        return sessions.issueAfterVerification(user);
    }

    private static String emailKey(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public AuthDtos.SessionResponse session(ApiPrincipal identity) {
        if (identity == null) {
            return new AuthDtos.SessionResponse(false, null);
        }
        return users.findById(identity.id())
                .filter(AppUser::isActive)
                .map(user -> new AuthDtos.SessionResponse(true, AuthDtos.UserResponse.of(user)))
                .orElse(new AuthDtos.SessionResponse(false, null));
    }

    public AuthDtos.UserResponse me(ApiPrincipal identity) {
        if (identity == null) {
            throw new UnauthorizedException();
        }
        AppUser user = users.findById(identity.id())
                .filter(AppUser::isActive)
                .orElseThrow(UnauthorizedException::new);
        return AuthDtos.UserResponse.of(user);
    }

    public void revokeSession(String token) {
        sessions.revoke(token);
    }

    @Transactional
    public void changePassword(long userId, AuthDtos.PasswordChange body) {
        limits.passwordChange(userId);
        PasswordPolicy.validate(body.newPassword());
        AppUser user = users.activeForUpdate(userId).orElseThrow(UnauthorizedException::new);
        if (body.currentPassword().getBytes(StandardCharsets.UTF_8).length>72
                || !passwords.matches(body.currentPassword(),user.getPasswordHash()))
            throw new UnauthorizedException("Current password is incorrect");
        user.setPasswordHash(passwords.encode(body.newPassword()));
        users.flush();
        sessions.revokeAllForUser(userId);
    }

    public void revokeAll(long userId) { sessions.revokeAllForUser(userId); }
}
