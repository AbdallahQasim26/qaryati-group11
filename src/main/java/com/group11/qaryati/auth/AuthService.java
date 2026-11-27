package com.group11.qaryati.auth;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import com.group11.qaryati.common.exception.ConflictException;
import com.group11.qaryati.common.exception.UnauthorizedException;

/**
 * Application service encapsulating user registration, credential verification,
 * session lifecycle, and current-identity lookup.
 */
@Service
public class AuthService {

    private final AppUserRepository users;
    private final PasswordEncoder passwords;
    private final SessionService sessions;
    private final String unmatchedPasswordHash;

    public AuthService(AppUserRepository users, PasswordEncoder passwords, SessionService sessions) {
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.unmatchedPasswordHash = passwords.encode(UUID.randomUUID().toString());
    }

    public AuthDtos.UserResponse register(AuthDtos.RegisterRequest body) {
        PasswordPolicy.validate(body.password());
        String email = body.email().trim().toLowerCase(Locale.ROOT);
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
        if (body.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new UnauthorizedException("Invalid email or password");
        }
        AppUser user = users.findByEmailIgnoreCase(body.email().trim()).orElse(null);
        // Unknown accounts still perform the BCrypt check to avoid a fast
        // existence oracle. The random dummy value is not an application account.
        boolean matches = passwords.matches(body.password(),
                user == null ? unmatchedPasswordHash : user.getPasswordHash());
        if (!matches || user == null || !user.isActive()) {
            throw new UnauthorizedException("Invalid email or password");
        }
        existingCookieToken.ifPresent(sessions::revoke);
        return sessions.issue(user);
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
}
