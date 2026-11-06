package com.group11.qaryati.auth;

import java.util.Locale;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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
    private final SessionCookies cookies;
    private final String unmatchedPasswordHash;

    public AuthController(AppUserRepository users, PasswordEncoder passwords,
            SessionService sessions, SessionCookies cookies) {
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.cookies = cookies;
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
    public AuthDtos.LoginResponse login(@Valid @RequestBody AuthDtos.LoginRequest body,
            HttpServletRequest request, HttpServletResponse response) {
        if (body.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        AppUser user = users.findByEmailIgnoreCase(body.email().trim()).orElse(null);
        // Unknown accounts still perform the BCrypt check to avoid a fast
        // existence oracle. The random dummy value is not an application account.
        boolean matches = passwords.matches(body.password(), user == null ? unmatchedPasswordHash : user.getPasswordHash());
        if (!matches || user == null || !user.isActive()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                    "Invalid email or password");
        }
        cookies.read(request).ifPresent(sessions::revoke);
        AuthDtos.LoginResponse session = sessions.issue(user);
        cookies.write(request, response, session.accessToken(), session.expiresAt());
        return session;
    }

    /** Lets public pages ask who is logged in without treating "nobody" as an error. */
    @GetMapping("/session")
    public AuthDtos.SessionResponse session(@AuthenticationPrincipal ApiPrincipal identity) {
        return identity == null ? new AuthDtos.SessionResponse(false, null)
                : users.findById(identity.id())
                        .map(user -> new AuthDtos.SessionResponse(true, AuthDtos.UserResponse.of(user)))
                        .orElse(new AuthDtos.SessionResponse(false, null));
    }

    @GetMapping("/me")
    public AuthDtos.UserResponse me(@AuthenticationPrincipal ApiPrincipal identity) {
        AppUser user = users.findById(identity.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return AuthDtos.UserResponse.of(user);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            sessions.revoke(authorization.substring(7).trim());
        } else {
            cookies.read(request).ifPresent(sessions::revoke);
            cookies.clear(request, response);
        }
    }
}
