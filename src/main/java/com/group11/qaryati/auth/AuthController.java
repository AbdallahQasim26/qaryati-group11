package com.group11.qaryati.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin HTTP and cookie transport adapter for authentication endpoints.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService auth;
    private final SessionCookies cookies;

    public AuthController(AuthService auth, SessionCookies cookies) {
        this.auth = auth;
        this.cookies = cookies;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthDtos.UserResponse register(@Valid @RequestBody AuthDtos.RegisterRequest body,
            HttpServletRequest request) {
        return auth.register(body, request.getRemoteAddr());
    }

    @PostMapping("/login")
    public AuthDtos.LoginResponse login(@Valid @RequestBody AuthDtos.LoginRequest body,
            HttpServletRequest request, HttpServletResponse response) {
        AuthDtos.LoginResponse session = auth.login(body, cookies.read(request), request.getRemoteAddr());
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

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void password(@AuthenticationPrincipal ApiPrincipal identity, @Valid @RequestBody AuthDtos.PasswordChange body,
            HttpServletRequest request, HttpServletResponse response) {
        auth.changePassword(identity.id(),body);
        cookies.clear(request,response);
    }

    @DeleteMapping("/sessions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void sessions(@AuthenticationPrincipal ApiPrincipal identity, HttpServletRequest request, HttpServletResponse response) {
        auth.revokeAll(identity.id());
        cookies.clear(request,response);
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
