package com.group11.qaryati.auth;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class AuthenticationService {
    private final AppUserRepository users;
    private final PasswordEncoder passwords;
    private final AuthAttemptLimiter limits;
    private final String unmatchedPasswordHash;

    AuthenticationService(AppUserRepository users, PasswordEncoder passwords, AuthAttemptLimiter limits) {
        this.users = users;
        this.passwords = passwords;
        this.limits = limits;
        this.unmatchedPasswordHash = passwords.encode(UUID.randomUUID().toString());
    }

    AuthDtos.UserResponse register(AuthDtos.RegisterRequest body, String address) {
        limits.registration(address);
        PasswordPolicy.validate(body.password());
        String email = emailKey(body.email());
        if (users.findByEmailIgnoreCase(email).isPresent()) throw duplicateEmail();
        try {
            var user = new AppUser(email, body.displayName().trim(), passwords.encode(body.password()), "VISITOR");
            return AuthDtos.UserResponse.of(users.saveAndFlush(user));
        } catch (DataIntegrityViolationException ex) {
            throw duplicateEmail();
        }
    }

    AppUser authenticate(AuthDtos.LoginRequest body, String address) {
        String email = emailKey(body.email());
        limits.login(address, email);
        if (body.password().getBytes(StandardCharsets.UTF_8).length > 72) throw invalidLogin();
        AppUser user = users.findByEmailIgnoreCase(email).orElse(null);
        // Unknown accounts still incur the password check and have the same attempt budget.
        boolean matches = passwords.matches(body.password(), user == null ? unmatchedPasswordHash : user.getPasswordHash());
        if (!matches || user == null || !user.isActive()) throw invalidLogin();
        limits.clearFailedLogins(address, email);
        return user;
    }

    private static String emailKey(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static ResponseStatusException duplicateEmail() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
    }

    private static ResponseStatusException invalidLogin() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
    }
}
