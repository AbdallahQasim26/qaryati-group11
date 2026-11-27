package com.group11.qaryati.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
    private final AuthenticationService authentication;
    private final SessionService sessions;
    private final SessionCookies cookies;

    public AuthController(AppUserRepository users, AuthenticationService authentication,
            SessionService sessions, SessionCookies cookies) {
        this.users = users;
        this.authentication = authentication;
        this.sessions = sessions;
        this.cookies = cookies;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthDtos.UserResponse register(@Valid @RequestBody AuthDtos.RegisterRequest body, HttpServletRequest request) {
        return authentication.register(body, request.getRemoteAddr());
    }

    @PostMapping("/login")
    public AuthDtos.LoginResponse login(@Valid @RequestBody AuthDtos.LoginRequest body,
            HttpServletRequest request, HttpServletResponse response) {
        AppUser user = authentication.authenticate(body, request.getRemoteAddr());
        cookies.read(request).ifPresent(sessions::revoke);
        AuthDtos.LoginResponse session = sessions.issue(user);
        cookies.write(request, response, session.accessToken(), session.expiresAt());
        String browserMarker = request.getHeader(BearerTokenFilter.CSRF_HEADER);
        if (browserMarker != null && !browserMarker.isBlank()) {
            return new AuthDtos.LoginResponse(session.tokenType(), null, session.expiresAt(), session.user());
        }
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
