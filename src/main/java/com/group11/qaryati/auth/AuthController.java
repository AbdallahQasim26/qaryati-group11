package com.group11.qaryati.auth;

import java.util.Locale;

import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AppUserRepository users;
    private final PasswordEncoder passwords;
    private final SessionService sessions;
    private final String unmatchedPasswordHash;

    public AuthController(AppUserRepository users, PasswordEncoder passwords,
            SessionService sessions) {
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.unmatchedPasswordHash = passwords.encode(java.util.UUID.randomUUID().toString());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthDtos.UserResponse register(@Valid @RequestBody AuthDtos.RegisterRequest body) {
        PasswordPolicy.validate(body.password());
        String email = body.email().trim().toLowerCase(Locale.ROOT);
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
        }
        try {
            AppUser user = new AppUser(email, body.displayName().trim(),
                    passwords.encode(body.password()), "VISITOR");
            return AuthDtos.UserResponse.of(users.saveAndFlush(user));
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
        }
    }

    @PostMapping("/login")
    public AuthDtos.LoginResponse login(@Valid @RequestBody AuthDtos.LoginRequest body) {
        if (body.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        AppUser user = users.findByEmailIgnoreCase(body.email().trim()).orElse(null);
        // Unknown accounts still perform the BCrypt check to avoid a fast
        // existence oracle. The random dummy value is not an application account.
        boolean matches = passwords.matches(body.password(), user == null ? unmatchedPasswordHash : user.getPasswordHash());
        if (!matches || user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                    "Invalid email or password");
        }
        return sessions.issue(user);
    }

    @GetMapping("/me")
    public AuthDtos.UserResponse me(@AuthenticationPrincipal ApiPrincipal identity) {
        AppUser user = users.findById(identity.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return AuthDtos.UserResponse.of(user);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@RequestHeader("Authorization") String authorization) {
        if (authorization.startsWith("Bearer ")) {
            sessions.revoke(authorization.substring(7).trim());
        }
    }
}
