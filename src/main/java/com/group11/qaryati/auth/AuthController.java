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

/**
 * Thin HTTP &amp; cookie transport adapter for authentication endpoints.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
<<<<<<< HEAD

    private final AuthService auth;
    private final SessionCookies cookies;

    public AuthController(AuthService auth, SessionCookies cookies) {
        this.auth = auth;
=======
    private final AppUserRepository users;
    private final AuthenticationService authentication;
    private final SessionService sessions;
    private final SessionCookies cookies;

    public AuthController(AppUserRepository users, AuthenticationService authentication,
            SessionService sessions, SessionCookies cookies) {
        this.users = users;
        this.authentication = authentication;
        this.sessions = sessions;
>>>>>>> refs/remotes/origin/main
        this.cookies = cookies;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
<<<<<<< HEAD
    public AuthDtos.UserResponse register(@Valid @RequestBody AuthDtos.RegisterRequest body) {
        return auth.register(body);
=======
    public AuthDtos.UserResponse register(@Valid @RequestBody AuthDtos.RegisterRequest body, HttpServletRequest request) {
        return authentication.register(body, request.getRemoteAddr());
>>>>>>> refs/remotes/origin/main
    }

    @PostMapping("/login")
    public AuthDtos.LoginResponse login(@Valid @RequestBody AuthDtos.LoginRequest body,
            HttpServletRequest request, HttpServletResponse response) {
<<<<<<< HEAD
        AuthDtos.LoginResponse session = auth.login(body, cookies.read(request));
=======
        AppUser user = authentication.authenticate(body, request.getRemoteAddr());
        cookies.read(request).ifPresent(sessions::revoke);
        AuthDtos.LoginResponse session = sessions.issue(user);
>>>>>>> refs/remotes/origin/main
        cookies.write(request, response, session.accessToken(), session.expiresAt());
        String browserMarker = request.getHeader(BearerTokenFilter.CSRF_HEADER);
        if (browserMarker != null && !browserMarker.isBlank()) {
            // Browser JS reads only the HttpOnly cookie; redact token from response JSON to limit XSS exposure.
            return new AuthDtos.LoginResponse(session.tokenType(), null, session.expiresAt(), session.user());
        }
        return session;
    }

    /** Lets public pages ask who is logged in without treating "nobody" as an error. */
    @GetMapping("/session")
    public AuthDtos.SessionResponse session(@AuthenticationPrincipal ApiPrincipal identity) {
        return auth.session(identity);
    }

    @GetMapping("/me")
    public AuthDtos.UserResponse me(@AuthenticationPrincipal ApiPrincipal identity) {
        return auth.me(identity);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            auth.revokeSession(authorization.substring(7).trim());
        } else {
            cookies.read(request).ifPresent(auth::revokeSession);
            cookies.clear(request, response);
        }
    }
}
